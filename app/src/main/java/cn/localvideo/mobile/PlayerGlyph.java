package cn.localvideo.mobile;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.widget.ImageView;
import static cn.localvideo.mobile.Ui.*;

/** One 24 dp icon set for the playback overlay. All buttons have spoken labels. */
final class PlayerGlyph extends Drawable {
    enum Type { PLAY, PAUSE, REWIND, FORWARD, PORTRAIT_FULL, LANDSCAPE_FULL, LOCK, UNLOCK, CHANNELS, PREVIOUS, NEXT, SETTINGS, DOWNLOAD, DOWNLOADED }
    private final Type type;
    private final int size;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    PlayerGlyph(Context c,Type type){this(c,type,false);}
    PlayerGlyph(Context c,Type type,boolean selected){this.type=type;size=dp(c,24);p.setColor(selected?GOLD:INK);p.setStrokeWidth(1.8f);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);}
    static void apply(ImageView button,Type type,String label){apply(button,type,label,false);}
    static void apply(ImageView button,Type type,String label,boolean selected){
        button.setImageDrawable(new PlayerGlyph(button.getContext(),type,selected));button.setSelected(selected);button.setContentDescription(label);button.setTooltipText(label);
    }
    @Override public int getIntrinsicWidth(){return size;}
    @Override public int getIntrinsicHeight(){return size;}
    @Override public void draw(Canvas c){
        Rect b=getBounds();int saved=c.save();c.translate(b.left,b.top);c.scale(b.width()/24f,b.height()/24f);p.setStyle(Paint.Style.STROKE);
        switch(type){
            case PLAY:fill(c,8,4,20,12,8,20);break;
            case PAUSE:p.setStyle(Paint.Style.FILL);c.drawRoundRect(7,5,10,19,1,1,p);c.drawRoundRect(14,5,17,19,1,1,p);break;
            case REWIND:case FORWARD:
                if(type==Type.REWIND){c.save();c.translate(24,0);c.scale(-1,1);}
                c.drawArc(4,4,20,20,-42,314,false,p);line(c,17,3,20,7,15,7);
                if(type==Type.REWIND)c.restore();
                p.setStyle(Paint.Style.FILL);p.setTextAlign(Paint.Align.CENTER);p.setTextSize(7.6f);p.setTypeface(Typeface.DEFAULT_BOLD);c.drawText("10",12,15,p);break;
            case PORTRAIT_FULL:case LANDSCAPE_FULL:
                line(c,8,3,3,3,3,8);line(c,16,3,21,3,21,8);line(c,8,21,3,21,3,16);line(c,16,21,21,21,21,16);
                p.setStyle(Paint.Style.FILL);p.setTextAlign(Paint.Align.CENTER);p.setTextSize(11);p.setTypeface(Typeface.DEFAULT_BOLD);
                Paint.FontMetrics metrics=p.getFontMetrics();c.drawText(type==Type.PORTRAIT_FULL?"竖":"横",12,12-(metrics.ascent+metrics.descent)/2,p);break;
            case LOCK:case UNLOCK:
                c.drawRoundRect(5,10,19,21,2,2,p); if(type==Type.LOCK)c.drawArc(8,3,16,14,180,180,false,p);else c.drawArc(11,3,20,14,180,180,false,p);
                c.drawLine(12,14,12,17,p);break;
            case CHANNELS:
                for(int i=0;i<3;i++){int y=6+6*i;c.drawCircle(5,y,.8f,p);c.drawLine(9,y,20,y,p);}break;
            case PREVIOUS:line(c,13,5,6,12,13,19);c.drawLine(17,6,17,18,p);break;
            case NEXT:line(c,11,5,18,12,11,19);c.drawLine(7,6,7,18,p);break;
            case DOWNLOAD:case DOWNLOADED:
                line(c,4,16,4,20,20,20,20,16);
                if(type==Type.DOWNLOADED)line(c,7,11,10.5f,14.5f,17,7);
                else {c.drawLine(12,4,12,15,p);line(c,8,11,12,15,16,11);}break;
            case SETTINGS:
                c.drawLine(4,7,20,7,p);c.drawLine(4,17,20,17,p);p.setStyle(Paint.Style.FILL);c.drawCircle(9,7,2.4f,p);c.drawCircle(15,17,2.4f,p);break;
        }
        c.restoreToCount(saved);
    }
    private void fill(Canvas c,float... xy){p.setStyle(Paint.Style.FILL);path(c,true,xy);}
    private void line(Canvas c,float... xy){path(c,false,xy);}
    private void path(Canvas c,boolean close,float... xy){Path path=new Path();path.moveTo(xy[0],xy[1]);for(int i=2;i<xy.length;i+=2)path.lineTo(xy[i],xy[i+1]);if(close)path.close();c.drawPath(path,p);}
    @Override public void setAlpha(int a){p.setAlpha(a);}
    @Override public void setColorFilter(ColorFilter f){p.setColorFilter(f);}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}
