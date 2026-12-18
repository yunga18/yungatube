package com.yunga.yungatube;

import androidx.media3.common.C;
import androidx.media3.common.MimeTypes;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.dash.DashMediaSource;
import androidx.media3.exoplayer.dash.DefaultDashChunkSource;
import androidx.media3.exoplayer.dash.manifest.DashManifest;
import androidx.media3.exoplayer.dash.manifest.DashManifestParser;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.MergingMediaSource;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.exoplayer.source.SingleSampleMediaSource;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import androidx.media3.common.Player;
import org.json.JSONObject;
import java.lang.ref.WeakReference;
import androidx.media3.session.MediaSession;
import androidx.media3.session.MediaSessionService;

/** The player belongs to the service so audio continues under screen lock. */
public final class PlaybackService extends MediaSessionService {
    private MediaSession session;
    private ExoPlayer player;
    private final Handler sleepHandler = new Handler(Looper.getMainLooper());
    private final Handler progressHandler=new Handler(Looper.getMainLooper());
    private final Runnable progressSaver=new Runnable() {
        @Override public void run() {
            savePlaybackPosition();
            progressHandler.postDelayed(this,4000);
        }
    };
    private final Player.Listener progressListener=new Player.Listener() {
        @Override public void onIsPlayingChanged(boolean isPlaying) {
            if(!isPlaying) savePlaybackPosition();
        }
        @Override public void onPlaybackStateChanged(int state) {
            if(state==Player.STATE_ENDED && player!=null) {
                androidx.media3.common.MediaItem item=player.getCurrentMediaItem();
                if(item!=null) Store.clearProgress(PlaybackService.this,item.mediaId);
            }
        }
    };
    /**
     * Frozen-picture watchdog: when audio keeps playing but no video frame has been
     * shown for a while (decoder stuck after a surface change, a slow phone, a
     * stalled video track), the player is flushed with a seek to the same position.
     * The watch screen lowers the quality if that keeps happening.
     */
    private final Handler stallHandler=new Handler(Looper.getMainLooper());
    private volatile long lastFrameElapsed;
    private volatile boolean framesSeen;
    private long lastRecovery;
    private int recoveries;
    static volatile int stallCount;
    static volatile String stallVideoId="";
    private final Runnable stallWatch=new Runnable() {
        @Override public void run() {
            checkVideoStall();
            stallHandler.postDelayed(this,1000);
        }
    };
    private final Player.Listener stallListener=new Player.Listener() {
        @Override public void onIsPlayingChanged(boolean isPlaying) {
            lastFrameElapsed=SystemClock.elapsedRealtime();
        }
        @Override public void onSurfaceSizeChanged(int width,int height) {
            lastFrameElapsed=SystemClock.elapsedRealtime();
        }
        @Override public void onMediaItemTransition(MediaItem item,int reason) {
            framesSeen=false;
            recoveries=0;
        }
    };
    /** SponsorBlock segments of {@link #segmentsVideoId}, checked several times a second. */
    private static volatile List<long[]> segments=new ArrayList<>();
    private static volatile String segmentsVideoId="";
    private final boolean[] skippedOnce=new boolean[64];
    private String skippedFor="";
    private final Runnable segmentWatch=new Runnable() {
        @Override public void run() {
            skipSegments();
            stallHandler.postDelayed(this,300);
        }
    };
    /** "Reproducir a continuación" queue, played before autoplay suggestions. */
    private static final JSONArray UP_NEXT=new JSONArray();
    private Runnable sleepPauseAction;
    private long sleepDeadlineElapsed;
    private static WeakReference<PlaybackService> running = new WeakReference<>(null);
    /** What the full player last started, so the mini player can reopen it. */
    static String nowPlayingJson, nowPlayingOffline, nowPlayingQueue;
    static int nowPlayingQueueIndex;

    static boolean isRunning() {
        return running.get()!=null;
    }

