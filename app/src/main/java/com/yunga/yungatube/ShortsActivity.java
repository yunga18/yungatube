package com.yunga.yungatube;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.MergingMediaSource;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Full-screen vertical Shorts, like TikTok / Reels: swipe up for the next one,
 * down for the previous one, tap to pause, double tap to like. Each Short loops.
 * Uses its own small ExoPlayer so the main player and the mini player are untouched.
 */
public class ShortsActivity extends Activity {

    /** Opens the swipe player on a list (or, with no list, on the Shorts feed). */
    static void open(Activity from,JSONArray items,int index,boolean loadMore){
        Intent intent=new Intent(from,ShortsActivity.class);
        if(items!=null){
            JSONArray light=new JSONArray();
            for(int i=0;i<items.length() && i<200;i++){
                JSONObject o=items.optJSONObject(i);
                if(o!=null)light.put(Store.small(o));
            }
            intent.putExtra("items",light.toString());
        }
        intent.putExtra("index",index);
        intent.putExtra("more",loadMore);
        from.startActivity(intent);
    }

    private final ExecutorService executor=Executors.newFixedThreadPool(2);
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Map<String,Api.Result> infos=new LinkedHashMap<String,Api.Result>(16,0.75f,true){
        @Override protected boolean removeEldestEntry(Map.Entry<String,Api.Result> e){return size()>12;}
    };

    private ExoPlayer player;
    private FrameLayout root, page, neighbor;
    private PlayerView playerView;
    private ImageView cover, neighborCover;
    private TextView title, channel, neighborTitle, paused, likeIcon, status, heart;
    private ProgressBar spinner;
    private View progressFill;

    private JSONArray items=new JSONArray();
    private int index=0, nextPage=1, token=0, neighborIndex=-1;
    private boolean canLoadMore, loadingMore, userPaused, animating;
    private List<Attempt> attempts=new ArrayList<>();
    private int attempt=0;

    private float downY, dragY;
    private boolean dragging;
    private VelocityTracker velocity;
    private int touchSlop;
    private GestureDetector taps;

