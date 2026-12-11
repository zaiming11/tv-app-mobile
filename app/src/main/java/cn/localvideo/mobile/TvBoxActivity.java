package cn.localvideo.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.Configuration;
import android.content.ActivityNotFoundException;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import org.json.*;
import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import static cn.localvideo.mobile.TvData.*;
import static cn.localvideo.mobile.Ui.*;

/** The phone navigator retains each destination’s content and scroll position. */
public final class TvBoxActivity extends Activity {
    private static final String[] MENU={"客厅影院","观看记录","搜索","电视直播","更多"};
    private static final int PICK_FILE=11,PICK_TREE=12,STORAGE=13,PLAYER=14,LOCAL=15;
    private MobileNav navigation;private LinearLayout shell,body;private TextView appTitle,localShortcut;private View upButton,brand;
    private final ArrayDeque<Screen> back=new ArrayDeque<>();
    private final TabState[] savedTabs=new TabState[5];
    private static final String[] SETTINGS_GROUPS={"选择片源资源","直播源管理","导入与站点","缓存设置","应用更新","网盘登录"};
    private static final int CACHE_GROUP=3, UPDATE_GROUP=4, CLOUD_GROUP=5;
    private final TabState[] settingsBranches=new TabState[SETTINGS_GROUPS.length];
    private Runnable restartPending;
    private int drawing;
    private final ExecutorService io=Executors.newFixedThreadPool(2);
    private ListView list;private TextView heading,subtitle;private LinearLayout splitRows;private TvSectionRail settingsRail;private TvHomeView deck;private Screen screen;private BaseAdapter adapter;
    private int nav,generation;private Future<?> pending;private SharedPreferences prefs;private TvEngine engine;
    private TvSources.Loaded rootConfig,activeConfig;private Site site;private String rootLocator="",activeLocator="";
    private History localHistory,onlineHistory;
    private ArrayList<TvLive.Feed> liveFeeds,bundledLiveFeeds;
    static final String TV_PREFS="tvbox", LAST_LIVE="lastLiveChannel";
    private TvCatalog catalog;private TvUpdates updates;private TvUpdates.Release release,automaticOffer;private TvUpdates.CheckResult updateCheck;private boolean downloaded;
    private static final long UPDATE_INTERVAL_MS=30*60*1000L;
    private final Handler updateHandler=new Handler(Looper.getMainLooper());
    private final Runnable updateTick=this::runAutomaticUpdates;
    private Future<?> automatic;private boolean resumed;private long nextUpdateCheck;
    private int automaticGeneration,updateRevision;private AlertDialog updatePrompt;
    private String resourceName="",activeName="";

    private static final int HOME_FILM_LIMIT=18;
    private static final class Entry {
        final String symbol,name,detail;final Runnable action;final Media art;final Callable<Media> alternate;
        Entry(String s,String n,String d,Runnable a){this(s,n,d,a,null);}
        Entry(String s,String n,String d,Runnable a,Media art){this(s,n,d,a,art,null);}
        Entry(String s,String n,String d,Runnable a,Media art,Callable<Media> alternate){symbol=s;name=n;detail=d;action=a;this.art=art;this.alternate=alternate;}
    }
    private static final class Screen {
        final String title,subtitle;final ArrayList<Entry> rows;int selected,listAnchor=-1,listTop;TvHomeView.Model home;TvHomeView.Position position;boolean historyPage,searchWorkspace,wideSearch,railFocus;int settingsGroup=-1,updatePageRevision=-1;Set<String> markedHistory;Runnable refresh;
        Screen(String t,String d,Entry... rows){this(t,d,new ArrayList<>(Arrays.asList(rows)));}
        Screen(String t,String d,ArrayList<Entry> rows){title=t;subtitle=d;this.rows=rows;}
    }
    private static final class TabState {
        final Screen screen;final ArrayDeque<Screen> stack;final Runnable restart;
        TabState(Screen screen,ArrayDeque<Screen> stack,Runnable restart){this.screen=screen;this.stack=new ArrayDeque<>(stack);this.restart=restart;}
    }
    private interface Work<T>{T run()throws Exception;}
    private interface Result<T>{void success(T result)throws Exception;}
    private interface Input{void value(String s);}
    private static Entry action(String n,String d,Runnable a){return new Entry("›",n,d,a);}
    private static Entry film(String n,String d,Runnable a){return new Entry("▶",n,d,a);}