    @Override public void onCreate() {
        super.onCreate();
        // Start as soon as 1 s is buffered (default 2.5 s) for a faster first frame.
        player=new ExoPlayer.Builder(this)
            .setLoadControl(new DefaultLoadControl.Builder()
                .setBufferDurationsMs(15_000,50_000,1_000,2_500).build())
            .build();
        running=new WeakReference<>(this);
        player.setHandleAudioBecomingNoisy(true);
        player.addListener(progressListener);
        player.addListener(stallListener);
        player.setVideoFrameMetadataListener((presentationUs,releaseNs,format,mediaFormat)->{
            framesSeen=true;
            lastFrameElapsed=SystemClock.elapsedRealtime();
        });
        stallHandler.postDelayed(stallWatch,1000);
        stallHandler.postDelayed(segmentWatch,300);
        progressHandler.postDelayed(progressSaver,4000);
        session=new MediaSession.Builder(this,player).build();
    }

    @Override public MediaSession onGetSession(MediaSession.ControllerInfo controllerInfo) {
        return session;
    }

    /** What to play. Exactly one of the video fields or the audio fields may be empty. */
    static final class Source {
        String videoId="", title="", author="";
        String videoUrl, videoManifest, audioUrl, audioManifest;
        /** Optional WebVTT subtitles shown over the video. */
        String subtitleUrl, subtitleLanguage, subtitleLabel;
        boolean hls, live;
    }

