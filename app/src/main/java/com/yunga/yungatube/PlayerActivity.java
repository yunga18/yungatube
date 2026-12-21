package com.yunga.yungatube;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PictureInPictureParams;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.util.Rational;
import android.media.AudioManager;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.WindowManager;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.session.MediaController;
import androidx.media3.session.SessionToken;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;
import com.google.common.util.concurrent.ListenableFuture;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Watch screen. Video is rendered here; the player itself lives in
 * PlaybackService so audio continues in the background and in PiP.
 */
public final class PlayerActivity extends Activity {
    private static final String DASH="dash", MUXED="muxed", PLAIN="plain", HLS="hls", AUDIO="audio";

    private static final class StreamOption {
        final String label, kind, videoUrl, videoManifest, audioUrl, audioManifest;
        final int height;
        StreamOption(String label,String kind,String videoUrl,String videoManifest,
                     String audioUrl,String audioManifest,int height){
            this.label=label;this.kind=kind;this.videoUrl=videoUrl;this.videoManifest=videoManifest;
            this.audioUrl=audioUrl;this.audioManifest=audioManifest;this.height=height;
        }
    }

    /** Extracted video info is reused for a while so reopening a video is instant. */
    private static final long INFO_TTL_MS=40*60_000L;
    private static final Map<String,Object[]> INFO_CACHE=new LinkedHashMap<>(16,0.75f,true);
    /** Number of watch screens currently on screen (the mini player hides meanwhile). */
    private static int showing=0;
    private boolean counted=false;

    static boolean isShowing(){ return showing>0; }

    private JSONArray queue;
    private int queueIndex=0;
    private TextView nextUp;
    private boolean minimizing=false;
    /** When the current load started waiting, for the stuck-loading watchdog. */
    private long bufferingSince=0;
    private int handledStalls=0;
    /** Subtitles offered by the current video, and the one being shown (null = off). */
    private JSONArray captions=new JSONArray();
    private JSONObject chosenCaption;
    private TextView ccButton, indicator;
    /** First suggested video, played automatically at the end when enabled. */
    private JSONObject firstRelated;
    private Runnable countdown;
    private GestureDetector taps;
    private ScaleGestureDetector pinch;
    private float brightness=-1f, volumeLevel=0f;

    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final ArrayList<StreamOption> options=new ArrayList<>();
    private final HashSet<Integer> tried=new HashSet<>();
    private ListenableFuture<MediaController> pendingController;
    private MediaController controller;
    private JSONObject video;
    private String id;
    private boolean offline=false, ready=false, live=false;
    private long pendingResumeMs=0;
    private Uri offlineUri;
    private int position=0;
    private final Handler sleepUiHandler=new Handler(Looper.getMainLooper());
    private final Runnable sleepUiTicker=new Runnable() {
        @Override public void run() {
            refreshSleepTimer();
            watchdog();
            sleepUiHandler.postDelayed(this,1000);
        }
    };
    private LinearLayout root, details, suggestions, channelRow, descriptionBox;
    private ScrollView scroll;
    private FrameLayout viewport, avatarHolder;
    private PlayerView playerView;
    private TextView status, qualityButton, speedButton, savedButton, followButton, laterButton,
        title, meta, channelName, channelSubs, description, sleepButton, likeButton, downloadButton;

    private final Player.Listener listener=new Player.Listener(){
        @Override public void onPlayerError(PlaybackException error) {
            runOnUiThread(()->handleError(error));
        }
        @Override public void onPlaybackStateChanged(int state) {
            if(state==Player.STATE_READY || state==Player.STATE_ENDED)
                status.setVisibility(View.GONE);
            if(state==Player.STATE_ENDED)runOnUiThread(PlayerActivity.this::onEnded);
        }
    };

    @Override public void onCreate(Bundle state) {
        Ui.theme(this);
        super.onCreate(state);
        try {video=new JSONObject(getIntent().getStringExtra("video"));}
        catch(Exception e){video=new JSONObject();}
        id=Ui.id(video);
        if(id.isEmpty()){finish();return;}
        String offlineValue=getIntent().getStringExtra("offlineUri");
        offline=offlineValue!=null && !offlineValue.isEmpty();
        if(offline)offlineUri=Uri.parse(offlineValue);
        live=Ui.live(video);
        try{
            String list=getIntent().getStringExtra("queue");
            if(list!=null)queue=new JSONArray(list);
        }catch(Exception ignored){queue=null;}
        queueIndex=getIntent().getIntExtra("queueIndex",0);
        Ui.lightBars(this);
        // No focus outline here: on a TV the video fills the screen and the remote
        // is handled in dispatchKeyEvent.
        build();
        Store.visited(this,video);
        if(!offline)loadVideo();
        else {
            status.setText("Abriendo archivo descargado...");
            fetchSegments();
            ready=true;
            startSourceWhenReady();
        }
    }

    // ------------------------------------------------------------------ layout

