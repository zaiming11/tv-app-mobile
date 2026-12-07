package cn.localvideo.mobile;

import android.content.Context;
import android.app.ActivityManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.view.*;
import android.widget.FrameLayout;
import androidx.media3.common.*;
import androidx.media3.exoplayer.*;
import androidx.media3.exoplayer.offline.DownloadRequest;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import java.util.Map;

/** Media3 for online point playback; keep the existing native path for live and local files. */
@androidx.media3.common.util.UnstableApi
final class PlaybackVideo extends FrameLayout {
    interface Events {void prepared();void completed();void error();void buffering(boolean loading);}
    private final EpisodeCache cache;
    private final Events events;
    private PlaybackOptions.NativeVideo nativeVideo;
    private boolean fill;
    private SurfaceView surface;
    private ExoPlayer exo;
    private boolean notified,offline,buffering;
    private VideoSize videoSize=VideoSize.UNKNOWN;
    PlaybackVideo(Context context,EpisodeCache cache,Events events){super(context);this.cache=cache;this.events=events;}
    void setVideoURI(Uri uri,Map<String,String> headers,String cacheKey){
        stopPlayback();DownloadRequest stored=cache.completed(cacheKey);
        if(!EpisodeCache.validKey(cacheKey)||!EpisodeCache.remote(uri)){nativeSource(uri,headers);return;}
        offline=stored!=null;
        surface=new SurfaceView(getContext());surface.setFocusable(false);addView(surface,new LayoutParams(-1,-1,Gravity.CENTER));
        ActivityManager manager=(ActivityManager)getContext().getSystemService(Context.ACTIVITY_SERVICE);
        int memory=Math.max(24,Math.min(96,manager.getMemoryClass()/3));
        DefaultLoadControl load=new DefaultLoadControl.Builder().setBufferDurationsMs(120_000,300_000,2_000,4_000)
            .setTargetBufferBytes(memory*1024*1024).setPrioritizeTimeOverSizeThresholds(false).build();
        exo=new ExoPlayer.Builder(getContext()).setLoadControl(load)
            .setMediaSourceFactory(new DefaultMediaSourceFactory(cache.streaming(cacheKey,headers,offline))).build();
        exo.setAudioAttributes(AudioAttributes.DEFAULT,true);exo.setVideoSurfaceView(surface);ExoPlayer player=exo;
        exo.addListener(new Player.Listener(){
            @Override public void onVideoSizeChanged(VideoSize size){if(exo==player){videoSize=size;requestLayout();}}
            @Override public void onPlaybackStateChanged(int state){
                if(exo!=player)return;
                if(state==Player.STATE_READY&&!notified){notified=true;events.prepared();}
                if(exo!=player)return;
                if(state==Player.STATE_ENDED)events.completed();
                else if(notified){buffering=state==Player.STATE_BUFFERING;events.buffering(buffering);}
            }
            @Override public void onPlayerError(PlaybackException error){
                if(exo!=player)return;
                if(!offline&&!notified&&error.errorCode==PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED){stopPlayback();nativeSource(uri,headers);}
                else events.error();
            }
        });
        MediaItem item=stored==null?MediaItem.fromUri(uri):stored.toMediaItem();exo.setMediaItem(item);exo.prepare();
    }
    private void nativeSource(Uri uri,Map<String,String> headers){
        nativeVideo=new PlaybackOptions.NativeVideo(getContext());nativeVideo.fill(fill);nativeVideo.setFocusable(false);addView(nativeVideo,new LayoutParams(-1,-1,Gravity.CENTER));
        PlaybackOptions.NativeVideo player=nativeVideo;
        player.setOnPreparedListener(mp->{if(nativeVideo==player)events.prepared();});
        player.setOnCompletionListener(mp->{if(nativeVideo==player)events.completed();});
        player.setOnInfoListener((mp,what,extra)->{
            if(nativeVideo!=player)return false;
            if(what==MediaPlayer.MEDIA_INFO_BUFFERING_START||what==MediaPlayer.MEDIA_INFO_BUFFERING_END){buffering=what==MediaPlayer.MEDIA_INFO_BUFFERING_START;events.buffering(buffering);}
            return false;
        });
        player.setOnErrorListener((mp,what,extra)->{if(nativeVideo==player)events.error();return true;});
        player.setVideoURI(uri,headers);
    }
    @Override protected void onMeasure(int widthSpec,int heightSpec){
        super.onMeasure(widthSpec,heightSpec);
        if(surface==null||fill||videoSize.width<=0||videoSize.height<=0)return;
        // Measure the surface from this layout pass, not the last orientation's surface bounds.
        float ratio=videoSize.width*videoSize.pixelWidthHeightRatio/videoSize.height;
        if(!(ratio>0)||!Float.isFinite(ratio))return;
        int viewportWidth=getMeasuredWidth(),viewportHeight=getMeasuredHeight();
        if(viewportWidth<=0||viewportHeight<=0)return;
        int width=Math.min(viewportWidth,Math.round(viewportHeight*ratio));
        int height=Math.min(viewportHeight,Math.round(viewportWidth/ratio));
        surface.measure(MeasureSpec.makeMeasureSpec(width,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(height,MeasureSpec.EXACTLY));
    }
    void fill(boolean next){
        if(fill==next)return;
        fill=next;if(nativeVideo!=null)nativeVideo.fill(fill);requestLayout();
    }
    boolean rate(float speed){
        if(exo!=null){exo.setPlaybackSpeed(speed);return true;}
        return nativeVideo!=null&&nativeVideo.rate(speed);
    }
    void stopPlayback(){
        if(exo!=null){ExoPlayer old=exo;exo=null;old.release();}
        if(nativeVideo!=null){PlaybackOptions.NativeVideo old=nativeVideo;nativeVideo=null;old.stopPlayback();}
        removeAllViews();surface=null;notified=false;offline=false;buffering=false;videoSize=VideoSize.UNKNOWN;
    }
    boolean isBuffering(){return buffering;}
    boolean isOffline(){return offline;}
    boolean isCacheable(){return exo!=null&&notified&&!exo.isCurrentMediaItemLive()&&getDuration()>0;}
    int getDuration(){return exo!=null?millis(exo.getDuration()):nativeVideo==null?0:Math.max(0,nativeVideo.getDuration());}
    int getCurrentPosition(){return exo!=null?millis(exo.getCurrentPosition()):nativeVideo==null?0:nativeVideo.getCurrentPosition();}
    int getBufferedPosition(){return exo!=null?millis(exo.getBufferedPosition()):nativeVideo==null?0:(int)(getDuration()*(long)nativeVideo.getBufferPercentage()/100);}
    boolean isPlaying(){return exo!=null?exo.isPlaying():nativeVideo!=null&&nativeVideo.isPlaying();}
    boolean canSeekBackward(){return exo!=null?exo.isCurrentMediaItemSeekable():nativeVideo!=null&&nativeVideo.canSeekBackward();}
    boolean canSeekForward(){return exo!=null?exo.isCurrentMediaItemSeekable():nativeVideo!=null&&nativeVideo.canSeekForward();}
    void seekTo(int position){if(exo!=null)exo.seekTo(position);else if(nativeVideo!=null)nativeVideo.seekTo(position);}
    void start(){if(exo!=null)exo.play();else if(nativeVideo!=null)nativeVideo.start();}
    void pause(){if(exo!=null)exo.pause();else if(nativeVideo!=null)nativeVideo.pause();}
    private static int millis(long value){return (int)Math.max(0,Math.min(Integer.MAX_VALUE,value));}
}