    /**
     * Builds the right MediaSource for a YouTube stream: DASH (bounded ranges, fast
     * start and seeking) when a manifest is available, HLS for live streams, plain
     * progressive otherwise. Video-only and audio tracks are merged.
     */
    static boolean play(Source source,long seekMs) {
        PlaybackService service=running.get();
        if(service==null || service.player==null)return false;
        MediaMetadata metadata=new MediaMetadata.Builder()
            .setTitle(source.title).setArtist(source.author).build();
        try {
            MediaSource visual=null, sound=null;
            if(notEmpty(source.videoUrl)) {
                MediaItem item=new MediaItem.Builder().setUri(source.videoUrl)
                    .setMediaId(source.videoId).setMediaMetadata(metadata)
                    .setMimeType(source.hls?MimeTypes.APPLICATION_M3U8:null).build();
                visual=service.build(item,source.videoUrl,source.videoManifest,source.hls);
            }
            if(notEmpty(source.audioUrl)) {
                MediaItem.Builder item=new MediaItem.Builder().setUri(source.audioUrl);
                // Audio-only playback carries the metadata for the notification.
                if(visual==null) item.setMediaId(source.videoId).setMediaMetadata(metadata);
                sound=service.build(item.build(),source.audioUrl,source.audioManifest,false);
            }
            List<MediaSource> parts=new ArrayList<>();
            if(visual!=null) parts.add(visual);
            if(sound!=null) parts.add(sound);
            if(parts.isEmpty())return false;
            if(notEmpty(source.subtitleUrl) && !source.live) {
                MediaItem.SubtitleConfiguration text=new MediaItem.SubtitleConfiguration.Builder(
                        Uri.parse(source.subtitleUrl))
                    .setMimeType(MimeTypes.TEXT_VTT)
                    .setLanguage(source.subtitleLanguage)
                    .setLabel(source.subtitleLabel)
                    .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                    .build();
                parts.add(new SingleSampleMediaSource.Factory(new DefaultHttpDataSource.Factory()
                        .setUserAgent(YoutubeDataSource.USER_AGENT)
                        .setAllowCrossProtocolRedirects(true))
                    .createMediaSource(text,C.TIME_UNSET));
            }
            service.player.setTrackSelectionParameters(service.player.getTrackSelectionParameters()
                .buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT,!notEmpty(source.subtitleUrl))
                .setPreferredTextLanguage(notEmpty(source.subtitleLanguage)?source.subtitleLanguage:null)
                .setSelectUndeterminedTextLanguage(true)
                .build());
            MediaSource result=parts.size()==1 ? parts.get(0)
                : new MergingMediaSource(true,parts.toArray(new MediaSource[0]));
            service.framesSeen=false;
            service.recoveries=0;
            service.lastFrameElapsed=SystemClock.elapsedRealtime();
            stallCount=0;
            stallVideoId=source.videoId;
            if(source.live || seekMs<=0) service.player.setMediaSource(result); // live edge
            else service.player.setMediaSource(result,seekMs);
            service.player.prepare();
            service.player.play();
            return true;
        } catch(Exception e) {
            return false;
        }
    }

    static void setSegments(String videoId,List<long[]> list) {
        segments=list==null?new ArrayList<>():list;
        segmentsVideoId=videoId==null?"":videoId;
    }

    /** Jumps over sponsor segments once each; seeking back into one plays it. */
    private void skipSegments() {
        if(player==null || !player.isPlaying() || player.isCurrentMediaItemLive())return;
        MediaItem item=player.getCurrentMediaItem();
        String current=item==null||item.mediaId==null?"":item.mediaId;
        if(current.isEmpty() || !current.equals(segmentsVideoId))return;
        if(!current.equals(skippedFor)) {
            skippedFor=current;
            java.util.Arrays.fill(skippedOnce,false);
        }
        long position=player.getCurrentPosition();
        List<long[]> list=segments;
        for(int i=0;i<list.size() && i<skippedOnce.length;i++) {
            long[] range=list.get(i);
            if(position>=range[0] && position<range[1]-500) {
                if(skippedOnce[i])return;
                skippedOnce[i]=true;
                long duration=player.getDuration();
                if(duration>0 && range[1]>=duration-1000) player.seekTo(Math.max(0,duration-200));
                else player.seekTo(range[1]);
                android.widget.Toast.makeText(this,"Patrocinio omitido",
                    android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
        }
    }

    static synchronized void addUpNext(JSONObject video) {
        if(video!=null && UP_NEXT.length()<200) UP_NEXT.put(Store.small(video));
    }

    static synchronized JSONObject peekUpNext() {
        return UP_NEXT.length()==0?null:UP_NEXT.optJSONObject(0);
    }

    static synchronized JSONObject pollUpNext() {
        if(UP_NEXT.length()==0)return null;
        JSONObject first=UP_NEXT.optJSONObject(0);
        UP_NEXT.remove(0);
        return first;
    }

    static synchronized int upNextSize() { return UP_NEXT.length(); }

    private void checkVideoStall() {
        if(player==null || !player.isPlaying() || player.getPlaybackState()!=Player.STATE_READY)return;
        // Only when a video track is on screen and frames were flowing before.
        if(!framesSeen || player.getSurfaceSize().getWidth()<=0)return;
        if(!player.getCurrentTracks().isTypeSelected(C.TRACK_TYPE_VIDEO))return;
        long now=SystemClock.elapsedRealtime();
        if(now-lastFrameElapsed<3000 || now-lastRecovery<8000 || recoveries>=3)return;
        lastRecovery=now;
        lastFrameElapsed=now;
        recoveries++;
        MediaItem item=player.getCurrentMediaItem();
        stallVideoId=item==null||item.mediaId==null?"":item.mediaId;
        stallCount++;
        if(player.isCurrentMediaItemLive()) player.seekToDefaultPosition();
        else player.seekTo(player.getCurrentPosition());
    }

    private static boolean notEmpty(String value) {
        return value!=null && !value.isEmpty();
    }

    private MediaSource build(MediaItem item,String url,String manifest,boolean hls)
            throws IOException {
        return buildSource(this,item,url,manifest,hls);
    }

    /** Also used by the Shorts player, which has its own ExoPlayer. */
    static MediaSource buildSource(android.content.Context context,MediaItem item,String url,
                                   String manifest,boolean hls) throws IOException {
        if(hls) {
            return new HlsMediaSource.Factory(new DefaultHttpDataSource.Factory()
                .setUserAgent(YoutubeDataSource.USER_AGENT)
                .setAllowCrossProtocolRedirects(true)).createMediaSource(item);
        }
        if(notEmpty(manifest)) {
            DashManifest parsed=new DashManifestParser().parse(Uri.parse(url),
                new ByteArrayInputStream(manifest.getBytes(StandardCharsets.UTF_8)));
            return new DashMediaSource.Factory(
                new DefaultDashChunkSource.Factory(new YoutubeDataSource.Factory(true)),null)
                .createMediaSource(parsed,item);
        }
        String host=Uri.parse(url).getHost();
        DataSource.Factory data=host!=null && host.endsWith(".googlevideo.com")
            ? new YoutubeDataSource.Factory(false)
            : new DefaultDataSource.Factory(context,new DefaultHttpDataSource.Factory()
                .setUserAgent(YoutubeDataSource.USER_AGENT));
        return new ProgressiveMediaSource.Factory(data).createMediaSource(item);
    }

    /**
     * Pause playback after a real elapsed-time interval, including when the
     * Activity goes to PiP or the screen is locked. One active timer per player.
     * Elapsed realtime is monotonic and unaffected by wall-clock changes.
     */
    static boolean setSleepTimer(int minutes) {
        PlaybackService service=running.get();
        if(service==null || service.player==null || minutes<1 || minutes>240)
            return false;
        service.cancelSleepTimerInternal();
        service.sleepDeadlineElapsed=SystemClock.elapsedRealtime()+minutes*60_000L;
        service.sleepPauseAction=()->{
            service.sleepPauseAction=null;
            service.sleepDeadlineElapsed=0;
            if(service.player!=null) service.player.pause();
        };
        service.sleepHandler.postDelayed(service.sleepPauseAction,minutes*60_000L);
        return true;
    }

    static long sleepTimerRemainingMillis() {
        PlaybackService service=running.get();
        if(service==null)return 0;
        return Math.max(0,service.sleepDeadlineElapsed-SystemClock.elapsedRealtime());
    }

    static void cancelSleepTimer() {
        PlaybackService service=running.get();
        if(service!=null) service.cancelSleepTimerInternal();
    }

    private void cancelSleepTimerInternal() {
        if(sleepPauseAction!=null) sleepHandler.removeCallbacks(sleepPauseAction);
        sleepPauseAction=null;
        sleepDeadlineElapsed=0;
    }


    private void savePlaybackPosition() {
        if(player==null || player.getPlaybackState()==Player.STATE_ENDED
            || player.isCurrentMediaItemLive())return;
        androidx.media3.common.MediaItem item=player.getCurrentMediaItem();
        if(item==null || item.mediaId==null ||
            !item.mediaId.matches("[A-Za-z0-9_-]{11}"))return;
        long positionMs=Math.max(0,player.getCurrentPosition());
        if(positionMs<3000)return;
        long durationMs=player.getDuration();
        if(durationMs<=0) durationMs=0;
        JSONObject details=new JSONObject();
        try {
            details.put("videoId",item.mediaId);
            MediaMetadata meta=item.mediaMetadata;
            details.put("title",meta.title==null?"Video":meta.title.toString());
            details.put("author",meta.artist==null?"":meta.artist.toString());
        }catch(Exception ignored){}
        Store.saveProgress(this,details,positionMs,durationMs);
    }

    @Override public void onTaskRemoved(android.content.Intent rootIntent) {
        savePlaybackPosition();
        super.onTaskRemoved(rootIntent);
    }

    @Override public void onDestroy() {
        progressHandler.removeCallbacks(progressSaver);
        stallHandler.removeCallbacks(stallWatch);
        stallHandler.removeCallbacks(segmentWatch);
        savePlaybackPosition();
        cancelSleepTimerInternal();
        running.clear();
        if(session!=null) {
            session.getPlayer().release();
            session.release();
            session=null;
        }
        super.onDestroy();
    }
}
