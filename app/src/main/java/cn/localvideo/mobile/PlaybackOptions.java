package cn.localvideo.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.MediaPlayer;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.VideoView;
import java.util.Date;
import static cn.localvideo.mobile.Ui.*;

/** Video display options and small playback controls shared by both Android editions. */
final class PlaybackOptions {
    private static final float[] RATES={.5f,.75f,1f,1.25f,1.5f,1.75f,2f};
    private static final String[] LABELS={"0.5×","0.75×","1×","1.25×","1.5×","1.75×","2×"};
    interface RateSelection {void select(float rate);}
    static String rateLabel(float rate){return LABELS[index(rate)];}
    private static int index(float rate){for(int i=0;i<RATES.length;i++)if(rate==RATES[i])return i;return 2;}
    static AlertDialog chooseRate(Activity owner,float rate,RateSelection callback){
        int current=index(rate);
        AlertDialog dialog=new AlertDialog.Builder(owner).setTitle("播放倍速")
            .setSingleChoiceItems(LABELS,current,(window,i)->{window.dismiss();callback.select(RATES[i]);})
            .setNegativeButton("返回",null).create();
        dialog.show();dialog.getListView().setSelection(current);return dialog;
    }
    /** Keep VideoView's normal measurement unless fullscreen stretch is selected. */
    static final class NativeVideo extends VideoView {
        private boolean fill;
        private MediaPlayer player;
        private float appliedRate=1f;
        NativeVideo(Context context){super(context);}
        void fill(boolean fill){if(this.fill!=fill){this.fill=fill;requestLayout();}}
        @Override public void setOnPreparedListener(MediaPlayer.OnPreparedListener listener){
            super.setOnPreparedListener(mp->{player=mp;appliedRate=1f;if(listener!=null)listener.onPrepared(mp);});
        }
        @Override public void stopPlayback(){player=null;super.stopPlayback();}
        boolean rate(float rate){
            if(Build.VERSION.SDK_INT<23||player==null)return rate==1f;
            if(rate==appliedRate)return true;
            try{player.setPlaybackParams(player.getPlaybackParams().setSpeed(rate));appliedRate=rate;return true;}
            catch(IllegalArgumentException|IllegalStateException unsupported){return false;}
        }
        @Override protected void onMeasure(int widthSpec,int heightSpec){
            if(fill)setMeasuredDimension(MeasureSpec.getSize(widthSpec),MeasureSpec.getSize(heightSpec));
            else super.onMeasure(widthSpec,heightSpec);
        }
    }

    static final class TapArea extends View {
        private boolean top;
        TapArea(Context context){super(context);}
        @Override public boolean dispatchTouchEvent(MotionEvent e){
            if(e.getActionMasked()==MotionEvent.ACTION_DOWN)top=e.getY()<=dp(getContext(),88);
            if(e.getActionMasked()==MotionEvent.ACTION_CANCEL)top=false;
            return super.dispatchTouchEvent(e);
        }
        boolean takeTopTap(){boolean selected=top;top=false;return selected;}
    }

    static final class Status {
        private final Activity owner;
        private final Handler handler;
        private final TextView view;
        private final Runnable hide;
        Status(Activity owner,FrameLayout controls,Handler handler,int topMargin){
            this.owner=owner;this.handler=handler;
            view=text(owner,"",14,INK,true);view.setGravity(Gravity.CENTER);pad(view,12,6);view.setBackground(shape(owner,0xe6101a22,12));
            view.setVisibility(View.GONE);view.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL);
            lp.topMargin=dp(owner,topMargin);controls.addView(view,lp);
            hide=()->view.setVisibility(View.GONE);
        }
        void show(){
            String now=DateFormat.getTimeFormat(owner).format(new Date());
            Intent battery=owner.registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if(battery!=null&&battery.getBooleanExtra(BatteryManager.EXTRA_PRESENT,true)){
                int level=battery.getIntExtra(BatteryManager.EXTRA_LEVEL,-1),scale=battery.getIntExtra(BatteryManager.EXTRA_SCALE,0);
                if(level>=0&&scale>0&&level<=scale)now+="   ·   电量 "+Math.round(100f*level/scale)+"%";
            }
            view.setText(now);view.setVisibility(View.VISIBLE);handler.removeCallbacks(hide);handler.postDelayed(hide,4000);
        }
        void clear(){handler.removeCallbacks(hide);hide.run();}
    }
}
