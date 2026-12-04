package cn.localvideo.mobile;

import android.content.Context;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.util.function.IntFunction;
import static cn.localvideo.mobile.Ui.*;

/** The same list is a bottom panel in portrait and a side panel in landscape. */
final class EpisodePicker extends FrameLayout {
    interface Choose { void episode(int index); }
    private final LinearLayout sheet;
    private final ListView list;
    private final Rows rows=new Rows();
    private final TextView title,subtitle;
    private Choose choose;private IntFunction<String> label;private int count,selected;private String selectedLabel;

    EpisodePicker(Context c,Runnable close){
        super(c);setVisibility(GONE);setBackgroundColor(0x76000000);setOnClickListener(v->close.run());
        setAccessibilityPaneTitle("选集");setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        sheet=new LinearLayout(c);sheet.setOrientation(LinearLayout.VERTICAL);sheet.setBackground(shape(c,BG,0));sheet.setClickable(true);pad(sheet,12,8);addView(sheet);
        LinearLayout header=new LinearLayout(c);header.setGravity(Gravity.CENTER_VERTICAL);sheet.addView(header,-1,-2);
        LinearLayout copy=new LinearLayout(c);copy.setOrientation(LinearLayout.VERTICAL);header.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
        title=text(c,"",20,INK,true);copy.addView(title,-1,-2);
        subtitle=text(c,"",13,MUTED,false);subtitle.setSingleLine();subtitle.setEllipsize(TextUtils.TruncateAt.END);
        subtitle.setPadding(0,dp(c,5),0,0);copy.addView(subtitle,-1,-2);
        TextView done=button(c,"关闭");done.setOnClickListener(v->close.run());header.addView(done,-2,-2);
        list=new ListView(c);list.setDivider(null);list.setDividerHeight(dp(c,4));list.setCacheColorHint(0);list.setSelector(selector(c));
        LinearLayout.LayoutParams listSize=new LinearLayout.LayoutParams(-1,0,1);listSize.topMargin=dp(c,12);sheet.addView(list,listSize);
        list.setAdapter(rows);list.setOnItemClickListener((parent,view,index,id)->choose.episode(index));
    }
    boolean isOpen(){return getVisibility()==VISIBLE;}
    void close(){setVisibility(GONE);}
    void open(String heading,String caption,int count,IntFunction<String> label,int index,String selectedLabel,boolean landscape,Choose choose){
        this.count=count;this.label=label;this.selected=index;this.selectedLabel=selectedLabel;this.choose=choose;
        title.setText(heading);subtitle.setText(caption);setAccessibilityPaneTitle(heading);rows.notifyDataSetChanged();
        Context c=getContext();View host=(View)getParent();
        if(landscape){int width=Math.min(dp(c,380),Math.max(dp(c,260),host.getWidth()/2));sheet.setLayoutParams(new LayoutParams(width,-1,Gravity.END));}
        else {int height=Math.min(dp(c,580),Math.max(dp(c,234),host.getHeight()*3/5));sheet.setLayoutParams(new LayoutParams(-1,height,Gravity.BOTTOM));}
        setVisibility(VISIBLE);
        if(list.isInTouchMode())list.setSelectionFromTop(Math.max(0,index-2),0);
        else{list.requestFocus();list.setSelection(Math.max(0,index));}
    }
    private final class Rows extends BaseAdapter {
        @Override public int getCount(){return count;}
        @Override public Object getItem(int index){return label.apply(index);}
        @Override public long getItemId(int index){return index;}
        @Override public View getView(int index,View recycled,ViewGroup parent){
            Context c=getContext();TextView item=recycled instanceof TextView?(TextView)recycled:text(c,"",15,INK,false);
            String name=label.apply(index);boolean playing=index==selected;
            item.setText(playing?name+" · "+selectedLabel:name);item.setTextColor(playing?GOLD:INK);item.setSelected(playing);
            item.setMaxLines(2);item.setEllipsize(TextUtils.TruncateAt.END);item.setMinimumHeight(dp(c,48));pad(item,12,8);
            item.setBackground(tap(c,playing?0xff30444d:PANEL,0));return item;
        }
    }
}