    @Override public void onCreate(Bundle state){
        super.onCreate(state);prefs=getSharedPreferences(TV_PREFS,0);engine=new TvEngine(this);localHistory=new History(this);onlineHistory=new History(this,true);
        rootLocator=prefs.getString("root","");activeLocator=prefs.getString("active",rootLocator);
        catalog=new TvCatalog(this);bundledLiveFeeds=TvLiveCatalog.bundled(this);liveFeeds=TvLive.read(prefs,bundledLiveFeeds);updates=new TvUpdates(this);resourceName=prefs.getString("resourceName","");activeName=prefs.getString("activeName","");
        if(rootLocator.isEmpty()){ArrayList<TvCatalog.Item> available=catalog.items();if(!available.isEmpty()){TvCatalog.Item item=available.get(0);rootLocator=activeLocator=item.url;resourceName=activeName=item.name;}}
        shell=new LinearLayout(this);shell.setBackgroundColor(BG);shell.setFocusableInTouchMode(true);setContentView(shell);
        body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);
        navigation=new MobileNav(this,index->{View focused=getCurrentFocus();if(focused instanceof EditText){((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(focused.getWindowToken(),0);focused.clearFocus();}enter(index,false);});
        LinearLayout top=new LinearLayout(this);top.setGravity(Gravity.CENTER_VERTICAL);body.addView(top,-1,dp(this,60));
        upButton=MobileNav.back(this,this::onBackPressed);top.addView(upButton,dp(this,48),dp(this,48));
        ImageView icon=new ImageView(this);icon.setImageResource(R.drawable.ic_mobile_mark);icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);brand=icon;
        top.addView(brand,dp(this,28),dp(this,28));
        appTitle=text(this,"客厅影院",22,INK,true);appTitle.setSingleLine();appTitle.setEllipsize(TextUtils.TruncateAt.END);pad(appTitle,8,0);
        top.addView(appTitle,new LinearLayout.LayoutParams(0,-1,1));
        localShortcut=button(this,"本机视频");localShortcut.setOnClickListener(v->enter(5,false));top.addView(localShortcut,-2,-2);
        FrameLayout content=new FrameLayout(this);body.addView(content,new LinearLayout.LayoutParams(-1,0,1));
        splitRows=new LinearLayout(this);splitRows.setOrientation(LinearLayout.VERTICAL);content.addView(splitRows,new FrameLayout.LayoutParams(-1,-1));
        settingsRail=new TvSectionRail(this,"配置片源");splitRows.addView(settingsRail,-1,-2);settingsRail.setVisibility(View.GONE);
        LinearLayout column=new LinearLayout(this);column.setOrientation(LinearLayout.VERTICAL);splitRows.addView(column,new LinearLayout.LayoutParams(-1,0,1));
        deck=new TvHomeView(this);deck.setVisibility(View.GONE);content.addView(deck,new FrameLayout.LayoutParams(-1,-1));
        heading=text(this,"",21,INK,true);heading.setMaxLines(2);heading.setEllipsize(TextUtils.TruncateAt.END);column.addView(heading);
        subtitle=text(this,"",14,MUTED,false);subtitle.setMaxLines(3);subtitle.setEllipsize(TextUtils.TruncateAt.END);subtitle.setPadding(0,dp(this,6),0,dp(this,14));column.addView(subtitle);
        list=new ListView(this);list.setFocusable(true);list.setId(View.generateViewId());list.setCacheColorHint(0);list.setSelector(Ui.selector(this));list.setDivider(null);list.setDividerHeight(dp(this,8));list.setItemsCanFocus(false);column.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        adapter=new Rows();list.setAdapter(adapter);list.setOnItemClickListener((p,v,i,id)->{if(i>=0&&i<screen.rows.size()){screen.selected=i;screen.rows.get(i).action.run();}});
        arrange();shell.requestFocus();enter(0,false);
    }
    private void arrange(){
        boolean rail=wide(this);shell.setOrientation(rail?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        shell.removeAllViews();navigation.arrange(rail);pad(body,gutter(this),0);
        LinearLayout.LayoutParams navSize=rail?new LinearLayout.LayoutParams(dp(this,80),-1):new LinearLayout.LayoutParams(-1,dp(this,66));
        if(rail)shell.addView(navigation,navSize);
        shell.addView(body,rail?new LinearLayout.LayoutParams(0,-1,1):new LinearLayout.LayoutParams(-1,0,1));
        if(!rail)shell.addView(navigation,navSize);
    }
    @Override public void onConfigurationChanged(Configuration config){
        super.onConfigurationChanged(config);remember();arrange();if(screen!=null)draw(screen,false);
    }
    private void appBar(){
        boolean child=!back.isEmpty();upButton.setVisibility(child?View.VISIBLE:View.GONE);
        brand.setVisibility(nav==0&&!child?View.VISIBLE:View.GONE);
        appTitle.setText(MENU[nav]);localShortcut.setVisibility(nav==4&&!child?View.VISIBLE:View.GONE);
    }
    private final class Rows extends BaseAdapter {
        public int getCount(){return screen==null?0:screen.rows.size();}public Object getItem(int i){return screen.rows.get(i);}public long getItemId(int i){return i;}
        public View getView(int i,View recycled,ViewGroup parent){
            LinearLayout row=(LinearLayout)recycled;
            if(row==null){row=new LinearLayout(TvBoxActivity.this);row.setGravity(Gravity.CENTER_VERTICAL);pad(row,12,10);row.setMinimumHeight(dp(TvBoxActivity.this,56));row.setBackground(shape(TvBoxActivity.this,PANEL,0));
                TextView icon=text(TvBoxActivity.this,"",20,GOLD,true);row.addView(icon,dp(TvBoxActivity.this,35),-2);
                LinearLayout copy=new LinearLayout(TvBoxActivity.this);copy.setOrientation(1);row.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
                TextView main=text(TvBoxActivity.this,"",16,INK,true),detail=text(TvBoxActivity.this,"",13,MUTED,false);
                for(TextView t:new TextView[]{main,detail}){t.setMaxLines(2);t.setEllipsize(TextUtils.TruncateAt.END);copy.addView(t);}
                detail.setPadding(0,dp(TvBoxActivity.this,3),0,0);row.setTag(new TextView[]{icon,main,detail});}
            Entry e=screen.rows.get(i);TextView[] t=(TextView[])row.getTag();t[0].setText(e.symbol);t[1].setText(e.name);t[2].setText(e.detail);t[2].setVisibility(e.detail.isEmpty()?View.GONE:View.VISIBLE);return row;
        }
    }
    private void remember(){
        if(screen==null)return;
        if(screen.home!=null){screen.selected=deck.selected();screen.position=deck.position();return;}
        if(nav==4)screen.railFocus=settingsRail.hasFocus();
        int selected=list.getSelectedItemPosition(),first=list.getFirstVisiblePosition();
        if(selected>=0)screen.selected=selected;
        int offset=selected-first;
        if(offset>=0&&offset<list.getChildCount()){screen.listAnchor=selected;screen.listTop=list.getChildAt(offset).getTop();}
        else if(list.getChildCount()>0){screen.listAnchor=first;screen.listTop=list.getChildAt(0).getTop();}
    }
    private void focusRows(){
        if(screen!=null&&screen.home!=null){if(!deck.focusSelected())navigation.item(nav).requestFocus();return;}
        if(nav==4&&screen!=null&&(screen.railFocus||screen.rows.isEmpty()))settingsRail.focusActive();else focusList();
    }
    private void focusList(){if(screen!=null&&!screen.rows.isEmpty())list.requestFocusFromTouch();else navigation.item(nav).requestFocus();}
    private void draw(Screen s,boolean focus){
        if(s.updatePageRevision>=0&&s.updatePageRevision!=updateRevision){
            Screen fresh=updatePage();fresh.selected=s.selected;fresh.listAnchor=s.listAnchor;fresh.listTop=s.listTop;fresh.railFocus=s.railFocus;
            s=fresh;
        }
        drawScreen(s,focus);
    }
    private void drawScreen(Screen s,boolean focus){
        final int ticket=++drawing;
        if(!focus&&getCurrentFocus()!=null&&(getCurrentFocus()==list||settingsRail.hasFocus()||deck.hasFocus()))navigation.item(nav).requestFocus();
        if(nav==4&&s.settingsGroup<0)s.settingsGroup=screen==null?0:Math.max(0,screen.settingsGroup);
        screen=s;appBar();adapter.notifyDataSetChanged();splitRows.setVisibility(s.home==null?View.VISIBLE:View.GONE);deck.setVisibility(s.home==null?View.GONE:View.VISIBLE);
        if(s.home!=null){
            if(s.home.showStructure){
                s.home.history.clear();ArrayList<Recorded> recent=recordEntries();
                for(int i=0;i<Math.min(12,recent.size());i++)s.home.history.add(card(recent.get(i).entry));
                if(recent.size()>12)s.home.history.add(new TvHomeView.Card("更多观看记录","",()->enter(1,true)));
            }
            if(s.historyPage)renderRecords(s);
            if(s.refresh!=null)s.refresh.run();
            deck.render(s.home,s.selected,()->navigation.item(nav).requestFocus());
            deck.post(()->{if(drawing==ticket){if(focus&&!shell.isInTouchMode())focusRows();if(!focus||s.position!=null)deck.restore(s.position);}});
        }else{
            settingsRail.setVisibility(nav==4?View.VISIBLE:View.GONE);
            if(nav==4){
                ArrayList<TvSectionRail.Node> groups=new ArrayList<>();
                for(int i=0;i<SETTINGS_GROUPS.length;i++){final int group=i;groups.add(new TvSectionRail.Node(SETTINGS_GROUPS[i],()->openSettingsGroup(group)));}
                settingsRail.render(groups,s.settingsGroup,()->navigation.item(nav).requestFocus(),this::focusListFromRail);
            }
            heading.setText(s.title);subtitle.setMaxLines(s.updatePageRevision>=0?5:3);subtitle.setText(s.subtitle);
            if(focus&&!shell.isInTouchMode())focusRows();
            if(s.listAnchor>=0)list.setSelectionFromTop(s.listAnchor,s.listTop);else list.setSelection(s.selected);
        }
    }
    private void focusListFromRail(){if(screen!=null&&!screen.rows.isEmpty()){screen.railFocus=false;focusList();}}
    private static TvHomeView.Card card(Entry row){return new TvHomeView.Card(row.name,row.detail,row.action,row.art,false,null,row.alternate);}
    private Screen gallery(String title,String caption,ArrayList<Entry> items){
        TvHomeView.Model m=new TvHomeView.Model();m.showStructure=false;m.title=title;m.caption=caption;
        for(Entry e:items)m.films.add(card(e));Screen s=new Screen(title,caption);s.home=m;s.selected=TvHomeView.FIRST_FILM;return s;
    }
    private void push(){if(screen!=null){remember();back.push(screen);}}
    private void next(Screen s){push();draw(s,true);}
    private void cancel(){generation++;restartPending=null;if(pending!=null){pending.cancel(true);pending=null;}}
    private <T> void load(String title,String note,boolean stack,Work<T> work,Result<T> done,Runnable retry){load(title,stack,work,done,retry,new Screen(title,note),true);}
    private <T> void load(String title,boolean stack,Work<T> work,Result<T> done,Runnable retry,Screen visual,boolean focus){
        if(stack)push();cancel();final int token=generation;draw(visual,focus);
        restartPending=()->load(title,false,work,done,retry,visual,true);
        pending=io.submit(()->{try{T item=work.run();runOnUiThread(()->{if(token!=generation||isFinishing())return;pending=null;restartPending=null;try{done.success(item);}catch(Exception e){error(title,e,retry);}});}catch(Exception|LinkageError e){runOnUiThread(()->{if(token==generation&&!isFinishing()){pending=null;restartPending=null;error(title,e,retry);}});}});
    }
    private void error(String title,Throwable e,Runnable retry){
        String reason=first(e.getMessage(),"暂时无法读取，请检查网络或换一个站点。");
        if(e instanceof java.net.SocketTimeoutException)reason="连接超时。请检查网络，或换一个片源。";
        else if(e instanceof java.net.UnknownHostException||e instanceof java.net.ConnectException)reason="连不上这个地址。请检查地址和网络。";
        else if(e instanceof javax.net.ssl.SSLException)reason="无法建立安全连接。请检查手机日期或换一个片源。";
        if(reason.length()>160)reason=reason.substring(0,160)+"…";
        if(nav==2&&screen!=null&&screen.searchWorkspace){
            draw(searchPage(screen.wideSearch,searchText(screen),"搜索失败："+reason,null,TvHomeView.FIRST_SEARCH),true);return;
        }
        Entry fallback=nav==3?action("管理直播源","检查或更换直播源",this::enterLiveSettings):back.isEmpty()?action("配置片源","检查地址或更换片源",()->enter(4,true)):action("返回","回到上一级",this::onBackPressed);
        ArrayList<Entry> choices=new ArrayList<>();
        if(e instanceof TvCloudLogin.AuthRequired&&engine.supportsCloud(site)&&pluginEnabled(activeConfig,site))
            choices.add(action("网盘登录","查找当前站点提供的授权入口",()->openSettingsGroup(CLOUD_GROUP)));
        choices.add(action("重试","重新读取当前内容",retry));
        if(back.isEmpty()&&nav==0&&activeConfig!=null&&!activeConfig.config.sites.isEmpty())choices.add(action("切换站点","选择另一条片源",()->next(sources())));
        choices.add(fallback);draw(new Screen(title,reason,choices),true);
    }
    private void setNav(int index){nav=index;navigation.choose(index);appBar();}
    private void enter(int index,boolean focus){
        if(index==5){remember();startActivityForResult(new Intent(this,MainActivity.class),LOCAL);return;}
        if(index==nav&&screen!=null){if(index==3&&pending==null)live(focus);else if(focus&&!shell.isInTouchMode())focusRows();return;}
        if(screen!=null){remember();savedTabs[nav]=new TabState(screen,back,restartPending);}
        cancel();back.clear();screen=null;setNav(index);
        TabState saved=savedTabs[index];savedTabs[index]=null;
        if(index==3){live(focus);return;}
        if(saved!=null){
            back.addAll(saved.stack);
            if(saved.restart!=null){screen=saved.screen;saved.restart.run();}else draw(saved.screen,focus);
            return;
        }
        switch(index){case 0: home(focus);break;case 1: draw(records(),focus);break;case 2: draw(searchPage(),focus);break;case 4: draw(settings(0),focus);break;}
    }
    private void changedHome(boolean sourceChanged){
        cancel();back.clear();screen=null;savedTabs[0]=savedTabs[2]=null;if(sourceChanged){savedTabs[4]=null;Arrays.fill(settingsBranches,null);}setNav(0);home(true);
    }
    private Screen empty(String title){return new Screen(title,"先添加你信任的 TVBox 配置，就能在电视上选片和看直播。",
        action("添加片源","填地址，或从 U 盘导入配置",()->enter(4,true)),action("打开本机视频","播放机顶盒和 U 盘上的影片",()->enter(5,true)));}
    private static final class Selection{
        final TvSources.Loaded root,active;final String label;
        Selection(TvSources.Loaded r,TvSources.Loaded a,String l){root=r;active=a;label=l;}
    }
    private void home(boolean focus){
        if(activeConfig==null){if(rootLocator.isEmpty()){draw(empty("影视站点"),focus);return;}restoreConfig(focus);return;}
        if(site==null)site=chosenSite(activeConfig.config);
        if(site==null){liveHome(focus);return;}
        siteHome(focus);
    }
    private String resourceLabel(String locator){
        for(TvCatalog.Item item:catalog.items())if(item.url.equals(locator))return item.name;
        if(locator.startsWith("tree:")||locator.startsWith("file:")||locator.startsWith("content:"))return "本地配置";
        return first(Uri.parse(locator).getHost(),"TVBox 配置");
    }
    private Selection loadDefault(String locator,String preferred,String label,String previouslySelected)throws Exception{
        TvSources.Loaded r=TvSources.load(this,engine,locator);
        if(!preferred.isEmpty()&&!preferred.equals(locator))try{return new Selection(r,TvSources.load(this,engine,preferred),first(previouslySelected,label));}catch(Exception e){if(Thread.currentThread().isInterrupted())throw e;}
        TvSources.Loaded a=r;String name=label;HashSet<String> visited=new HashSet<>();visited.add(locator);
        for(int i=0;i<4&&a.config.sites.isEmpty()&&a.config.lives.isEmpty()&&!a.config.warehouses.isEmpty();i++){
            Link first=a.config.warehouses.get(0);String u=a.child(first.url);if(!visited.add(u))break;
            try{a=TvSources.load(this,engine,u);name=first.name;}catch(Exception e){if(Thread.currentThread().isInterrupted())throw e;break;}
        }
        return new Selection(r,a,name);
    }
    private void keepSelection(){prefs.edit().putString("root",rootLocator).putString("active",activeLocator).putString("resourceName",resourceName).putString("activeName",activeName).apply();}
    private void apply(Selection s){rootConfig=s.root;activeConfig=s.active;rootLocator=s.root.locator;activeLocator=s.active.locator;activeName=s.label;site=null;savedTabs[2]=null;keepSelection();}
    private Site chosenSite(Config c){
        String key=prefs.getString("site:"+activeLocator,"");for(Site s:c.sites)if(key.equals(s.key))return s;
        for(Site s:c.sites)if(s.unsupported().isEmpty()&&pluginEnabled(activeConfig,s))return s;
        for(Site s:c.sites)if(s.unsupported().isEmpty())return s;
        return c.sites.isEmpty()?null:c.sites.get(0);
    }
    private void restoreConfig(boolean focus){final String r=rootLocator,a=activeLocator,label=first(resourceName,resourceLabel(r)),old=activeName;
        load("影视站点",false,()->loadDefault(r,a,label,old),loaded->{resourceName=label;apply(loaded);home(focus);},()->restoreConfig(true),homeScreen(null,"正在读取默认资源…",new ArrayList<>(),new ArrayList<>(),0),focus);
    }
    private Screen sources(){ArrayList<Entry> out=new ArrayList<>();String title="选择影视站点";
        if(rootConfig!=null&&!rootConfig.config.warehouses.isEmpty())out.add(action("切换仓库","选择另一个站点集合",()->warehouses(true)));
        int index=0;for(Site item:activeConfig.config.sites){String reason=item.unsupported();boolean current=site!=null&&site.key.equals(item.key);if(current)index=out.size();
            String hint=!reason.isEmpty()?reason:item.type==3?"第三方插件 · 选中即打开":"HTTP 站点";
            out.add(new Entry(current?"●":"›",item.name,(current?"当前站点 · ":"")+hint,()->selectSite(item)));}
        if(out.isEmpty())out.add(action("配置片源","添加其他配置",()->enter(4,true)));
        Screen picker=new Screen(title,"用上下键选择一个站点，再按确定。",out);picker.selected=index;return picker;
    }
    private void selectSite(Site s){String reason=s.unsupported();if(!reason.isEmpty()){notice(s.name,reason);return;}
        SharedPreferences.Editor edit=prefs.edit().putString("site:"+activeLocator,s.key);
        if(s.type==3)edit.putString(pluginChoiceKey(activeConfig,s),pluginDefinition(s));
        edit.apply();site=s;
        settingsBranches[CLOUD_GROUP]=null;
        if(savedTabs[4]!=null&&savedTabs[4].screen.settingsGroup==CLOUD_GROUP)savedTabs[4]=null;
        if(nav==2){
            Screen previous=back.peek();String query=searchText(previous);boolean all=previous!=null&&previous.wideSearch;
            cancel();back.clear();savedTabs[0]=null;
            draw(searchPage(all,query,"",null,TvHomeView.FIRST_SEARCH),true);
        }else changedHome(false);
    }
    private Screen homeScreen(Site s,String caption,ArrayList<TvHomeView.Card> cats,ArrayList<Entry> films,int selected){
        TvHomeView.Model model=new TvHomeView.Model();model.caption=caption;model.categories.addAll(cats);
        String resource=first(resourceName,"选择资源"),current=s!=null?s.name:activeConfig!=null&&!activeConfig.config.lives.isEmpty()?"直播":"未选择";
        model.headers.add(new TvHomeView.Card("资源 · "+resource,"切换资源",()->next(catalogPage())));
        if(rootConfig!=null&&!rootConfig.config.warehouses.isEmpty())model.headers.add(new TvHomeView.Card("仓库 · "+first(activeName,"选择仓库"),"切换仓库",()->warehouses(true)));
        model.headers.add(new TvHomeView.Card("站点 · "+current,"切换站点",()->{
            if(activeConfig!=null&&!activeConfig.config.sites.isEmpty())next(sources());else if(activeConfig!=null&&!activeConfig.config.lives.isEmpty())enter(3,true);else next(catalogPage());}));
        final TvSources.Loaded source=activeConfig;
        if(s!=null&&source!=null&&s.search()&&s.unsupported().isEmpty()&&pluginEnabled(source,s)){
            model.search=new TvHomeView.Search("在当前站点搜索片名",query->listing(source,s,"search",query,"搜索："+query,1,true),null);
            if(screen!=null&&screen.home!=null&&screen.home.showStructure&&screen.home.search!=null)model.search.text=screen.home.search.text;
        }else model.search=new TvHomeView.Search(s==null?"选一个影视站点后搜索片名":!pluginEnabled(source,s)?"选择插件站点后即可搜索":"当前站点不支持搜索，可换一个片源",null,()->{
            if(activeConfig!=null&&!activeConfig.config.sites.isEmpty())next(sources());else next(catalogPage());
        });
        if(s!=null)model.headers.add(new TvHomeView.Card("重置首页","",()->{
            if(screen!=null&&screen.home!=null&&screen.home.search!=null)screen.home.search.text="";
            siteHome(true);
        }));
        for(Entry f:films)model.films.add(card(f));
        Screen view=new Screen("影视站点",caption);view.home=model;view.selected=selected;return view;
    }
    private void siteHome(boolean focus){Site s=site;TvSources.Loaded source=activeConfig;String reason=s.unsupported();
        if(!reason.isEmpty()||!pluginEnabled(source,s)){
            ArrayList<Entry> actions=new ArrayList<>();
            if(reason.isEmpty()){actions.add(action("打开此插件站点","按确定直接打开",()->selectSite(s)));reason="这是第三方插件站点，选择打开后加载。";}
            actions.add(action("切换站点","选择其他影视站点",()->next(sources())));
            draw(homeScreen(s,reason,new ArrayList<>(),actions,TvHomeView.FIRST_FILM),focus);return;
        }
        loadHome(source,s,null,"",true,focus,new JSONArray());
    }
    private ArrayList<TvHomeView.Card> homeCategories(TvSources.Loaded source,Site s,JSONArray c,String categoryId){
        ArrayList<TvHomeView.Card> cats=new ArrayList<>();
        cats.add(new TvHomeView.Card("推荐","",()->loadHome(source,s,null,"",true,true,c),null,categoryId==null));
        for(int i=0;i<Math.min(c.length(),24);i++){JSONObject v=obj(c.opt(i));String id=v.optString("type_id"),title=clean(v.optString("type_name"));if(!id.isEmpty()&&!title.isEmpty())cats.add(new TvHomeView.Card(title,"",()->loadHome(source,s,id,title,false,true,c),null,id.equals(categoryId)));}
        if(c.length()>24)cats.add(new TvHomeView.Card("全部分类","",()->{ArrayList<Entry> all=new ArrayList<>();for(int i=0;i<c.length();i++){JSONObject v=obj(c.opt(i));String id=v.optString("type_id"),n=v.optString("type_name");if(!id.isEmpty()&&!n.isEmpty())all.add(action(n,"打开分类",()->listing(source,s,"category",id,n,1,true)));}next(new Screen(s.name,"选择分类。",all));}));
        return cats;
    }
    private void loadHome(TvSources.Loaded source,Site s,String categoryId,String categoryName,boolean isHome,boolean focus,JSONArray categories){
        int anchor=screen==null||screen.home==null?TvHomeView.FIRST_FILM:deck.selected();
        Work<JSONObject[]> fetch=()->{
            JSONObject nav=isHome?engine.site(s,"home",new JSONObject(),pluginEnabled(source,s)):new JSONObject().put("class",categories);
            JSONObject response=nav;
            if(!isHome)response=engine.site(s,"category",new JSONObject().put("id",categoryId).put("page",1),pluginEnabled(source,s));
            else if(arr(nav.opt("list")).length()==0&&arr(nav.opt("class")).length()>0){JSONObject c=obj(arr(nav.opt("class")).opt(0));if(!c.optString("type_id").isEmpty())response=engine.site(s,"category",new JSONObject().put("id",c.optString("type_id")).put("page",1),pluginEnabled(source,s));}
            return new JSONObject[]{nav,response};};
        Runnable retry=()->loadHome(source,s,categoryId,categoryName,isHome,true,categories);
        boolean fromCategory=anchor>=TvHomeView.FIRST_CATEGORY&&anchor<TvHomeView.FIRST_FILM;
        ArrayList<TvHomeView.Card> waitingCategories=categories.length()>0?homeCategories(source,s,categories,categoryId):new ArrayList<>();
        Screen placeholder=homeScreen(s,"正在读取站点内容…",waitingCategories,new ArrayList<>(),anchor);
        load(s.name,false,()->{try{return fetch.run();}catch(Exception e){if(Thread.currentThread().isInterrupted())throw e;return new JSONObject[]{new JSONObject().put("error",first(e.getMessage(),"站点暂时无法读取"))};}},loaded->{
            ArrayList<Entry> visible=new ArrayList<>();
            if(loaded.length==1){String e=loaded[0].optString("error");visible.add(action("重试站点","重新读取片单",retry));visible.add(action("切换站点","尝试其他片源",()->next(sources())));draw(homeScreen(s,e,waitingCategories,visible,TvHomeView.FIRST_FILM),focus);return;}
            ArrayList<TvHomeView.Card> cats=homeCategories(source,s,arr(loaded[0].opt("class")),categoryId);
            ArrayList<Entry> all=new ArrayList<>();appendFilms(all,source,s,loaded[1],false,true);visible.addAll(all.subList(0,Math.min(HOME_FILM_LIMIT,all.size())));
            if(all.size()>HOME_FILM_LIMIT)visible.add(action("查看全部","浏览本页影片",()->next(gallery(s.name,"选择影片。",all))));
            if(!isHome&&loaded[1].optInt("pagecount",1)>1)visible.add(action("更多影片","打开下一页",()->listing(source,s,"category",categoryId,categoryName,2,true)));
            if(visible.isEmpty()&&s.search())visible.add(action("搜索此站点","输入片名或关键词",()->searchInput(s,source)));
            String hint=!isHome?categoryName+(all.isEmpty()?" · 暂无影片":""):(all.isEmpty()?"暂无推荐片单，请选择分类或搜索。":"");
            int selected=isHome?0:TvHomeView.FIRST_FILM;
            if(fromCategory)for(int i=0;i<cats.size();i++)if(cats.get(i).active){selected=TvHomeView.FIRST_CATEGORY+i;break;}
            draw(homeScreen(s,hint,cats,visible,selected),focus);
        },retry,placeholder,focus);
    }
    private void liveHome(boolean focus){
        ArrayList<Entry> entries=new ArrayList<>();ArrayList<TvHomeView.Card> cats=new ArrayList<>();
        if(activeConfig.config.lives.isEmpty()){
            entries.add(action("选择仓库","默认仓库暂未读取到内容",()->warehouses(true)));
            draw(homeScreen(null,"暂无站点内容。请尝试选择其他仓库或资源。",cats,entries,TvHomeView.FIRST_FILM),focus);return;}
        Link source=activeConfig.config.lives.get(0);cats.add(new TvHomeView.Card("直播频道","",()->enter(3,true)));
        load("直播频道",false,()->engine.channels(source),items->{
            for(int i=0;i<Math.min(items.size(),18);i++){Link ch=items.get(i);entries.add(film(ch.name,first(ch.raw.optString("group"),"直播"),()->watchChannel(ch,true)));}
            entries.add(action("全部频道","查看分组与更多直播",()->enter(3,true)));draw(homeScreen(null,"",cats,entries,TvHomeView.FIRST_FILM),focus);
        },()->liveHome(true),homeScreen(null,"正在读取直播频道…",cats,entries,TvHomeView.FIRST_FILM),focus);
    }
    private Screen searchPage(){return searchPage(false,"","",null,TvHomeView.FIRST_CATEGORY);}
    private boolean canSearchSite(TvSources.Loaded source,Site s){return source!=null&&s!=null&&s.search()&&s.unsupported().isEmpty()&&pluginEnabled(source,s);}
    private int searchableSites(TvSources.Loaded source){
        int n=0;if(source!=null)for(Site s:source.config.sites)if(s.type!=3&&s.search()&&s.unsupported().isEmpty())n++;return n;
    }
    private static String searchText(Screen page){return page!=null&&page.searchWorkspace&&page.home.search!=null?page.home.search.text:"";}
    private void pickSearchScope(boolean all){
        if(screen!=null&&screen.searchWorkspace&&screen.wideSearch==all)return;
        String query=searchText(screen);cancel();back.clear();
        draw(searchPage(all,query,"",null,TvHomeView.FIRST_CATEGORY+(all?1:0)),true);
    }
    private Screen searchPage(boolean all,String query,String status,List<Entry> results,int selected){
        TvSources.Loaded source=activeConfig;Site s=site;
        int count=searchableSites(source);boolean wide=all&&count>1;
        TvHomeView.Model model=new TvHomeView.Model();model.showStructure=false;model.sidebarTitle="搜索范围";
        model.title=wide?"多个站点":"搜索片名";
        model.categories.add(new TvHomeView.Card("当前站点","",()->pickSearchScope(false),null,!wide));
        if(count>1)model.categories.add(new TvHomeView.Card("多个站点","",()->pickSearchScope(true),null,wide));
        if(source!=null&&!source.config.sites.isEmpty())model.headers.add(new TvHomeView.Card(s==null?"选择站点":"站点 · "+s.name,"切换站点",()->next(sources())));
        if(wide||canSearchSite(source,s)){
            model.search=new TvHomeView.Search("输入片名或关键词",q->{
                boolean stack=back.isEmpty();
                if(wide)searchAll(source,q,stack);else listing(source,s,"search",q,"搜索："+q,1,stack);
            },null);model.search.text=query;
        }else model.search=new TvHomeView.Search(s==null?"先选择一个影视站点":"当前站点不可搜索，请换一个站点",null,()->{
            if(source!=null&&!source.config.sites.isEmpty())next(sources());else enter(0,true);
        });
        model.caption=status.isEmpty()&&wide?"在当前资源内搜索，结果会标明影片来源。":status;
        if(results!=null)for(Entry row:results)model.films.add(card(row));
        Screen page=new Screen(model.title,model.caption);page.home=model;page.searchWorkspace=true;page.wideSearch=wide;page.selected=selected;return page;
    }
    private void searchInput(Site s,TvSources.Loaded source){input("搜索片名","输入片名或关键词","",false,q->listing(source,s,"search",q,"搜索："+q,1,true));}
    private void searchAll(TvSources.Loaded source,String query,boolean stack){
        Screen waiting=searchPage(true,query,"正在查找多个站点…",null,TvHomeView.FIRST_CATEGORY+1);
        load("搜索："+query,stack,()->{
            ExecutorService requests=Executors.newFixedThreadPool(4);CompletionService<Map.Entry<Site,JSONObject>> batch=new ExecutorCompletionService<>(requests);int submitted=0;
            try{for(Site s:source.config.sites){if(s.type==3||!s.search()||!s.unsupported().isEmpty())continue;if(submitted++>=12){submitted=12;break;}
                batch.submit(()->new AbstractMap.SimpleImmutableEntry<>(s,engine.site(s,"search",new JSONObject().put("keyword",query).put("page",1),false)));}
                long deadline=android.os.SystemClock.elapsedRealtime()+18000;Map<Site,JSONObject> found=new HashMap<>();
                for(int i=0;i<submitted;i++){long remaining=deadline-android.os.SystemClock.elapsedRealtime();if(remaining<=0)break;Future<Map.Entry<Site,JSONObject>> f=batch.poll(remaining,TimeUnit.MILLISECONDS);if(f==null)break;try{Map.Entry<Site,JSONObject> r=f.get();found.put(r.getKey(),r.getValue());}catch(ExecutionException ignored){}}
                return found;
            }finally{requests.shutdownNow();}
        },found->{ArrayList<Entry> out=new ArrayList<>();for(Site s:source.config.sites)if(found.containsKey(s))appendFilms(out,source,s,found.get(s),true);
            boolean empty=out.isEmpty();
            draw(searchPage(true,query,empty?"没有找到影片，部分站点可能未响应。":"搜索结果 · 每部影片下方显示来源。",out.subList(0,Math.min(60,out.size())),empty?TvHomeView.FIRST_SEARCH:TvHomeView.FIRST_FILM),true);
        },()->searchAll(source,query,false),waiting,true);
    }
    private void listing(TvSources.Loaded source,Site s,String mode,String id,String label,int pg,boolean stack){
        boolean inSearch=nav==2&&mode.equals("search");
        Screen waiting=inSearch?searchPage(false,id,"正在查找影片…",null,TvHomeView.FIRST_CATEGORY):new Screen(label,"正在查找影片…");
        load(label,stack,()->engine.site(s,mode,new JSONObject().put(mode.equals("search")?"keyword":"id",id).put("page",pg),pluginEnabled(source,s)),body->{
            ArrayList<Entry> out=new ArrayList<>();appendFilms(out,source,s,body);boolean empty=out.isEmpty();int max=Math.max(pg,body.optInt("pagecount",pg));
            if(pg>1)out.add(action("上一页","第 "+(pg-1)+" 页",()->listing(source,s,mode,id,label,pg-1,false)));
            if(pg<max||!body.has("pagecount")&&!empty)out.add(action("下一页","第 "+(pg+1)+" 页",()->listing(source,s,mode,id,label,pg+1,false)));
            String info=empty?"没有找到影片。":(inSearch?"搜索结果 · ":"")+"第 "+pg+" 页"+(body.has("pagecount")?" / "+max:"");
            if(inSearch)draw(searchPage(false,id,info,out,out.isEmpty()?TvHomeView.FIRST_SEARCH:TvHomeView.FIRST_FILM),true);
            else{
                if(out.isEmpty())out.add(action("返回","返回上一级",this::onBackPressed));
                draw(empty?new Screen(label,info,out):gallery(label,info,out),true);
            }
        },()->listing(source,s,mode,id,label,pg,false),waiting,true);
    }
    private void appendFilms(ArrayList<Entry> out,TvSources.Loaded source,Site s,JSONObject body){appendFilms(out,source,s,body,false);}
    private Media poster(TvSources.Loaded source,Site s,JSONObject vod,Media fallback){
        try{Media pic=media(vod.optString("vod_pic"),first(http(s.url,""),source.config.base));
            if(!pic.url.isEmpty())return new Media(pic.url,merge(s.headers,pic.headers));}catch(JSONException ignored){}
        return fallback;
    }
    private void appendFilms(ArrayList<Entry> out,TvSources.Loaded source,Site s,JSONObject body,boolean showSite){appendFilms(out,source,s,body,showSite,false);}
    private void appendFilms(ArrayList<Entry> out,TvSources.Loaded source,Site s,JSONObject body,boolean showSite,boolean home){
        Set<String> ids=new LinkedHashSet<>();
        // HTTP sites accept comma-separated IDs. Plugins do not share that contract.
        FutureTask<Map<String,Media>> lookup=home&&(s.type==0||s.type==1||s.type==4)?new FutureTask<>(()->homePosterAlternates(source,s,ids)):null;
        JSONArray items=arr(body.opt("list"));for(int i=0;i<Math.min(items.length(),500);i++){
            JSONObject v=obj(items.opt(i));String id=v.optString("vod_id"),name=clean(v.optString("vod_name"));if(id.isEmpty()||name.isEmpty())continue;
            String detail=first(clean(v.optString("vod_remarks")),"打开选集");Media art=poster(source,s,v,null);
            Callable<Media> alternate=null;
            if(lookup!=null&&out.size()<HOME_FILM_LIMIT&&id.indexOf(',')<0&&id.length()<=120){
                ids.add(id);
                // The first failed poster starts the lookup on a poster worker; all keys share its result.
                alternate=()->{lookup.run();return lookup.get().get(id);};
            }
            out.add(new Entry("▶",name,showSite?s.name+" · "+detail:detail,()->detail(source,s,id,name,art,true),art,alternate));}
    }
    private Map<String,Media> homePosterAlternates(TvSources.Loaded source,Site site,Set<String> ids)throws Exception{
        JSONArray rows=arr(TvEngine.homePosterDetails(site,android.text.TextUtils.join(",",ids)).opt("list"));Map<String,Media> result=new HashMap<>();
        for(int i=0;i<Math.min(rows.length(),500);i++){
            JSONObject row=obj(rows.opt(i));String id=row.optString("vod_id");if(!ids.contains(id))continue;
            Media art=poster(source,site,row,null);if(art!=null)result.put(id,art);
        }
        return result;
    }
    private JSONObject vod(TvSources.Loaded source,Site s,String id)throws Exception{
        JSONArray a=arr(engine.site(s,"detail",new JSONObject().put("id",id),pluginEnabled(source,s)).opt("list"));
        if(a.length()==0)throw new IOException("站点没有返回影片详情");return obj(a.opt(0));
    }
    private void detail(TvSources.Loaded source,Site s,String id,String title,Media fallback,boolean stack){
        load(title,"正在读取影片资料和播放线路…",stack,()->vod(source,s,id),v->{
            ArrayList<Line> lines=episodes(v);if(lines.isEmpty())throw new IOException("站点没有返回可播放的剧集，可以尝试其他站点。");
            int selected=0;String remembered=prefs.getString("line:"+TvEpisodeQueue.historyKey(source.locator,s.key,id,0,0),"");
            for(int i=0;i<lines.size();i++)if(lines.get(i).name.equals(remembered)){selected=i;break;}
            draw(detailPage(source,s,id,first(clean(v.optString("vod_name")),title),v,fallback,lines,selected,TvHomeView.FIRST_FILM),true);
        },()->detail(source,s,id,title,fallback,false));
    }
    private Screen detailPage(TvSources.Loaded source,Site s,String id,String title,JSONObject vod,Media fallback,ArrayList<Line> lines,int selection,int anchor){
        TvHomeView.Model model=new TvHomeView.Model();model.showStructure=false;model.posterTiles=false;model.detail=true;model.title=title;
        String remarks=clean(vod.optString("vod_remarks"));model.source="站点 · "+s.name+(remarks.isEmpty()?"":"    ·    "+remarks);
        model.description=first(clean(vod.optString("vod_content")),"暂无简介");model.hero=poster(source,s,vod,fallback);
        model.categoriesTitle="播放线路";Line l=lines.get(selection);model.itemsTitle="剧集  ·  "+l.items.size()+" 集";
        String lineKey="line:"+TvEpisodeQueue.historyKey(source.locator,s.key,id,0,0);
        for(int i=0;i<lines.size();i++){final int j=i;Line line=lines.get(i);model.categories.add(new TvHomeView.Card(line.name,"",()->{
            prefs.edit().putString(lineKey,line.name).apply();draw(detailPage(source,s,id,title,vod,fallback,lines,j,TvHomeView.FIRST_CATEGORY+j),true);
        },null,i==selection));}
        Screen page=new Screen(title,model.source);page.home=model;page.selected=anchor;
        page.refresh=()->{
            Map<String,History.Entry> watched=new HashMap<>();for(History.Entry h:onlineHistory.all())watched.put(h.uri,h);
            model.films.clear();
            for(int i=0;i<l.items.size();i++){
                final int ep=i;Episode item=l.items.get(i);String key=TvEpisodeQueue.historyKey(source.locator,s.key,id,selection,i);History.Entry h=watched.get(key);
                model.films.add(new TvHomeView.Card(item.name,h==null?"":h.detail(),()->chooseEpisode(source,s,id,title,lines,selection,ep,model.hero,true)));
            }
        };
        return page;
    }
    private void chooseEpisode(TvSources.Loaded source,Site s,String id,String title,ArrayList<Line> lines,int lineIndex,int epIndex,Media art,boolean stack){
        TvEpisodeQueue queue=new TvEpisodeQueue(this,engine,source,s,id,title,lines,lineIndex,pluginEnabled(source,s),art);
        load(queue.name(epIndex),"正在获取播放地址…",stack,()->queue.tryLines(epIndex,null,new BitSet()),this::playEpisode,
            ()->chooseEpisode(source,s,id,title,lines,lineIndex,epIndex,art,false));
    }
    private JSONObject recipes(){return TvEpisodeQueue.recipes(prefs);}
    private static Media savedPoster(JSONObject recipe){
        JSONObject art=recipe.optJSONObject("art");if(art==null)return null;
        String url=http(art.optString("url"),"");return url.isEmpty()?null:new Media(url,headerObject(art));
    }
    private static String posterIdentity(JSONObject recipe){
        return recipe.optString("cfg")+"\n"+recipe.optString("site")+"\n"+recipe.optString("id");
    }
    private static final class Recorded {
        final String key;final Entry entry;
        Recorded(String key,Entry entry){this.key=key;this.entry=entry;}
    }
    private ArrayList<Recorded> recordEntries(){
        ArrayList<Recorded> out=new ArrayList<>();JSONObject recipes=recipes();Map<String,Media> cached=new HashMap<>();
        for(Iterator<String> keys=recipes.keys();keys.hasNext();){
            JSONObject recipe=recipes.optJSONObject(keys.next());if(recipe==null)continue;Media art=savedPoster(recipe);
            if(art!=null)cached.put(posterIdentity(recipe),art);
        }
        ArrayList<History.Entry> sorted=onlineHistory.all();sorted.addAll(localHistory.all());Collections.sort(sorted,(a,b)->a.stamp==b.stamp?0:a.stamp>b.stamp?-1:1);
        for(History.Entry item:sorted){JSONObject r=recipes.optJSONObject(item.uri);
            if(r!=null){Media poster=savedPoster(r);if(poster==null)poster=cached.get(posterIdentity(r));
                out.add(new Recorded(item.uri,new Entry("▶",item.name,item.detail(),()->resume(item,r,true),poster)));
            }else if(item.uri.startsWith("file:")||item.uri.startsWith("content:")){
                Media file=new Media(item.uri,new JSONObject());out.add(new Recorded(item.uri,new Entry("▶",item.name,item.detail(),()->play(file,item.name,null,false),file)));
            }
        }
        return out;
    }
    private Screen records(){
        Screen result=gallery("观看记录","按确定从上次的位置继续播放。",new ArrayList<>());result.historyPage=true;return result;
    }
    private void renderRecords(Screen page){
        TvHomeView.Model model=page.home;model.headers.clear();model.films.clear();
        ArrayList<Recorded> items=recordEntries();
        if(items.isEmpty()){
            page.markedHistory=null;model.caption="还没有观看记录。";
            model.headers.add(new TvHomeView.Card("去选片","",()->enter(0,true)));return;
        }
        Set<String> marked=page.markedHistory;
        if(marked==null){
            model.caption="按确定从上次的位置继续播放。";
            model.headers.add(new TvHomeView.Card("批量删除","",()->{
                page.markedHistory=new HashSet<>();page.selected=TvHomeView.FIRST_FILM;page.position=null;draw(page,true);
            }));
            model.headers.add(new TvHomeView.Card("一键清空","",()->confirmHistoryDeletion(page,true)));
            for(Recorded record:items)model.films.add(card(record.entry));
        }else{
            model.caption=historySelectionHint(marked.size());
            model.headers.add(new TvHomeView.Card("删除所选","",()->confirmHistoryDeletion(page,false)));
            model.headers.add(new TvHomeView.Card("取消选择","",()->endHistorySelection(page)));
            for(Recorded record:items){Entry e=record.entry;
                model.films.add(new TvHomeView.Card(e.name,e.detail,null,e.art,marked.contains(record.key),()->{
                    boolean added=marked.add(record.key);if(!added)marked.remove(record.key);
                    model.caption=historySelectionHint(marked.size());deck.setCaption(model.caption);return added;
                }));
            }
        }
    }
    private static String historySelectionHint(int count){return "已选 "+count+" 项 · 按确定勾选，在每行第一张卡片按左键返回操作区。";}
    private void endHistorySelection(Screen page){
        page.markedHistory=null;page.selected=0;page.position=null;draw(page,true);
    }
    private void confirmHistoryDeletion(Screen page,boolean all){
        Set<String> keys=all?Collections.emptySet():new HashSet<>(page.markedHistory);
        if(!all&&keys.isEmpty()){Toast.makeText(this,"请先勾选要删除的记录。",Toast.LENGTH_SHORT).show();return;}
        String title=all?"清空全部观看记录？":"删除选中的 "+keys.size()+" 条记录？";
        String message=(all?"将清空 TVBox 和本机视频的全部观看记录及续播进度。":"将移除选中的观看记录及续播进度，其他记录不受影响。")+"不会删除影片文件。";
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(title).setMessage(message)
            .setNegativeButton("取消",null).setPositiveButton(all?"确认清空":"确认删除",(d,w)->{
                if(all){localHistory.clear();onlineHistory.clear();prefs.edit().remove("recipes").apply();}
                else{
                    localHistory.remove(keys);onlineHistory.remove(keys);
                    JSONObject stored=recipes();for(String key:keys)stored.remove(key);
                    prefs.edit().putString("recipes",stored.toString()).apply();
                }
                endHistorySelection(page);
                Toast.makeText(this,all?"观看记录已清空":"已删除 "+keys.size()+" 条观看记录",Toast.LENGTH_SHORT).show();
            }).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus());dialog.show();
    }
    private void resume(History.Entry h,JSONObject r,boolean stack){load(h.name,"正在重新获取这集的播放地址…",stack,()->{
        EpisodeCache cache=EpisodeCache.get(this);Media offline=cache.offlineMedia(h.uri);
        if(offline!=null&&!cache.connected())return null;
        try{return resolveResume(h,r);}catch(Exception e){if(offline==null||Thread.currentThread().isInterrupted())throw e;return null;}
    },item->{
        if(item!=null)playEpisode(item);
        else {
            Media offline=EpisodeCache.get(this).offlineMedia(h.uri);if(offline==null)throw new IOException("缓存已被删除。");
            startActivityForResult(player(offline,h.name,h.uri,false,"离线缓存"),PLAYER);
        }
    },()->resume(h,r,false));}
    private TvEpisodeQueue.Attempt resolveResume(History.Entry h,JSONObject r)throws Exception{
        TvSources.Loaded source=TvSources.load(this,engine,r.getString("cfg"));Site s=null;for(Site x:source.config.sites)if(x.key.equals(r.optString("site"))){s=x;break;}
        if(s==null)throw new IOException("原站点已不在配置中。请重新选片。");
        String id=r.getString("id");JSONObject v=vod(source,s,id);ArrayList<Line> lines=episodes(v);
        int li=r.getInt("line"),ei=r.getInt("ep");String flag=r.optString("flag"),episodeName=r.optString("epName");
        if(li<0||li>=lines.size()||!lines.get(li).flag.equals(flag)){
            li=-1;for(int i=0;i<lines.size();i++)if(lines.get(i).flag.equals(flag)){li=i;break;}
        }
        if(li<0)throw new IOException("原播放线路已改变，请重新选集。");
        Line line=lines.get(li);
        if(ei<0||ei>=line.items.size()||!line.items.get(ei).name.equals(episodeName)){
            ei=-1;for(int i=0;i<line.items.size();i++)if(line.items.get(i).name.equals(episodeName)){ei=i;break;}
        }
        if(ei<0)throw new IOException("原剧集已改变，请重新选集。");
        String suffix=" · "+episodeName,fallback=h.name.endsWith(suffix)?h.name.substring(0,h.name.length()-suffix.length()):h.name;
        Media art=savedPoster(r);if(art==null)art=poster(source,s,v,null);
        TvEpisodeQueue queue=new TvEpisodeQueue(this,engine,source,s,id,first(clean(v.optString("vod_name")),fallback),lines,li,pluginEnabled(source,s),art);
        return queue.tryLines(ei,h.uri,new BitSet());
    }
    private void live(boolean focus){
        List<TvLive.Feed> feeds=new ArrayList<>(liveFeeds);
        List<Link> fallback=activeConfig==null?Collections.emptyList():new ArrayList<>(activeConfig.config.lives);
        Screen waiting=new Screen("电视直播","正在读取已启用的直播源…");
        load("电视直播",false,()->TvLive.load(feeds,fallback,engine::channels),queue->{
            int initial=queue.initial(prefs.getString(LAST_LIVE,""));TvLive.Channel ch=queue.channels.get(initial);Link firstLine=ch.lines.get(0);
            draw(new Screen("电视直播","返回后可继续收看。",action("继续看直播","打开上次频道",()->live(true)),action("管理直播源","添加、启停或调整顺序",()->enterLiveSettings())),false);
            TvLive.publish(queue);
            Intent player=new Intent(this,PlayerActivity.class).putExtra("uri",firstLine.url).putExtra("name",ch.name)
                .putExtra("headers",headerObject(firstLine.raw).toString()).putExtra("live",true).putExtra("liveQueue",queue.id).putExtra("liveIndex",initial);
            startActivityForResult(player,PLAYER);
        },()->live(true),waiting,focus);
    }
    private void enterLiveSettings(){openSettingsGroup(1);}
    private void openSettingsGroup(int group){
        if(nav!=4)enter(4,false);
        if(screen!=null&&screen.settingsGroup==group){settingsRail.focusActive();return;}
        if(screen!=null&&screen.settingsGroup>=0){remember();settingsBranches[screen.settingsGroup]=new TabState(screen,back,restartPending);}
        cancel();back.clear();
        TabState saved=settingsBranches[group];settingsBranches[group]=null;
        if(saved!=null){back.addAll(saved.stack);if(saved.restart!=null){screen=saved.screen;saved.restart.run();return;}}
        Screen page=saved==null?settings(group):saved.screen;page.railFocus=true;draw(page,true);
    }
    private Screen liveSettings(){return liveSettings("");}
    private Screen liveSettings(String message){
        ArrayList<Entry> list=new ArrayList<>();int enabled=0;
        list.add(action("从 Netlify 更新直播源","保留自定义源、已有源的启停和排序",()->refreshLiveCatalog(true)));
        for(int i=0;i<liveFeeds.size();i++){
            final int at=i;TvLive.Feed feed=liveFeeds.get(at);if(feed.enabled)enabled++;
            list.add(new Entry(feed.enabled?"●":"○",feed.link.name,(feed.enabled?"已启用 · ":"已停用 · ")+(feed.catalogId.isEmpty()?"自定义 · ":"目录 · ")+first(feed.link.url,"内联频道"),()->next(liveFeedOptions(at))));
        }
        if(liveFeeds.size()<TvLive.MAX_FEEDS)list.add(1,action("添加直播源","输入 TXT、M3U 或 TVBox JSON 地址",()->editLiveUrl(-1)));
        if(!bundledLiveFeeds.isEmpty())list.add(action("恢复内置直播源","用安装包内置地址替换当前直播源列表",()->new AlertDialog.Builder(this)
            .setTitle("恢复默认直播源？").setMessage("当前直播源列表会被替换，不影响点播片源和观看记录。")
            .setNegativeButton("取消",null).setPositiveButton("恢复",(d,w)->{liveFeeds=new ArrayList<>(bundledLiveFeeds);saveLiveFeeds();draw(liveSettings(),true);}).show()));
        return new Screen("直播源管理",message+"已启用 "+enabled+" / "+liveFeeds.size()+" 条直播源。列表靠前的源优先。",list);
    }
    private void refreshLiveCatalog(boolean stack){
        load("更新直播源","正在读取 Netlify 直播源目录…",stack,TvLiveCatalog::refresh,feeds->{
            liveFeeds=TvLiveCatalog.merge(liveFeeds,feeds);saveLiveFeeds();
            if(!back.isEmpty())back.pop();draw(liveSettings("更新成功。"),true);
        },()->refreshLiveCatalog(false));
    }
    private Screen liveFeedOptions(int index){
        TvLive.Feed feed=liveFeeds.get(index);ArrayList<Entry> list=new ArrayList<>();
        list.add(action(feed.enabled?"停用":"启用","只读取已启用的直播源",()->{liveFeeds.set(index,feed.withEnabled(!feed.enabled));updateLiveSettings(index);}));
        list.add(action("修改名称",feed.link.name,()->input("直播源名称","输入便于辨认的名称",feed.link.name,false,name->{
            liveFeeds.set(index,new TvLive.Feed(new Link(name,feed.link.url,feed.link.raw),feed.enabled,name.equals(feed.link.name)?feed.catalogId:""));updateLiveSettings(index);
        })));
        list.add(action("编辑地址",first(feed.link.url,"内联频道"),()->editLiveUrl(index)));
        if(index>0)list.add(action("上移","提高优先级",()->{Collections.swap(liveFeeds,index,index-1);updateLiveSettings(index-1);}));
        if(index+1<liveFeeds.size())list.add(action("下移","降低优先级",()->{Collections.swap(liveFeeds,index,index+1);updateLiveSettings(index+1);}));
        list.add(action("删除直播源",feed.catalogId.isEmpty()?"仅删除此订阅":"从目录更新时可重新添加；可改用停用",()->new AlertDialog.Builder(this).setTitle("删除此直播源？").setMessage(feed.link.name)
            .setNegativeButton("取消",null).setPositiveButton("删除",(d,w)->{liveFeeds.remove(index);updateLiveSettings(Math.max(0,index-1));}).show()));
        return new Screen(feed.link.name,first(feed.link.url,"内联频道"),list);
    }
    private void editLiveUrl(int index){
        TvLive.Feed existing=index<0?null:liveFeeds.get(index);
        input(index<0?"添加直播源":"编辑直播源","输入完整的直播列表地址",existing==null?"":existing.link.url,true,typed->{
            String url=http(typed.matches("(?i)^https?://.*")?typed:"http://"+typed,"");
            if(url.isEmpty()||typed.length()>4096||typed.matches(".*[\\x00-\\x20].*")){notice("直播源地址不正确","请输入有效的 HTTP 或 HTTPS 地址。");return;}
            for(int i=0;i<liveFeeds.size();i++)if(i!=index&&TvLiveCatalog.addressKey(url).equals(TvLiveCatalog.addressKey(liveFeeds.get(i).link.url))){notice("已有此直播源","可以在列表中选择并启用已有地址。");return;}
            if(existing==null){liveFeeds.add(new TvLive.Feed(new Link("自定义直播源 "+(liveFeeds.size()+1),url,new JSONObject()),true));saveLiveFeeds();draw(liveSettings(),true);}
            else{if(!url.equals(existing.link.url))liveFeeds.set(index,new TvLive.Feed(new Link(existing.link.name,url,new JSONObject()),existing.enabled));updateLiveSettings(index);}
        });
    }
    private void saveLiveFeeds(){TvLive.save(prefs,liveFeeds);savedTabs[3]=null;}
    private void updateLiveSettings(int index){
        saveLiveFeeds();if(!back.isEmpty())back.pop();Screen updated=liveSettings();updated.selected=liveFeeds.isEmpty()?0:index+(liveFeeds.size()<TvLive.MAX_FEEDS?2:1);draw(updated,true);
    }
    private void watchChannel(Link ch,boolean stack){load(ch.name,"正在打开频道…",stack,()->engine.prepare(new Media(ch.url,headerObject(ch.raw)),""),m->play(m,ch.name,null,true),()->watchChannel(ch,false));}
    private Intent player(Media m,String name,String key,boolean live,String source){
        Intent intent=new Intent(this,PlayerActivity.class).putExtra("uri",m.url).putExtra("name",name).putExtra("headers",m.headers.toString()).putExtra("live",live).putExtra("source",source);
        if(key!=null)intent.putExtra("key",key);return intent;
    }
    private void play(Media m,String name,String key,boolean live){startActivityForResult(player(m,name,key,live,""),PLAYER);}
    private void playEpisode(TvEpisodeQueue.Attempt selected){
        TvEpisodeQueue queue=selected.queue;TvEpisodeQueue.Resolved episode=selected.episode;
        queue.remember(prefs,onlineHistory,episode);TvEpisodeQueue.publish(queue);
        startActivityForResult(player(episode.media,episode.name,episode.key,false,queue.sourceLabel)
            .putExtra(TvEpisodeQueue.EXTRA_QUEUE,queue.id).putExtra(TvEpisodeQueue.EXTRA_INDEX,episode.index).putExtra(TvEpisodeQueue.EXTRA_TRIED,selected.tried.toByteArray()),PLAYER);
    }