    private void build() {
        root=Ui.vertical(this);
        root.setBackgroundColor(Ui.BG);
        setContentView(root);
        Ui.insets(this,root);

        taps=new GestureDetector(this,new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDoubleTap(MotionEvent e){ return doubleTapSeek(e.getX()); }
        });
        pinch=new ScaleGestureDetector(this,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            private float total=1f;
            @Override public boolean onScaleBegin(ScaleGestureDetector d){ total=1f; return true; }
            @Override public boolean onScale(ScaleGestureDetector d){ total*=d.getScaleFactor(); return true; }
            @Override public void onScaleEnd(ScaleGestureDetector d){
                if(total>1.08f)zoom(true);
                else if(total<0.92f)zoom(false);
            }
        });
        viewport=new FrameLayout(this){
            private float downX, downY, lastY, downLocalY;
            /** 0 none, 1 drag to minimize, 2 brightness, 3 volume. */
            private int mode=0;
            private final int slop=ViewConfiguration.get(PlayerActivity.this).getScaledTouchSlop();
            @Override public boolean dispatchTouchEvent(MotionEvent e){
                taps.onTouchEvent(e);
                if(isWide())pinch.onTouchEvent(e);
                return super.dispatchTouchEvent(e);
            }
            @Override public boolean onInterceptTouchEvent(MotionEvent e){
                switch(e.getActionMasked()){
                    case MotionEvent.ACTION_DOWN:
                        downX=e.getRawX();downY=lastY=e.getRawY();downLocalY=e.getY();mode=0;
                        return false;
                    case MotionEvent.ACTION_MOVE:{
                        if(e.getPointerCount()>1 || pinch.isInProgress())return false;
                        float dx=e.getRawX()-downX, dy=e.getRawY()-downY;
                        if(Math.abs(dy)<slop*2 || Math.abs(dy)<Math.abs(dx)*1.5f)return false;
                        if(isWide()){
                            // Off unless enabled in Configuración, and never from the top or
                            // bottom edge, where people pull the notifications or the clock.
                            if(!Prefs.swipeAdjust(PlayerActivity.this))return false;
                            float edge=getHeight()*0.15f;
                            if(downLocalY<edge || downLocalY>getHeight()-edge)return false;
                            // Full screen: left half = brightness, right half = volume.
                            mode=e.getX()<getWidth()/2f?2:3;
                            startAdjust(mode);
                            lastY=e.getRawY();
                            return true;
                        }
                        if(dy>0 && canMinimize()){
                            mode=1;
                            beginMinimize();
                            return true;
                        }
                    }
                }
                return false;
            }
            @Override public boolean onTouchEvent(MotionEvent e){
                if(mode==0)return super.onTouchEvent(e);
                float y=e.getRawY();
                switch(e.getActionMasked()){
                    case MotionEvent.ACTION_MOVE:
                        if(mode==1)dragMinimize(y-downY);
                        else{adjust(mode,(lastY-y)/Math.max(1,getHeight()));lastY=y;}
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if(mode==1)endMinimize(dragProgress(y-downY)>0.3f);
                        mode=0;
                        return true;
                }
                return true;
            }
        };
        viewport.setBackgroundColor(Color.BLACK);
        root.addView(viewport,new LinearLayout.LayoutParams(-1,portraitVideoHeight()));
        playerView=new PlayerView(this);
        playerView.setUseController(true);
        playerView.setKeepScreenOn(true);
        Ui.tintPlayer(playerView);
        playerView.setShowNextButton(false);
        playerView.setShowPreviousButton(false);
        // A TV is always full screen, so it gets no full-screen button.
        if(!Ui.isTv(this))playerView.setFullscreenButtonClickListener(full->setRequestedOrientation(full
            ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT));
        viewport.addView(playerView,new FrameLayout.LayoutParams(-1,-1));
        if(Build.VERSION.SDK_INT>=26){
            // Android 8+ draws a grey box on focused views; not wanted over the video.
            viewport.setDefaultFocusHighlightEnabled(false);
            playerView.setDefaultFocusHighlightEnabled(false);
        }
        status=Ui.text(this,"Obteniendo video...",13,Color.WHITE,false);
        status.setGravity(Gravity.CENTER);
        status.setPadding(Ui.dp(this,20),0,Ui.dp(this,20),0);
        status.setBackgroundColor(0x99000000);
        viewport.addView(status,new FrameLayout.LayoutParams(-1,-1));
        indicator=Ui.text(this,"",16,Color.WHITE,true);
        indicator.setGravity(Gravity.CENTER);
        indicator.setPadding(Ui.dp(this,16),Ui.dp(this,10),Ui.dp(this,16),Ui.dp(this,10));
        indicator.setBackground(Ui.background(0xAA000000,24,this));
        indicator.setVisibility(View.GONE);
        viewport.addView(indicator,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));
        TextView back=Ui.text(this,"⌄",26,Color.WHITE,true);
        back.setGravity(Gravity.CENTER);
        back.setContentDescription("Minimizar reproductor");
        back.setOnClickListener(v->minimize());
        if(Ui.isTv(this))back.setVisibility(View.GONE);
        viewport.addView(back,new FrameLayout.LayoutParams(Ui.dp(this,44),Ui.dp(this,44)));

        scroll=new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        details=Ui.vertical(this);
        details.setPadding(0,Ui.dp(this,12),0,Ui.dp(this,30));
        scroll.addView(details);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));

        // Title + "views · date …más" (tap to expand the description).
        LinearLayout header=Ui.vertical(this);
        header.setPadding(Ui.dp(this,12),0,Ui.dp(this,12),0);
        title=Ui.text(this,video.optString("title","Video"),18,Ui.WHITE,true);
        title.setLineSpacing(Ui.dp(this,2),1f);
        header.addView(title);
        meta=Ui.text(this,"",12,Ui.MUTED,false);
        meta.setPadding(0,Ui.dp(this,6),0,0);
        header.addView(meta);
        header.setOnClickListener(v->toggleDescription());
        details.addView(header);

        descriptionBox=Ui.vertical(this);
        descriptionBox.setBackground(Ui.background(Ui.PANEL,12,this));
        descriptionBox.setPadding(Ui.dp(this,12),Ui.dp(this,10),Ui.dp(this,12),Ui.dp(this,10));
        description=Ui.text(this,"",13,Ui.WHITE,false);
        description.setLineSpacing(Ui.dp(this,3),1f);
        description.setTextIsSelectable(true);
        descriptionBox.addView(description);
        TextView less=Ui.text(this,"Mostrar menos",13,Ui.WHITE,true);
        less.setPadding(0,Ui.dp(this,10),0,0);
        less.setOnClickListener(v->toggleDescription());
        descriptionBox.addView(less);
        descriptionBox.setVisibility(View.GONE);
        LinearLayout.LayoutParams dp=Ui.lp(this,-1,-2);
        dp.setMargins(Ui.dp(this,12),Ui.dp(this,10),Ui.dp(this,12),0);
        details.addView(descriptionBox,dp);

        // Channel row with subscribe button.
        channelRow=Ui.horizontal(this);
        channelRow.setPadding(Ui.dp(this,12),Ui.dp(this,14),Ui.dp(this,12),Ui.dp(this,12));
        avatarHolder=new FrameLayout(this);
        channelRow.addView(avatarHolder,Ui.lp(this,38,38));
        LinearLayout names=Ui.vertical(this);
        names.setPadding(Ui.dp(this,10),0,Ui.dp(this,8),0);
        channelName=Ui.text(this,"",15,Ui.WHITE,true);
        channelName.setSingleLine(true);
        channelName.setEllipsize(TextUtils.TruncateAt.END);
        names.addView(channelName);
        channelSubs=Ui.text(this,"",12,Ui.MUTED,false);
        channelSubs.setPadding(0,Ui.dp(this,3),0,0);
        names.addView(channelSubs);
        channelRow.addView(names,new LinearLayout.LayoutParams(0,-2,1));
        // Tapping the picture or the name opens the channel page.
        avatarHolder.setOnClickListener(v->ChannelActivity.open(this,video));
        names.setOnClickListener(v->ChannelActivity.open(this,video));
        followButton=Ui.action(this,"Suscribirse");
        followButton.setOnClickListener(v->{
            String channel=video.optString("authorId","");
            if(channel.isEmpty()) {toast("No encontramos un ID válido de canal");return;}
            boolean now=Store.toggleSubscription(this,channel,video.optString("author","Canal"));
            toast(now?"Suscrito a "+video.optString("author","este canal")
                :"Ya no sigues este canal");
            refreshSaved();
        });
        channelRow.addView(followButton,Ui.lp(this,-2,36));
        details.addView(channelRow);

        // Horizontally scrolling actions, like the row under a typical video.
        HorizontalScrollView actionScroll=new HorizontalScrollView(this);
        actionScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout actions=Ui.horizontal(this);
        actions.setPadding(Ui.dp(this,12),0,Ui.dp(this,8),0);
        actionScroll.addView(actions);
        likeButton=addAction(actions,"👍",v->toast("Los Me gusta se muestran tal como están en YouTube."));
        likeButton.setVisibility(View.GONE);
        savedButton=addAction(actions,"☆ Guardar",v->{
            boolean added=Store.toggleFavorite(this,video);
            toast(added?"Guardado en Favoritos":"Quitado de Favoritos");
            refreshSaved();
        });
        laterButton=addAction(actions,"◷ Ver después",v->{
            boolean added=Store.toggleWatchLater(this,video);
            toast(added?"Agregado a Ver después":"Quitado de Ver después");
            refreshSaved();
        });
        addAction(actions,"↗ Compartir",v->share());
        downloadButton=addAction(actions,"⤓ Descargar",v->saveOffline());
        sleepButton=addAction(actions,"☾ Temporizador",v->showSleepTimerDialog());
        sleepButton.setContentDescription("Abrir opciones del temporizador");
        qualityButton=addAction(actions,"⚙ Calidad",v->qualityPicker());
        speedButton=addAction(actions,speedLabel(savedSpeed()),v->speedPicker());
        addAction(actions,"♫ Solo audio",v->playAudioOnly());
        ccButton=addAction(actions,"CC Subtítulos",v->captionPicker());
        ccButton.setVisibility(View.GONE);
        addAction(actions,"▣ Flotante",v->enterPip());
        TextView tools=addAction(actions,"☰ Funciones",v->showToolsDialog());
        tools.setContentDescription("Abrir todas las funciones y temporizador");
        details.addView(actionScroll,Ui.lp(this,-1,-2));

        LinearLayout.LayoutParams line=Ui.lp(this,-1,1);
        line.topMargin=Ui.dp(this,14);
        line.bottomMargin=Ui.dp(this,8);
        details.addView(Ui.divider(this),line);
        nextUp=Ui.text(this,"",13,Ui.WHITE,true);
        nextUp.setPadding(Ui.dp(this,12),Ui.dp(this,4),Ui.dp(this,12),Ui.dp(this,10));
        nextUp.setVisibility(View.GONE);
        nextUp.setOnClickListener(v->playNext());
        details.addView(nextUp);
        suggestions=Ui.vertical(this);
        details.addView(suggestions);
        TextView loading=Ui.text(this,"Cargando videos relacionados...",13,Ui.MUTED,false);
        loading.setPadding(Ui.dp(this,12),Ui.dp(this,10),0,0);
        suggestions.addView(loading);

        fillDetails();
        refreshSleepTimer();
        renderOrientation(getResources().getConfiguration().orientation);
    }

    private TextView addAction(LinearLayout row,String label,View.OnClickListener click){
        TextView view=Ui.action(this,label);
        view.setOnClickListener(click);
        LinearLayout.LayoutParams p=Ui.lp(this,-2,36);
        p.rightMargin=Ui.dp(this,8);
        row.addView(view,p);
        return view;
    }

    private int portraitVideoHeight(){
        android.util.DisplayMetrics m=getResources().getDisplayMetrics();
        return Math.min(m.widthPixels,m.heightPixels)*9/16;
    }

    /** Title, metadata, channel and description from the current {@link #video}. */
    private void fillDetails(){
        title.setText(video.optString("title","Video"));
        String info=Ui.meta(video,false);
        if(live) info="● EN VIVO"+(info.isEmpty()?"":" · "+info);
        boolean hasDescription=!video.optString("description","").trim().isEmpty();
        meta.setText(info+(hasDescription?"  …más":""));
        meta.setTextColor(live?Ui.LIVE:Ui.MUTED);
        description.setText(video.optString("description",""));
        String author=video.optString("author","");
        channelName.setText(author);
        long subs=video.optLong("subCount",-1);
        channelSubs.setText(subs>=0?Ui.count(subs)+" suscriptores":"");
        channelSubs.setVisibility(subs>=0?View.VISIBLE:View.GONE);
        channelRow.setVisibility(author.isEmpty()?View.GONE:View.VISIBLE);
        avatarHolder.removeAllViews();
        avatarHolder.addView(Cards.avatar(this,video),new FrameLayout.LayoutParams(-1,-1));
        long likes=video.optLong("likeCount",-1);
        likeButton.setText("👍 "+Ui.count(Math.max(0,likes)));
        likeButton.setVisibility(likes>0?View.VISIBLE:View.GONE);
        downloadButton.setVisibility(live?View.GONE:View.VISIBLE);
        speedButton.setVisibility(live?View.GONE:View.VISIBLE);
        refreshNextUp();
        refreshSaved();
    }

    private void toggleDescription(){
        if(video.optString("description","").trim().isEmpty())return;
        boolean show=descriptionBox.getVisibility()!=View.VISIBLE;
        descriptionBox.setVisibility(show?View.VISIBLE:View.GONE);
    }

    private void refreshSaved(){
        savedButton.setText(Store.favorite(this,id)?"★ Guardado":"☆ Guardar");
        laterButton.setText(Store.inWatchLater(this,id)?"✓ En Ver después":"◷ Ver después");
        boolean subscribed=Store.subscribed(this,video.optString("authorId",""));
        followButton.setText(subscribed?"Suscrito":"Suscribirse");
        followButton.setTextColor(subscribed?Ui.WHITE:Ui.ON);
        followButton.setBackground(Ui.background(subscribed?Ui.PANEL:Ui.WHITE,18,this));
    }

    // -------------------------------------------------------- loading streams

    private void loadVideo(){
        Object[] cached;
        synchronized(INFO_CACHE){cached=INFO_CACHE.get(id);}
        if(cached!=null && System.currentTimeMillis()-(Long)cached[0]<INFO_TTL_MS){
            showInfo((JSONObject)cached[1],(String)cached[2]);
            return;
        }
        worker.execute(()->{
            try{
                Api.Result result=Api.get(this,"/api/v1/videos/"+id+"?region=EC&local=true");
                JSONObject info=result.object();
                if(info.has("error"))throw new Exception(info.optString("error"));
                synchronized(INFO_CACHE){
                    INFO_CACHE.put(id,new Object[]{System.currentTimeMillis(),info,result.host});
                    Iterator<String> oldest=INFO_CACHE.keySet().iterator();
                    while(INFO_CACHE.size()>12 && oldest.hasNext()){oldest.next();oldest.remove();}
                }
                runOnUiThread(()->{
                    if(!isFinishing() && !isDestroyed())showInfo(info,result.host);
                });
            }catch(Exception e){
                runOnUiThread(()->{
                    if(isFinishing() || isDestroyed())return;
                    status.setText("No pudimos abrir este video.\n"+e.getMessage());
                    status.setVisibility(View.VISIBLE);
                });
            }
        });
    }

    private void showInfo(JSONObject info,String host){
        video=info;
        live=Ui.live(info);
        captions=new JSONArray();
        JSONArray found=info.optJSONArray("captions");
        if(found!=null)for(int i=0;i<found.length();i++){
            JSONObject c=found.optJSONObject(i);
            if(c==null)continue;
            String url=c.optString("url","");
            if(url.startsWith("/") && !"direct".equals(host))url=host+url;
            if(!url.startsWith("https://"))continue;
            try{
                JSONObject copy=new JSONObject(c.toString());
                copy.put("url",url);
                copy.put("translatable","direct".equals(host) && url.contains("/api/timedtext"));
                captions.put(copy);
            }catch(Exception ignored){}
        }
        chosenCaption=live?null:pickCaption();
        refreshCaptionButton();
        fetchSegments();
        fillDetails();
        Store.visited(this,video);
        showRelated(info.optJSONArray("recommendedVideos"));
        options.clear();
        tried.clear();
        LinkedHashSet<String> seen=new LinkedHashSet<>();
        for(StreamOption s:buildOptions(info,host))
            if(seen.add(s.kind+"|"+s.videoUrl+"|"+s.audioUrl))options.add(s);
        if(options.isEmpty()){
            status.setText(live
                ? "Este directo no ofrece un formato compatible ahora mismo."
                : "Este video no tiene un formato compatible disponible.\n"+
                  "Prueba de nuevo o cambia la fuente en Configuración.");
            status.setVisibility(View.VISIBLE);
            return;
        }
        position=defaultOption();
        ready=true;
        startSourceWhenReady();
    }

    private ArrayList<StreamOption> buildOptions(JSONObject info,String host){
        ArrayList<StreamOption> list=new ArrayList<>();
        boolean direct="direct".equals(host);
        String hls=info.optString("hlsUrl","");
        if(live){
            if(hls.startsWith("https://"))
                list.add(new StreamOption("En vivo · automática",HLS,hls,null,null,null,0));
            return list;
        }
        // Best audio track, used for every HD option.
        String audioUrl=null, audioManifest=null;
        JSONArray audios=info.optJSONArray("audioStreams");
        if(audios!=null)for(int i=0;i<audios.length();i++){
            JSONObject a=audios.optJSONObject(i);
            if(a!=null && "audio/mp4".equals(a.optString("type"))
                    && a.optString("url","").startsWith("https://")){
                audioUrl=a.optString("url");
                audioManifest=a.optString("manifest","");
                break;
            }
        }
        // HD: H.264 video-only tracks merged with the audio track, low to high.
        JSONArray separate=info.optJSONArray("videoOnlyStreams");
        ArrayList<JSONObject> tracks=new ArrayList<>();
        if(audioUrl!=null && separate!=null)for(int i=0;i<separate.length();i++){
            JSONObject v=separate.optJSONObject(i);
            if(v!=null && v.optString("url","").startsWith("https://") && v.optInt("height",0)>0)
                tracks.add(v);
        }
        tracks.sort((a,b)->a.optInt("height")!=b.optInt("height")
            ? Integer.compare(a.optInt("height"),b.optInt("height"))
            : Integer.compare(a.optInt("fps"),b.optInt("fps")));
        HashSet<String> labels=new HashSet<>();
        for(JSONObject v:tracks){
            int h=v.optInt("height");
            String label=h+"p"+(v.optInt("fps",30)>30?Integer.toString(v.optInt("fps")):"");
            if(!labels.add(label))continue;
            list.add(new StreamOption(label,DASH,v.optString("url"),v.optString("manifest",""),
                audioUrl,audioManifest,h));
        }
        // Muxed MP4 (audio and video in one file).
        JSONArray progressive=info.optJSONArray("formatStreams");
        if(progressive!=null)for(int i=0;i<progressive.length();i++){
            JSONObject s=progressive.optJSONObject(i);
            if(s==null)continue;
            String url=s.optString("url","");
            if(url.startsWith("/") && !direct)url=host+url;
            if(!url.startsWith("https://") || !s.optString("type","").startsWith("video/mp4"))continue;
            String itag=s.optString("itag");
            String res=s.optString("resolution","");
            if(res.isEmpty())res="18".equals(itag)?"360p":("22".equals(itag)?"720p":"MP4 "+itag);
            String label=labels.contains(res)?res+" · MP4":res;
            labels.add(label);
            list.add(new StreamOption(label,direct?MUXED:PLAIN,url,null,null,null,
                parseHeight(res)));
        }
        if(hls.startsWith("https://"))
            list.add(new StreamOption("Automática (HLS)",HLS,hls,null,null,null,0));
        if(!direct)
            list.add(new StreamOption("Servidor alternativo",PLAIN,
                host+"/latest_version?id="+id+"&itag=18&local=true",null,null,null,360));
        if(audioUrl!=null)
            list.add(new StreamOption("Solo audio",AUDIO,null,null,audioUrl,audioManifest,0));
        return list;
    }

    private static int parseHeight(String label){
        java.util.regex.Matcher m=java.util.regex.Pattern.compile("(\\d{3,4})p").matcher(label);
        return m.find()?Integer.parseInt(m.group(1)):0;
    }

    /** Last quality the user chose, else 720p, else the best HD ≤ 720p, else anything with video. */
    private int defaultOption(){
        String wanted=getSharedPreferences(Api.PREFS,0).getString("preferred_quality","720p");
        for(int i=0;i<options.size();i++)if(options.get(i).label.equals(wanted))return i;
        // 30 fps first: 60 fps is much heavier to decode and freezes on slower phones.
        for(int pass=0;pass<2;pass++){
            int best=-1;
            for(int i=0;i<options.size();i++){
                StreamOption o=options.get(i);
                if(!DASH.equals(o.kind) || o.height>720)continue;
                if(pass==0 && !o.label.endsWith("p"))continue;
                if(best<0 || o.height>=options.get(best).height)best=i;
            }
            if(best>=0)return best;
        }
        for(int i=0;i<options.size();i++)if(!AUDIO.equals(options.get(i).kind))return i;
        return 0;
    }

    /** When a source fails, try the most compatible remaining one; audio-only is last. */
    private void handleError(PlaybackException error){
        if(isFinishing() || isDestroyed())return;
        if(offline){
            status.setText("No se pudo abrir el archivo descargado");
            status.setVisibility(View.VISIBLE);
            return;
        }
        if(tryAnotherSource())return;
        status.setText((live?"El directo no se pudo reproducir: ":"La reproducción falló: ")+
            error.getErrorCodeName()+"\nVuelve a intentarlo en unos segundos.");
        status.setVisibility(View.VISIBLE);
    }

    /** Switches to the most compatible source not tried yet; false when none is left. */
    private boolean tryAnotherSource(){
        tried.add(position);
        long seek=controller==null?0:Math.max(0,controller.getCurrentPosition());
        String[] order={MUXED,PLAIN,HLS,DASH,AUDIO};
        for(String kind:order){
            int pick=-1;
            for(int i=0;i<options.size();i++){
                StreamOption o=options.get(i);
                if(tried.contains(i) || !kind.equals(o.kind))continue;
                // Among HD options prefer the highest one at or below 720p.
                if(pick<0 || (DASH.equals(kind) && o.height<=720 && o.height>options.get(pick).height))
                    pick=i;
            }
            if(pick>=0){
                position=pick;
                if(AUDIO.equals(kind))toast("No se pudo cargar la imagen; reproduciendo solo audio.");
                playOption(options.get(pick),seek);
                return true;
            }
        }
        return false;
    }

    /**
     * Runs every second while the screen is visible. A load stuck for too long moves
     * to another format; a picture that keeps freezing moves to a lower quality.
     */
    private void watchdog(){
        if(controller==null || offline || options.isEmpty())return;
        int state=controller.getPlaybackState();
        long now=android.os.SystemClock.elapsedRealtime();
        if(state==Player.STATE_BUFFERING && controller.getPlayWhenReady()){
            if(bufferingSince==0)bufferingSince=now;
            else if(now-bufferingSince>(live?20_000:14_000)){
                bufferingSince=0;
                toast("La carga está tardando; probando otro formato...");
                if(!tryAnotherSource()){
                    tried.clear();
                    playOption(options.get(position),Math.max(0,controller.getCurrentPosition()));
                }
            }
        }else bufferingSince=0;
        if(id.equals(PlaybackService.stallVideoId) && PlaybackService.stallCount>=2
                && PlaybackService.stallCount>handledStalls){
            handledStalls=PlaybackService.stallCount;
            lowerQuality();
        }
    }

    /** Next lower video quality, or the single-file MP4 when already at the lowest HD one. */
    private void lowerQuality(){
        StreamOption now=options.get(position);
        int pick=-1;
        for(int i=0;i<options.size();i++){
            StreamOption o=options.get(i);
            if(i==position || AUDIO.equals(o.kind) || HLS.equals(o.kind))continue;
            boolean lower=o.height>0 && o.height<now.height
                || (o.height==now.height && now.label.length()>o.label.length());
            if(lower && (pick<0 || o.height>options.get(pick).height))pick=i;
        }
        if(pick<0)return;
        position=pick;
        toast("El video se congelaba; cambiando a "+options.get(pick).label);
        playOption(options.get(pick),controller==null?0:Math.max(0,controller.getCurrentPosition()));
    }

    // ---------------------------------------------------------------- playback

    @Override protected void onStart(){
        super.onStart();
        if(!counted){counted=true;showing++;}
        sleepUiHandler.removeCallbacks(sleepUiTicker);
        sleepUiHandler.post(sleepUiTicker);
        SessionToken token=new SessionToken(this,new ComponentName(this,PlaybackService.class));
        pendingController=new MediaController.Builder(this,token).buildAsync();
        final ListenableFuture<MediaController> request=pendingController;
        request.addListener(()->{
            if(isFinishing() || isDestroyed())return;
            try {
                controller=request.get();
                controller.addListener(listener);
                playerView.setPlayer(controller);
                if(ready)startSourceWhenReady();
            }catch(Exception e){status.setText("Error del reproductor: "+e.getMessage());}
        },command->runOnUiThread(command));
    }

    @Override protected void onStop(){
        cancelCountdown();
        if(controller!=null && !live && controller.getPlaybackState()!=Player.STATE_ENDED) {
            MediaItem current=controller.getCurrentMediaItem();
            if(current!=null && id.equals(current.mediaId)) {
                long duration=controller.getDuration();
                Store.saveProgress(this,video,controller.getCurrentPosition(),
                    duration>0?duration:0);
            }
        }
        sleepUiHandler.removeCallbacks(sleepUiTicker);
        playerView.setPlayer(null);
        if(counted){counted=false;showing--;}
        if(controller!=null){controller.removeListener(listener);controller=null;}
        if(pendingController!=null){
            MediaController.releaseFuture(pendingController);
            pendingController=null;
        }
        super.onStop();
    }

    private void startSourceWhenReady(){
        if(!ready || controller==null)return;
        PlaybackService.nowPlayingJson=Store.small(video).toString();
        PlaybackService.nowPlayingOffline=offline?offlineUri.toString():null;
        PlaybackService.nowPlayingQueue=queue==null?null:queue.toString();
        PlaybackService.nowPlayingQueueIndex=queueIndex;
        // If the service is still playing this video (e.g. back from PiP), attach to it.
        MediaItem current=controller.getCurrentMediaItem();
        if(!offline && current!=null && id.equals(current.mediaId)
                && controller.getPlaybackState()!=Player.STATE_IDLE) {
            status.setVisibility(View.GONE);
            return;
        }
        long saved=live?0:Store.progressMs(this,id);
        pendingResumeMs=saved>5000?saved:0;
        if(offline) {
            qualityButton.setText("Sin conexión");
            playUri(offlineUri,"video/mp4",pendingResumeMs);
            applySavedSpeed();
            return;
        }
        if(!options.isEmpty())playOption(options.get(position),pendingResumeMs);
        if(pendingResumeMs>0)toast("Continuando desde "+Ui.duration((int)(pendingResumeMs/1000)));
    }

    private void playOption(StreamOption stream,long seek){
        handledStalls=0;
        qualityButton.setText("⚙ "+stream.label);
        status.setText(live?"Conectando con el directo...":"Cargando video...");
        status.setVisibility(View.VISIBLE);
        PlaybackService.Source source=new PlaybackService.Source();
        source.videoId=id;
        source.title=video.optString("title","Video");
        source.author=video.optString("author","");
        source.live=live;
        source.hls=HLS.equals(stream.kind);
        source.videoUrl=stream.videoUrl;
        source.videoManifest=stream.videoManifest;
        source.audioUrl=stream.audioUrl;
        source.audioManifest=stream.audioManifest;
        if(chosenCaption!=null && !live){
            source.subtitleUrl=chosenCaption.optString("url");
            source.subtitleLanguage=chosenCaption.optString("languageCode","");
            source.subtitleLabel=chosenCaption.optString("label","");
        }
        if(!PlaybackService.play(source,seek)){
            if(stream.videoUrl!=null && !DASH.equals(stream.kind))
                playUri(Uri.parse(stream.videoUrl),source.hls?"application/x-mpegURL":null,seek);
            else{
                status.setText("El reproductor todavía no está listo. Vuelve a intentarlo.");
                return;
            }
        }
        applySavedSpeed();
    }

    private void playUri(Uri uri,String mime,long seek){
        if(controller==null)return;
        status.setVisibility(View.VISIBLE);
        MediaMetadata metadata=new MediaMetadata.Builder()
            .setTitle(video.optString("title","Video"))
            .setArtist(video.optString("author",""))
            .build();
        MediaItem.Builder builder=new MediaItem.Builder().setUri(uri).setMediaId(id).setMediaMetadata(metadata);
        if(mime!=null && !mime.isEmpty())builder.setMimeType(mime);
        controller.setMediaItem(builder.build(),Math.max(0,seek));
        controller.prepare();
        controller.play();
    }

    private void playAudioOnly() {
        if(offline) {toast("La reproducción sin conexión usa el archivo descargado");return;}
        for(int i=0;i<options.size();i++) {
            if(AUDIO.equals(options.get(i).kind)) {
                position=i;
                playOption(options.get(i),controller==null?0:controller.getCurrentPosition());
                toast("Reproducción de solo audio activada");
                return;
            }
        }
        toast(live?"Los directos se reproducen con imagen y sonido"
            :"Este video no ofrece un formato de solo audio compatible");
    }

    private float savedSpeed() {
        return getSharedPreferences(Api.PREFS,0).getFloat("playback_speed",1f);
    }

    private void applySavedSpeed() {
        if(controller!=null) controller.setPlaybackSpeed(live?1f:savedSpeed());
    }

    private static String speedLabel(float rate) {
        String n=rate==(int)rate ? Integer.toString((int)rate) : Float.toString(rate);
        return "▶ "+n+"×";
    }

    // ----------------------------------------------------------------- dialogs

    private void showToolsDialog() {
        List<String> labels=new ArrayList<>();
        List<Runnable> actions=new ArrayList<>();
        labels.add("☾ Temporizador de descanso");actions.add(this::showSleepTimerDialog);
        labels.add("⚙ Calidad");actions.add(this::qualityPicker);
        if(captions.length()>0 && !live){labels.add("CC Subtítulos");actions.add(this::captionPicker);}
        if(!live){labels.add("▶ Velocidad");actions.add(this::speedPicker);}
        if(upcoming()!=null){labels.add("⏭ Siguiente video");actions.add(this::playNext);}
        if(firstRelated!=null){labels.add("☰ Videos relacionados");actions.add(this::relatedPicker);}
        labels.add("◉ Ir al canal");actions.add(()->ChannelActivity.open(this,video));
        if(!Ui.isTv(this)){labels.add("▣ Ventana flotante");actions.add(this::enterPip);}
        labels.add("♫ Solo audio");actions.add(this::playAudioOnly);
        if(!Ui.isTv(this)){labels.add("⤓ Descargar MP4");actions.add(this::saveOffline);}
        labels.add("◷ Ver después");actions.add(()->laterButton.performClick());
        labels.add("★ Favoritos");actions.add(()->savedButton.performClick());
        labels.add("ℹ Reproducción en segundo plano");
        actions.add(()->new AlertDialog.Builder(this)
            .setTitle("Segundo plano")
            .setMessage("La reproducción continúa con la pantalla "+
                "apagada cuando el servicio multimedia está activo. "+
                "Android puede detenerla si restringe la batería.")
            .setPositiveButton("Entendido",null).show());
        new AlertDialog.Builder(this)
            .setTitle("Funciones · YungaTube "+Ui.version(this))
            .setItems(labels.toArray(new String[0]),(dialog,choice)->actions.get(choice).run())
            .setNegativeButton("Cerrar",null).show();
    }

    /** On a TV the list under the video is hidden, so suggestions open in a dialog. */
    private void relatedPicker(){
        JSONArray items=video.optJSONArray("recommendedVideos");
        if(items==null || items.length()==0){toast("No hay videos relacionados");return;}
        List<String> labels=new ArrayList<>();
        List<JSONObject> videos=new ArrayList<>();
        for(int i=0;i<items.length() && videos.size()<20;i++){
            JSONObject v=items.optJSONObject(i);
            if(v==null || Ui.id(v).isEmpty())continue;
            videos.add(v);
            labels.add(v.optString("title","Video")+"\n"+v.optString("author",""));
        }
        new AlertDialog.Builder(this).setTitle("Videos relacionados")
            .setItems(labels.toArray(new String[0]),(d,which)->openVideo(videos.get(which)))
            .setNegativeButton("Cerrar",null).show();
    }

    /**
     * TV remote while the on-screen controls are hidden: ← → jump 10 s, OK pauses
     * or resumes, ↑ opens Funciones (quality, subtitles, related…), ↓ shows the controls.
     */
    @Override public boolean dispatchKeyEvent(android.view.KeyEvent e){
        if(Ui.isTv(this) && controller!=null && countdown==null && !playerView.isControllerFullyVisible()){
            int code=e.getKeyCode();
            boolean down=e.getAction()==android.view.KeyEvent.ACTION_DOWN;
            switch(code){
                case android.view.KeyEvent.KEYCODE_DPAD_LEFT:
                case android.view.KeyEvent.KEYCODE_DPAD_RIGHT:
                    if(down && !live){
                        long step=code==android.view.KeyEvent.KEYCODE_DPAD_LEFT?-10_000:10_000;
                        long duration=controller.getDuration();
                        long target=Math.max(0,controller.getCurrentPosition()+step);
                        if(duration>0)target=Math.min(target,duration-500);
                        controller.seekTo(target);
                        showIndicator((step<0?"⏪  ":"⏩  ")+Ui.duration((int)(target/1000)));
                    }
                    return true;
                case android.view.KeyEvent.KEYCODE_DPAD_CENTER:
                case android.view.KeyEvent.KEYCODE_ENTER:
                    if(down && e.getRepeatCount()==0){
                        if(controller.isPlaying()){controller.pause();showIndicator("❚❚  Pausa");}
                        else{controller.play();showIndicator("▶  Reproducir");}
                    }
                    return true;
                case android.view.KeyEvent.KEYCODE_DPAD_UP:
                case android.view.KeyEvent.KEYCODE_MENU:
                    if(down && e.getRepeatCount()==0)showToolsDialog();
                    return true;
                case android.view.KeyEvent.KEYCODE_DPAD_DOWN:
                    if(down)playerView.showController();
                    return true;
            }
        }
        return super.dispatchKeyEvent(e);
    }

    private void qualityPicker(){
        if(offline){toast("Este es un video guardado sin conexión");return;}
        if(options.isEmpty()){toast("Todavía no hay calidades disponibles");return;}
        String[] labels=new String[options.size()];
        for(int i=0;i<labels.length;i++)labels[i]=options.get(i).label;
        new AlertDialog.Builder(this).setTitle("Calidad del video")
            .setSingleChoiceItems(labels,position,(dialog,selected)->{
                long seek=controller==null?0:controller.getCurrentPosition();
                position=selected;
                tried.clear();
                StreamOption chosen=options.get(selected);
                if(DASH.equals(chosen.kind) || MUXED.equals(chosen.kind))
                    getSharedPreferences(Api.PREFS,0).edit()
                        .putString("preferred_quality",chosen.label).apply();
                playOption(chosen,seek);
                dialog.dismiss();
            }).setNegativeButton("Cancelar",null).show();
    }

    private void showSleepTimerDialog() {
        final String[] choices={
            "5 minutos", "10 minutos", "15 minutos", "30 minutos",
            "45 minutos", "60 minutos", "Elegir otro tiempo...",
            "Desactivar temporizador"
        };
        final int[] minutes={5,10,15,30,45,60};
        long remaining=PlaybackService.sleepTimerRemainingMillis();
        // AlertDialog shows either the message OR the items, so the countdown goes in the title.
        String heading=remaining>0 ?
            "☾ Temporizador · quedan "+((remaining+59_999)/60_000)+" min" :
            "☾ Temporizador de descanso";
        new AlertDialog.Builder(this)
            .setTitle(heading)
            .setItems(choices,(dialog,choice)->{
                if(choice<minutes.length)activateSleepTimer(minutes[choice]);
                else if(choice==6)customSleepTimer();
                else {
                    PlaybackService.cancelSleepTimer();
                    refreshSleepTimer();
                    toast("Temporizador desactivado");
                }
            })
            .setNegativeButton("Cerrar",null)
            .show();
    }

    private void customSleepTimer() {
        EditText input=new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setSingleLine(true);
        input.setText("20");
        input.setSelectAllOnFocus(true);
        LinearLayout wrapper=Ui.vertical(this);
        wrapper.setPadding(Ui.dp(this,24),Ui.dp(this,6),Ui.dp(this,24),Ui.dp(this,6));
        wrapper.addView(input,Ui.lp(this,-1,-2));
        AlertDialog dialog=new AlertDialog.Builder(this)
            .setTitle("Tiempo personalizado")
            .setMessage("Introduce entre 1 y 240 minutos.")
            .setView(wrapper)
            .setNegativeButton("Cancelar",null)
            .setPositiveButton("Activar",null)
            .create();
        dialog.setOnShowListener(ignored->dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            .setOnClickListener(v->{
                int value;
                try { value=Integer.parseInt(input.getText().toString().trim()); }
                catch(NumberFormatException e) {
                    input.setError("Escribe un número entre 1 y 240");
                    return;
                }
                if(value<1 || value>240) {
                    input.setError("Elige entre 1 y 240 minutos");
                    return;
                }
                activateSleepTimer(value);
                dialog.dismiss();
            }));
        dialog.show();
    }

    private void activateSleepTimer(int minutes) {
        if(!PlaybackService.setSleepTimer(minutes)) {
            toast("Abre un video y espera a que se conecte el reproductor.");
            return;
        }
        refreshSleepTimer();
        toast("El video se pausará en "+minutes+" minutos.");
    }

    private void refreshSleepTimer() {
        if(sleepButton==null)return;
        long remaining=PlaybackService.sleepTimerRemainingMillis();
        if(remaining<=0) {
            sleepButton.setText("☾ Temporizador");
            sleepButton.setTextColor(Ui.WHITE);
            sleepButton.setBackground(Ui.background(Ui.PANEL,18,this));
            return;
        }
        long seconds=(remaining+999)/1000;
        String countdown=seconds>=3600 ?
            String.format(java.util.Locale.US,"%d:%02d:%02d",
                seconds/3600,(seconds%3600)/60,seconds%60) :
            String.format(java.util.Locale.US,"%02d:%02d",seconds/60,seconds%60);
        sleepButton.setText("☾ Pausa en "+countdown);
        sleepButton.setTextColor(Ui.ON);
        sleepButton.setBackground(Ui.background(Ui.WHITE,18,this));
    }

    private void speedPicker(){
        if(controller==null){toast("Reproductor todavía no disponible");return;}
        if(live){toast("La velocidad no se puede cambiar en un directo");return;}
        String[] labels={"0.5×","0.75×","Normal 1×","1.25×","1.5×","1.75×","2×"};
        float[] rates={0.5f,0.75f,1f,1.25f,1.5f,1.75f,2f};
        new AlertDialog.Builder(this).setTitle("Velocidad de reproducción")
            .setItems(labels,(dialog,index)->{
                getSharedPreferences(Api.PREFS,0).edit()
                    .putFloat("playback_speed",rates[index]).apply();
                if(controller!=null) controller.setPlaybackSpeed(rates[index]);
                speedButton.setText(speedLabel(rates[index]));
            }).show();
    }

    private void saveOffline(){
        if(offline){toast("Este video ya está en Descargas");return;}
        if(live){toast("Los directos no se pueden descargar");return;}
        StreamOption chosen=null;
        for(StreamOption option:options)
            if((MUXED.equals(option.kind) || PLAIN.equals(option.kind))
                    && !option.label.equals("Servidor alternativo")){
                if(chosen==null || option.height==360)chosen=option;
            }
        if(chosen==null){
            new AlertDialog.Builder(this).setMessage(
                "No hay un archivo MP4 con audio y video disponible para este contenido. "+
                "Las transmisiones en vivo y algunos formatos protegidos no se pueden descargar."
            ).setPositiveButton("Entendido",null).show();
            return;
        }
        StreamOption selected=chosen;
        new AlertDialog.Builder(this).setTitle("Guardar sin conexión")
            .setMessage("Guardar "+selected.label+" en Descargas de YungaTube. "+
                "Requiere espacio libre. Solo descarga videos que tengas derecho a guardar.")
            .setPositiveButton("Descargar",(d,w)->{
                try{
                    Downloads.queue(this,video,selected.videoUrl);
                    toast("Descarga iniciada. Revisa la pestaña Descargas.");
                }catch(Exception e){toast("No se pudo iniciar: "+e.getMessage());}
            })
            .setNegativeButton("Cancelar",null).show();
    }

    // ----------------------------------------------------------- related list

    private void showRelated(JSONArray items){
        suggestions.removeAllViews();
        if(items==null || items.length()==0){
            TextView none=Ui.text(this,"No hay videos relacionados.",13,Ui.MUTED,false);
            none.setPadding(Ui.dp(this,12),Ui.dp(this,10),0,0);
            suggestions.addView(none);
            return;
        }
        firstRelated=null;
        for(int i=0;i<Math.min(items.length(),20);i++){
            JSONObject next=items.optJSONObject(i);
            if(next==null || Ui.id(next).isEmpty())continue;
            if(firstRelated==null && !Ui.live(next))firstRelated=next;
            suggestions.addView(Cards.compact(this,next,()->openVideo(next),()->relatedMenu(next)));
        }
    }

    private void relatedMenu(JSONObject next){
        String vid=Ui.id(next);
        boolean later=Store.inWatchLater(this,vid);
        new AlertDialog.Builder(this).setTitle(next.optString("title","Video"))
            .setItems(new String[]{"▶ Reproducir",
                    later?"✓ Quitar de Ver después":"◷ Ver después","◉ Ir al canal","↗ Compartir",
                    "≡ Reproducir a continuación"},
                (d,which)->{
                    if(which==0)openVideo(next);
                    else if(which==4){
                        PlaybackService.addUpNext(next);
                        toast("Se reproducirá a continuación");
                        refreshNextUp();
                    }
                    else if(which==1){
                        boolean added=Store.toggleWatchLater(this,next);
                        toast(added?"Agregado a Ver después":"Quitado de Ver después");
                    }else if(which==2)ChannelActivity.open(this,next);
                    else shareId(vid);
                }).show();
    }

    /** Replaces this screen with the chosen video so screens don't pile up. */
    private void openVideo(JSONObject next){
        Intent detail=new Intent(this,PlayerActivity.class);
        detail.putExtra("video",next.toString());
        startActivity(detail);
        finish();
    }

    /** Opens item {@code index} of the playlist queue, if there is one. */
    private void playQueued(int index){
        if(queue==null || index<0 || index>=queue.length() || isFinishing())return;
        JSONObject next=queue.optJSONObject(index);
        if(next==null || Ui.id(next).isEmpty())return;
        Intent intent=new Intent(this,PlayerActivity.class);
        intent.putExtra("video",next.toString());
        intent.putExtra("queue",queue.toString());
        intent.putExtra("queueIndex",index);
        startActivity(intent);
        finish();
        overridePendingTransition(0,0);
    }

    // ------------------------------------------- what plays when this one ends

    private JSONObject upcoming(){
        JSONObject up=PlaybackService.peekUpNext();
        if(up!=null)return up;
        if(queue!=null && queueIndex+1<queue.length())return queue.optJSONObject(queueIndex+1);
        return Prefs.autoplay(this) && !live ? firstRelated : null;
    }

    private void refreshNextUp(){
        if(nextUp==null)return;
        JSONObject next=upcoming();
        nextUp.setVisibility(next==null?View.GONE:View.VISIBLE);
        if(next==null)return;
        String where=PlaybackService.peekUpNext()!=null
            ? "En tu cola ("+PlaybackService.upNextSize()+")"
            : (queue!=null && queueIndex+1<queue.length()
                ? "Siguiente en la lista ("+(queueIndex+2)+"/"+queue.length()+")"
                : "A continuación (automático)");
        nextUp.setText("▶ "+where+": "+next.optString("title","Video"));
    }

    private void onEnded(){
        if(isFinishing() || live)return;
        if(PlaybackService.peekUpNext()!=null || (queue!=null && queueIndex+1<queue.length())){
            playNext();
            return;
        }
        if(Prefs.autoplay(this) && firstRelated!=null)startCountdown(firstRelated,5);
    }

    /** Your queue first, then the playlist, then the suggested video. */
    private void playNext(){
        cancelCountdown();
        JSONObject up=PlaybackService.pollUpNext();
        if(up!=null){openVideo(up);return;}
        if(queue!=null && queueIndex+1<queue.length()){playQueued(queueIndex+1);return;}
        if(firstRelated!=null)openVideo(firstRelated);
    }

    private void startCountdown(JSONObject next,int seconds){
        cancelCountdown();
        final int[] left={seconds};
        countdown=new Runnable(){
            @Override public void run(){
                if(isFinishing())return;
                if(left[0]<=0){countdown=null;openVideo(next);return;}
                status.setText("A continuación en "+left[0]+" s\n"+next.optString("title","Video")+
                    "\n\nToca para cancelar");
                status.setVisibility(View.VISIBLE);
                left[0]--;
                sleepUiHandler.postDelayed(this,1000);
            }
        };
        status.setOnClickListener(v->{
            cancelCountdown();
            status.setVisibility(View.GONE);
        });
        countdown.run();
    }

    private void cancelCountdown(){
        if(countdown!=null){sleepUiHandler.removeCallbacks(countdown);countdown=null;}
        status.setOnClickListener(null);
        status.setClickable(false);
    }

    // ------------------------------------------------------------- subtitles

    /** The subtitle track matching the saved preference, or null. */
    private JSONObject pickCaption(){
        String pref=Prefs.captions(this);
        if(pref.isEmpty() || captions.length()==0)return null;
        boolean translate="es-auto".equals(pref);
        String lang=translate?"es":pref;
        JSONObject exact=null, auto=null;
        for(int i=0;i<captions.length();i++){
            JSONObject c=captions.optJSONObject(i);
            String code=c.optString("languageCode","");
            if(!(code.equals(lang) || code.startsWith(lang+"-")))continue;
            if(!c.optBoolean("auto",false)){exact=c;break;}
            if(auto==null)auto=c;
        }
        if(exact!=null)return exact;
        if(auto!=null)return auto;
        if(translate)return translated("es","Español (traducción automática)");
        return null;
    }

    /** YouTube can translate any track: the original (non-automatic) one works best. */
    private JSONObject translated(String lang,String label){
        JSONObject base=null;
        for(int i=0;i<captions.length();i++){
            JSONObject c=captions.optJSONObject(i);
            if(!c.optBoolean("translatable",false))continue;
            if(base==null || (base.optBoolean("auto",false) && !c.optBoolean("auto",false)))base=c;
        }
        if(base==null)return null;
        try{
            JSONObject t=new JSONObject();
            t.put("url",base.optString("url").replaceAll("&tlang=[^&]*","")+"&tlang="+lang);
            t.put("languageCode",lang);
            t.put("label",label);
            return t;
        }catch(Exception e){return null;}
    }

    private void refreshCaptionButton(){
        if(ccButton==null)return;
        ccButton.setVisibility(live || captions.length()==0?View.GONE:View.VISIBLE);
        ccButton.setText(chosenCaption==null?"CC Subtítulos":"CC "+chosenCaption.optString("label"));
    }

    private void captionPicker(){
        if(captions.length()==0){toast("Este video no tiene subtítulos");return;}
        List<String> labels=new ArrayList<>();
        List<String> values=new ArrayList<>();
        List<JSONObject> tracks=new ArrayList<>();
        labels.add("Desactivados");values.add("");tracks.add(null);
        for(int i=0;i<captions.length();i++){
            JSONObject c=captions.optJSONObject(i);
            labels.add(c.optString("label",c.optString("languageCode")));
            values.add(c.optString("languageCode",""));
            tracks.add(c);
        }
        JSONObject spanish=translated("es","Español (traducción automática)");
        if(spanish!=null){
            labels.add("Traducir automáticamente al español");
            values.add("es-auto");
            tracks.add(spanish);
        }
        int current=0;
        if(chosenCaption!=null)for(int i=1;i<tracks.size();i++)
            if(chosenCaption.optString("url").equals(tracks.get(i).optString("url")))current=i;
        new AlertDialog.Builder(this).setTitle("Subtítulos")
            .setSingleChoiceItems(labels.toArray(new String[0]),current,(d,which)->{
                d.dismiss();
                Prefs.setCaptions(this,values.get(which));
                chosenCaption=tracks.get(which);
                refreshCaptionButton();
                if(!options.isEmpty() && controller!=null)
                    playOption(options.get(position),Math.max(0,controller.getCurrentPosition()));
            }).setNegativeButton("Cancelar",null).show();
    }

    // ------------------------------------------------------------ SponsorBlock

    private void fetchSegments(){
        PlaybackService.setSegments(id,null);
        if(live || !Prefs.sponsorBlock(this))return;
        final String videoId=id;
        worker.execute(()->{
            try{PlaybackService.setSegments(videoId,SponsorBlock.segments(videoId));}
            catch(Exception ignored){/* playback works without it */}
        });
    }

    // ---------------------------------------------------------------- gestures

    private boolean isWide(){
        if(Build.VERSION.SDK_INT>=26 && isInPictureInPictureMode())return false;
        return getResources().getConfiguration().orientation==Configuration.ORIENTATION_LANDSCAPE;
    }

    /** Double tap on the left or right side jumps 10 seconds, like on YouTube. */
    private boolean doubleTapSeek(float x){
        if(controller==null || live || minimizing)return false;
        float w=viewport.getWidth();
        long step;
        if(x<w*0.4f)step=-10_000;
        else if(x>w*0.6f)step=10_000;
        else return false;
        long duration=controller.getDuration();
        long target=Math.max(0,controller.getCurrentPosition()+step);
        if(duration>0)target=Math.min(target,duration-500);
        controller.seekTo(target);
        showIndicator(step<0?"⏪  10 s":"10 s  ⏩");
        viewport.postDelayed(playerView::hideController,250);
        return true;
    }

    private void zoom(boolean fill){
        playerView.setResizeMode(fill?AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            :AspectRatioFrameLayout.RESIZE_MODE_FIT);
        showIndicator(fill?"Ampliado a pantalla completa":"Tamaño original");
    }

    private void startAdjust(int mode){
        if(mode==2){
            brightness=getWindow().getAttributes().screenBrightness;
            if(brightness<0){
                try{
                    brightness=android.provider.Settings.System.getInt(getContentResolver(),
                        android.provider.Settings.System.SCREEN_BRIGHTNESS)/255f;
                }catch(Exception e){brightness=0.5f;}
            }
        }else{
            AudioManager audio=(AudioManager)getSystemService(AUDIO_SERVICE);
            int max=Math.max(1,audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
            volumeLevel=audio.getStreamVolume(AudioManager.STREAM_MUSIC)/(float)max;
        }
    }

    /** Swipe up/down in full screen: left side brightness, right side volume. */
    private void adjust(int mode,float delta){
        if(mode==2){
            brightness=Math.max(0.01f,Math.min(1f,brightness+delta*1.3f));
            WindowManager.LayoutParams lp=getWindow().getAttributes();
            lp.screenBrightness=brightness;
            getWindow().setAttributes(lp);
            showIndicator("☀  "+Math.round(brightness*100)+" %");
        }else{
            AudioManager audio=(AudioManager)getSystemService(AUDIO_SERVICE);
            int max=Math.max(1,audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
            volumeLevel=Math.max(0f,Math.min(1f,volumeLevel+delta*1.3f));
            audio.setStreamVolume(AudioManager.STREAM_MUSIC,Math.round(volumeLevel*max),0);
            showIndicator((volumeLevel<=0?"🔇":"🔊")+"  "+Math.round(volumeLevel*100)+" %");
        }
    }

    private final Runnable hideIndicator=()->{ if(indicator!=null)indicator.setVisibility(View.GONE); };

    private void showIndicator(String text){
        indicator.setText(text);
        indicator.setVisibility(View.VISIBLE);
        indicator.removeCallbacks(hideIndicator);
        indicator.postDelayed(hideIndicator,800);
    }

    // ------------------------------------------------- drag down to minimize

    private boolean canMinimize(){
        if(minimizing)return false;
        if(Build.VERSION.SDK_INT>=26 && isInPictureInPictureMode())return false;
        return getResources().getConfiguration().orientation!=Configuration.ORIENTATION_LANDSCAPE;
    }

    private float dragProgress(float dy){
        float range=Math.max(1,root.getHeight()*0.45f);
        return Math.max(0f,Math.min(1f,dy/range));
    }

    /** Makes the screen behind visible (Android 11+) and pins the shrink to the bottom-right. */
    private void beginMinimize(){
        if(Build.VERSION.SDK_INT>=30){
            try{
                getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                setTranslucent(true);
            }catch(Exception ignored){}
        }
        playerView.hideController();
        root.setPivotX(root.getWidth()-Ui.dp(this,10));
        root.setPivotY(root.getHeight()-Ui.dp(this,70));
    }

    private void dragMinimize(float dy){
        applyMinimize(dragProgress(dy));
    }

    private void applyMinimize(float p){
        float scale=1f-0.55f*p;
        root.setScaleX(scale);
        root.setScaleY(scale);
        scroll.setAlpha(Math.max(0f,1f-p*1.6f));
        int alpha=(int)(255*Math.max(0f,1f-p*1.4f));
        root.setBackgroundColor((alpha<<24)|(Ui.BG&0x00FFFFFF));
    }

    private void minimize(){
        if(!canMinimize()){finish();return;}
        beginMinimize();
        endMinimize(true);
    }

    /** Either shrinks away into the mini player or springs back to full size. */
    private void endMinimize(boolean away){
        float from=(1f-root.getScaleX())/0.55f;
        android.animation.ValueAnimator anim=android.animation.ValueAnimator.ofFloat(
            Math.max(0f,Math.min(1f,from)),away?1f:0f);
        anim.setDuration(away?200:160);
        anim.addUpdateListener(a->applyMinimize((float)a.getAnimatedValue()));
        anim.addListener(new android.animation.AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(android.animation.Animator a){
                if(away){
                    root.setAlpha(0f);
                    finish();
                    overridePendingTransition(0,0);
                }else{
                    root.setBackgroundColor(Ui.BG);
                    if(Build.VERSION.SDK_INT>=30){
                        try{
                            setTranslucent(false);
                            getWindow().setBackgroundDrawable(new ColorDrawable(Ui.BG));
                        }catch(Exception ignored){}
                    }
                }
            }
        });
        if(away)minimizing=true;
        anim.start();
    }

    /** Releases the video surface right away so the mini player can take it. */
    @Override public void finish(){
        if(playerView!=null)playerView.setPlayer(null);
        if(counted){counted=false;showing--;}
        super.finish();
    }

    private void share(){ shareId(id); }

    private void shareId(String videoId){
        Intent intent=new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TEXT,"https://www.youtube.com/watch?v="+videoId);
        startActivity(Intent.createChooser(intent,"Compartir video"));
    }

    // ------------------------------------------------------ PiP & orientation

    private void enterPip(){
        if(Build.VERSION.SDK_INT<26){toast("La ventana flotante requiere Android 8 o superior");return;}
        if(controller==null || !controller.isPlaying()){
            toast("Primero inicia la reproducción");
            return;
        }
        try {
            enterPictureInPictureMode(
                new PictureInPictureParams.Builder().setAspectRatio(new Rational(16,9)).build());
        }catch(Exception e){toast("Pantalla flotante no disponible en este dispositivo");}
    }

    @Override public void onUserLeaveHint(){
        super.onUserLeaveHint();
        if(!Ui.isTv(this) && getSharedPreferences(Api.PREFS,0).getBoolean("auto_pip",true)
            && Build.VERSION.SDK_INT>=26 && controller!=null && controller.isPlaying())
            enterPip();
    }

    @Override public void onPictureInPictureModeChanged(boolean inPip,Configuration config){
        super.onPictureInPictureModeChanged(inPip,config);
        scroll.setVisibility(inPip?View.GONE:View.VISIBLE);
        playerView.setUseController(!inPip);
        if(!inPip)renderOrientation(config.orientation);
        else viewport.setLayoutParams(new LinearLayout.LayoutParams(-1,-1));
    }

    @Override public void onConfigurationChanged(Configuration config){
        super.onConfigurationChanged(config);
        if(Build.VERSION.SDK_INT<26 || !isInPictureInPictureMode())
            renderOrientation(config.orientation);
    }

    private void renderOrientation(int orientation){
        boolean wide=orientation==Configuration.ORIENTATION_LANDSCAPE;
        if(Build.VERSION.SDK_INT>=26 && isInPictureInPictureMode())return;
        scroll.setVisibility(wide?View.GONE:View.VISIBLE);
        root.setBackgroundColor(wide?Color.BLACK:Ui.BG);
        viewport.setLayoutParams(new LinearLayout.LayoutParams(-1,
            wide?-1:portraitVideoHeight()));
        playerView.setFullscreenButtonState(wide);
        if(!wide){
            playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
            WindowManager.LayoutParams lp=getWindow().getAttributes();
            if(lp.screenBrightness>=0){lp.screenBrightness=-1f;getWindow().setAttributes(lp);}
        }
        getWindow().getDecorView().setSystemUiVisibility(wide?
            View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY:
            Ui.barFlags());
    }

    @Override public void onBackPressed(){
        if(Ui.isTv(this)){
            if(countdown!=null){cancelCountdown();status.setVisibility(View.GONE);return;}
            if(playerView.isControllerFullyVisible()){playerView.hideController();return;}
            finish();
            return;
        }
        if(getResources().getConfiguration().orientation==Configuration.ORIENTATION_LANDSCAPE){
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        }else minimize();
    }

    private void toast(String message){
        Toast.makeText(this,message,Toast.LENGTH_SHORT).show();
    }

    @Override protected void onDestroy(){
        sleepUiHandler.removeCallbacks(sleepUiTicker);
        worker.shutdownNow();
        super.onDestroy();
    }
}
