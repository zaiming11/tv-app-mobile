package cn.localvideo.mobile;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import static cn.localvideo.mobile.Ui.*;

/** The handset's five destinations use the same icon stroke and selected state. */
final class MobileNav extends LinearLayout {
    private static final String[] LABELS={"首页","记录","搜索","直播","更多"};
    interface Select { void open(int index); }
    private final LinearLayout[] cells=new LinearLayout[LABELS.length];
    private final TextView[] names=new TextView[LABELS.length];
    private final ImageView[] icons=new ImageView[LABELS.length];
    MobileNav(Context c,Select select){
        super(c);setBackgroundColor(PANEL);setGravity(Gravity.CENTER);setFocusable(false);
        for(int i=0;i<LABELS.length;i++){
            final int index=i;
            LinearLayout cell=cells[i]=new LinearLayout(c);cell.setOrientation(VERTICAL);cell.setGravity(Gravity.CENTER);
            cell.setFocusable(true);cell.setClickable(true);cell.setContentDescription(LABELS[i]);
            ImageView icon=icons[i]=new ImageView(c);icon.setScaleType(ImageView.ScaleType.CENTER);cell.addView(icon,dp(c,48),dp(c,29));
            TextView name=names[i]=text(c,LABELS[i],12,MUTED,false);name.setSingleLine();name.setGravity(Gravity.CENTER);
            cell.addView(name,-1,-2);addView(cell);cell.setOnClickListener(v->select.open(index));
        }
        arrange(false);choose(0);
    }
    View item(int index){return cells[index];}
    void arrange(boolean rail){
        setOrientation(rail?VERTICAL:HORIZONTAL);
        for(View cell:cells)cell.setLayoutParams(rail?new LayoutParams(-1,0,1):new LayoutParams(0,-1,1));
    }
    void choose(int current){
        for(int i=0;i<cells.length;i++){
            boolean active=i==current;cells[i].setSelected(active);names[i].setTextColor(active?GOLD:MUTED);
            icons[i].setImageDrawable(new Symbol(getContext(),i,active?GOLD:MUTED));
            icons[i].setBackground(active?shape(getContext(),0xff36424a,0):null);
            cells[i].setBackground(tap(getContext(),0x00000000,0));
        }
    }
    static ImageView back(Context c,Runnable action){
        ImageView v=new ImageView(c);v.setScaleType(ImageView.ScaleType.CENTER);v.setImageDrawable(new Symbol(c,5,INK));
        v.setContentDescription("返回");v.setFocusable(true);v.setBackground(tap(c,0x00000000,0));v.setOnClickListener(w->action.run());return v;
    }
    private static final class Symbol extends Drawable {
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);private final int key,size;
        Symbol(Context c,int key,int color){this.key=key;size=dp(c,24);p.setColor(color);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.65f);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);}
        @Override public int getIntrinsicWidth(){return size;}@Override public int getIntrinsicHeight(){return size;}
        @Override public void draw(Canvas canvas){
            Rect b=getBounds();int saved=canvas.save();canvas.translate(b.left,b.top);canvas.scale(b.width()/24f,b.height()/24f);
            Path path=new Path();
            switch(key){
                case 0:path.moveTo(3,10);path.lineTo(12,3);path.lineTo(21,10);path.lineTo(21,21);path.lineTo(15,21);path.lineTo(15,15);path.lineTo(9,15);path.lineTo(9,21);path.lineTo(3,21);path.close();canvas.drawPath(path,p);break;
                case 1:canvas.drawCircle(12,12,8.5f,p);canvas.drawLine(12,7,12,12,p);canvas.drawLine(12,12,16,14,p);break;
                case 2:canvas.drawCircle(10.4f,10.4f,6,p);canvas.drawLine(15,15,21,21,p);break;
                case 3:canvas.drawRoundRect(3,6,21,20,2,2,p);path.moveTo(8,3);path.lineTo(12,6);path.lineTo(16,3);canvas.drawPath(path,p);break;
                case 4:for(int i=0;i<3;i++)canvas.drawCircle(5+i*7,12,1,p);break;
                default:path.moveTo(13,5);path.lineTo(6,12);path.lineTo(13,19);canvas.drawPath(path,p);canvas.drawLine(6,12,20,12,p);
            }
            canvas.restoreToCount(saved);
        }
        @Override public void setAlpha(int a){p.setAlpha(a);}@Override public void setColorFilter(ColorFilter f){p.setColorFilter(f);}
        @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
}