    private Screen catalogPage(){return catalogPage("");}
    private Screen catalogPage(String message){ArrayList<Entry> out=new ArrayList<>();
        out.add(action("从 Netlify 更新片源","同步 LocalVideo 的点播资源目录",()->refreshCatalog(true)));
        for(TvCatalog.Item item:catalog.items())out.add(action(item.name,(item.url.equals(rootLocator)?"当前资源 · ":"")+item.status,()->configure(item.url,true,true)));
        out.add(action("使用自定义片源","输入自己的 TVBox 地址或使用 U 盘",()->openSettingsGroup(2)));
        return new Screen("选择资源",message+"包含 LocalVideo 和 Z影视点播地址；不需要输入资源密码。",out);
    }
    private void refreshCatalog(boolean stack){
        load("更新片源","正在读取 Netlify 点播资源目录…",stack,()->{catalog.refresh();return true;},x->{
            if(!back.isEmpty())back.pop();draw(catalogPage("更新成功。"),true);
        },()->refreshCatalog(false));
    }
    private Screen settings(int group){
        Screen page=group==0?catalogPage():group==1?liveSettings():group==CACHE_GROUP?cacheSettings()
            :group==UPDATE_GROUP?updatePage():group==CLOUD_GROUP?cloudPage():customSettings();
        page.settingsGroup=group;page.railFocus=true;return page;
    }
    private Screen cacheSettings(){
        boolean mobileData=EpisodeCache.allowsMobileData(this);
        return new Screen("整集缓存网络","仅影响手动缓存整集，不影响在线播放。",
            cacheNetworkOption("仅 Wi‑Fi","只在非计费 Wi‑Fi 下缓存",false,mobileData),
            cacheNetworkOption("Wi‑Fi 和移动数据","可用手机流量缓存整集，可能产生流量费用",true,mobileData));
    }
    private Entry cacheNetworkOption(String label,String detail,boolean enabled,boolean current){
        boolean selected=enabled==current;
        return new Entry(selected?"✓":"○",label,(selected?"当前选择 · ":"")+detail,()->{
            if(selected)return;
            EpisodeCache.setAllowsMobileData(this,enabled);
            Screen page=settings(CACHE_GROUP);page.railFocus=false;page.selected=enabled?1:0;draw(page,true);
        });
    }
    private Screen cloudPage(){
        ArrayList<Entry> rows=new ArrayList<>();Site current=site;TvSources.Loaded source=activeConfig;
        String caption="先选择支持网盘扫码的 CSP 插件站点。不会在客厅影院输入或保存账号密码。";
        if(engine.supportsCloud(current)&&pluginEnabled(source,current)){
            caption="站点："+current.name+"。仅使用网盘官方登录链接。";
            rows.add(action("查找网盘登录入口","读取当前插件提供的扫码授权操作",()->findCloudActions(source,current,true)));
            for(TvCloudLogin.Provider provider:TvCloudLogin.Provider.values())rows.add(action("清除本机"+provider.label+"会话","不影响网盘账号，也不会让其他设备退出",()->
                new AlertDialog.Builder(this).setTitle("清除本机会话？").setMessage("使用同一授权组件的站点也会清除此本机会话。此操作不会注销插件自己保存的会话。")
                    .setNegativeButton("取消",null).setPositiveButton("清除",(d,w)->{try{engine.forgetCloud(source.locator,current,provider);notice("已清除本机会话","不会影响网盘账号和其他设备。");}catch(Exception e){notice("清除失败","请稍后重试。");}}).show()));
        }
        rows.add(action("选择影视站点","回到影视站点，选择要授权的插件",()->enter(0,true)));
        return new Screen("网盘登录",caption,rows);
    }
    private void findCloudActions(TvSources.Loaded source,Site s,boolean stack){
        load("网盘登录","正在查找站点的登录方式…",stack,()->{
            ArrayList<TvCloudLogin.Action> declared=TvCloudLogin.actions(s,null);
            if(!declared.isEmpty())return declared;
            return TvCloudLogin.actions(s,engine.site(s,"home",new JSONObject(),pluginEnabled(source,s)));
        },actions->{
            ArrayList<Entry> rows=new ArrayList<>();
            for(TvCloudLogin.Action option:actions)rows.add(action(option.provider.label+"登录",option.managed?"兼容站点可共用加密会话":"扫码后由片源插件管理登录状态",()->performCloudAction(source,s,option,option.payload,null)));
            if(rows.isEmpty())rows.add(action("返回","此站点没有提供可接入的网盘登录入口",this::onBackPressed));
            draw(new Screen("网盘登录 · "+s.name,actions.isEmpty()?"当前插件未提供登录入口，不能代替网盘账号授权。":"选择要登录的网盘。",rows),true);
        },()->findCloudActions(source,s,false));
    }
    private static final class CloudReply {
        TvCloudLogin.Prompt prompt;android.graphics.Bitmap qr;String note;
    }
    private void performCloudAction(TvSources.Loaded source,Site s,TvCloudLogin.Action action,String payload,TvCloudLogin.Prompt pendingPrompt){
        Runnable retry=()->performCloudAction(source,s,action,payload,pendingPrompt);
        load("网盘登录",pendingPrompt==null?"正在准备登录二维码…":"正在确认网盘授权…",true,()->{
            long now=System.currentTimeMillis();
            if(pendingPrompt!=null&&now>=pendingPrompt.expiresAt)throw new IOException("登录二维码已过期，请重新获取。");
            JSONObject body=pendingPrompt==null?TvCloudLogin.object(payload):new JSONObject();
            TvCloudLogin.Prompt prompt=TvCloudLogin.prompt(action.provider,body,now);
            if(prompt==null){
                if(body.has("loginUrl")||body.has("qrcode")||body.has("qr")||body.has("qrUrl"))throw new IOException("未获取到该网盘的有效官方登录地址。");
                body=TvCloudLogin.object(engine.cloudAction(s,payload,pluginEnabled(source,s)));
                long receivedAt=System.currentTimeMillis();
                prompt=TvCloudLogin.prompt(action.provider,body,receivedAt);
                if(TvCloudLogin.expired(body))throw new IOException("登录已失效，请返回并重新获取二维码。");
                if(prompt==null&&pendingPrompt!=null&&"pending".equals(body.optString("status"))&&receivedAt<pendingPrompt.expiresAt)prompt=pendingPrompt;
                now=receivedAt;
            }
            CloudReply reply=new CloudReply();
            if(prompt!=null){reply.prompt=prompt;reply.qr=engine.cloudQr(prompt.url,420);return reply;}
            if(pendingPrompt==null)throw new IOException("此插件未返回可验证的官方登录二维码。");
            if(action.managed){
                TvCloudLogin.Session grant=TvCloudLogin.session(body.optJSONObject("cloudSession"),now);
                if(!body.optBoolean("ok")||grant==null)throw new IOException("尚未取得有效授权。确认已扫码登录后，再重新获取二维码。");
                if(Thread.currentThread().isInterrupted())throw new InterruptedException();
                engine.keepCloudSession(source.locator,s,action.provider,grant);
                reply.note="授权会话已加密保存。使用相同授权组件的站点可自动复用。";
            }else reply.note="已提交给片源插件。插件未返回可由客厅影院保存的会话，请回影片重试。";
            return reply;
        },reply->{
            if(!back.isEmpty())draw(back.pop(),true);
            if(reply.prompt!=null)showCloudQr(source,s,action,reply);else notice("网盘登录",reply.note);
        },()->{
            if(!back.isEmpty())draw(back.pop(),true);
            retry.run();
        });
    }
    private void showCloudQr(TvSources.Loaded source,Site s,TvCloudLogin.Action action,CloudReply reply){
        LinearLayout box=new LinearLayout(this);box.setOrientation(1);box.setGravity(Gravity.CENTER_HORIZONTAL);pad(box,20,8);
        int size=Math.min(190,Math.max(108,getResources().getConfiguration().screenHeightDp/2-14));
        ImageView qr=new ImageView(this);qr.setImageBitmap(reply.qr);qr.setContentDescription(action.provider.label+"登录二维码");
        box.addView(qr,dp(this,size),dp(this,size));
        TextView explanation=new TextView(this);explanation.setGravity(Gravity.CENTER);explanation.setText("用另一台手机扫码，或在此设备打开官方页面。登录完成后再确认。\n授权站点："+s.name);pad(explanation,0,8);box.addView(explanation);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(action.provider.label+"授权").setView(box).setNegativeButton("取消",null)
            .setNeutralButton("打开官方页面",null).setPositiveButton("已完成登录",(d,w)->{
                try{
                    String confirmation=new JSONObject().put("actionId",reply.prompt.actionId).toString();
                    performCloudAction(source,s,action,confirmation,reply.prompt);
                }catch(JSONException e){notice("网盘登录","授权请求无法提交。");}
            }).create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);dialog.show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{
            if(System.currentTimeMillis()>=reply.prompt.expiresAt){dialog.dismiss();notice("登录二维码已过期","返回列表重新获取二维码。");return;}
            try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(reply.prompt.url)).addCategory(Intent.CATEGORY_BROWSABLE));}
            catch(ActivityNotFoundException e){notice("找不到浏览器","请使用手机扫码登录。");}
        });
    }
    private Screen customSettings(){ArrayList<Entry> out=new ArrayList<>();
        out.add(action("输入配置地址","支持 TVBox 配置、仓库和直播列表",()->input("配置地址","输入 http:// 或 https:// 地址",http(rootLocator,"").isEmpty()?"":rootLocator,true,s->{String url=http(s,"");if(url.isEmpty())notice("地址不正确","请输入完整的 HTTP 或 HTTPS 地址。");else configure(url,true,true);})));
        out.add(action("从 U 盘导入配置","选择 JSON、TXT 或 M3U 文件",()->importOptions(true)));
        if(Build.VERSION.SDK_INT>=24)out.add(action("导入配置文件夹","主配置依赖同目录的资源时用这个入口",()->chooseFile(true)));
        if(rootConfig!=null&&!rootConfig.config.warehouses.isEmpty())out.add(action("切换仓库","从已添加的配置里选择",()->warehouses(true)));
        if(!rootLocator.isEmpty())out.add(action("重新读取配置","片源更新后选择这里",()->configure(rootLocator,false,true)));
        if(site!=null&&site.type==3&&pluginEnabled(activeConfig,site))out.add(action("停用当前插件站点","再次选择这个站点才会打开",()->{
            prefs.edit().remove(pluginChoiceKey(activeConfig,site)).apply();changedHome(false);
        }));
        return new Screen("导入与站点","输入地址、导入文件，或调整当前站点。",out);
    }
    private void configure(String locator,boolean change,boolean stack){String label=resourceLabel(locator),previous=change?"":activeLocator,old=activeName;
        load("配置片源","正在读取配置…",stack,()->loadDefault(locator,previous,label,old),cfg->{
            resourceName=label;apply(cfg);
            changedHome(true);
        },()->configure(locator,change,false));}
    @Override protected void onResume(){super.onResume();resumed=true;scheduleUpdateTick(0);}
    @Override protected void onPause(){resumed=false;updateHandler.removeCallbacks(updateTick);super.onPause();}
    @Override public void onWindowFocusChanged(boolean focused){super.onWindowFocusChanged(focused);if(focused)scheduleUpdateTick(0);}
    private void scheduleUpdateTick(long delay){
        updateHandler.removeCallbacks(updateTick);
        if(resumed&&!isFinishing()&&updates.automatic())updateHandler.postDelayed(updateTick,delay);
    }
    private void runAutomaticUpdates(){
        if(!resumed||isFinishing()||!updates.automatic())return;
        if(updatePrompt!=null)return; // Recheck when the dialog closes, not behind the user's choice.
        if(hasWindowFocus()&&pending==null&&screen!=null&&screen.updatePageRevision>=0&&screen.updatePageRevision!=updateRevision){
            remember();draw(screen,true);
        }
        long now=SystemClock.elapsedRealtime();
        if(automatic==null&&now>=nextUpdateCheck){
            nextUpdateCheck=now+UPDATE_INTERVAL_MS;
            final int ticket=++automaticGeneration;
            automatic=io.submit(()->{
                TvUpdates.CheckResult result=null;
                try{result=updates.check();}catch(Exception ignored){/* Cancelled or unable to read the installed version. */}
                final TvUpdates.CheckResult found=result;
                runOnUiThread(()->{
                    if(ticket!=automaticGeneration||isFinishing())return;
                    automatic=null;
                    if(found!=null){acceptUpdateResult(found);automaticOffer=found.selected;}
                    scheduleUpdateTick(0);
                });
            });
        }
        long wait=Math.max(1,nextUpdateCheck-now);
        if(automaticOffer!=null&&!updates.ignored(automaticOffer)){
            long reminder=updates.reminderDelay(automaticOffer);
            if(reminder>0)wait=Math.min(wait,reminder);
            else if(hasWindowFocus()&&automatic==null){
                if(pending!=null||getCurrentFocus() instanceof EditText)wait=Math.min(wait,2000);
                else showUpdatePrompt(automaticOffer);
            }
        }
        scheduleUpdateTick(wait);
    }
    private void acceptUpdateResult(TvUpdates.CheckResult result){
        TvUpdates.Release next=result.selected;
        // An offline check should not hide an already verified APK.
        if(next!=null||!downloaded||release==null||!result.failed(release.channel)){
            downloaded=downloaded&&release!=null&&next!=null&&release.code==next.code&&release.version.equals(next.version)&&release.sha.equals(next.sha);
            release=next;
        }
        updateCheck=result;updateRevision++;
    }
    private void stopAutomaticCheck(){
        automaticGeneration++;
        if(automatic!=null){automatic.cancel(true);automatic=null;}
        automaticOffer=null;
        nextUpdateCheck=SystemClock.elapsedRealtime()+UPDATE_INTERVAL_MS;
        scheduleUpdateTick(UPDATE_INTERVAL_MS);
    }
    private void showUpdatePrompt(TvUpdates.Release r){
        String notes=r.spec.optString("notes","").trim();
        if(notes.length()>600)notes=notes.substring(0,600).trim()+"…";
        if(notes.isEmpty())notes="发布方未提供更新说明。";
        final boolean ready=downloaded;
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("发现新版 "+r.version)
            .setMessage("本次更新来源："+r.channel.label+"\n"+updateCheck.summary()+"\n\n"+notes+"\n\n"+(ready?"更新包已下载。选择「更新」进入系统安装确认。":"选择「更新」开始下载，下载后由你确认安装。"))
            .setNeutralButton("忽略",(d,w)->updates.ignore(r))
            .setNegativeButton("稍后提醒",(d,w)->updates.remindLater(r))
            .setPositiveButton("更新",(d,w)->{
                if(nav!=4||screen==null||screen.settingsGroup!=UPDATE_GROUP)openSettingsGroup(UPDATE_GROUP);
                if(screen==null||screen.updatePageRevision<0)next(updatePage());
                if(ready)installUpdate(r,true);else downloadUpdate(r,true);
            }).create();
        dialog.setOnCancelListener(d->updates.remindLater(r));
        dialog.setOnDismissListener(d->{if(updatePrompt==dialog)updatePrompt=null;scheduleUpdateTick(0);});
        updatePrompt=dialog;dialog.show();
        if(!shell.isInTouchMode())dialog.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus();
    }
    private Screen updatePage(){
        ArrayList<Entry> rows=new ArrayList<>();String version="";try{version="当前版本 "+updates.installed().versionName+"。";}catch(Exception ignored){}
        String status=updateCheck==null?"":"\n"+updateCheck.summary();
        rows.add(action("检查更新","同时检查 GitHub 和 Netlify 的手机版更新",()->checkUpdate(true)));
        if(release!=null){TvUpdates.Release r=release;rows.add(action(downloaded?"安装更新":"下载手机版更新",r.version+" · "+r.channel.label,()->{if(downloaded)installUpdate(r,true);else downloadUpdate(r,true);}));}
        rows.add(action("同版本下载优先",updates.github()?"GitHub Releases":"Netlify（默认）",()->next(updateChannels())));
        rows.add(action("GitHub 下载线路",updates.mode().equals("direct")?"直连":updates.mode().equals("custom")?"自定义镜像":"自动镜像，失败后直连",()->next(updateNetwork())));
        rows.add(action(updates.automatic()?"自动检查：开":"自动检查：关","启动及前台运行时检查两个来源，不会自动下载或安装。",()->{
            boolean enabled=!updates.automatic();updates.automatic(enabled);stopAutomaticCheck();
            if(enabled){nextUpdateCheck=0;scheduleUpdateTick(0);}draw(updatePage(),true);
        }));
        Screen page=new Screen("应用更新",version+status,rows);page.settingsGroup=UPDATE_GROUP;page.updatePageRevision=updateRevision;return page;
    }
    private void resetUpdate(){
        stopAutomaticCheck();updateCheck=null;downloaded=false;release=null;updateRevision++;
        nextUpdateCheck=0;scheduleUpdateTick(0);
    }
    private Screen updateChannels(){return new Screen("同版本下载优先","每次都检查 GitHub 和 Netlify。两边版本不同时，优先更新到较新版本。",
        action("Netlify 优先","两边版本相同，优先选 Netlify",()->setUpdateChannel(false)),action("GitHub Releases 优先","两边版本相同，优先选 GitHub",()->setUpdateChannel(true)));}
    private void setUpdateChannel(boolean github){updates.github(github);resetUpdate();if(!back.isEmpty())back.pop();draw(updatePage(),true);}
    private Screen updateNetwork(){return new Screen("GitHub 下载线路","遇到镜像不可用时可以改为直连。",
        action("自动镜像","镜像失败自动改直连",()->setUpdateNetwork("auto","")),action("GitHub 直连","不走镜像",()->setUpdateNetwork("direct","")),
        action("自定义 HTTPS 镜像","输入镜像前缀",()->input("自定义镜像","请输入 HTTPS 前缀",updates.mirror(),true,v->setUpdateNetwork("custom",v))));}
    private void setUpdateNetwork(String mode,String prefix){try{updates.network(mode,prefix);resetUpdate();if(!back.isEmpty())back.pop();draw(updatePage(),true);}catch(Exception e){notice("镜像地址无效",first(e.getMessage(),"请输入有效的 HTTPS 镜像前缀。"));}}
    private void checkUpdate(boolean stack){
        stopAutomaticCheck();load("应用更新","正在检查 GitHub 和 Netlify…",stack,updates::check,r->{
            acceptUpdateResult(r);if(!back.isEmpty())back.pop();draw(updatePage(),true);
            if(r.selected!=null)showUpdatePrompt(r.selected);
        },()->checkUpdate(false));
    }
    private void downloadUpdate(TvUpdates.Release r,boolean stack){
        stopAutomaticCheck();load("下载手机版更新","正在下载，完成后会校验 APK…",stack,()->{
            int token=generation;updates.download(r,(bytes,total)->runOnUiThread(()->{if(token==generation&&pending!=null)subtitle.setText("正在下载… "+(bytes*100/total)+"% · 完成后会校验 APK");}));return true;
        },ok->{release=r;downloaded=true;updateRevision++;if(!back.isEmpty())back.pop();draw(updatePage(),true);},()->downloadUpdate(r,false));
    }
    private void installUpdate(TvUpdates.Release r,boolean stack){
        stopAutomaticCheck();
        if(Build.VERSION.SDK_INT>=26&&!getPackageManager().canRequestPackageInstalls()){
            new AlertDialog.Builder(this).setTitle("允许安装手机版更新").setMessage("系统需要允许客厅影院安装更新。授权后返回这里，再选择「安装更新」。")
                .setNegativeButton("先不安装",null).setPositiveButton("打开系统设置",(d,w)->{try{startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName())));}catch(Exception e){notice("无法打开系统设置","请在手机设置中允许客厅影院手机版安装应用，再重试。");}}).show();return;}
        load("安装更新","正在校验手机版 "+r.version+" 的安装包…",stack,()->updates.installer(r),intent->{
            if(!back.isEmpty())back.pop();draw(updatePage(),true);try{startActivity(intent);}catch(ActivityNotFoundException|SecurityException e){notice("无法打开系统安装器","可以从下载站重新获取最新版 APK，再用手机文件管理器打开安装。");}
        },()->installUpdate(r,false));
    }
    private void warehouses(boolean stack){
        if(rootConfig==null||rootConfig.config.warehouses.isEmpty()){notice("没有其他仓库","当前配置没有提供仓库列表。");return;}
        ArrayList<Entry> out=new ArrayList<>();for(Link link:rootConfig.config.warehouses){String url=rootConfig.child(link.url);out.add(action(link.name,"读取仓库里的站点",()->chooseWarehouse(url,link.name,true)));}
        if(!rootConfig.config.sites.isEmpty()||!rootConfig.config.lives.isEmpty())out.add(action("主配置","使用主配置中的影视和直播",()->useConfig(rootConfig,resourceName)));
        Screen p=new Screen("选择仓库","仓库是一组影视站点或直播列表。",out);if(stack)next(p);else draw(p,true);
    }
    private void chooseWarehouse(String url,String title,boolean stack){load(title,"正在读取仓库…",stack,()->TvSources.load(this,engine,url),cfg->{
        if(!cfg.config.warehouses.isEmpty()&&cfg.config.sites.isEmpty()&&cfg.config.lives.isEmpty()){
            ArrayList<Entry> out=new ArrayList<>();for(Link l:cfg.config.warehouses)out.add(action(l.name,"继续选择",()->chooseWarehouse(cfg.child(l.url),l.name,true)));draw(new Screen(title,"选择其中一个配置。",out),true);
        }else useConfig(cfg,title);
    },()->chooseWarehouse(url,title,false));}
    private void useConfig(TvSources.Loaded cfg,String label){activeConfig=cfg;activeLocator=cfg.locator;activeName=label;site=null;keepSelection();changedHome(true);}
    // A deliberate site selection replaces the extra confirmation dialog; browsing a config alone does not select code.
    private static String pluginChoiceKey(TvSources.Loaded source,Site s){return "plugin-site:"+TvEpisodeQueue.historyKey(source.locator,s.key,"",0,0);}
    private static String pluginDefinition(Site s){
        try{return TvEngine.hash(s.value.toString());}catch(Exception e){throw new IllegalStateException(e);}
    }
    private boolean pluginEnabled(TvSources.Loaded source,Site s){
        return s.type!=3||source!=null&&pluginDefinition(s).equals(prefs.getString(pluginChoiceKey(source,s),""));
    }
    private void importOptions(boolean stack){
        load("导入片源文件","正在查找存储设备…",stack,()->Library.roots(this),roots->{
            ArrayList<Entry> out=new ArrayList<>();out.add(action("系统文件选择器","选择单个配置文件",()->chooseFile(false)));
            if(Build.VERSION.SDK_INT>=23&&Build.VERSION.SDK_INT<33&&checkSelfPermission(storagePermission())!=PackageManager.PERMISSION_GRANTED)out.add(action("允许读取 U 盘","授权后可直接浏览配置文件",()->requestPermissions(new String[]{storagePermission()},STORAGE)));
            for(Library.Row r:roots)if(r.id.startsWith("file:"))out.add(action(r.name,"直接打开存储设备",()->browse(new File(Uri.parse(r.id).getPath()),true)));
            draw(new Screen("导入片源文件","如果盒子没有系统选择器，可以直接打开 U 盘。",out),true);
        },()->importOptions(false));
    }
    private String storagePermission(){return "android.permission.READ_EXTERNAL_STORAGE";}
    private void browse(File dir,boolean stack){load(dir.getName(),"正在读取文件夹…",stack,()->{
        File[] all=dir.listFiles();if(all==null)throw new IOException("无法直接读取这个目录，请用系统文件选择器。");
        ArrayList<File> items=new ArrayList<>();for(File f:all)if(!f.getName().startsWith(".")&&!f.getName().equals("Android")&&(f.isDirectory()||TvSources.configFile(f.getName())))items.add(f);
        Collections.sort(items,(a,b)->a.isDirectory()!=b.isDirectory()?a.isDirectory()?-1:1:MediaRules.compare(a.getName(),b.getName()));return items;
    },items->{ArrayList<Entry> out=new ArrayList<>();for(File f:items)out.add(action(f.getName(),f.isDirectory()?"文件夹":"TVBox 配置文件",()->{if(f.isDirectory())browse(f,true);else configure(Uri.fromFile(f).toString(),true,true);}));
        if(out.isEmpty())out.add(action("返回","本目录没有配置文件",this::onBackPressed));draw(new Screen(dir.getName(),"选择配置文件，或打开下一级。",out),true);
    },()->browse(dir,false));}
    private void chooseFile(boolean tree){
        Intent i=new Intent(tree?"android.intent.action.OPEN_DOCUMENT_TREE":Intent.ACTION_OPEN_DOCUMENT).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        if(!tree)i.addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");try{startActivityForResult(i,tree?PICK_TREE:PICK_FILE);}catch(Exception e){notice("没有系统选择器","请从「从 U 盘导入配置」直接浏览设备，或输入网络配置地址。" );}
    }
    private void importedFolder(String uri,boolean stack){load("选择主配置","正在查找文件夹里的 TVBox 配置…",stack,()->engine.folder(uri,false),folder->{
        JSONArray a=folder.getJSONArray("candidates");String id=folder.getString("id");ArrayList<Entry> out=new ArrayList<>();
        for(int j=0;j<a.length();j++){String path=a.getJSONObject(j).getString("path");out.add(action(path,"使用这个主配置",()->configure("tree:"+id+"/"+path,true,true)));}
        draw(new Screen("选择主配置","选择包含 sites、urls 或 lives 的配置文件。",out),true);
    },()->importedFolder(uri,false));}
    @Override public void onRequestPermissionsResult(int request,String[] p,int[] g){super.onRequestPermissionsResult(request,p,g);if(request==STORAGE)importOptions(false);}
    @Override protected void onActivityResult(int req,int code,Intent intent){super.onActivityResult(req,code,intent);
        if(req==PLAYER){if(nav==3&&screen!=null&&!screen.rows.isEmpty())focusRows();
            if(screen!=null&&screen.home==null&&screen.rows.isEmpty()&&!back.isEmpty())draw(back.pop(),true);
            else if(screen!=null&&screen.home!=null&&(screen.historyPage||screen.home.showStructure||screen.home.detail)){remember();draw(screen,true);}
            return;
        }
        if(req==LOCAL){
            boolean manage=code==MainActivity.MANAGE_HISTORY;
            if(screen!=null&&screen.home!=null&&(screen.home.showStructure||screen.historyPage)){
                remember();draw(screen,manage&&nav==1);
            }
            if(manage){if(nav!=1)enter(1,true);}else if(localShortcut.isShown())localShortcut.requestFocus();return;
        }
        if(code!=RESULT_OK||intent==null||intent.getData()==null)return;
        Uri uri=intent.getData();try{getContentResolver().takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(SecurityException ignored){}
        if(req==PICK_TREE)importedFolder(uri.toString(),true);else if(req==PICK_FILE)configure(uri.toString(),true,true);
    }
    private void input(String title,String placeholder,String value,boolean url,Input next){
        final EditText field=new EditText(this);field.setSingleLine();field.setTextSize(20);field.setHint(placeholder);field.setText(value);field.setSelection(field.length());field.setInputType(InputType.TYPE_CLASS_TEXT|(url?InputType.TYPE_TEXT_VARIATION_URI:InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS));field.setImeOptions(EditorInfo.IME_ACTION_DONE);
        FrameLayout inset=new FrameLayout(this);pad(inset,22,4);inset.addView(field,new FrameLayout.LayoutParams(-1,-2));
        AlertDialog d=new AlertDialog.Builder(this).setTitle(title).setView(inset).setNegativeButton("取消",null).setPositiveButton(url?"确认":"搜索",null).create();
        d.setOnShowListener(x->{Runnable submit=()->{String text=field.getText().toString().trim();if(text.isEmpty()){field.setError("请先输入内容");return;}
            ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(field.getWindowToken(),0);d.dismiss();next.value(text);};
            Button positive=d.getButton(AlertDialog.BUTTON_POSITIVE);positive.setOnClickListener(v->submit.run());field.setNextFocusDownId(positive.getId());
            field.setOnKeyListener((v,k,e)->{if(k!=KeyEvent.KEYCODE_ENTER&&k!=KeyEvent.KEYCODE_NUMPAD_ENTER)return false;if(e.getAction()==KeyEvent.ACTION_UP)submit.run();return true;});
            field.setOnEditorActionListener((t,a,e)->{if(a!=EditorInfo.IME_ACTION_DONE)return false;submit.run();return true;});field.requestFocus();if(url&&!value.isEmpty())field.selectAll();});
        d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE|WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);d.show();
    }
    private void notice(String title,String msg){new AlertDialog.Builder(this).setTitle(title).setMessage(msg).setPositiveButton("知道了",null).show();}
    @Override public void onBackPressed(){if(screen!=null&&screen.historyPage&&screen.markedHistory!=null){endHistorySelection(screen);return;}if(!back.isEmpty()){cancel();draw(back.pop(),true);return;}if(nav!=0){enter(0,true);return;}super.onBackPressed();}
    @Override protected void onDestroy(){
        resumed=false;stopAutomaticCheck();
        if(updatePrompt!=null){updatePrompt.dismiss();updatePrompt=null;}
        cancel();io.shutdownNow();super.onDestroy();
    }
}
