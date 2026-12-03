package cn.localvideo.mobile;

import android.content.Context;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.HorizontalScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import static cn.localvideo.mobile.Ui.*;

/** Fixed left pane: highlight the active branch separately from the remote's focus. */
final class TvSectionRail extends LinearLayout {
    static final class Node {
        final String title;final int depth;final Runnable open;
        Node(String title,Runnable open){this(title,0,open);}
        Node(String title,int depth,Runnable open){this.title=title;this.depth=depth;this.open=open;}
    }
    private final HorizontalScrollView scroll;
    private final LinearLayout rows;
    private final ArrayList<TextView> buttons=new ArrayList<>();
    private final boolean compact;
    private int active;

    TvSectionRail(Context c,String title){
        super(c);compact=c.getResources().getConfiguration().screenHeightDp<435;
        setOrientation(VERTICAL);setContentDescription(title);
        scroll=new HorizontalScrollView(c);scroll.setFocusable(false);scroll.setHorizontalScrollBarEnabled(false);
        rows=new LinearLayout(c);scroll.addView(rows,new HorizontalScrollView.LayoutParams(-2,-2));
        addView(scroll,new LayoutParams(-1,-2));setPadding(0,0,0,dp(c,12));
    }
    void render(List<Node> nodes,int selected,Runnable up,Runnable right){
        Context c=getContext();active=selected;rows.removeAllViews();buttons.clear();
        for(int i=0;i<nodes.size();i++){
            final int index=i;Node node=nodes.get(i);TextView label=button(c,node.title);
            label.setTextSize(14);label.setMaxLines(2);label.setEllipsize(TextUtils.TruncateAt.END);
            label.setGravity(Gravity.CENTER_VERTICAL|Gravity.LEFT);label.setPadding(dp(c,10+Math.min(node.depth,3)*8),0,dp(c,6),0);
            label.setSelected(i==active);style(label,i==active);
            label.setOnClickListener(v->node.open.run());
            label.setOnKeyListener((v,key,event)->{
                if(key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_ENTER||key==KeyEvent.KEYCODE_NUMPAD_ENTER){if(event.getAction()==KeyEvent.ACTION_UP)v.performClick();return true;}
                if(event.getAction()!=KeyEvent.ACTION_DOWN)return false;
                switch(key){
                    case KeyEvent.KEYCODE_DPAD_UP:up.run();return true;
                    case KeyEvent.KEYCODE_DPAD_DOWN:right.run();return true;
                    case KeyEvent.KEYCODE_DPAD_RIGHT:if(index+1<buttons.size())buttons.get(index+1).requestFocus();return true;
                    case KeyEvent.KEYCODE_DPAD_LEFT:if(index>0)buttons.get(index-1).requestFocus();return true;
                    default:return false;
                }
            });
            LayoutParams size=new LayoutParams(-2,-2);size.rightMargin=dp(c,8);label.setMinHeight(dp(c,compact?48:52));
            rows.addView(label,size);buttons.add(label);
            if(i==active&&i>0)label.post(()->scroll.smoothScrollTo(Math.max(0,label.getLeft()-dp(c,12)),0));
            else if(i==active)label.post(()->scroll.scrollTo(0,0));
        }
    }
    void focusActive(){if(active>=0&&active<buttons.size())buttons.get(active).requestFocusFromTouch();}
}
