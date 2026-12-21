package com.yunga.yungatube;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Color;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.session.MediaController;
import androidx.media3.session.SessionToken;
import androidx.media3.ui.PlayerView;
import com.google.common.util.concurrent.ListenableFuture;

/**
 * Small floating video shown over the browsing screens while something keeps
 * playing in {@link PlaybackService}. It can be dragged to either side, tapped to
 * reopen the full player, paused, or closed with ✕.
 */
final class MiniPlayer {
    private final Activity activity;
    private final FrameLayout overlay;
    private final int bottomOffsetDp;
    private LinearLayout card;
    private PlayerView video;
    private TextView title, toggle;
    private ListenableFuture<MediaController> pending;
    private MediaController controller;
    private boolean resumed=false, attached=false;
    private int bottomInset=0;

    private final Player.Listener listener=new Player.Listener(){
        @Override public void onEvents(Player player,Player.Events events){ refresh(); }
    };

    /**
     * Wraps {@code content} in an overlay that can host the mini player.
     * {@code bottomOffsetDp} keeps the card above bottom navigation bars.
     */
    MiniPlayer(Activity activity,View content,int bottomOffsetDp){
        this.activity=activity;
        this.bottomOffsetDp=bottomOffsetDp;
        overlay=new FrameLayout(activity);
        overlay.setBackgroundColor(Ui.BG);
        overlay.addView(content,new FrameLayout.LayoutParams(-1,-1));
        overlay.setOnApplyWindowInsetsListener((v,insets)->{
            bottomInset=insets.getSystemWindowInsetBottom();
            place();
            return insets;
        });
        build();
    }

    View view(){ return overlay; }

    private void build(){
        card=Ui.vertical(activity);
        card.setBackground(Ui.background(Ui.dark?Ui.PANEL:Ui.BG,12,activity));
        card.setElevation(Ui.dp(activity,10));
        Cards.round(card,12,activity);
        FrameLayout screen=new FrameLayout(activity);
        screen.setBackgroundColor(Color.BLACK);
        video=new PlayerView(activity);
        video.setUseController(false);
        if(video.getSubtitleView()!=null)video.getSubtitleView().setVisibility(View.GONE);
        screen.addView(video,new FrameLayout.LayoutParams(-1,-1));
        card.addView(screen,Ui.lp(activity,-1,112));
        LinearLayout strip=Ui.horizontal(activity);
        strip.setPadding(Ui.dp(activity,8),0,0,0);
        title=Ui.text(activity,"",12,Ui.WHITE,true);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        strip.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        toggle=Ui.icon(activity,"❚❚","Pausar o reanudar");
        toggle.setTextSize(15);
        toggle.setOnClickListener(v->{
            if(controller==null)return;
            if(controller.isPlaying())controller.pause();
            else{
                if(controller.getPlaybackState()==Player.STATE_IDLE)controller.prepare();
                controller.play();
            }
        });
        strip.addView(toggle,Ui.lp(activity,38,38));
        TextView close=Ui.icon(activity,"✕","Cerrar reproductor");
        close.setTextSize(15);
        close.setOnClickListener(v->close());
        strip.addView(close,Ui.lp(activity,38,38));
        card.addView(strip,Ui.lp(activity,-1,40));
        card.setVisibility(View.GONE);
        overlay.addView(card,new FrameLayout.LayoutParams(Ui.dp(activity,200),-2,
            Gravity.BOTTOM|Gravity.END));
        dragging();
        place();
    }

    private void place(){
        FrameLayout.LayoutParams p=(FrameLayout.LayoutParams)card.getLayoutParams();
        if(p==null)return;
        p.rightMargin=Ui.dp(activity,10);
        p.bottomMargin=bottomInset+Ui.dp(activity,bottomOffsetDp+10);
        card.setLayoutParams(p);
    }