    private static final class Attempt{
        String videoUrl, videoManifest, audioUrl, audioManifest;
        boolean hls;
    }

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        touchSlop=ViewConfiguration.get(this).getScaledTouchSlop();
        build();
        player=new ExoPlayer.Builder(this).build();
        player.setAudioAttributes(new AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),true);
        player.setRepeatMode(Player.REPEAT_MODE_ONE);
        player.addListener(new Player.Listener(){
            @Override public void onRenderedFirstFrame(){
                cover.setVisibility(View.GONE);
                spinner.setVisibility(View.GONE);
            }
            @Override public void onPlaybackStateChanged(int s){
                if(s==Player.STATE_READY && cover.getVisibility()!=View.VISIBLE)spinner.setVisibility(View.GONE);
                else if(s==Player.STATE_BUFFERING)spinner.setVisibility(View.VISIBLE);
            }
            @Override public void onPlayerError(PlaybackException error){
                attempt++;
                if(attempt<attempts.size())startAttempt();
                else fail("No se pudo reproducir este Short.\nDesliza para ver el siguiente.");
            }
        });
        playerView.setPlayer(player);

        canLoadMore=getIntent().getBooleanExtra("more",false);
        String given=getIntent().getStringExtra("items");
        if(given!=null){
            try{items=new JSONArray(given);}catch(Exception ignored){}
            show(Math.max(0,Math.min(items.length()-1,getIntent().getIntExtra("index",0))));
        }else{
            spinner.setVisibility(View.VISIBLE);
            title.setText("Buscando Shorts…");
            executor.execute(()->{
                JSONArray found=null; String error=null;
                try{found=ShortsFeed.load(this);}catch(Exception e){error=e.getMessage();}
                final JSONArray result=found; final String problem=error;
                main.post(()->{
                    if(isDestroyed())return;
                    if(result==null || result.length()==0){
                        fail("No encontramos Shorts ahora.\n"+(problem==null?"":problem));
                        return;
                    }
                    items=result;
                    show(0);
                });
            });
        }
        tickProgress();
        if(Ui.isTv(this) || !getSharedPreferences(Api.PREFS,0).getBoolean("shorts_hint",false)){
            getSharedPreferences(Api.PREFS,0).edit().putBoolean("shorts_hint",true).apply();
            Toast.makeText(this,Ui.isTv(this)?"▲ ▼ para cambiar de Short · OK para pausar"
                :"Desliza hacia arriba para ver el siguiente",Toast.LENGTH_LONG).show();
        }
    }

    // ------------------------------------------------------------------ layout

    private void build(){
        root=new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        page=new FrameLayout(this);
        page.setBackgroundColor(Color.BLACK);
        playerView=new PlayerView(this);
        playerView.setUseController(false);
        playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
        page.addView(playerView,new FrameLayout.LayoutParams(-1,-1));
        cover=new ImageView(this);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        page.addView(cover,new FrameLayout.LayoutParams(-1,-1));
        addShade(page);
        spinner=new ProgressBar(this);
        spinner.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        page.addView(spinner,new FrameLayout.LayoutParams(Ui.dp(this,48),Ui.dp(this,48),Gravity.CENTER));
        paused=Ui.text(this,"▶",64,0xDDFFFFFF,true);
        paused.setVisibility(View.GONE);
        page.addView(paused,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));
        heart=Ui.text(this,"♥",96,0xEEFF3B5C,true);
        heart.setVisibility(View.GONE);
        page.addView(heart,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));
        status=Ui.text(this,"",15,Color.WHITE,false);
        status.setGravity(Gravity.CENTER);
        status.setPadding(Ui.dp(this,30),0,Ui.dp(this,30),0);
        status.setVisibility(View.GONE);
        page.addView(status,new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER));

        LinearLayout texts=Ui.vertical(this);
        texts.setPadding(Ui.dp(this,14),0,Ui.dp(this,86),Ui.dp(this,22));
        channel=Ui.text(this,"",15,Color.WHITE,true);
        channel.setSingleLine();
        channel.setEllipsize(TextUtils.TruncateAt.END);
        channel.setOnClickListener(v->openChannel());
        texts.addView(channel);
        title=Ui.text(this,"",14,Color.WHITE,false);
        title.setMaxLines(3);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setPadding(0,Ui.dp(this,6),0,0);
        texts.addView(title);
        page.addView(texts,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));

        LinearLayout side=Ui.vertical(this);
        side.setGravity(Gravity.CENTER_HORIZONTAL);
        side.setPadding(0,0,Ui.dp(this,8),Ui.dp(this,26));
        likeIcon=sideButton(side,"♡","Me gusta",v->toggleLike(false));
        sideButton(side,"↗","Compartir",v->share());
        sideButton(side,"◉","Canal",v->openChannel());
        sideButton(side,"⤢","Completo",v->openFull());
        page.addView(side,new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.END));

        FrameLayout track=new FrameLayout(this);
        track.setBackgroundColor(0x33FFFFFF);
        progressFill=new View(this);
        progressFill.setBackgroundColor(Ui.ACCENT);
        track.addView(progressFill,new FrameLayout.LayoutParams(0,-1));
        page.addView(track,new FrameLayout.LayoutParams(-1,Ui.dp(this,2),Gravity.BOTTOM));
        root.addView(page,new FrameLayout.LayoutParams(-1,-1));

        neighbor=new FrameLayout(this);
        neighbor.setBackgroundColor(Color.BLACK);
        neighborCover=new ImageView(this);
        neighborCover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        neighbor.addView(neighborCover,new FrameLayout.LayoutParams(-1,-1));
        addShade(neighbor);
        neighborTitle=Ui.text(this,"",14,Color.WHITE,true);
        neighborTitle.setMaxLines(3);
        neighborTitle.setPadding(Ui.dp(this,14),0,Ui.dp(this,86),Ui.dp(this,22));
        neighbor.addView(neighborTitle,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
        neighbor.setVisibility(View.GONE);
        root.addView(neighbor,new FrameLayout.LayoutParams(-1,-1));

        LinearLayout top=Ui.horizontal(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(Ui.dp(this,6),Ui.dp(this,10),Ui.dp(this,6),0);
        TextView back=Ui.text(this,"←",24,Color.WHITE,true);
        back.setPadding(Ui.dp(this,10),Ui.dp(this,4),Ui.dp(this,14),Ui.dp(this,4));
        back.setContentDescription("Volver");
        back.setOnClickListener(v->finish());
        top.addView(back);
        top.addView(Ui.text(this,"Shorts",19,Color.WHITE,true));
        root.addView(top,new FrameLayout.LayoutParams(-1,-2,Gravity.TOP));

        taps=new GestureDetector(this,new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDown(MotionEvent e){return true;}
            @Override public boolean onSingleTapConfirmed(MotionEvent e){togglePause();return true;}
            @Override public boolean onDoubleTap(MotionEvent e){toggleLike(true);return true;}
        });
        page.setOnTouchListener((v,e)->onTouch(e));
        setContentView(root);
        root.setFitsSystemWindows(false);
        int pad=Ui.dp(this,10);
        top.setOnApplyWindowInsetsListener((v,insets)->{
            v.setPadding(Ui.dp(this,6),insets.getSystemWindowInsetTop()+pad,Ui.dp(this,6),0);
            return insets;
        });
    }

    private void addShade(FrameLayout holder){
        View bottom=new View(this);
        bottom.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{0x00000000,0xAA000000}));
        holder.addView(bottom,new FrameLayout.LayoutParams(-1,Ui.dp(this,220),Gravity.BOTTOM));
        View top=new View(this);
        top.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{0x88000000,0x00000000}));
        holder.addView(top,new FrameLayout.LayoutParams(-1,Ui.dp(this,110),Gravity.TOP));
    }

    private TextView sideButton(LinearLayout side,String glyph,String label,View.OnClickListener click){
        LinearLayout box=Ui.vertical(this);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(Ui.dp(this,6),Ui.dp(this,9),Ui.dp(this,6),Ui.dp(this,9));
        TextView icon=Ui.text(this,glyph,26,Color.WHITE,true);
        icon.setGravity(Gravity.CENTER);
        box.addView(icon);
        TextView text=Ui.text(this,label,11,Color.WHITE,false);
        text.setGravity(Gravity.CENTER);
        box.addView(text);
        box.setContentDescription(label);
        box.setOnClickListener(click);
        side.addView(box);
        return icon;
    }

    // ---------------------------------------------------------------- swiping

    private boolean onTouch(MotionEvent e){
        if(animating)return true;
        taps.onTouchEvent(e);
        int h=page.getHeight();
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                downY=e.getRawY(); dragY=0; dragging=false;
                if(velocity!=null)velocity.recycle();
                velocity=VelocityTracker.obtain();
                velocity.addMovement(e);
                return true;
            case MotionEvent.ACTION_MOVE:
                if(velocity!=null)velocity.addMovement(e);
                float dy=e.getRawY()-downY;
                if(!dragging && Math.abs(dy)>touchSlop)dragging=true;
                if(dragging){
                    // Resist at the ends of the list.
                    if((dy<0 && index>=items.length()-1) || (dy>0 && index<=0))dy*=0.25f;
                    dragY=dy;
                    offset(dy,h);
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if(!dragging)return true;
                float speed=0;
                if(velocity!=null){
                    velocity.addMovement(e);
                    velocity.computeCurrentVelocity(1000);
                    speed=velocity.getYVelocity();
                    velocity.recycle();
                    velocity=null;
                }
                int target=dragY<0?index+1:index-1;
                boolean fast=Math.abs(speed)>Ui.dp(this,700) && Math.signum(speed)==Math.signum(dragY);
                boolean far=Math.abs(dragY)>h*0.18f;
                if(target>=0 && target<items.length() && (fast || far))settle(dragY<0?-h:h,target);
                else settle(0,-1);
                dragging=false;
                return true;
        }
        return true;
    }

    private void offset(float dy,int h){
        page.setTranslationY(dy);
        int target=dy<0?index+1:index-1;
        if(dy==0 || target<0 || target>=items.length()){
            neighbor.setVisibility(View.GONE);
            return;
        }
        if(target!=neighborIndex){
            neighborIndex=target;
            JSONObject o=items.optJSONObject(target);
            neighborCover.setImageDrawable(null);
            if(o!=null){
                Images.load(neighborCover,Ui.id(o));
                neighborTitle.setText(o.optString("title",""));
            }
        }
        neighbor.setVisibility(View.VISIBLE);
        neighbor.setTranslationY(dy<0?dy+h:dy-h);
    }

    /** Animates to {@code end}; when a target is given, that Short becomes the current one. */
    private void settle(float end,int target){
        int h=page.getHeight();
        animating=true;
        ValueAnimator anim=ValueAnimator.ofFloat(page.getTranslationY(),end);
        anim.setDuration(target>=0?220:180);
        anim.addUpdateListener(a->offset((Float)a.getAnimatedValue(),h));
        anim.addListener(new AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(Animator a){
                animating=false;
                if(target>=0)show(target);
                page.setTranslationY(0);
                neighbor.setVisibility(View.GONE);
                neighborIndex=-1;
            }
        });
        anim.start();
    }

    private void go(int target){
        if(animating || target<0 || target>=items.length())return;
        int h=page.getHeight();
        offset(target>index?-1:1,h);
        settle(target>index?-h:h,target);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event){
        if(event.getAction()==KeyEvent.ACTION_DOWN){
            switch(event.getKeyCode()){
                case KeyEvent.KEYCODE_DPAD_DOWN:
                case KeyEvent.KEYCODE_CHANNEL_DOWN:
                case KeyEvent.KEYCODE_MEDIA_NEXT:
                    go(index+1); return true;
                case KeyEvent.KEYCODE_DPAD_UP:
                case KeyEvent.KEYCODE_CHANNEL_UP:
                case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                    go(index-1); return true;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                    togglePause(); return true;
                default: break;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    // ---------------------------------------------------------------- playback

    private void show(int i){
        if(i<0 || i>=items.length())return;
        index=i;
        final int current=++token;
        JSONObject item=items.optJSONObject(i);
        String id=item==null?"":Ui.id(item);
        player.stop();
        player.clearMediaItems();
        userPaused=false;
        paused.setVisibility(View.GONE);
        status.setVisibility(View.GONE);
        cover.setImageDrawable(null);
        cover.setVisibility(View.VISIBLE);
        spinner.setVisibility(View.VISIBLE);
        progressFill.getLayoutParams().width=0;
        progressFill.requestLayout();
        title.setText(item==null?"":item.optString("title",""));
        String author=item==null?"":item.optString("author","");
        channel.setText(author);
        likeIcon.setText(Store.favorite(this,id)?"♥":"♡");
        if(id.isEmpty())return;
        Images.load(cover,id);
        Api.Result cached;
        synchronized(infos){cached=infos.get(id);}
        if(cached!=null)start(cached,item);
        else executor.execute(()->{
            Api.Result result=null; String error=null;
            try{result=fetch(id);}catch(Exception e){error=e.getMessage();}
            final Api.Result r=result; final String problem=error;
            main.post(()->{
                if(current!=token || isDestroyed())return;
                if(r==null)fail("No se pudo cargar este Short.\n"+(problem==null?"":problem));
                else start(r,item);
            });
        });
        prefetch(i+1);
        if(canLoadMore && i>=items.length()-4)loadMore();
    }

    private Api.Result fetch(String id) throws Exception{
        Api.Result result=Api.get(this,"/api/v1/videos/"+id);
        synchronized(infos){infos.put(id,result);}
        return result;
    }

    private void prefetch(int i){
        JSONObject o=items.optJSONObject(i);
        if(o==null)return;
        String id=Ui.id(o);
        synchronized(infos){if(id.isEmpty() || infos.containsKey(id))return;}
        executor.execute(()->{try{fetch(id);}catch(Exception ignored){}});
    }

    private void loadMore(){
        if(loadingMore)return;
        loadingMore=true;
        final int page=nextPage;
        executor.execute(()->{
            JSONArray more=null;
            try{more=ShortsFeed.more(this,page);}catch(Exception ignored){}
            final JSONArray found=more;
            main.post(()->{
                loadingMore=false;
                if(found==null || isDestroyed())return;
                nextPage=page+1;
                java.util.HashSet<String> have=new java.util.HashSet<>();
                for(int k=0;k<items.length();k++)have.add(Ui.id(items.optJSONObject(k)));
                int added=0;
                for(int k=0;k<found.length();k++){
                    JSONObject o=found.optJSONObject(k);
                    if(o!=null && have.add(Ui.id(o))){items.put(o);added++;}
                }
                if(added==0 && page>5)canLoadMore=false;
                else if(added==0)loadMore();
            });
        });
    }

    private void start(Api.Result result,JSONObject item){
        JSONObject info;
        try{info=result.object();}catch(Exception e){fail("Respuesta inválida del servidor.");return;}
        String author=info.optString("author","");
        if(!author.isEmpty()){
            channel.setText(author);
            try{
                item.put("author",author);
                if(!info.optString("authorId","").isEmpty())item.put("authorId",info.optString("authorId"));
            }catch(Exception ignored){}
        }
        if(!info.optString("title","").isEmpty())title.setText(info.optString("title"));
        attempts=options(info,result.host);
        attempt=0;
        if(attempts.isEmpty()){fail("Este Short no tiene un formato compatible.");return;}
        startAttempt();
    }

    /** HD (≤ 720p, 30 fps first) with separate audio, then MP4 with audio, then HLS. */
    private static List<Attempt> options(JSONObject info,String host){
        List<Attempt> list=new ArrayList<>();
        boolean direct="direct".equals(host);
        String audioUrl=null, audioManifest=null;
        JSONArray audios=info.optJSONArray("audioStreams");
        if(audios!=null)for(int i=0;i<audios.length();i++){
            JSONObject a=audios.optJSONObject(i);
            if(a!=null && "audio/mp4".equals(a.optString("type")) && a.optString("url","").startsWith("https://")){
                audioUrl=a.optString("url"); audioManifest=a.optString("manifest",""); break;
            }
        }
        JSONArray separate=info.optJSONArray("videoOnlyStreams");
        JSONObject best=null;
        if(audioUrl!=null && separate!=null)for(int i=0;i<separate.length();i++){
            JSONObject v=separate.optJSONObject(i);
            if(v==null || !v.optString("url","").startsWith("https://"))continue;
            int h=v.optInt("height",0);
            if(h<=0 || h>720)continue;
            if(best==null)best=v;
            else{
                boolean fpsOk=v.optInt("fps",30)<=30, bestFpsOk=best.optInt("fps",30)<=30;
                if((fpsOk && !bestFpsOk) || (fpsOk==bestFpsOk && h>best.optInt("height")))best=v;
            }
        }
        if(best!=null){
            Attempt a=new Attempt();
            a.videoUrl=best.optString("url"); a.videoManifest=best.optString("manifest","");
            a.audioUrl=audioUrl; a.audioManifest=audioManifest;
            list.add(a);
        }
        JSONArray muxed=info.optJSONArray("formatStreams");
        if(muxed!=null)for(int i=0;i<muxed.length();i++){
            JSONObject s=muxed.optJSONObject(i);
            if(s==null)continue;
            String url=s.optString("url","");
            if(url.startsWith("/") && !direct)url=host+url;
            if(!url.startsWith("https://") || !s.optString("type","").startsWith("video/mp4"))continue;
            Attempt a=new Attempt();
            a.videoUrl=url;
            list.add(a);
        }
        String hls=info.optString("hlsUrl","");
        if(hls.startsWith("https://")){
            Attempt a=new Attempt();
            a.videoUrl=hls; a.hls=true;
            list.add(a);
        }
        return list;
    }

    private void startAttempt(){
        Attempt a=attempts.get(attempt);
        String id=Ui.id(items.optJSONObject(index));
        try{
            List<MediaSource> parts=new ArrayList<>();
            MediaItem video=new MediaItem.Builder().setUri(a.videoUrl).setMediaId(id)
                .setMimeType(a.hls?MimeTypes.APPLICATION_M3U8:null).build();
            parts.add(PlaybackService.buildSource(this,video,a.videoUrl,a.videoManifest,a.hls));
            if(a.audioUrl!=null){
                MediaItem audio=new MediaItem.Builder().setUri(a.audioUrl).build();
                parts.add(PlaybackService.buildSource(this,audio,a.audioUrl,a.audioManifest,false));
            }
            MediaSource source=parts.size()==1?parts.get(0)
                :new MergingMediaSource(true,parts.toArray(new MediaSource[0]));
            player.setMediaSource(source);
            player.prepare();
            player.setPlayWhenReady(!userPaused);
        }catch(Exception e){
            attempt++;
            if(attempt<attempts.size())startAttempt();
            else fail("No se pudo reproducir este Short.");
        }
    }

    private void fail(String message){
        spinner.setVisibility(View.GONE);
        status.setText(message);
        status.setVisibility(View.VISIBLE);
    }

    private void togglePause(){
        if(player==null)return;
        userPaused=player.getPlayWhenReady();
        player.setPlayWhenReady(!userPaused);
        paused.setVisibility(userPaused?View.VISIBLE:View.GONE);
    }

    private void tickProgress(){
        main.postDelayed(()->{
            if(isDestroyed())return;
            if(player!=null){
                long d=player.getDuration(), p=player.getCurrentPosition();
                int w=page.getWidth();
                int fill=d>0?(int)(w*Math.min(1.0,p/(double)d)):0;
                if(progressFill.getLayoutParams().width!=fill){
                    progressFill.getLayoutParams().width=fill;
                    progressFill.requestLayout();
                }
            }
            tickProgress();
        },200);
    }

    // ----------------------------------------------------------------- actions

    private JSONObject currentItem(){
        JSONObject o=items.optJSONObject(index);
        return o==null?new JSONObject():o;
    }

    private void toggleLike(boolean fromDoubleTap){
        JSONObject item=currentItem();
        String id=Ui.id(item);
        if(id.isEmpty())return;
        if(fromDoubleTap){
            heart.setVisibility(View.VISIBLE);
            heart.setAlpha(1f); heart.setScaleX(0.6f); heart.setScaleY(0.6f);
            heart.animate().scaleX(1.1f).scaleY(1.1f).alpha(0f).setDuration(650)
                .withEndAction(()->heart.setVisibility(View.GONE)).start();
            if(Store.favorite(this,id)){likeIcon.setText("♥");return;}
        }
        boolean liked=Store.toggleFavorite(this,item);
        likeIcon.setText(liked?"♥":"♡");
        if(!fromDoubleTap)Toast.makeText(this,liked?"Guardado en Favoritos":"Quitado de Favoritos",
            Toast.LENGTH_SHORT).show();
    }

    private void share(){
        String id=Ui.id(currentItem());
        if(id.isEmpty())return;
        Intent send=new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_TEXT,currentItem().optString("title","")+"\nhttps://youtube.com/shorts/"+id);
        try{startActivity(Intent.createChooser(send,"Compartir Short"));}catch(Exception ignored){}
    }

    private void openChannel(){
        JSONObject item=currentItem();
        if(item.optString("authorId","").isEmpty() && item.optString("authorHandle","").isEmpty()){
            Toast.makeText(this,"Cargando datos del canal…",Toast.LENGTH_SHORT).show();
            return;
        }
        ChannelActivity.open(this,item);
    }

    private void openFull(){
        JSONObject item=currentItem();
        if(Ui.id(item).isEmpty())return;
        player.setPlayWhenReady(false);
        userPaused=true;
        paused.setVisibility(View.VISIBLE);
        Intent intent=new Intent(this,PlayerActivity.class);
        intent.putExtra("video",item.toString());
        startActivity(intent);
    }

    // --------------------------------------------------------------- lifecycle

    @Override protected void onResume(){
        super.onResume();
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            |View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            |View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        if(player!=null && !userPaused && player.getMediaItemCount()>0)player.setPlayWhenReady(true);
    }

    @Override protected void onPause(){
        super.onPause();
        if(player!=null)player.setPlayWhenReady(false);
    }

    @Override protected void onDestroy(){
        main.removeCallbacksAndMessages(null);
        executor.shutdownNow();
        if(player!=null){player.release();player=null;}
        super.onDestroy();
    }
}
