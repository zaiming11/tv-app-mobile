package cn.localvideo.mobile;

import android.content.Context;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import java.util.List;
import static cn.localvideo.mobile.Ui.*;

/** A two-column live drawer over the picture. Only the visible list rows are created. */
final class LiveOverlay extends FrameLayout {
    interface Choice {void choose(int index);}
    interface Contents {Page forSection(int section);}
    static final class Page {
        final List<String> rows;final int marked;final Choice choose;
        Page(List<String> rows,int marked,Choice choose){this.rows=rows;this.marked=marked;this.choose=choose;}
    }
    static final int CLOSED=0, CHANNELS=1, OPTIONS=2;
    private final LinearLayout drawer;
    private final TextView heading,footer,leftLabel,rightLabel;
    private final ListView sections,items;
    private final Rows sectionRows=new Rows(),itemRows=new Rows();
    private final boolean compact;
    private int kind=CLOSED,section,render;
    private Contents contents;private Page page;

    LiveOverlay(Context c){
        super(c);
        compact=c.getResources().getConfiguration().screenHeightDp<435;
        setVisibility(GONE);setFocusable(false);
        setBackgroundColor(0x430b1218);setOnClickListener(v->close());
        drawer=new LinearLayout(c);drawer.setOrientation(LinearLayout.VERTICAL);drawer.setClickable(true);
        drawer.setBackgroundColor(0xf5101a22);pad(drawer,compact?14:20,compact?12:19);
        addView(drawer,new LayoutParams(dp(c,380),-1,Gravity.LEFT));
        LinearLayout mast=new LinearLayout(c);mast.setGravity(Gravity.CENTER_VERTICAL);
        drawer.addView(mast,-1,dp(c,compact?45:54));
        heading=text(c,"",compact?23:28,INK,true);heading.setSingleLine();heading.setEllipsize(TextUtils.TruncateAt.END);
        mast.addView(heading,new LinearLayout.LayoutParams(0,-1,1));
        TextView close=text(c,"关闭",compact?16:18,MUTED,true);close.setGravity(Gravity.CENTER);close.setContentDescription("关闭直播面板");
        close.setBackground(shape(c,PANEL,0));close.setClickable(true);close.setFocusable(false);close.setOnClickListener(v->close());
        mast.addView(close,dp(c,68),dp(c,48));
        LinearLayout columns=new LinearLayout(c);drawer.addView(columns,new LinearLayout.LayoutParams(-1,0,1));
        leftLabel=text(c,"",compact?14:16,MUTED,true);rightLabel=text(c,"",compact?14:16,MUTED,true);
        LinearLayout left=column(c,leftLabel),right=column(c,rightLabel);
        columns.addView(left,new LinearLayout.LayoutParams(0,-1,36));
        LinearLayout.LayoutParams rightSize=new LinearLayout.LayoutParams(0,-1,64);rightSize.leftMargin=dp(c,compact?8:12);columns.addView(right,rightSize);
        sections=rows(c,left,sectionRows);items=rows(c,right,itemRows);
        footer=text(c,"",compact?13:15,MUTED,false);footer.setMaxLines(2);pad(footer,0,8);drawer.addView(footer,-1,-2);
        sections.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            @Override public void onItemSelected(android.widget.AdapterView<?> parent,View view,int position,long id){
                if(kind!=CLOSED&&sections.hasFocus())selectSection(position);
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent){}
        });
        sections.setOnItemClickListener((list,v,i,id)->{selectSection(i);focusItems();});
        items.setOnItemClickListener((list,v,i,id)->{if(page!=null&&i>=0&&i<page.rows.size())page.choose.choose(i);});
    }
    private static LinearLayout column(Context c,TextView label){
        LinearLayout box=new LinearLayout(c);box.setOrientation(LinearLayout.VERTICAL);pad(label,8,0);
        box.addView(label,-1,dp(c,37));return box;
    }
    private ListView rows(Context c,LinearLayout column,Rows adapter){
        ListView view=new ListView(c);view.setId(View.generateViewId());view.setFocusable(true);view.setItemsCanFocus(false);
        view.setDivider(null);view.setDividerHeight(dp(c,4));view.setCacheColorHint(0);
        view.setDrawSelectorOnTop(true);view.setSelector(shape(c,0x08ffd48a,GOLD));
        view.setAdapter(adapter);column.addView(view,new LinearLayout.LayoutParams(-1,0,1));return view;
    }
    int kind(){return kind;}
    int section(){return section;}
    void open(int kind,String title,String left,String right,String hint,List<String> groups,int initial,Contents contents){
        this.kind=kind;this.contents=contents;
        int ticket=++render;
        int screenWidth=getResources().getDisplayMetrics().widthPixels;
        int width=Math.min(screenWidth,kind==CHANNELS?Math.min(dp(getContext(),540),Math.max(dp(getContext(),350),(int)(screenWidth*.53f)))
            :Math.min(dp(getContext(),494),Math.max(dp(getContext(),350),(int)(screenWidth*.49f))));
        drawer.setLayoutParams(new LayoutParams(width,-1,kind==CHANNELS?Gravity.LEFT:Gravity.RIGHT));
        heading.setText(title);leftLabel.setText(left);rightLabel.setText(right);footer.setText(hint);
        sections.clearFocus();items.clearFocus();
        section=Math.max(0,Math.min(initial,groups.size()-1));sectionRows.replace(groups,section);
        page=contents.forSection(section);itemRows.replace(page.rows,page.marked);
        sections.setSelection(section);items.setSelection(Math.max(0,page.marked));
        setVisibility(VISIBLE);
        post(()->{if(kind()!=CLOSED&&render==ticket)focusItems();});
    }
    void close(){kind=CLOSED;render++;setVisibility(GONE);}
    void refreshItems(){if(kind!=CLOSED)showSection();}
    private void selectSection(int value){
        if(kind==CLOSED||value==section||value<0||value>=sectionRows.getCount())return;
        section=value;sectionRows.marked=section;sectionRows.notifyDataSetChanged();showSection();
    }
    private void showSection(){page=contents.forSection(section);itemRows.replace(page.rows,page.marked);items.setSelection(Math.max(0,page.marked));}
    private void focusItems(){if(page==null||page.rows.isEmpty())return;items.requestFocusFromTouch();if(items.getSelectedItemPosition()<0)items.setSelection(Math.max(0,page.marked));}
    boolean routeKey(KeyEvent e){
        if(kind==CLOSED)return false;
        int key=e.getKeyCode();boolean left=key==KeyEvent.KEYCODE_DPAD_LEFT,right=key==KeyEvent.KEYCODE_DPAD_RIGHT;
        if(left||right){
            if(e.getAction()==KeyEvent.ACTION_DOWN&&e.getRepeatCount()==0){
                if(left){sections.requestFocusFromTouch();sections.setSelection(section);}else focusItems();
            }return true;
        }
        if(key==KeyEvent.KEYCODE_DPAD_DOWN||key==KeyEvent.KEYCODE_DPAD_UP){
            if(!sections.hasFocus()&&!items.hasFocus()){if(e.getAction()==KeyEvent.ACTION_DOWN)focusItems();return true;}
        }
        if(key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_ENTER||key==KeyEvent.KEYCODE_NUMPAD_ENTER){
            if(e.getAction()==KeyEvent.ACTION_UP){
                if(sections.hasFocus()){selectSection(sections.getSelectedItemPosition());focusItems();}
                else if(items.hasFocus()&&page!=null){int i=items.getSelectedItemPosition();if(i>=0&&i<page.rows.size())page.choose.choose(i);}
                else focusItems();
            }return true;
        }
        return false;
    }
    private final class Rows extends BaseAdapter {
        private List<String> labels=java.util.Collections.emptyList();private int marked=-1;
        void replace(List<String> rows,int marked){labels=rows;this.marked=marked;notifyDataSetChanged();}
        @Override public int getCount(){return labels.size();}
        @Override public Object getItem(int i){return labels.get(i);}
        @Override public long getItemId(int i){return i;}
        @Override public View getView(int i,View recycled,ViewGroup parent){
            Context c=getContext();TextView row=recycled instanceof TextView?(TextView)recycled:text(c,"",compact?17:21,INK,true);
            row.setMinHeight(dp(c,compact?48:55));pad(row,10,3);
            row.setSingleLine();row.setEllipsize(TextUtils.TruncateAt.END);row.setText(labels.get(i));
            row.setActivated(i==marked);row.setTextColor(i==marked?GOLD:INK);
            row.setBackground(shape(c,i==marked?0xff344854:PANEL,0));return row;
        }
    }
}