    /** Drag anywhere; on release the card snaps to the closest side. A tap opens the player. */
    private void dragging(){
        final int slop=ViewConfiguration.get(activity).getScaledTouchSlop();
        final float[] start=new float[4];
        final boolean[] moved=new boolean[1];
        View.OnTouchListener touch=(v,e)->{
            switch(e.getActionMasked()){
                case MotionEvent.ACTION_DOWN:
                    start[0]=e.getRawX();start[1]=e.getRawY();
                    start[2]=card.getTranslationX();start[3]=card.getTranslationY();
                    moved[0]=false;
                    return true;
                case MotionEvent.ACTION_MOVE:{
                    float dx=e.getRawX()-start[0], dy=e.getRawY()-start[1];
                    if(!moved[0] && Math.hypot(dx,dy)>slop)moved[0]=true;
                    if(moved[0]){
                        card.setTranslationX(start[2]+dx);
                        card.setTranslationY(clampY(start[3]+dy));
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                    if(!moved[0]){open();return true;}
                    snap();
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    snap();
                    return true;
            }
            return false;
        };
        card.setOnTouchListener(touch);
        // Remote control: OK on the focused card reopens the full player.
        card.setOnClickListener(v->open());
        video.setOnTouchListener(touch);
        title.setOnTouchListener(touch);
    }

    private float clampY(float y){
        float top=-(overlay.getHeight()-card.getHeight()-bottomInset-Ui.dp(activity,bottomOffsetDp+80));
        return Math.max(Math.min(y,0),Math.min(0,top));
    }

    private void snap(){
        // The card rests on the right (translation 0) or on the left.
        float left=-(overlay.getWidth()-card.getWidth()-Ui.dp(activity,20));
        float x=card.getTranslationX();
        float target=x<left/2?left:0;
        card.animate().translationX(target).setDuration(180).start();
    }

    private void open(){
        String json=PlaybackService.nowPlayingJson;
        if(json==null || json.isEmpty())return;
        Intent intent=new Intent(activity,PlayerActivity.class);
        intent.putExtra("video",json);
        if(PlaybackService.nowPlayingOffline!=null)
            intent.putExtra("offlineUri",PlaybackService.nowPlayingOffline);
        if(PlaybackService.nowPlayingQueue!=null){
            intent.putExtra("queue",PlaybackService.nowPlayingQueue);
            intent.putExtra("queueIndex",PlaybackService.nowPlayingQueueIndex);
        }
        detach();
        card.setVisibility(View.GONE);
        activity.startActivity(intent);
        activity.overridePendingTransition(0,0);
    }

    private void close(){
        if(controller!=null){
            controller.stop();
            controller.clearMediaItems();
        }
        PlaybackService.nowPlayingJson=null;
        card.animate().alpha(0f).setDuration(150).withEndAction(()->{
            card.setVisibility(View.GONE);
            card.setAlpha(1f);
        }).start();
        detach();
    }

    // -------------------------------------------------------------- lifecycle

    void onStart(){
        if(!PlaybackService.isRunning() || PlaybackService.nowPlayingJson==null){
            card.setVisibility(View.GONE);
            return;
        }
        SessionToken token=new SessionToken(activity,new ComponentName(activity,PlaybackService.class));
        pending=new MediaController.Builder(activity,token).buildAsync();
        final ListenableFuture<MediaController> request=pending;
        request.addListener(()->{
            if(request!=pending || activity.isFinishing() || activity.isDestroyed())return;
            try{
                controller=request.get();
                controller.addListener(listener);
                refresh();
            }catch(Exception ignored){}
        },activity::runOnUiThread);
    }

    void onResume(){
        resumed=true;
        // Let a closing full player release the video surface first.
        overlay.post(this::refresh);
    }

    void onPause(){
        resumed=false;
        detach();
    }

    void onStop(){
        detach();
        if(controller!=null){controller.removeListener(listener);controller=null;}
        if(pending!=null){MediaController.releaseFuture(pending);pending=null;}
        card.setVisibility(View.GONE);
    }

    private void detach(){
        if(attached){video.setPlayer(null);attached=false;}
    }

    private void refresh(){
        boolean show=controller!=null && resumed && !PlayerActivity.isShowing()
            && PlaybackService.nowPlayingJson!=null;
        if(show){
            MediaItem item=controller.getCurrentMediaItem();
            int state=controller.getPlaybackState();
            show=item!=null && state!=Player.STATE_IDLE && state!=Player.STATE_ENDED;
            if(show){
                CharSequence name=item.mediaMetadata.title;
                title.setText(name==null?"Video":name);
                toggle.setText(controller.getPlayWhenReady()?"❚❚":"▶");
            }
        }
        if(!show){
            detach();
            card.setVisibility(View.GONE);
            return;
        }
        if(!attached){video.setPlayer(controller);attached=true;}
        if(card.getVisibility()!=View.VISIBLE){
            card.setVisibility(View.VISIBLE);
            card.setScaleX(0.85f);card.setScaleY(0.85f);card.setAlpha(0f);
            card.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(180).start();
        }
    }
}
