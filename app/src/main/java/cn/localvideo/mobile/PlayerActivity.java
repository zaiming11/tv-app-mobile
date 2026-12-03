package cn.localvideo.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.drawable.StateListDrawable;
import android.graphics.Color;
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
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;
import static cn.localvideo.mobile.Ui.*;

/** TV remote shortcuts and touch controls share the same playback state. */
public final class PlayerActivity extends Activity {
    private VideoView video; private LinearLayout panel; private TextView title,status,clock,center;
    private ProgressBar bar; private SeekBar touchProgress; private LinearLayout touchControls;
    private TextView keys,touchToggle,touchBackwards,touchForwards;
    private TextView swipeHint;
    private VodSwipe vodSwipe;
    private VodSwipe.Kind swipeKind=VodSwipe.Kind.PENDING;
    private boolean swipeSeeking;
    private int swipeStart,swipeTarget,volumeMin,volumeMax;
    private float swipeLevel;
    private final Runnable hideSwipeHint=()->{if(swipeHint!=null)swipeHint.setVisibility(View.GONE);};
    private boolean touchMode,dragging; private final Handler handler=new Handler(); private History history;
    private String uri,name,key,source; private boolean live; private Map<String,String> headers; private int offset,duration; private boolean ready,active,wantPlay=true,terminal,seekPending;
    static final int NEXT_EPISODE=101;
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
    private long hideAt,lastWrite,seekAt; private AlertDialog dialog;
    private final Runnable timeout=()->{if(active&&!ready&&!terminal)problem();};
    private final Runnable tick=new Runnable(){public void run(){if(!active||terminal)return;
        if(ready){if(!dragging&&!swipeSeeking)renderPosition(position());if(!dragging&&!swipeSeeking&&wantPlay&&video.isPlaying()&&SystemClock.uptimeMillis()>hideAt)panel.setVisibility(View.GONE);
            if(video.isPlaying()&&SystemClock.uptimeMillis()-lastWrite>5000)save();}
        handler.postDelayed(this,500);
    }};
    @Override public void onCreate(Bundle state){super.onCreate(state);fullscreen(this);setVolumeControlStream(AudioManager.STREAM_MUSIC);
        uri=getIntent().getStringExtra("uri");name=getIntent().getStringExtra("name");source=getIntent().getStringExtra("source");if(uri==null){finish();return;}
        key=getIntent().getStringExtra("key");boolean online=key!=null;if(!online)key=uri;live=getIntent().getBooleanExtra("live",false);
        try{String raw=getIntent().getStringExtra("headers");if(raw!=null)headers=TvData.headers(new JSONObject(raw));}catch(Exception ignored){}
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
        FrameLayout frame=new FrameLayout(this);frame.setBackgroundColor(Color.BLACK);setContentView(frame);
        video=new VideoView(this);video.setFocusable(false);frame.addView(video,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
        View tapArea=new View(this);tapArea.setContentDescription(liveQueue!=null?"轻点选择频道，上下滑动换台":"显示或隐藏播放控制");
        tapArea.setOnClickListener(v->{if(liveQueue!=null)toggleChannels();else tapVideo();});
        if(liveQueue!=null)bindLiveSwipe(tapArea);
        tapArea.setFocusable(false);frame.addView(tapArea,new FrameLayout.LayoutParams(-1,-1));
        boolean compact=getResources().getConfiguration().screenHeightDp<435;
        center=text(this,"正在打开影片…",24,INK,true);center.setGravity(Gravity.CENTER);center.setBackground(shape(this,0xe0202e35,0));pad(center,20,12);frame.addView(center,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));
        panel=new LinearLayout(this);panel.setOrientation(1);pad(panel,compact?16:24,compact?8:12);panel.setBackgroundColor(0xf017242d);panel.setClickable(true);panel.setFocusable(false);
        frame.addView(panel,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
        title=text(this,name,compact?17:20,INK,true);title.setSingleLine();title.setEllipsize(TextUtils.TruncateAt.END);panel.addView(title);
        LinearLayout line=new LinearLayout(this);line.setGravity(Gravity.CENTER_VERTICAL);panel.addView(line,-1,dp(this,compact?24:30));
        status=text(this,"正在读取",compact?14:17,GOLD,true);status.setSingleLine();status.setEllipsize(TextUtils.TruncateAt.END);line.addView(status,new LinearLayout.LayoutParams(0,-2,1));
        clock=text(this,"",compact?15:18,INK,true);line.addView(clock);
        bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);panel.addView(bar,-1,dp(this,8));
        touchProgress=new SeekBar(this);touchProgress.setFocusable(false);touchProgress.setContentDescription("播放进度");
        panel.addView(touchProgress,-1,dp(this,48));
        if(android.os.Build.VERSION.SDK_INT>=21){ColorStateList gold=ColorStateList.valueOf(GOLD);bar.setProgressTintList(gold);touchProgress.setProgressTintList(gold);touchProgress.setThumbTintList(gold);}
        touchProgress.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar s){dragging=true;reveal();}
            public void onProgressChanged(SeekBar s,int p,boolean user){if(user&&dragging)showClock(p);}
            public void onStopTrackingTouch(SeekBar s){dragging=false;if(canSeek())seek(s.getProgress());reveal();}
        });
        keys=text(this,live?"确定  暂停 / 播放     ·     返回  频道列表":"确定  暂停 / 播放     ·     左右  快退 / 快进 10 秒     ·     返回  选片",16,MUTED,false);
        keys.setPadding(0,dp(this,7),0,0);panel.addView(keys);
        touchControls=new LinearLayout(this);touchControls.setGravity(Gravity.CENTER_VERTICAL);panel.addView(touchControls,-1,dp(this,48));
        touchButton("返回",this::onBackPressed,false);
        if(!live)touchBackwards=touchButton("快退 10 秒",()->skip(-10000),false);
        touchToggle=touchButton(liveQueue==null?"暂停":"频道",()->{if(liveQueue!=null)toggleChannels();else if(ready&&!terminal)playback(!wantPlay);},true);
        if(!live)touchForwards=touchButton("快进 10 秒",()->skip(10000),false);
        else if(liveQueue!=null){touchButton("上一台",()->changeChannel(-1),false);touchButton("下一台",()->changeChannel(1),false);touchButton("设置",this::toggleLiveOptions,false);}
        touchMode=true;
        if(touchMode&&!live){
            tapArea.setContentDescription("轻点显示或隐藏播放控制；左侧上下滑调亮度，右侧上下滑调音量，左右滑调进度");
            keys.setText("左滑区调亮度 · 右滑区调音量 · 横向滑动调进度");
            keys.setTextSize(12);
            swipeHint=text(this,"",20,INK,true);swipeHint.setGravity(Gravity.CENTER);
            pad(swipeHint,16,9);swipeHint.setBackground(shape(this,0xf017242d,8));swipeHint.setVisibility(View.GONE);
            swipeHint.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            FrameLayout.LayoutParams hintFrame=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL);
            hintFrame.topMargin=dp(this,24);frame.addView(swipeHint,hintFrame);
            bindVodSwipe(tapArea);
        }
        if(liveQueue!=null){
            keys.setText("↑↓ 换台   ·   ←→ 切线路   ·   确定 频道   ·   菜单 设置");
            numberBadge=text(this,"",30,GOLD,true);pad(numberBadge,19,10);numberBadge.setBackground(shape(this,0xed101a22,0));
            numberBadge.setVisibility(View.GONE);FrameLayout.LayoutParams digitFrame=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.RIGHT);
            digitFrame.setMargins(0,dp(this,24),dp(this,30),0);frame.addView(numberBadge,digitFrame);
            liveOverlay=new LiveOverlay(this);frame.addView(liveOverlay,new FrameLayout.LayoutParams(-1,-1));
        }
        syncControls();
        video.setOnPreparedListener(mp->{if(!active||terminal)return;handler.removeCallbacks(timeout);ready=true;if(liveQueue!=null)getSharedPreferences(TvBoxActivity.TV_PREFS,0).edit().putString(TvBoxActivity.LAST_LIVE,liveQueue.channels.get(liveIndex).key).apply();duration=video.getDuration();bar.setMax(Math.max(1,duration));touchProgress.setMax(Math.max(1,duration));if(offset>0&&duration>0)seek(Math.min(offset,duration-1));if(wantPlay)video.start();update();reveal();});
        video.setOnCompletionListener(mp->{if(!active||!ready||terminal)return;if(liveQueue!=null){problem();return;}clearVodSwipe();terminal=true;ready=false;syncControls();if(!live)history.save(key,name,0,duration,true);offset=0;handler.removeCallbacks(tick);screen(false);center.setVisibility(View.GONE);
            boolean next=getIntent().getBooleanExtra("next",false);
            AlertDialog.Builder end=new AlertDialog.Builder(this).setTitle(live?"频道已停止播放":"影片已播完").setMessage(name).setOnCancelListener(d->finish());
            if(next)end.setPositiveButton("下一集",(d,w)->{setResult(NEXT_EPISODE);finish();}).setNegativeButton("返回选集",(d,w)->finish());
            else end.setPositiveButton("返回选片",(d,w)->finish()).setNegativeButton(live?"重新打开":"再看一次",(d,w)->load(true));dialog=end.show();});
        video.setOnErrorListener((mp,w,x)->{if(active&&!terminal)problem();return true;});
    }
    private void screen(boolean on){if(on)getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);}
    private void load(boolean replay){clearChannelNumber();clearVodSwipe();handler.removeCallbacksAndMessages(null);ready=false;terminal=false;seekPending=false;dragging=false;drawnSecond=drawnProgress=-1;if(replay){offset=0;wantPlay=true;}center.setText(live?"正在打开频道…":"正在打开影片…");center.setVisibility(View.VISIBLE);panel.setVisibility(View.VISIBLE);status.setText("正在读取");clock.setText("");bar.setProgress(0);touchProgress.setProgress(0);syncControls();
        if(liveQueue!=null){prepareLive();return;}
        try{setSource();handler.postDelayed(timeout,25000);handler.post(tick);}catch(RuntimeException e){problem();}}
    private void setSource(){
        Uri address=Uri.parse(uri);
        if(android.os.Build.VERSION.SDK_INT>=21){video.setVideoURI(address,headers);return;}
        if(headers!=null&&!headers.isEmpty())try{
            VideoView.class.getMethod("setVideoURI",Uri.class,Map.class).invoke(video,address,headers);return;
        }catch(Exception ignored){} // Some KitKat firmwares expose the two-argument API only internally.
        video.setVideoURI(address);
    }
    private void problem(){
        clearVodSwipe();
        if(liveQueue!=null){
            int count=liveQueue.channels.get(liveIndex).lines.size();
            if(++lineTries<Math.min(count,3)){liveLine=(liveLine+1)%count;applyChannel();load(false);return;}
            terminal=true;ready=false;video.stopPlayback();handler.removeCallbacksAndMessages(null);syncControls();screen(false);center.setVisibility(View.GONE);
            dialog=new AlertDialog.Builder(this).setTitle("当前频道暂时无法播放").setMessage(name)
                .setPositiveButton("选择频道",(d,w)->showChannels()).setNeutralButton("重试",(d,w)->tune(liveIndex,liveLine)).setNegativeButton("退出直播",(d,w)->finish()).show();return;
        }
        terminal=true;ready=false;syncControls();video.stopPlayback();handler.removeCallbacksAndMessages(null);screen(false);center.setVisibility(View.GONE);
        dialog=new AlertDialog.Builder(this).setTitle("这部影片暂时无法播放").setMessage("请检查网络或 U 盘是否连接，也可以换个线路重试。若只有此影片失败，可能是机顶盒不支持它的编码。").setPositiveButton("返回选片",(d,w)->finish()).setNegativeButton("重试",(d,w)->load(false)).setOnCancelListener(d->finish()).show();}
    private int position(){int p=Math.max(0,video.getCurrentPosition());if(seekPending){if(Math.abs(p-offset)<1500||SystemClock.uptimeMillis()-seekAt>2500)seekPending=false;else return offset;}return p;}
    private void seek(int target){target=Math.max(0,Math.min(target,duration-1));offset=target;seekPending=true;seekAt=SystemClock.uptimeMillis();video.seekTo(target);renderPosition(target);}
    private void showClock(int p){if(drawnSecond!=p/1000){drawnSecond=p/1000;clock.setText(live?"直播":MediaRules.time(p)+"   /   "+MediaRules.time(duration));}}
    private void renderPosition(int p){
        showClock(p);
        if(drawnProgress!=p){drawnProgress=p;bar.setProgress(p);touchProgress.setProgress(p);}
    }
    private boolean canSeek(){return ready&&!terminal&&!live&&duration>0;}
    private void skip(int delta){
        if(canSeek()){long target=(long)position()+delta;seek((int)Math.max(0L,Math.min(duration-1L,target)));reveal();}
    }
    private TextView touchButton(String label,Runnable click,boolean primary){
        TextView v=text(this,label,16,primary?DARK:INK,true);v.setSingleLine();v.setGravity(Gravity.CENTER);v.setFocusable(false);
        StateListDrawable colors=new StateListDrawable();colors.addState(new int[]{android.R.attr.state_pressed},shape(this,primary?0xffffe3b3:0xff435863,0));
        colors.addState(new int[]{},shape(this,primary?GOLD:0xff2a3d47,0));v.setBackground(colors);v.setOnClickListener(w->click.run());
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,1);if(touchControls.getChildCount()>0)lp.leftMargin=dp(this,6);touchControls.addView(v,lp);return v;
    }
    private void syncControls(){
        bar.setVisibility(!live&&!touchMode?View.VISIBLE:View.GONE);keys.setVisibility(!touchMode||swipeHint!=null?View.VISIBLE:View.GONE);
        touchControls.setVisibility(touchMode?View.VISIBLE:View.GONE);touchProgress.setVisibility(touchMode&&!live?View.VISIBLE:View.GONE);
        touchProgress.setEnabled(canSeek());enable(touchToggle,liveQueue!=null||ready&&!terminal);enable(touchBackwards,canSeek());enable(touchForwards,canSeek());
        touchToggle.setText(liveQueue!=null?"频道":wantPlay?"暂停":"播放");
    }
    private static void enable(View v,boolean enabled){if(v!=null){v.setEnabled(enabled);v.setAlpha(enabled?1f:.52f);}}
    private void tapVideo(){
        if(terminal)return;
        if(!touchMode){touchMode=true;syncControls();reveal();return;}
        if(panel.getVisibility()==View.VISIBLE&&ready&&wantPlay&&video.isPlaying())panel.setVisibility(View.GONE);else reveal();
    }
    private void save(){if(ready&&!terminal){offset=position();if(!live)history.save(key,name,offset,duration,false);lastWrite=SystemClock.uptimeMillis();}}
    private void update(){screen(wantPlay);center.setText("已暂停");center.setVisibility(wantPlay||swipeHint!=null?View.GONE:View.VISIBLE);status.setText((wantPlay?"播放中":"已暂停")+(source==null||source.isEmpty()?"":"   ·   "+source));syncControls();}
    private void reveal(){panel.setVisibility(View.VISIBLE);hideAt=SystemClock.uptimeMillis()+4500;}
    private void playback(boolean play){wantPlay=play;if(play)video.start();else{video.pause();save();}update();reveal();}
    @Override public boolean dispatchKeyEvent(KeyEvent e){int key=e.getKeyCode();boolean toggle=key==23||key==KeyEvent.KEYCODE_ENTER||key==KeyEvent.KEYCODE_NUMPAD_ENTER||key==KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE||key==KeyEvent.KEYCODE_SPACE;
        boolean left=key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_MEDIA_REWIND,right=key==KeyEvent.KEYCODE_DPAD_RIGHT||key==KeyEvent.KEYCODE_MEDIA_FAST_FORWARD;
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
        headers=TvData.headers(TvData.headerObject(line.raw));if(title!=null)title.setText(name);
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
        if(liveOverlay!=null){
            if(liveOverlay.kind()!=LiveOverlay.CLOSED){liveOverlay.close();return;}
            if(!digits.isEmpty()){clearChannelNumber();return;}

        }
        super.onBackPressed();
    }
    @Override protected void onResume(){super.onResume();if(uri==null)return;active=true;if(!terminal)load(false);}
    @Override protected void onPause(){active=false;clearChannelNumber();clearVodSwipe();tuneGeneration++;if(tuning!=null)tuning.cancel(true);handler.removeCallbacksAndMessages(null);if(ready){video.pause();save();}ready=false;video.stopPlayback();screen(false);super.onPause();}
    @Override protected void onSaveInstanceState(Bundle b){super.onSaveInstanceState(b);b.putInt("offset",ready?position():offset);b.putBoolean("play",wantPlay);b.putInt("liveIndex",liveIndex);b.putInt("liveLine",liveLine);}
    @Override protected void onDestroy(){if(tuner!=null)tuner.shutdownNow();if(liveQueue!=null&&isFinishing())TvLive.close(liveQueue.id);handler.removeCallbacksAndMessages(null);if(dialog!=null)dialog.dismiss();super.onDestroy();}
    @Override public void onWindowFocusChanged(boolean f){super.onWindowFocusChanged(f);if(f)fullscreen(this);}
}
