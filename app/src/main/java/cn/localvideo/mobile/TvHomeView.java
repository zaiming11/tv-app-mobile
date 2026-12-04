package cn.localvideo.mobile;

import android.content.Context;
import android.app.AlertDialog;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.text.TextUtils;
import android.view.*;
import android.util.SparseIntArray;
import android.util.SparseArray;
import android.widget.*;
import java.util.*;
import java.util.concurrent.Callable;
import static cn.localvideo.mobile.Ui.*;

/** Scrollable phone page with touch-sized filters and a responsive poster grid. */
final class TvHomeView extends LinearLayout {
    private static final int SEARCH=2,CATEGORIES=3,FILMS=4;
    static final int FIRST_FILM=FILMS*1000,FIRST_CATEGORY=CATEGORIES*1000,FIRST_SEARCH=SEARCH*1000;
    interface Query {void run(String query);}
    static final class Search {
        final String hint, submitLabel; final Query query; final Runnable chooseSite; final boolean url; String text="";
        Search(String hint,Query query,Runnable chooseSite){this(hint,"搜索",query,chooseSite,false);}
        Search(String hint,String label,Query query,Runnable chooseSite,boolean url){this.hint=hint;submitLabel=label;this.query=query;this.chooseSite=chooseSite;this.url=url;}
    }
    interface Toggle {boolean run();}
    static final class Card {
        final String title,detail;final Runnable action;final TvData.Media art;final boolean active;final Toggle toggle;final Callable<TvData.Media> alternate;
        Card(String t,String d,Runnable a){this(t,d,a,null);}
        Card(String t,String d,Runnable a,TvData.Media art){this(t,d,a,art,false);}
        Card(String t,String d,Runnable a,TvData.Media art,boolean active){this(t,d,a,art,active,null);}
        Card(String t,String d,Runnable a,TvData.Media art,boolean active,Toggle toggle){this(t,d,a,art,active,toggle,null);}
        Card(String t,String d,Runnable a,TvData.Media art,boolean active,Toggle toggle,Callable<TvData.Media> alternate){title=t;detail=d;action=a;this.art=art;this.active=active;this.toggle=toggle;this.alternate=alternate;}
    }
    static final class Model {
        final ArrayList<Card> headers=new ArrayList<>(), history=new ArrayList<>(), categories=new ArrayList<>(), films=new ArrayList<>();
        String caption="",title="",description="",source="",categoriesTitle="",itemsTitle="",sidebarTitle="";boolean showStructure=true,posterTiles=true,detail=false;TvData.Media hero;Search search;
    }
    static final class Position {
        final int y;final SparseIntArray strips;
        Position(int y,SparseIntArray strips){this.y=y;this.strips=strips;}
    }
    private final LinearLayout vertical;
    private final ScrollView contentScroll;
    private final SparseArray<HorizontalScrollView> strips=new SparseArray<>();
    private final ArrayList<ArrayList<View>> targets=new ArrayList<>();
    private boolean compact;
    private Runnable leave;private boolean posterTiles;
    private int focus;
    private View lastContent;private boolean preferSearch;
    private TextView caption;
    TvHomeView(Context c){
        super(c);setOrientation(VERTICAL);setFocusable(false);
        contentScroll=scroller(c);vertical=new LinearLayout(c);vertical.setOrientation(VERTICAL);vertical.setPadding(0,0,0,dp(c,20));
        contentScroll.addView(vertical,new ScrollView.LayoutParams(-1,-2));addView(contentScroll,-1,-1);
    }
    private static ScrollView scroller(Context c){
        ScrollView view=new ScrollView(c);view.setFocusable(false);view.setVerticalScrollBarEnabled(false);return view;
    }
    int selected(){return focus;}
    void setCaption(String value){if(caption!=null)caption.setText(value);}
    Position position(){
        SparseIntArray saved=new SparseIntArray();for(int i=0;i<strips.size();i++)saved.put(strips.keyAt(i),strips.valueAt(i).getScrollX());
        return new Position(contentScroll.getScrollY(),saved);
    }
    void restore(Position saved){
        for(int i=0;i<strips.size();i++)strips.valueAt(i).scrollTo(saved==null?0:saved.strips.get(strips.keyAt(i)),0);
        contentScroll.scrollTo(0,saved==null?0:saved.y);
    }
    void render(Model model,int selection,Runnable left){
        leave=left;focus=selection;posterTiles=model.posterTiles;preferSearch=!model.sidebarTitle.isEmpty()&&model.films.isEmpty();lastContent=null;vertical.removeAllViews();
        targets.clear();strips.clear();caption=null;
        compact=getResources().getConfiguration().screenHeightDp<435;
        if(model.detail)hero(model);
        else if(!model.title.isEmpty()){TextView title=text(getContext(),model.title,22,INK,true);title.setMaxLines(2);title.setEllipsize(TextUtils.TruncateAt.END);vertical.addView(title,-1,-2);}
        Context c=getContext();int width=Math.max(176,getResources().getConfiguration().screenWidthDp-gutter(c)*2-(wide(c)?80:0));
        int cols=posterTiles?Math.min(6,Math.max(2,(width+8)/106)):Math.min(5,Math.max(2,(width+8)/110));
        int cardWidth=(width-(cols-1)*8)/cols;
        int posterHeight=Math.min(230,(int)(cardWidth*1.36f))+Math.round(58*Math.max(1,getResources().getConfiguration().fontScale));
        track("",model.headers,0,48,Math.min(172,(width-8)/2),false,false);
        track(model.showStructure&&!model.history.isEmpty()?"继续观看":"",model.history,1,102+Math.round(55*Math.max(1,getResources().getConfiguration().fontScale)),92,true,true);
        search(model.search);
        track(model.showStructure?"":model.sidebarTitle.isEmpty()?model.categoriesTitle:model.sidebarTitle,model.categories,CATEGORIES,48,model.detail?106:98,false,false);
        if(!model.itemsTitle.isEmpty()){TextView section=text(getContext(),model.itemsTitle,compact?17:21,INK,true);section.setPadding(0,dp(getContext(),8),0,0);vertical.addView(section,-1,-2);}
        if(!model.caption.isEmpty()){caption=text(getContext(),model.caption,compact?13:15,MUTED,false);caption.setPadding(0,dp(getContext(),5),0,dp(getContext(),3));caption.setMaxLines(2);caption.setEllipsize(TextUtils.TruncateAt.END);vertical.addView(caption,-1,-2);}
        for(int start=0;start<model.films.size();start+=cols){
            ArrayList<Card> films=new ArrayList<>(model.films.subList(start,Math.min(start+cols,model.films.size())));
            track("",films,FILMS+start/cols,posterTiles?posterHeight:58,cardWidth,true,posterTiles);
        }
    }
    private void goLeft(){
        leave.run();
    }
    private void recordContentFocus(View view,int group,int index){focus=group*1000+index;lastContent=view;}
    private void section(String title){
        Context c=getContext();TextView label=text(c,title,compact?17:21,INK,true);
        label.setPadding(0,dp(c,compact?5:10),0,dp(c,compact?3:5));vertical.addView(label,-1,-2);
    }
    private void search(Search search){
        ArrayList<View> row=new ArrayList<>();targets.add(row);if(search==null)return;
        Context c=getContext();LinearLayout strip=new LinearLayout(c);strip.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams area=new LinearLayout.LayoutParams(-1,dp(c,48));area.topMargin=dp(c,8);area.bottomMargin=dp(c,6);vertical.addView(strip,area);
        final EditText field;
        if(search.query!=null){
            field=new EditText(c);field.setSingleLine();field.setInputType(InputType.TYPE_CLASS_TEXT|(search.url?InputType.TYPE_TEXT_VARIATION_URI:0));
            field.setImeOptions(EditorInfo.IME_ACTION_SEARCH|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
            field.setTextSize(15);field.setTextColor(INK);field.setHintTextColor(MUTED);field.setHint(search.hint);
            field.setText(search.text);field.setSelection(field.length());field.setSelectAllOnFocus(search.url);pad(field,13,3);field.setBackground(shape(c,PANEL,0));
            field.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){search.text=s.toString();}public void afterTextChanged(Editable s){}});
            field.setOnFocusChangeListener((v,f)->{v.setBackground(shape(c,PANEL,f?GOLD:0));if(f)recordContentFocus(v,SEARCH,0);});
            strip.addView(field,new LinearLayout.LayoutParams(0,-1,1));row.add(field);
        }else{
            field=null;TextView message=text(c,search.hint,compact?15:17,MUTED,false);message.setSingleLine();message.setEllipsize(TextUtils.TruncateAt.END);
            pad(message,13,3);message.setBackground(shape(c,PANEL,0));strip.addView(message,new LinearLayout.LayoutParams(0,-1,1));
        }
        Runnable submit=()->{
            if(field==null){search.chooseSite.run();return;}
            String query=field.getText().toString().trim();if(query.isEmpty()){field.requestFocusFromTouch();field.setError(search.url?"请输入直播源地址":"请输入片名");return;}
            InputMethodManager ime=(InputMethodManager)c.getSystemService(Context.INPUT_METHOD_SERVICE);
            if(ime!=null)ime.hideSoftInputFromWindow(field.getWindowToken(),0);
            search.query.run(query);
        };
        TextView button=button(c,field==null?"选片源":search.submitLabel);button.setTextSize(15);button.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(c,field==null?87:78),-1);lp.leftMargin=dp(c,8);strip.addView(button,lp);row.add(button);
        int buttonIndex=row.size()-1;
        button.setOnFocusChangeListener((v,f)->{style(button,false);if(f)recordContentFocus(v,SEARCH,buttonIndex);});button.setOnClickListener(v->submit.run());
        button.setOnKeyListener((v,key,e)->{
            if(e.getAction()!=KeyEvent.ACTION_DOWN)return false;
            if(key==KeyEvent.KEYCODE_DPAD_UP){move(SEARCH,0,-1);return true;}
            if(key==KeyEvent.KEYCODE_DPAD_DOWN){move(SEARCH,0,1);return true;}
            if(key==KeyEvent.KEYCODE_DPAD_LEFT){if(field!=null)field.requestFocus();else goLeft();return true;}
            return key==KeyEvent.KEYCODE_DPAD_RIGHT;
        });
        if(field==null)return;
        field.setOnEditorActionListener((v,id,e)->{if(id!=EditorInfo.IME_ACTION_SEARCH)return false;submit.run();return true;});
        field.setOnKeyListener((v,key,e)->{
            if(key==KeyEvent.KEYCODE_DPAD_CENTER){if(e.getAction()==KeyEvent.ACTION_UP){InputMethodManager ime=(InputMethodManager)c.getSystemService(Context.INPUT_METHOD_SERVICE);if(ime!=null)ime.showSoftInput(field,InputMethodManager.SHOW_IMPLICIT);}return true;}
            if(key==KeyEvent.KEYCODE_ENTER||key==KeyEvent.KEYCODE_NUMPAD_ENTER){if(e.getAction()==KeyEvent.ACTION_UP)submit.run();return true;}
            if(e.getAction()!=KeyEvent.ACTION_DOWN)return false;
            if(key==KeyEvent.KEYCODE_DPAD_UP){move(SEARCH,0,-1);return true;}
            if(key==KeyEvent.KEYCODE_DPAD_DOWN){move(SEARCH,0,1);return true;}
            if(key==KeyEvent.KEYCODE_DPAD_LEFT&&field.getSelectionStart()==0&&field.getSelectionEnd()==0){goLeft();return true;}
            if(key==KeyEvent.KEYCODE_DPAD_RIGHT&&field.getSelectionEnd()==field.length()&&field.getSelectionStart()==field.getSelectionEnd()){button.requestFocus();return true;}
            return false;
        });
    }
    private void hero(Model m){
        Context c=getContext();LinearLayout band=new LinearLayout(c);band.setGravity(Gravity.CENTER_VERTICAL);vertical.addView(band,-1,dp(c,compact?146:170));
        FrameLayout cover=new FrameLayout(c);cover.setBackground(shape(c,0xff233641,0));cover.setClipToOutline(true);band.addView(cover,dp(c,compact?96:108),-1);
        TextView mark=text(c,"▶",compact?27:36,GOLD,true);mark.setGravity(Gravity.CENTER);cover.addView(mark,new FrameLayout.LayoutParams(-1,-1));
        ImageView image=new ImageView(c);image.setScaleType(ImageView.ScaleType.CENTER_CROP);cover.addView(image,new FrameLayout.LayoutParams(-1,-1));if(m.hero!=null)image.post(()->TvArtwork.load(image,m.hero));
        LinearLayout copy=new LinearLayout(c);copy.setOrientation(1);copy.setGravity(Gravity.CENTER_VERTICAL);LinearLayout.LayoutParams textWidth=new LinearLayout.LayoutParams(0,-1,1);textWidth.leftMargin=dp(c,compact?12:19);band.addView(copy,textWidth);
        TextView title=text(c,m.title,22,INK,true);title.setMaxLines(2);title.setEllipsize(TextUtils.TruncateAt.END);copy.addView(title,-1,-2);
        TextView source=text(c,m.source,compact?13:16,GOLD,false);source.setSingleLine();source.setEllipsize(TextUtils.TruncateAt.END);source.setPadding(0,dp(c,5),0,dp(c,5));copy.addView(source,-1,-2);
        TextView desc=text(c,m.description,14,MUTED,false);desc.setMaxLines(4);desc.setEllipsize(TextUtils.TruncateAt.END);copy.addView(desc,-1,-2);
        if(!m.description.isEmpty())desc.post(()->{
            android.text.Layout layout=desc.getLayout();
            if(desc.getParent()!=copy||band.getParent()!=vertical||layout==null||layout.getLineCount()==0||layout.getEllipsisCount(layout.getLineCount()-1)==0)return;
            TextView more=button(c,"完整简介");more.setOnClickListener(v->new AlertDialog.Builder(c).setTitle(m.title).setMessage(m.description).setPositiveButton("关闭",null).show());
            vertical.addView(more,1,new LinearLayout.LayoutParams(-2,-2));
        });
    }
    boolean focusSelected(){
        int row=focus/1000,col=focus%1000;
        if(row<targets.size()&&!targets.get(row).isEmpty())return targets.get(row).get(Math.min(col,targets.get(row).size()-1)).requestFocusFromTouch();
        for(int i=targets.size()-1;i>=0;i--)if(!targets.get(i).isEmpty())return targets.get(i).get(0).requestFocusFromTouch();return false;
    }
    private void track(String title,ArrayList<Card> cards,int group,int height,int width,boolean showDetails,boolean poster){
        Context c=getContext();ArrayList<View> row=new ArrayList<>();targets.add(row);
        if(!title.isEmpty())section(title);
        if(cards.isEmpty())return;
        HorizontalScrollView strip=new HorizontalScrollView(c);strip.setHorizontalScrollBarEnabled(false);strip.setFocusable(false);strip.setClipToPadding(false);strips.put(group,strip);
        LinearLayout lane=new LinearLayout(c);lane.setClipChildren(false);strip.addView(lane,new HorizontalScrollView.LayoutParams(-2,-1));
        LinearLayout.LayoutParams stripe=new LinearLayout.LayoutParams(-1,dp(c,height));stripe.topMargin=dp(c,group>=FILMS?12:4);vertical.addView(strip,stripe);
        for(int i=0;i<cards.size();i++){
            Card item=cards.get(i);final int position=i;
            LinearLayout card=new LinearLayout(c);card.setOrientation(1);card.setGravity(poster?Gravity.TOP:Gravity.CENTER_VERTICAL);pad(card,poster?0:group==CATEGORIES?14:10,poster?0:6);
            TextView check=null;
            if(poster){
                FrameLayout cover=new FrameLayout(c);cover.setBackground(shape(c,0xff233641,0));cover.setClipToOutline(true);
                TextView mark=text(c,item.title.isEmpty()?"▶":item.title.substring(0,item.title.offsetByCodePoints(0,1)),compact?28:36,GOLD,true);mark.setGravity(Gravity.CENTER);cover.addView(mark,new FrameLayout.LayoutParams(-1,-1));
                ImageView image=new ImageView(c);image.setScaleType(ImageView.ScaleType.CENTER_CROP);cover.addView(image,new FrameLayout.LayoutParams(-1,-1));if(item.art!=null||item.alternate!=null)image.post(()->TvArtwork.load(image,item.art,item.alternate));
                if(item.toggle!=null){
                    check=text(c,"",compact?20:24,GOLD,true);check.setGravity(Gravity.CENTER);
                    FrameLayout.LayoutParams badge=new FrameLayout.LayoutParams(dp(c,compact?31:37),dp(c,compact?31:37),Gravity.TOP|Gravity.RIGHT);
                    badge.setMargins(dp(c,4),dp(c,4),dp(c,4),dp(c,4));cover.addView(check,badge);
                }
                LinearLayout.LayoutParams photo=new LinearLayout.LayoutParams(-1,dp(c,group==1?102:Math.min(230,(int)(width*1.36f))));photo.bottomMargin=dp(c,5);card.addView(cover,photo);
            }
            TextView name=text(c,item.title,poster?13:14,item.active?GOLD:INK,true);if(poster){name.setMaxLines(2);name.setGravity(Gravity.TOP);pad(name,2,0);}else{name.setMaxLines(2);if(group==CATEGORIES)name.setMaxWidth(dp(c,110));}name.setEllipsize(TextUtils.TruncateAt.END);card.addView(name,-1,-2);
            if(showDetails&&!item.detail.isEmpty()){TextView d=text(c,item.detail,12,MUTED,false);d.setSingleLine();d.setEllipsize(TextUtils.TruncateAt.END);d.setPadding(0,dp(c,2),0,0);card.addView(d,-1,-2);}
            final TextView badge=check;
            card.setSelected(item.active);card.setFocusable(true);card.setClickable(true);
            Runnable setState=()->{
                boolean chosen=card.isSelected(),focused=card.isFocused();
                card.setBackground(tap(c,focused?0xff384c54:chosen?0xff35454d:poster?0x00000000:PANEL,focused||chosen&&poster?GOLD:0));
                name.setTextColor(chosen?GOLD:INK);
                if(badge!=null){badge.setText(chosen?"✓":"□");badge.setTextColor(chosen?BG:INK);badge.setBackground(shape(c,chosen?GOLD:BG,0));}
                card.setContentDescription(item.title+(item.detail.isEmpty()?"":"，"+item.detail)+(item.toggle==null?"":chosen?"，已勾选":"，未勾选"));
            };
            setState.run();
            card.setOnFocusChangeListener((v,f)->{setState.run();if(f)recordContentFocus(v,group,position);});
            card.setOnClickListener(v->{focus=group*1000+position;if(item.toggle!=null){card.setSelected(item.toggle.run());setState.run();}else item.action.run();});
            card.setOnKeyListener((v,key,event)->{
                if(key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_ENTER||key==KeyEvent.KEYCODE_NUMPAD_ENTER){if(event.getAction()==KeyEvent.ACTION_UP)v.performClick();return true;}
                if(event.getAction()!=KeyEvent.ACTION_DOWN)return false;
                switch(key){case KeyEvent.KEYCODE_DPAD_LEFT:
                        if(position>0)row.get(position-1).requestFocus();
                        else if(item.toggle!=null&&!targets.get(0).isEmpty())targets.get(0).get(0).requestFocus();
                        else goLeft();return true;
                    case KeyEvent.KEYCODE_DPAD_RIGHT:if(position+1<row.size())row.get(position+1).requestFocus();return true;
                    case KeyEvent.KEYCODE_DPAD_UP:move(group,position,-1);return true;
                    case KeyEvent.KEYCODE_DPAD_DOWN:move(group,position,1);return true;default:return false;}
            });
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(group==CATEGORIES?-2:dp(c,width),-1);if(group==CATEGORIES)card.setMinimumWidth(dp(c,56));if(i+1<cards.size())lp.rightMargin=dp(c,8);lane.addView(card,lp);row.add(card);
        }
    }
    private void move(int group,int col,int step){
        for(int g=group+step;g>=0&&g<targets.size();g+=step){ArrayList<View> r=targets.get(g);if(!r.isEmpty()){r.get(Math.min(col,r.size()-1)).requestFocus();return;}}if(step<0)leave.run();
    }
}
