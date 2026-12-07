package cn.localvideo.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.content.pm.ActivityInfo;
import android.os.Build;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import org.json.JSONObject;
import java.util.*;
import java.util.concurrent.*;
import android.os.Handler;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.View;
import android.view.WindowManager;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.*;
import static cn.localvideo.mobile.Ui.*;
import static cn.localvideo.mobile.PlayerGlyph.Type.*;

/** The same video surface stays attached while switching window and fullscreen modes. */
public final class PlayerActivity extends Activity {
    private PlaybackVideo video;
    private EpisodeCache mediaCache;
    private EpisodeCache.Task cacheTask;
    private ImageView cacheButton;
    private TextView cacheProgress;
    private boolean cached; private LinearLayout panel; private TextView title,status,clock,total,center,toolbarTitle;
    private enum Display { NORMAL, PORTRAIT, LANDSCAPE }
    private Display display=Display.NORMAL;
    private FrameLayout root,frame,lockLayer;
    private LinearLayout toolbar,details;
    private ImageView portraitFull,landscapeFull,lock;private TextView unlock;
    private PlaybackOptions.TapArea tapArea;
    private PlaybackOptions.Status fullscreenStatus;
    private LinearLayout viewingTools;
    private TextView speedButton,fillButton;
    private float playbackRate=1f;
    private boolean fillScreen;
    private boolean locked;
    private AlertDialog.Builder pendingDialog;
    private final Runnable hideUnlock=()->{if(unlock!=null)unlock.setVisibility(View.GONE);};
    private SeekBar touchProgress; private LinearLayout touchControls;
    private ImageView touchToggle,touchBackwards,touchForwards;
    private TextView swipeHint;
    private VodSwipe vodSwipe;
    private VodSwipe.Kind swipeKind=VodSwipe.Kind.PENDING;
    private boolean swipeSeeking;
    private int swipeStart,swipeTarget,volumeMin,volumeMax;
    private float swipeLevel;
    private final Runnable hideSwipeHint=()->{if(swipeHint!=null)swipeHint.setVisibility(View.GONE);};
    private boolean dragging; private final Handler handler=new Handler(); private History history;
    private String uri,name,key,source; private boolean live; private Map<String,String> headers; private int offset,duration; private boolean ready,active,wantPlay=true,terminal,seekPending;
    private TvEpisodeQueue episodeQueue;
    private EpisodePicker episodePicker;
    private LinearLayout episodeControls;
    private TextView previousEpisode,chooseEpisode,nextEpisode,episodeHint,lineButton;
    private int episodeIndex,episodeRequest;
    private BitSet triedVod=new BitSet();
    private ExecutorService episodeResolver;
    private Future<?> resolvingEpisode;
    private boolean failedDuringSwitch;
    private final Runnable hideEpisodeHint=()->{if(episodeHint!=null)episodeHint.setVisibility(View.GONE);};
    private TvLive.Queue liveQueue;private int liveIndex,liveLine,lineTries,tuneGeneration;
    private ExecutorService tuner;private Future<?> tuning;
    private LiveOverlay liveOverlay;private TextView numberBadge;
    private SharedPreferences livePrefs;
    private boolean reverseChannel,crossGroup;private int liveTimeout;
    private static final int[] TIMEOUTS={5,10,12,15,20,30};
    private final ArrayList<String> groupNames=new ArrayList<>();
    private final ArrayList<ArrayList<Integer>> groupIndices=new ArrayList<>();
    private final ArrayList<ArrayList<String>> groupLabels=new ArrayList<>();
    private final ArrayList<Integer> channelGroups=new ArrayList<>(),channelRows=new ArrayList<>();
    private String digits="";
    private final Runnable tuneNumber=()->commitChannelNumber();
    private int drawnSecond=-1,drawnProgress=-1;
    private long hideAt,lastWrite,seekAt,preparedAt; private AlertDialog dialog;
    private final Runnable bufferTimeout=()->{if(active&&ready&&wantPlay&&!terminal&&video.isBuffering())problem();};
    private final Runnable timeout=()->{if(active&&!ready&&!terminal)problem();};
    private final Runnable tick=new Runnable(){public void run(){if(!active||terminal)return;
        if(ready){if(!dragging&&!swipeSeeking)renderPosition(position());if(!locked&&!pickerOpen()&&(dialog==null||!dialog.isShowing())&&!dragging&&!swipeSeeking&&wantPlay&&video.isPlaying()&&SystemClock.uptimeMillis()>hideAt)setControlsVisible(false);
            if(video.isPlaying()&&SystemClock.uptimeMillis()-lastWrite>5000)save();}
        handler.postDelayed(this,500);
    }};
    @Override public void onCreate(Bundle state){super.onCreate(state);setVolumeControlStream(AudioManager.STREAM_MUSIC);
        uri=state==null?getIntent().getStringExtra("uri"):state.getString("uri");
        name=state==null?getIntent().getStringExtra("name"):state.getString("name");
        source=state==null?getIntent().getStringExtra("source"):state.getString("source");if(uri==null){finish();return;}
        key=state==null?getIntent().getStringExtra("key"):state.getString("key");boolean online=key!=null;if(!online)key=uri;
        live=getIntent().getBooleanExtra("live",false);
        String raw=state==null?getIntent().getStringExtra("headers"):state.getString("headers");readHeaders(raw);
        if(!live){
            episodeQueue=TvEpisodeQueue.get(getIntent().getLongExtra(TvEpisodeQueue.EXTRA_QUEUE,0));
            episodeIndex=state==null?getIntent().getIntExtra(TvEpisodeQueue.EXTRA_INDEX,0):state.getInt(TvEpisodeQueue.EXTRA_INDEX);
            if(episodeQueue!=null&&!episodeQueue.has(episodeIndex))episodeQueue=null;
            byte[] tried=state==null?getIntent().getByteArrayExtra(TvEpisodeQueue.EXTRA_TRIED):state.getByteArray(TvEpisodeQueue.EXTRA_TRIED);
            if(tried!=null)triedVod=BitSet.valueOf(tried);if(episodeQueue!=null)triedVod.set(episodeQueue.lineIndex);
        }
        if(live){
            liveQueue=TvLive.queue(getIntent().getLongExtra("liveQueue",0));
            if(liveQueue!=null){
                liveIndex=state!=null?state.getInt("liveIndex"):getIntent().getIntExtra("liveIndex",0);
                liveLine=state!=null?state.getInt("liveLine"):0;
                livePrefs=getSharedPreferences(TvBoxActivity.TV_PREFS,0);
                reverseChannel=livePrefs.getBoolean("liveReverseChannel",false);crossGroup=livePrefs.getBoolean("liveCrossGroup",true);
                liveTimeout=livePrefs.getInt("liveConnectSeconds",12);
                if(liveTimeout<5||liveTimeout>30)liveTimeout=12;
                collectGroups();applyChannel();tuner=Executors.newSingleThreadExecutor();
            }
        }
        history=new History(this,online);History.Entry e=live?null:history.get(key);offset=state!=null?state.getInt("offset"):e==null?0:e.position;wantPlay=state==null||state.getBoolean("play");
        if(state!=null){playbackRate=state.getFloat("rate",1f);fillScreen=state.getBoolean("fill");display=Display.values()[state.getInt("display",0)];locked=display!=Display.NORMAL&&state.getBoolean("locked");
            if(display==Display.LANDSCAPE)setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        }
        FrameLayout viewport=new FrameLayout(this);viewport.setBackgroundColor(BG);setContentView(viewport);
        root=new FrameLayout(this);frame=new FrameLayout(this);root.addView(frame);
        mediaCache=EpisodeCache.get(this);
        video=new PlaybackVideo(this,mediaCache,new PlaybackVideo.Events(){
            @Override public void prepared(){videoPrepared();}
            @Override public void completed(){videoCompleted();}
            @Override public void error(){if(active&&!terminal)problem();}
            @Override public void buffering(boolean loading){videoBuffering(loading);}
        });
        video.setFocusable(false);video.setBackgroundColor(Color.BLACK);viewport.addView(video);
        // Keep controls outside the cutout, without shifting the video away from the screen center.
        viewport.addView(root,new FrameLayout.LayoutParams(-1,-1));
        root.setOnApplyWindowInsetsListener((v,insets)->{
            DisplayCutout cutout=display==Display.NORMAL?null:insets.getDisplayCutout();
            if(cutout==null)v.setPadding(0,0,0,0);
            else v.setPadding(cutout.getSafeInsetLeft(),cutout.getSafeInsetTop(),cutout.getSafeInsetRight(),cutout.getSafeInsetBottom());
            return insets;
        });
        tapArea=new PlaybackOptions.TapArea(this);tapArea.setContentDescription(liveQueue!=null?"显示播放控制；上下滑动换台":"显示播放控制；左侧滑动调亮度，右侧滑动调音量，横向滑动调进度");
        tapArea.setOnClickListener(v->tapVideo());
        if(liveQueue!=null)bindLiveSwipe(tapArea);
        tapArea.setFocusable(false);frame.addView(tapArea,new FrameLayout.LayoutParams(-1,-1));
        center=text(this,"正在打开影片…",14,INK,true);center.setGravity(Gravity.CENTER);center.setBackground(shape(this,0xbd000000,0));pad(center,12,8);
        frame.addView(center,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));
        panel=new LinearLayout(this);panel.setOrientation(1);pad(panel,8,0);panel.setPadding(dp(this,8),0,dp(this,8),dp(this,4));
        panel.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0x08000000,0x90000000,0xe9000000}));
        panel.setAccessibilityPaneTitle("播放控制");frame.addView(panel,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
        viewingTools=new LinearLayout(this);viewingTools.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        panel.addView(viewingTools,-1,dp(this,48));
        if(!live)speedButton=viewingButton(this::chooseSpeed);
        fillButton=viewingButton(()->{fillScreen=!fillScreen;video.fill(fillScreen);syncViewingTools();reveal();});
        LinearLayout timeline=new LinearLayout(this);timeline.setGravity(Gravity.CENTER_VERTICAL);timeline.setPadding(dp(this,8),0,dp(this,8),0);
        if(!live)panel.addView(timeline,-1,dp(this,48));
        clock=text(this,"0:00",12,INK,true);timeline.addView(clock,-2,-1);
        touchProgress=new SeekBar(this);touchProgress.setFocusable(true);touchProgress.setContentDescription("播放进度");
        timeline.addView(touchProgress,new LinearLayout.LayoutParams(0,-1,1));
        total=text(this,"–:––",12,INK,false);timeline.addView(total,-2,-1);
        ColorStateList gold=ColorStateList.valueOf(GOLD);touchProgress.setProgressTintList(gold);touchProgress.setThumbTintList(gold);
        touchProgress.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar s){dragging=true;reveal();}
            public void onProgressChanged(SeekBar s,int p,boolean user){if(user&&dragging)showClock(p);}
            public void onStopTrackingTouch(SeekBar s){dragging=false;if(canSeek())seek(s.getProgress());reveal();}
        });
        touchControls=new LinearLayout(this);touchControls.setGravity(Gravity.CENTER_VERTICAL);panel.addView(touchControls,-1,dp(this,48));
        touchToggle=control(liveQueue==null?PAUSE:CHANNELS,liveQueue==null?"暂停":"频道列表",()->{if(liveQueue!=null)toggleChannels();else if(ready&&!terminal)playback(!wantPlay);});
        if(!live){touchBackwards=control(REWIND,"快退 10 秒",()->skip(-10000));touchForwards=control(FORWARD,"快进 10 秒",()->skip(10000));}
        else if(liveQueue!=null){control(PREVIOUS,"上一台",()->changeChannel(-1));control(NEXT,"下一台",()->changeChannel(1));}
        touchControls.addView(new View(this),new LinearLayout.LayoutParams(0,1,1));
        lock=control(LOCK,"锁定屏幕",this::lockControls);
        portraitFull=control(PORTRAIT_FULL,"竖屏全屏",()->toggleDisplay(Display.PORTRAIT));
        landscapeFull=control(LANDSCAPE_FULL,"横屏全屏",()->toggleDisplay(Display.LANDSCAPE));
        toolbar=new LinearLayout(this);toolbar.setGravity(Gravity.CENTER_VERTICAL);pad(toolbar,8,0);root.addView(toolbar,new FrameLayout.LayoutParams(-1,dp(this,56),Gravity.TOP));
        toolbar.addView(MobileNav.back(this,this::onBackPressed),dp(this,48),dp(this,48));
        toolbarTitle=text(this,"",18,INK,true);toolbarTitle.setSingleLine();toolbarTitle.setEllipsize(TextUtils.TruncateAt.END);pad(toolbarTitle,8,0);
        toolbar.addView(toolbarTitle,new LinearLayout.LayoutParams(0,-1,1));
        toolbarTitle.setOnClickListener(v->{if(display!=Display.NORMAL&&!locked)fullscreenStatus.show();});
        if(liveQueue!=null){
            ImageView liveSettings=new ImageView(this);liveSettings.setScaleType(ImageView.ScaleType.CENTER);liveSettings.setFocusable(true);
            PlayerGlyph.apply(liveSettings,SETTINGS,"直播设置");liveSettings.setBackground(tap(this,0x00000000,0));
            liveSettings.setOnClickListener(v->toggleLiveOptions());toolbar.addView(liveSettings,dp(this,48),dp(this,48));
        }
        fullscreenStatus=new PlaybackOptions.Status(this,root,handler,57);
        details=new LinearLayout(this);details.setOrientation(LinearLayout.VERTICAL);pad(details,16,16);root.addView(details);
        title=text(this,name,20,INK,true);title.setMaxLines(2);title.setEllipsize(TextUtils.TruncateAt.END);details.addView(title,-1,-2);
        status=text(this,"正在读取",14,MUTED,false);status.setMaxLines(2);status.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams statusSize=new LinearLayout.LayoutParams(-1,-2);statusSize.topMargin=dp(this,7);details.addView(status,statusSize);
        if(!live){
            swipeHint=text(this,"",20,INK,true);swipeHint.setGravity(Gravity.CENTER);
            pad(swipeHint,16,9);swipeHint.setBackground(shape(this,0xf017242d,8));swipeHint.setVisibility(View.GONE);
            swipeHint.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            FrameLayout.LayoutParams hintFrame=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL);
            hintFrame.topMargin=dp(this,24);frame.addView(swipeHint,hintFrame);
            bindVodSwipe(tapArea);
        }
        if(liveQueue!=null){
            numberBadge=text(this,"",30,GOLD,true);pad(numberBadge,19,10);numberBadge.setBackground(shape(this,0xed101a22,0));
            numberBadge.setVisibility(View.GONE);FrameLayout.LayoutParams digitFrame=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.RIGHT);
            digitFrame.setMargins(0,dp(this,24),dp(this,30),0);frame.addView(numberBadge,digitFrame);
            liveOverlay=new LiveOverlay(this);root.addView(liveOverlay,new FrameLayout.LayoutParams(-1,-1));
        }
        if(!live&&online&&EpisodeCache.validKey(key)&&EpisodeCache.remote(Uri.parse(uri))){
            cacheProgress=text(this,"",12,MUTED,true);cacheProgress.setVisibility(View.GONE);toolbar.addView(cacheProgress,-2,-1);
            cacheButton=new ImageView(this);cacheButton.setScaleType(ImageView.ScaleType.CENTER);cacheButton.setFocusable(true);
            cacheButton.setBackground(tap(this,0x00000000,0));cacheButton.setOnClickListener(v->toggleCache());toolbar.addView(cacheButton,dp(this,48),dp(this,48));
            cached=mediaCache.completed(key)!=null;refreshCacheButton();
        }
        if(cacheButton!=null||episodeQueue!=null){
            episodeHint=text(this,"",14,INK,true);episodeHint.setGravity(Gravity.CENTER);episodeHint.setMaxLines(3);
            pad(episodeHint,12,7);episodeHint.setBackground(shape(this,0xe01c2a34,0));episodeHint.setVisibility(View.GONE);
            episodeHint.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            FrameLayout.LayoutParams hintSize=new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER);
            hintSize.setMargins(dp(this,16),0,dp(this,16),0);frame.addView(episodeHint,hintSize);
        }
        if(episodeQueue!=null&&(episodeQueue.size()>1||episodeQueue.lineCount()>1)){
            if(episodeQueue.lineCount()>1){
                lineButton=button(this,"线路");lineButton.setOnClickListener(v->openLinePicker());toolbar.addView(lineButton,-2,-2);
            }
            episodeControls=new LinearLayout(this);
            previousEpisode=episodeButton("上一集",()->switchEpisode(episodeIndex-1));
            chooseEpisode=episodeButton("选集",this::openEpisodePicker);
            nextEpisode=episodeButton("下一集",()->switchEpisode(episodeIndex+1));
            episodePicker=new EpisodePicker(this,this::closeEpisodePicker);
            root.addView(episodePicker,new FrameLayout.LayoutParams(-1,-1));
        }
        lockLayer=new FrameLayout(this);lockLayer.setVisibility(View.GONE);lockLayer.setFocusable(true);
        lockLayer.setContentDescription("播放控件已锁定。点按显示解锁按钮。");lockLayer.setOnClickListener(v->showUnlock());
        root.addView(lockLayer,new FrameLayout.LayoutParams(-1,-1));
        unlock=button(this,"解锁屏幕");unlock.setGravity(Gravity.CENTER);unlock.setCompoundDrawablesRelativeWithIntrinsicBounds(new PlayerGlyph(this,UNLOCK),null,null,null);unlock.setCompoundDrawablePadding(dp(this,8));unlock.setOnClickListener(v->unlockControls());
        FrameLayout.LayoutParams unlockSize=new FrameLayout.LayoutParams(-2,dp(this,48),Gravity.START|Gravity.BOTTOM);
        unlockSize.setMargins(dp(this,16),0,dp(this,16),dp(this,24));lockLayer.addView(unlock,unlockSize);
        root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{if(display==Display.NORMAL&&r-l!=or-ol)layoutPlayer();});
        layoutPlayer();updateDisplayControls();
        syncControls();
    }
    private void videoPrepared(){
        if(!active||terminal)return;
        handler.removeCallbacks(timeout);ready=true;preparedAt=SystemClock.uptimeMillis();
        if(liveQueue!=null)getSharedPreferences(TvBoxActivity.TV_PREFS,0).edit().putString(TvBoxActivity.LAST_LIVE,liveQueue.channels.get(liveIndex).key).apply();
        duration=video.getDuration();touchProgress.setMax(Math.max(1,duration));
        if(offset>0&&duration>0)seek(Math.min(offset,duration-1));if(wantPlay)startAtRate();update();reveal();
    }
    private void videoBuffering(boolean loading){
        handler.removeCallbacks(bufferTimeout);
        if(!ready||!wantPlay||terminal)return;
        if(loading)handler.postDelayed(bufferTimeout,liveQueue==null?25000:liveTimeout*1000L);
        if(!locked){center.setText("正在缓冲…");center.setVisibility(loading?View.VISIBLE:View.GONE);}
    }
    private void videoCompleted(){
        if(!active||!ready||terminal)return;if(liveQueue!=null){problem();return;}
        clearVodSwipe();terminal=true;ready=false;syncControls();if(!live)history.save(key,name,0,duration,true);offset=0;handler.removeCallbacks(tick);screen(false);center.setVisibility(View.GONE);
        if(resolvingEpisode!=null)return;
        AlertDialog.Builder end=new AlertDialog.Builder(this).setTitle(live?"频道已停止播放":"影片已播完").setMessage(name).setOnCancelListener(d->finish());
        if(episodeQueue!=null&&episodeQueue.has(episodeIndex+1))end.setPositiveButton("下一集",(d,w)->switchEpisode(episodeIndex+1)).setNegativeButton("继续选集",(d,w)->openEpisodePicker());
        else{
            end.setPositiveButton("返回选片",(d,w)->finish()).setNegativeButton(live?"重新打开":"再看一次",(d,w)->load(true));
            if(episodePicker!=null)end.setNeutralButton("选集",(d,w)->openEpisodePicker());
        }
        playerDialog(end);
    }
    private void refreshCacheButton(){
        if(cacheButton==null)return;
        boolean loading=cacheTask!=null;
        PlayerGlyph.apply(cacheButton,cached?DOWNLOADED:DOWNLOAD,cached?"本集已缓存":loading?"缓存进度或取消":"缓存本集",cached);
        cacheProgress.setVisibility(loading?View.VISIBLE:View.GONE);
        enable(cacheButton,cached||loading||ready&&video.isCacheable());
    }
    private void toggleCache(){
        if(locked)return;
        if(cacheTask!=null){
            new AlertDialog.Builder(this).setTitle("正在缓存本集").setMessage(cacheProgress.getText()).setNegativeButton("继续缓存",null)
                .setPositiveButton("取消缓存",(d,w)->{cancelCache();episodeNotice("已取消缓存。",true);}).show();return;
        }
        if(cached){
            new AlertDialog.Builder(this).setTitle("本集已缓存").setMessage(video.isOffline()?"删除会结束本次离线播放。":"删除后，本集下次需要联网播放。")
                .setNegativeButton("保留",null).setPositiveButton("删除缓存",(d,w)->{
                    boolean offline=video.isOffline();if(offline&&ready)save();
                    if(offline){ready=false;video.stopPlayback();finish();}
                    String selected=key;mediaCache.remove(selected,()->{if(!isFinishing()&&selected.equals(key)){cached=mediaCache.completed(selected)!=null;refreshCacheButton();}});
                }).show();return;
        }
        if(!ready||!video.isCacheable())return;
        final String selected=key;
        try{
            cacheTask=mediaCache.start(selected,Uri.parse(uri),headers,new EpisodeCache.Listener(){
                @Override public void progress(long bytes,float percent){if(cacheTask!=null&&selected.equals(key))cacheProgress.setText(percent>=0?String.format(Locale.ROOT,"%d%%",(int)percent):String.format(Locale.ROOT,"%.1f MB",bytes/(1024.0*1024.0)));}
                @Override public void finished(boolean success,String message){
                    if(!active||!selected.equals(key))return;
                    cacheTask=null;cached=success||mediaCache.completed(selected)!=null;refreshCacheButton();
                    if(success&&ready)save();if(message!=null)episodeNotice(message,true);
                }
            });
            cacheProgress.setText("0%");refreshCacheButton();
            episodeNotice(EpisodeCache.allowsMobileData(this)?"开始缓存，已允许使用移动数据。":"开始缓存，仅使用 Wi‑Fi。",true);
        }catch(java.io.IOException e){episodeNotice(e.getMessage(),true);}
    }
    private void cancelCache(){if(cacheTask!=null){cacheTask.cancel();cacheTask=null;refreshCacheButton();}}
    private void changeDisplay(Display target){
        if(locked||target==display)return;
        closeEpisodePicker();clearVodSwipe();clearChannelNumber();if(liveOverlay!=null)liveOverlay.close();
        display=target;fullscreenStatus.clear();
        // Normal mode lets the window handle insets; a consumed inset may never reach root.
        if(target==Display.NORMAL)root.setPadding(0,0,0,0);
        int orientation=display==Display.LANDSCAPE?ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE:ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
        if(getRequestedOrientation()!=orientation)setRequestedOrientation(orientation);
        applySystemBars();layoutPlayer();updateDisplayControls();reveal();
    }
    private void applySystemBars(){
        boolean full=display!=Display.NORMAL;
        WindowManager.LayoutParams attrs=getWindow().getAttributes();
        int cutoutMode=full?WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES:WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT;
        if(attrs.layoutInDisplayCutoutMode!=cutoutMode){attrs.layoutInDisplayCutoutMode=cutoutMode;getWindow().setAttributes(attrs);}
        if(Build.VERSION.SDK_INT>=30){
            getWindow().setDecorFitsSystemWindows(!full);
            WindowInsetsController controller=getWindow().getInsetsController();
            if(controller!=null){
                if(full){controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);controller.hide(WindowInsets.Type.systemBars());}
                else controller.show(WindowInsets.Type.systemBars());
            }
        }else getWindow().getDecorView().setSystemUiVisibility(full?View.SYSTEM_UI_FLAG_LAYOUT_STABLE|View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY:0);
        root.requestApplyInsets();
    }
    private void layoutPlayer(){
        boolean normal=display==Display.NORMAL;int top=dp(this,56);
        int width=root.getWidth()>0?root.getWidth():getResources().getDisplayMetrics().widthPixels;
        int videoHeight=width*9/16;
        FrameLayout.LayoutParams image=new FrameLayout.LayoutParams(-1,normal?videoHeight:-1,Gravity.TOP);
        FrameLayout.LayoutParams notes=new FrameLayout.LayoutParams(-1,-2,Gravity.TOP);
        if(normal){image.topMargin=top;notes.topMargin=top+videoHeight;}
        video.fill(!normal&&fillScreen);syncViewingTools();
        video.setLayoutParams(image);frame.setLayoutParams(new FrameLayout.LayoutParams(image));details.setLayoutParams(notes);details.setVisibility(normal?View.VISIBLE:View.GONE);
        placeEpisodeControls(normal);
        toolbar.setBackgroundColor(normal?BG:0x96000000);toolbarTitle.setClickable(!normal);updateTitle();
        setControlsVisible(panel.getVisibility()==View.VISIBLE);
    }
    private void updateTitle(){
        title.setText(name);toolbarTitle.setText(display==Display.NORMAL?(live?"电视直播":"播放"):name);
    }
    private void toggleDisplay(Display target){changeDisplay(display==target?Display.NORMAL:target);}
    private void setControlsVisible(boolean visible){
        panel.setVisibility(visible&&!locked?View.VISIBLE:View.GONE);
        toolbar.setVisibility(!locked&&(display==Display.NORMAL||visible)?View.VISIBLE:View.GONE);
    }
    private void updateDisplayControls(){
        boolean full=display!=Display.NORMAL;
        lock.setVisibility(full?View.VISIBLE:View.GONE);
        PlayerGlyph.apply(portraitFull,PORTRAIT_FULL,display==Display.PORTRAIT?"退出竖屏全屏":"竖屏全屏",display==Display.PORTRAIT);
        PlayerGlyph.apply(landscapeFull,LANDSCAPE_FULL,display==Display.LANDSCAPE?"退出横屏全屏":"横屏全屏",display==Display.LANDSCAPE);
        lockLayer.setVisibility(locked?View.VISIBLE:View.GONE);unlock.setVisibility(View.GONE);
        setPlaybackAccessibility(!locked&&!pickerOpen());
        if(locked)setControlsVisible(false);
    }
    private void lockControls(){
        if(display==Display.NORMAL||locked)return;
        closeEpisodePicker();clearVodSwipe();clearChannelNumber();if(liveOverlay!=null)liveOverlay.close();
        handler.removeCallbacks(hideEpisodeHint);hideEpisodeHint.run();
        fullscreenStatus.clear();locked=true;updateDisplayControls();showUnlock();
    }
    private void showUnlock(){
        if(!locked)return;unlock.setVisibility(View.VISIBLE);handler.removeCallbacks(hideUnlock);
        handler.postDelayed(hideUnlock,4500);
    }
    private void unlockControls(){
        if(!locked)return;locked=false;handler.removeCallbacks(hideUnlock);updateDisplayControls();reveal();
        if(pendingDialog!=null){dialog=pendingDialog.show();pendingDialog=null;}
    }
    private void playerDialog(AlertDialog.Builder builder){if(locked)pendingDialog=builder;else dialog=builder.show();}
    private TextView episodeButton(String label,Runnable action){
        TextView view=button(this,label);view.setGravity(Gravity.CENTER);view.setOnClickListener(v->action.run());
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(0,-2,1);if(episodeControls.getChildCount()>0)size.leftMargin=dp(this,8);
        episodeControls.addView(view,size);return view;
    }
    private void placeEpisodeControls(boolean normal){
        if(episodeControls==null)return;
        boolean useToolbar=display==Display.LANDSCAPE&&wide(this);
        LinearLayout destination=normal?details:useToolbar?toolbar:panel;
        if(episodeControls.getParent()==destination)return;
        if(episodeControls.getParent()!=null)((LinearLayout)episodeControls.getParent()).removeView(episodeControls);
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(useToolbar?dp(this,264):-1,-2);
        if(normal)size.topMargin=dp(this,16);
        else if(useToolbar)size.leftMargin=dp(this,8);
        else size.bottomMargin=dp(this,2);
        destination.addView(episodeControls,normal||useToolbar?destination.getChildCount():0,size);
    }
    private boolean pickerOpen(){return episodePicker!=null&&episodePicker.isOpen();}
    private void openEpisodePicker(){if(episodeQueue!=null)openEpisodePicker(episodeQueue,episodeIndex);}
    private void openEpisodePicker(TvEpisodeQueue line,int selected){
        if(episodePicker==null||locked||resolvingEpisode!=null)return;
        clearVodSwipe();episodePicker.open("选集",line.lineName+" · "+line.size()+" 集",line.size(),line::label,selected,"当前播放",display==Display.LANDSCAPE,index->{
            closeEpisodePicker();switchEpisode(line,index,false);
        });
        setPlaybackAccessibility(false);
    }
    private void openLinePicker(){
        if(locked||resolvingEpisode!=null)return;
        clearVodSwipe();episodePicker.open("切换线路",episodeQueue.title,episodeQueue.lineCount(),episodeQueue::lineLabel,episodeQueue.lineIndex,"当前线路",display==Display.LANDSCAPE,index->{
            closeEpisodePicker();if(index==episodeQueue.lineIndex)return;
            TvEpisodeQueue target=episodeQueue.onLine(index);int matching=target.matchingEpisode(episodeQueue,episodeIndex);
            if(matching>=0)switchEpisode(target,matching,true);else openEpisodePicker(target,-1);
        });
        setPlaybackAccessibility(false);
    }
    private void closeEpisodePicker(){
        if(!pickerOpen())return;
        episodePicker.close();setPlaybackAccessibility(!locked);reveal();
    }
    private void setPlaybackAccessibility(boolean visible){
        int mode=visible?View.IMPORTANT_FOR_ACCESSIBILITY_AUTO:View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS;
        frame.setImportantForAccessibility(mode);details.setImportantForAccessibility(mode);toolbar.setImportantForAccessibility(mode);
    }
    private void episodeNotice(String message,boolean transientNotice){
        if(episodeHint==null||locked)return;
        handler.removeCallbacks(hideEpisodeHint);episodeHint.setText(message);episodeHint.setVisibility(View.VISIBLE);
        if(transientNotice)handler.postDelayed(hideEpisodeHint,4000);
    }
    private void readHeaders(String raw){
        headers=null;if(raw!=null)try{headers=TvData.headers(new JSONObject(raw));}catch(org.json.JSONException ignored){}
    }
    private void switchEpisode(int index){if(episodeQueue!=null)switchEpisode(episodeQueue,index,false);}
    private void switchEpisode(TvEpisodeQueue target,int index,boolean keepPosition){requestEpisode(target,index,keepPosition,false);}
    private void requestEpisode(TvEpisodeQueue target,int index,boolean keepPosition,boolean retrying){
        if((!retrying&&(locked||target==episodeQueue&&index==episodeIndex))||!target.has(index)||resolvingEpisode!=null||!active)return;
        BitSet attempts=retrying?(BitSet)triedVod.clone():new BitSet();
        if(episodeResolver==null)episodeResolver=Executors.newSingleThreadExecutor();
        final int request=++episodeRequest;
        episodeNotice(retrying?"当前线路不可用，正在尝试其他线路…":"正在打开 "+target.label(index)+"…",false);
        resolvingEpisode=episodeResolver.submit(()->{
            try{
                TvEpisodeQueue.Attempt result=target.tryLines(index,null,attempts);
                runOnUiThread(()->{
                    if(!active||request!=episodeRequest)return;
                    resolvingEpisode=null;failedDuringSwitch=false;hideEpisodeHint.run();
                    if(dialog!=null&&dialog.isShowing())dialog.dismiss();pendingDialog=null;
                    TvEpisodeQueue.Resolved next=result.episode;triedVod=result.tried;
                    if(ready)save();int oldOffset=offset;boolean wasPlaying=wantPlay;ready=false;video.stopPlayback();
                    cancelCache();episodeQueue=result.queue;TvEpisodeQueue.publish(episodeQueue);source=episodeQueue.sourceLabel;
                    episodeIndex=next.index;uri=next.media.url;headers=TvData.headers(next.media.headers);key=next.key;name=next.name;cached=mediaCache.completed(key)!=null;
                    episodeQueue.remember(getSharedPreferences(TvBoxActivity.TV_PREFS,0),history,next);
                    History.Entry entry=history.get(key);offset=keepPosition?oldOffset:entry==null?0:entry.position;
                    duration=0;wantPlay=!keepPosition||wasPlaying;updateTitle();load(false);
                    if(retrying||result.queue!=target)episodeNotice("已切换到 "+episodeQueue.lineName,true);
                });
            }catch(Exception|LinkageError e){
                runOnUiThread(()->{
                    if(!active||request!=episodeRequest)return;
                    resolvingEpisode=null;syncControls();reveal();
                    if(retrying){triedVod=attempts;hideEpisodeHint.run();showVodError();return;}
                    if(failedDuringSwitch){failedDuringSwitch=false;problem();return;}
                    String error=e.getMessage();if(error==null||error.trim().isEmpty())error="请检查网络或从选集重试。";
                    if(error.length()>90)error=error.substring(0,90)+"…";
                    episodeNotice("切集失败："+error,true);
                });
            }
        });
        syncControls();reveal();
    }
    private void cancelEpisodeSwitch(){
        episodeRequest++;failedDuringSwitch=false;if(resolvingEpisode!=null){resolvingEpisode.cancel(true);resolvingEpisode=null;syncControls();}
        hideEpisodeHint.run();
    }
    private void screen(boolean on){if(on)getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);}
    private void load(boolean replay){clearChannelNumber();clearVodSwipe();handler.removeCallbacksAndMessages(null);ready=false;terminal=false;seekPending=false;dragging=false;drawnSecond=drawnProgress=-1;if(replay){offset=0;wantPlay=true;}center.setText(live?"正在打开频道…":"正在打开影片…");center.setVisibility(View.VISIBLE);reveal();status.setText("正在读取");clock.setText("0:00");total.setText("–:––");touchProgress.setProgress(0);touchProgress.setSecondaryProgress(0);syncControls();
        if(liveQueue!=null){prepareLive();return;}
        try{setSource();handler.postDelayed(timeout,25000);handler.post(tick);}catch(RuntimeException e){problem();}}
    private void setSource(){video.setVideoURI(Uri.parse(uri),headers,live?null:key);}
    private void problem(){
        clearVodSwipe();handler.removeCallbacks(timeout);handler.removeCallbacks(bufferTimeout);
        boolean recovered=ready&&SystemClock.uptimeMillis()-preparedAt>=60_000;
        if(liveQueue!=null){
            int count=liveQueue.channels.get(liveIndex).lines.size();if(recovered)lineTries=0;
            if(++lineTries<count){
                liveLine=(liveLine+1)%count;applyChannel();load(false);center.setText("正在尝试线路 "+(liveLine+1)+" / "+count+"…");return;
            }
            terminal=true;ready=false;video.stopPlayback();handler.removeCallbacksAndMessages(null);syncControls();screen(false);center.setVisibility(View.GONE);
            playerDialog(new AlertDialog.Builder(this).setTitle("当前频道线路暂时无法播放").setMessage(name)
                .setPositiveButton("选择频道",(d,w)->showChannels()).setNeutralButton("重试",(d,w)->tune(liveIndex,liveLine)).setNegativeButton("退出直播",(d,w)->finish()));return;
        }
        if(ready)save();ready=false;video.stopPlayback();
        if(resolvingEpisode!=null){
            failedDuringSwitch=true;center.setVisibility(View.GONE);syncControls();return;
        }
        if(episodeQueue!=null){
            if(recovered)triedVod.clear();triedVod.set(episodeQueue.lineIndex);
            if(episodeQueue.hasFallback(episodeIndex,triedVod)){
                center.setVisibility(View.GONE);requestEpisode(episodeQueue,episodeIndex,true,true);return;
            }
        }
        showVodError();
    }
    private void showVodError(){
        terminal=true;ready=false;video.stopPlayback();handler.removeCallbacksAndMessages(null);syncControls();screen(false);center.setVisibility(View.GONE);
        AlertDialog.Builder error=new AlertDialog.Builder(this).setTitle("这部影片暂时无法播放")
            .setMessage("请检查网络或本机文件。若有其他线路，可以手动切换。")
            .setPositiveButton("返回选片",(d,w)->finish()).setNegativeButton("重试",(d,w)->{triedVod.clear();load(false);}).setOnCancelListener(d->finish());
        if(lineButton!=null)error.setNeutralButton("切换线路",(d,w)->openLinePicker());
        playerDialog(error);
    }
    private int position(){int p=Math.max(0,video.getCurrentPosition());if(seekPending){if(Math.abs(p-offset)<1500||SystemClock.uptimeMillis()-seekAt>2500)seekPending=false;else return offset;}return p;}
    private void seek(int target){target=Math.max(0,Math.min(target,duration-1));offset=target;seekPending=true;seekAt=SystemClock.uptimeMillis();video.seekTo(target);renderPosition(target);}
    private void showClock(int p){if(drawnSecond!=p/1000){drawnSecond=p/1000;clock.setText(MediaRules.time(p));total.setText(duration>0?MediaRules.time(duration):"–:––");}}
    private void renderPosition(int p){
        showClock(p);
        if(!live)touchProgress.setSecondaryProgress(Math.min(duration,video.getBufferedPosition()));
        if(drawnProgress!=p){drawnProgress=p;touchProgress.setProgress(p);}
    }
    private boolean canSeek(){return ready&&!terminal&&!live&&duration>0;}
    private void skip(int delta){
        if(canSeek()){long target=(long)position()+delta;seek((int)Math.max(0L,Math.min(duration-1L,target)));reveal();}
    }
    private ImageView control(PlayerGlyph.Type type,String label,Runnable click){
        ImageView button=new ImageView(this);button.setScaleType(ImageView.ScaleType.CENTER);button.setFocusable(true);
        PlayerGlyph.apply(button,type,label);button.setBackground(tap(this,0x00000000,0));button.setOnClickListener(v->click.run());
        touchControls.addView(button,dp(this,48),dp(this,48));return button;
    }
    private void syncControls(){
        refreshCacheButton();
        touchProgress.setVisibility(live?View.GONE:View.VISIBLE);
        touchProgress.setEnabled(canSeek());enable(touchToggle,liveQueue!=null||ready&&!terminal);enable(touchBackwards,canSeek());enable(touchForwards,canSeek());
        PlayerGlyph.apply(touchToggle,liveQueue!=null?CHANNELS:wantPlay?PAUSE:PLAY,liveQueue!=null?"频道列表":wantPlay?"暂停":"播放");
        if(episodeControls!=null){
            episodeControls.setVisibility(episodeQueue.size()>1?View.VISIBLE:View.GONE);
            boolean idle=resolvingEpisode==null;
            enable(previousEpisode,idle&&episodeQueue.has(episodeIndex-1));enable(chooseEpisode,idle);enable(nextEpisode,idle&&episodeQueue.has(episodeIndex+1));enable(lineButton,idle);
        }
    }
    private static void enable(View v,boolean enabled){if(v!=null){v.setEnabled(enabled);v.setAlpha(enabled?1f:.52f);}}
    private TextView viewingButton(Runnable action){
        TextView view=text(this,"",14,INK,true);view.setGravity(Gravity.CENTER);pad(view,8,0);view.setMinWidth(dp(this,48));
        view.setSingleLine();view.setBackground(tap(this,0x00000000,0));view.setFocusable(true);view.setOnClickListener(v->action.run());
        viewingTools.addView(view,-2,-1);return view;
    }
    private void syncViewingTools(){
        boolean full=display!=Display.NORMAL;
        fillButton.setVisibility(full?View.VISIBLE:View.GONE);fillButton.setText(fillScreen?"原比例":"铺满");
        fillButton.setTextColor(fillScreen?GOLD:INK);
        fillButton.setContentDescription(fillScreen?"铺满已开启，恢复原比例":"拉伸画面，铺满全屏");
        viewingTools.setVisibility(full||!live?View.VISIBLE:View.GONE);
        if(speedButton!=null){speedButton.setText("倍速 "+PlaybackOptions.rateLabel(playbackRate));speedButton.setTextColor(playbackRate==1f?INK:GOLD);}
    }
    private void chooseSpeed(){
        if(live||locked||terminal)return;
        if(!ready){Toast.makeText(this,"视频就绪后可设置倍速",Toast.LENGTH_SHORT).show();return;}
        clearVodSwipe();reveal();
        dialog=PlaybackOptions.chooseRate(this,playbackRate,rate->{
            if(wantPlay&&!video.rate(rate)){Toast.makeText(this,"当前线路不支持此倍速",Toast.LENGTH_SHORT).show();return;}
            playbackRate=rate;syncViewingTools();reveal();
        });
        dialog.setOnDismissListener(d->reveal());
    }
    private void startAtRate(){
        video.start();
        if(!live&&!video.rate(playbackRate)){
            playbackRate=1f;video.rate(1f);syncViewingTools();Toast.makeText(this,"当前线路不支持此倍速，已恢复原速",Toast.LENGTH_SHORT).show();
        }
    }
    private void tapVideo(){
        boolean top=tapArea.takeTopTap();
        if(terminal||locked)return;
        if(top&&display!=Display.NORMAL){fullscreenStatus.show();return;}
        if(panel.getVisibility()==View.VISIBLE&&ready&&wantPlay&&video.isPlaying())setControlsVisible(false);else reveal();
    }
    private void save(){if(ready&&!terminal){offset=position();if(!live)history.save(key,name,offset,duration,false);lastWrite=SystemClock.uptimeMillis();}}
    private void update(){screen(wantPlay);center.setText("已暂停");center.setVisibility(wantPlay||swipeHint!=null?View.GONE:View.VISIBLE);status.setText((wantPlay?"播放中":"已暂停")+(source==null||source.isEmpty()?"":"   ·   "+source));syncControls();}
    private void reveal(){if(locked)return;setControlsVisible(true);hideAt=SystemClock.uptimeMillis()+4500;}
    private void playback(boolean play){wantPlay=play;if(play)startAtRate();else{handler.removeCallbacks(bufferTimeout);video.pause();save();}update();if(play&&video.isBuffering())videoBuffering(true);reveal();}
    @Override public boolean dispatchKeyEvent(KeyEvent e){int key=e.getKeyCode();boolean toggle=key==23||key==KeyEvent.KEYCODE_ENTER||key==KeyEvent.KEYCODE_NUMPAD_ENTER||key==KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE||key==KeyEvent.KEYCODE_SPACE;
        boolean left=key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_MEDIA_REWIND,right=key==KeyEvent.KEYCODE_DPAD_RIGHT||key==KeyEvent.KEYCODE_MEDIA_FAST_FORWARD;
        if(locked){
            if(key==KeyEvent.KEYCODE_BACK||key==KeyEvent.KEYCODE_VOLUME_UP||key==KeyEvent.KEYCODE_VOLUME_DOWN||key==KeyEvent.KEYCODE_VOLUME_MUTE)return super.dispatchKeyEvent(e);
            if(getCurrentFocus()==unlock&&toggle)return super.dispatchKeyEvent(e);
            if(e.getAction()==KeyEvent.ACTION_UP)showUnlock();return true;
        }
        if(pickerOpen())return super.dispatchKeyEvent(e);
        View focus=getCurrentFocus();
        if(focus!=null&&focus.isClickable()&&(key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_ENTER||key==KeyEvent.KEYCODE_NUMPAD_ENTER))return super.dispatchKeyEvent(e);
        if(liveQueue!=null){
            if(key==KeyEvent.KEYCODE_BACK)return super.dispatchKeyEvent(e);

            if(key==KeyEvent.KEYCODE_MENU||key==KeyEvent.KEYCODE_SETTINGS){
                if(e.getAction()==KeyEvent.ACTION_UP)toggleLiveOptions();return true;
            }
            if(liveOverlay.kind()!=LiveOverlay.CLOSED){
                if(liveOverlay.routeKey(e))return true;
                return super.dispatchKeyEvent(e);
            }
            int digit=key>=KeyEvent.KEYCODE_0&&key<=KeyEvent.KEYCODE_9?key-KeyEvent.KEYCODE_0:
                key>=KeyEvent.KEYCODE_NUMPAD_0&&key<=KeyEvent.KEYCODE_NUMPAD_9?key-KeyEvent.KEYCODE_NUMPAD_0:-1;
            if(digit>=0){if(e.getAction()==KeyEvent.ACTION_UP)appendChannelNumber(digit);return true;}
            boolean ok=key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_ENTER||key==KeyEvent.KEYCODE_NUMPAD_ENTER;
            boolean up=key==KeyEvent.KEYCODE_DPAD_UP||key==KeyEvent.KEYCODE_CHANNEL_UP;
            boolean down=key==KeyEvent.KEYCODE_DPAD_DOWN||key==KeyEvent.KEYCODE_CHANNEL_DOWN;
            if(ok||left||right||up||down){
                if(e.getAction()==KeyEvent.ACTION_UP){
                    if(ok){if(!digits.isEmpty())commitChannelNumber();else toggleChannels();}
                    else{clearChannelNumber();if(left||right)changeLine(left?-1:1);else stepLive(up?-1:1);}
                }return true;
            }
        }
        if(!terminal&&(toggle||left||right||key==KeyEvent.KEYCODE_MEDIA_PLAY||key==KeyEvent.KEYCODE_MEDIA_PAUSE||key==KeyEvent.KEYCODE_DPAD_UP||key==KeyEvent.KEYCODE_DPAD_DOWN)){
            if(e.getAction()==KeyEvent.ACTION_DOWN&&ready){if((left||right)&&!live&&duration>0){if(e.getRepeatCount()%4==0)skip(left?-10000:10000);}else if(e.getRepeatCount()==0){if(toggle)playback(!wantPlay);else if(key==KeyEvent.KEYCODE_MEDIA_PLAY)playback(true);else if(key==KeyEvent.KEYCODE_MEDIA_PAUSE)playback(false);}reveal();}return true;
        }return super.dispatchKeyEvent(e);
    }
    private void applyChannel(){
        TvLive.Channel channel=liveQueue.channels.get(liveIndex);TvData.Link line=channel.lines.get(liveLine);
        name=channel.name;source=channel.group+" · 线路 "+(liveLine+1)+"/"+channel.lines.size();uri=line.url;
        headers=TvData.headers(TvData.headerObject(line.raw));if(title!=null)updateTitle();
    }
    private void tune(int channel,int line){liveIndex=channel;liveLine=line;lineTries=0;wantPlay=true;applyChannel();load(false);}
    private void collectGroups(){
        LinkedHashMap<String,Integer> groups=new LinkedHashMap<>();
        for(int i=0;i<liveQueue.channels.size();i++){
            TvLive.Channel ch=liveQueue.channels.get(i);Integer n=groups.get(ch.group);
            if(n==null){n=groupNames.size();groups.put(ch.group,n);groupNames.add(ch.group);groupIndices.add(new ArrayList<>());groupLabels.add(new ArrayList<>());}
            channelGroups.add(n);channelRows.add(groupIndices.get(n).size());groupIndices.get(n).add(i);groupLabels.get(n).add((i+1)+"    "+ch.name);
        }
    }
    private void stepLive(int step){changeChannel(reverseChannel?-step:step);}
    private void changeChannel(int step){
        int target;
        if(crossGroup){int n=liveQueue.channels.size();target=(liveIndex+step+n)%n;}
        else{ArrayList<Integer> inGroup=groupIndices.get(channelGroups.get(liveIndex));target=inGroup.get((channelRows.get(liveIndex)+step+inGroup.size())%inGroup.size());}
        if(target!=liveIndex)tune(target,0);else reveal();
    }
    private void changeLine(int step){int n=liveQueue.channels.get(liveIndex).lines.size();if(n>1)tune(liveIndex,(liveLine+step+n)%n);else reveal();}
    private void appendChannelNumber(int digit){
        if(digits.length()>=4)digits="";
        digits+=digit;numberBadge.setText("频道 "+digits);numberBadge.setVisibility(View.VISIBLE);
        handler.removeCallbacks(tuneNumber);handler.postDelayed(tuneNumber,1000);
    }
    private void clearChannelNumber(){digits="";handler.removeCallbacks(tuneNumber);if(numberBadge!=null)numberBadge.setVisibility(View.GONE);}
    private void commitChannelNumber(){
        if(digits.isEmpty())return;
        int target=Integer.parseInt(digits)-1;clearChannelNumber();
        if(target>=0&&target<liveQueue.channels.size()){if(target!=liveIndex)tune(target,0);else reveal();}
        else Toast.makeText(this,"没有这个频道编号",Toast.LENGTH_SHORT).show();
    }
    private void prepareLive(){
        if(tuning!=null)tuning.cancel(true);int token=++tuneGeneration;video.stopPlayback();
        TvData.Link line=liveQueue.channels.get(liveIndex).lines.get(liveLine);
        tuning=tuner.submit(()->{
            TvData.Media prepared=null;try{prepared=new TvEngine(this).prepare(new TvData.Media(line.url,TvData.headerObject(line.raw)),"");}catch(Exception|LinkageError ignored){}
            TvData.Media resolved=prepared;runOnUiThread(()->{
                if(!active||terminal||token!=tuneGeneration)return;
                if(resolved==null){problem();return;}
                uri=resolved.url;headers=TvData.headers(resolved.headers);
                try{setSource();}catch(RuntimeException e){problem();}
            });
        });handler.postDelayed(timeout,liveTimeout*1000L);handler.post(tick);
    }
    private void bindVodSwipe(View surface){
        AudioManager audio=(AudioManager)getSystemService(AUDIO_SERVICE);
        int slop=ViewConfiguration.get(this).getScaledTouchSlop();
        surface.setOnTouchListener((view,event)->{
            switch(event.getActionMasked()){
                case MotionEvent.ACTION_DOWN:
                    clearVodSwipe();
                    vodSwipe=new VodSwipe(event.getX(),event.getY(),view.getWidth(),view.getHeight(),slop);
                    return true;
                case MotionEvent.ACTION_POINTER_DOWN:case MotionEvent.ACTION_CANCEL:
                    if(swipeSeeking&&ready)renderPosition(position());
                    clearVodSwipe();return true;
                case MotionEvent.ACTION_UP:case MotionEvent.ACTION_MOVE:
                    if(vodSwipe==null)return true;
                    boolean finished=event.getActionMasked()==MotionEvent.ACTION_UP;
                    if(ready&&!terminal)updateVodSwipe(event,audio);
                    else vodSwipe.move(event.getX(),event.getY());
                    if(finished){
                        boolean tap=vodSwipe.isTap();
                        vodSwipe=null;
                        if(swipeSeeking&&canSeek()&&swipeTarget!=swipeStart)seek(swipeTarget);
                        swipeSeeking=false;
                        if(swipeHint.getVisibility()==View.VISIBLE)handler.postDelayed(hideSwipeHint,900);
                        if(tap)view.performClick();
                    }
                    return true;
                default:return true;
            }
        });
    }
    private void updateVodSwipe(MotionEvent event,AudioManager audio){
        float x=event.getX(),y=event.getY();
        VodSwipe.Kind kind=vodSwipe.move(x,y);
        boolean started=kind!=swipeKind;
        swipeKind=kind;
        switch(kind){
            case SEEK:
                if(!canSeek())return;
                if(!swipeSeeking){swipeSeeking=true;swipeStart=position();}
                swipeTarget=vodSwipe.seekTarget(swipeStart,duration,x);
                if((swipeTarget<swipeStart&&!video.canSeekBackward())||(swipeTarget>swipeStart&&!video.canSeekForward()))swipeTarget=swipeStart;
                renderPosition(swipeTarget);
                showSwipeHint("进度  "+MediaRules.time(swipeTarget)+" / "+MediaRules.time(duration));
                break;
            case BRIGHTNESS:
                WindowManager.LayoutParams attrs=getWindow().getAttributes();
                if(started){
                    int system=Settings.System.getInt(getContentResolver(),Settings.System.SCREEN_BRIGHTNESS,-1);
                    swipeLevel=attrs.screenBrightness>=0?attrs.screenBrightness:system>=0&&system<=255?system/255f:.5f;
                }
                float brightness=vodSwipe.level(swipeLevel,.05f,y);
                if(Math.abs(attrs.screenBrightness-brightness)>.001f){attrs.screenBrightness=brightness;getWindow().setAttributes(attrs);}
                showSwipeHint("亮度  "+Math.round(brightness*100)+"%");
                break;
            case VOLUME:
                if(started){
                    volumeMax=audio==null?0:audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                    volumeMin=audio!=null&&android.os.Build.VERSION.SDK_INT>=28?audio.getStreamMinVolume(AudioManager.STREAM_MUSIC):0;
                    if(audio!=null&&android.os.Build.VERSION.SDK_INT>=21&&audio.isVolumeFixed())volumeMax=volumeMin;
                    if(volumeMax>volumeMin)swipeLevel=(audio.getStreamVolume(AudioManager.STREAM_MUSIC)-volumeMin)/(float)(volumeMax-volumeMin);
                }
                if(volumeMax<=volumeMin){showSwipeHint("此设备不支持调节媒体音量");return;}
                int volume=volumeMin+Math.round(vodSwipe.level(swipeLevel,0,y)*(volumeMax-volumeMin));
                int current=audio.getStreamVolume(AudioManager.STREAM_MUSIC);
                if(volume!=current){
                    try{audio.setStreamVolume(AudioManager.STREAM_MUSIC,volume,0);}
                    catch(SecurityException e){showSwipeHint("系统限制了媒体音量调节");return;}
                    current=audio.getStreamVolume(AudioManager.STREAM_MUSIC);
                }
                showSwipeHint("音量  "+Math.round(100f*(current-volumeMin)/(volumeMax-volumeMin))+"%");
                break;
            default:break;
        }
    }
    private void showSwipeHint(String label){
        if(!label.contentEquals(swipeHint.getText()))swipeHint.setText(label);
        swipeHint.setVisibility(View.VISIBLE);
    }
    private void clearVodSwipe(){
        vodSwipe=null;swipeKind=VodSwipe.Kind.PENDING;swipeSeeking=false;
        handler.removeCallbacks(hideSwipeHint);hideSwipeHint.run();
    }
    private void bindLiveSwipe(View surface){
        final int threshold=dp(this,42),tapSlop=ViewConfiguration.get(this).getScaledTouchSlop();
        surface.setOnTouchListener(new View.OnTouchListener(){
            private float x,y;private boolean valid,moved;private long pressedAt;
            @Override public boolean onTouch(View v,MotionEvent event){
                switch(event.getActionMasked()){
                    case MotionEvent.ACTION_DOWN:x=event.getX();y=event.getY();pressedAt=event.getEventTime();valid=true;moved=false;return true;
                    case MotionEvent.ACTION_MOVE:moved|=Math.abs(event.getX()-x)>tapSlop||Math.abs(event.getY()-y)>tapSlop;return true;
                    case MotionEvent.ACTION_POINTER_DOWN:case MotionEvent.ACTION_CANCEL:valid=false;return true;
                    case MotionEvent.ACTION_UP:
                        if(!valid)return true;
                        valid=false;float dx=event.getX()-x,dy=event.getY()-y;
                        if(Math.abs(dy)>=threshold&&Math.abs(dy)>Math.abs(dx)*1.25f)stepLive(dy<0?1:-1);
                        else if(Math.abs(dx)>=threshold&&Math.abs(dx)>Math.abs(dy)*1.25f)changeLine(dx<0?-1:1);
                        else if(!moved&&Math.abs(dx)<=tapSlop&&Math.abs(dy)<=tapSlop){
                            if(event.getEventTime()-pressedAt>=ViewConfiguration.getLongPressTimeout())toggleLiveOptions();else v.performClick();
                        }
                        return true;
                    default:return true;
                }
            }
        });
    }
    private void toggleChannels(){if(liveOverlay.kind()==LiveOverlay.CHANNELS)liveOverlay.close();else showChannels();}
    private void showChannels(){
        clearChannelNumber();
        if(dialog!=null&&dialog.isShowing())dialog.dismiss();
        liveOverlay.open(LiveOverlay.CHANNELS,"电视频道","分组","频道","点选频道即可播放",groupNames,channelGroups.get(liveIndex),group->{
            ArrayList<Integer> indices=groupIndices.get(group);
            int selected=group==channelGroups.get(liveIndex)?channelRows.get(liveIndex):-1;
            return new LiveOverlay.Page(groupLabels.get(group),selected,row->{
                liveOverlay.close();int target=indices.get(row);
                if(target!=liveIndex||terminal)tune(target,0);else reveal();
            });
        });
    }
    private void toggleLiveOptions(){
        clearChannelNumber();
        if(liveOverlay.kind()==LiveOverlay.OPTIONS){liveOverlay.close();return;}
        liveOverlay.open(LiveOverlay.OPTIONS,"直播设置","设置","选项","点选后立即应用",Arrays.asList("线路选择","连接超时","换台设置"),0,section->{
            if(section==0){
                ArrayList<String> lines=new ArrayList<>();int count=liveQueue.channels.get(liveIndex).lines.size();
                for(int i=0;i<count;i++)lines.add("线路 "+(i+1));
                return new LiveOverlay.Page(lines,liveLine,i->{liveOverlay.close();if(i!=liveLine||terminal)tune(liveIndex,i);else reveal();});
            }
            if(section==1){
                ArrayList<String> values=new ArrayList<>();int chosen=-1;
                for(int i=0;i<TIMEOUTS.length;i++){values.add(TIMEOUTS[i]+" 秒");if(TIMEOUTS[i]==liveTimeout)chosen=i;}
                return new LiveOverlay.Page(values,chosen,i->{liveTimeout=TIMEOUTS[i];livePrefs.edit().putInt("liveConnectSeconds",liveTimeout).apply();liveOverlay.refreshItems();});
            }
            return new LiveOverlay.Page(Arrays.asList("换台方向："+(reverseChannel?"反转":"默认"),"跨分组换台："+(crossGroup?"开":"关")),-1,i->{
                if(i==0){reverseChannel=!reverseChannel;livePrefs.edit().putBoolean("liveReverseChannel",reverseChannel).apply();}
                else{crossGroup=!crossGroup;livePrefs.edit().putBoolean("liveCrossGroup",crossGroup).apply();}
                liveOverlay.refreshItems();
            });
        });
    }
    @Override public void onBackPressed(){
        if(locked){showUnlock();return;}
        if(pickerOpen()){closeEpisodePicker();return;}
        if(liveOverlay!=null){
            if(liveOverlay.kind()!=LiveOverlay.CLOSED){liveOverlay.close();return;}
            if(!digits.isEmpty()){clearChannelNumber();return;}
        }
        if(display!=Display.NORMAL){changeDisplay(Display.NORMAL);return;}
        super.onBackPressed();
    }
    @Override public void onConfigurationChanged(Configuration config){super.onConfigurationChanged(config);closeEpisodePicker();fullscreenStatus.clear();layoutPlayer();applySystemBars();}
    @Override protected void onResume(){super.onResume();if(uri==null)return;active=true;if(!terminal)load(false);}
    @Override protected void onPause(){active=false;if(fullscreenStatus!=null)fullscreenStatus.clear();cancelCache();cancelEpisodeSwitch();clearChannelNumber();clearVodSwipe();tuneGeneration++;if(tuning!=null)tuning.cancel(true);handler.removeCallbacksAndMessages(null);if(ready){video.pause();save();}ready=false;video.stopPlayback();screen(false);super.onPause();}
    @Override protected void onSaveInstanceState(Bundle b){super.onSaveInstanceState(b);b.putInt("offset",ready?position():offset);b.putBoolean("play",wantPlay);b.putInt("liveIndex",liveIndex);b.putInt("liveLine",liveLine);b.putInt("display",display.ordinal());b.putBoolean("locked",locked);b.putFloat("rate",playbackRate);b.putBoolean("fill",fillScreen);
        b.putString("uri",uri);b.putString("name",name);b.putString("source",source);b.putString("key",episodeQueue!=null||getIntent().hasExtra("key")?key:null);
        b.putString("headers",headers==null?null:new JSONObject(headers).toString());b.putInt(TvEpisodeQueue.EXTRA_INDEX,episodeIndex);b.putByteArray(TvEpisodeQueue.EXTRA_TRIED,triedVod.toByteArray());
    }
    @Override protected void onDestroy(){if(episodeResolver!=null)episodeResolver.shutdownNow();if(episodeQueue!=null&&isFinishing())TvEpisodeQueue.close(episodeQueue.id);if(tuner!=null)tuner.shutdownNow();if(liveQueue!=null&&isFinishing())TvLive.close(liveQueue.id);handler.removeCallbacksAndMessages(null);if(dialog!=null)dialog.dismiss();super.onDestroy();}
    @Override public void onWindowFocusChanged(boolean f){super.onWindowFocusChanged(f);if(f)applySystemBars();}
}
