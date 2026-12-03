package cn.localvideo.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import static cn.localvideo.mobile.Library.*;
import static cn.localvideo.mobile.Ui.*;

public final class MainActivity extends Activity {
    private static final String[] TABS={"本机视频","文件夹与 U 盘","观看记录"};
    static final int MANAGE_HISTORY=RESULT_FIRST_USER;
    private static final int ACCESS=4, TREE=5, FILE=6, WATCH=7;
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final ArrayList<String> path=new ArrayList<>(), names=new ArrayList<>();
    private TvSectionRail locations;private Runnable leaveLocations;
    private final String[] anchors=new String[3];
    private final ArrayList<Row> rows=new ArrayList<>();
    private ArrayList<Row> catalog; private boolean asked=false;
    private TextView heading, caption; private ListView list; private BaseAdapter adapter;
    private History history; private int tab=0, version=0;

    @Override public void onCreate(Bundle state){super.onCreate(state); history=new History(this);
        if(state!=null){tab=state.getInt("tab");path.addAll(state.getStringArrayList("path"));names.addAll(state.getStringArrayList("names"));String[] a=state.getStringArray("anchors");if(a!=null)System.arraycopy(a,0,anchors,0,3);asked=state.getBoolean("asked");}
        LinearLayout page=new LinearLayout(this);page.setOrientation(1);page.setBackgroundColor(BG);pad(page,gutter(this),0);setContentView(page);
        LinearLayout top=new LinearLayout(this);top.setGravity(Gravity.CENTER_VERTICAL);page.addView(top,-1,dp(this,60));
        View exit=MobileNav.back(this,this::onBackPressed);top.addView(exit,dp(this,48),dp(this,48));
        TextView word=text(this,"本机视频",22,INK,true);pad(word,8,0);top.addView(word);
        locations=new TvSectionRail(this,"本机目录");page.addView(locations,-1,-2);
        LinearLayout content=new LinearLayout(this);content.setOrientation(1);page.addView(content,new LinearLayout.LayoutParams(-1,0,1));
        leaveLocations=()->exit.requestFocusFromTouch();
        heading=text(this,"",20,INK,true);heading.setSingleLine();heading.setEllipsize(TextUtils.TruncateAt.START);content.addView(heading);
        caption=text(this,"",14,MUTED,false);caption.setMaxLines(2);caption.setPadding(0,dp(this,5),0,dp(this,10));content.addView(caption);
        list=new ListView(this);list.setId(View.generateViewId());list.setCacheColorHint(0);list.setSelector(selector(this));list.setDrawSelectorOnTop(false);list.setDivider(null);list.setDividerHeight(dp(this,4));list.setItemsCanFocus(false);list.setFocusable(true);content.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        adapter=new RowAdapter(); list.setAdapter(adapter);list.setOnItemClickListener((p,v,i,id)->{if(i>=0&&i<rows.size())open(rows.get(i));});
        list.setOnKeyListener((v,k,e)->{if(e.getAction()==0&&(k==KeyEvent.KEYCODE_DPAD_LEFT||k==KeyEvent.KEYCODE_DPAD_UP&&list.getSelectedItemPosition()<=0)){locations.focusActive();return true;}return false;});
        render(false);
    }
    private class RowAdapter extends BaseAdapter {
        public int getCount(){return rows.size();}public Object getItem(int i){return rows.get(i);}public long getItemId(int i){return i;}
        public View getView(int i,View recycled,ViewGroup parent){
            LinearLayout line=(LinearLayout)recycled;
            if(line==null){line=new LinearLayout(MainActivity.this);line.setGravity(Gravity.CENTER_VERTICAL);pad(line,14,7);line.setMinimumHeight(dp(MainActivity.this,66));
                TextView mark=text(MainActivity.this,"",19,GOLD,true);line.addView(mark,dp(MainActivity.this,40),-2);
                LinearLayout labels=new LinearLayout(MainActivity.this);labels.setOrientation(1);line.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
                TextView n=text(MainActivity.this,"",22,INK,true),d=text(MainActivity.this,"",16,MUTED,false);n.setSingleLine();n.setEllipsize(TextUtils.TruncateAt.END);d.setSingleLine();d.setEllipsize(TextUtils.TruncateAt.MIDDLE);labels.addView(n);labels.addView(d);d.setPadding(0,dp(MainActivity.this,3),0,0);line.setTag(new TextView[]{mark,n,d});}
            Row r=rows.get(i);TextView[] t=(TextView[])line.getTag();t[0].setText(r.type==FILM?"▶":r.type==FOLDER?"▸":"＋");t[1].setText(r.name);t[2].setText(r.detail);return line;
        }
    }
    private boolean permitted(){return Build.VERSION.SDK_INT<23||checkSelfPermission(permission())==PackageManager.PERMISSION_GRANTED;}
    private String permission(){return Build.VERSION.SDK_INT>=33?"android.permission.READ_MEDIA_VIDEO":"android.permission.READ_EXTERNAL_STORAGE";}
    private static Row cmd(String id,String name,String hint){return new Row(COMMAND,name,hint,id);}
    private void remember(){int i=list.getSelectedItemPosition();if(i>=0&&i<rows.size())anchors[tab]=rows.get(i).id;}
    private void focusList(){if(!rows.isEmpty()){list.requestFocusFromTouch();if(list.getSelectedItemPosition()<0)list.setSelection(0);}}
    private void switchTo(int index,boolean focus){remember();tab=index;render(focus);}
    private void chooseLocation(int index){
        if(index==tab){locations.focusActive();return;}
        switchTo(index,false);locations.focusActive();
    }
    private void chooseFolderLevel(int depth){
        if(tab==1&&depth==path.size()){locations.focusActive();return;}
        remember();String child=depth<path.size()?path.get(depth):null;
        while(path.size()>depth){path.remove(path.size()-1);names.remove(names.size()-1);}
        anchors[1]=child;tab=1;render(false);locations.focusActive();
    }
    private void renderLocations(){
        ArrayList<TvSectionRail.Node> nodes=new ArrayList<>();
        nodes.add(new TvSectionRail.Node("全部视频",()->chooseLocation(0)));
        nodes.add(new TvSectionRail.Node("观看记录",()->chooseLocation(2)));
        nodes.add(new TvSectionRail.Node("文件夹与 U 盘",()->chooseFolderLevel(0)));
        for(int i=0;i<names.size();i++){int depth=i+1;nodes.add(new TvSectionRail.Node(names.get(i),depth,()->chooseFolderLevel(depth)));}
        locations.render(nodes,tab==0?0:tab==2?1:2+path.size(),leaveLocations,this::focusList);
    }
    private void render(boolean focus){
        final int generation=++version,section=tab;final String folder=path.isEmpty()?null:path.get(path.size()-1);
        renderLocations();heading.setText(tab==1&&folder!=null?names.get(names.size()-1):TABS[tab]);
        final ArrayList<Row> result=new ArrayList<>();
        if(tab==2){for(History.Entry e:history.all())result.add(new Row(FILM,e.name,e.detail(),e.uri));boolean empty=result.isEmpty();if(empty)result.add(cmd("library","去本机视频","选一部影片开始观看"));else result.add(0,cmd("manage_history","管理观看记录","批量删除或一键清空"));show(result,empty?"看过的影片会出现在这里。":"最近观看的影片排在前面。",focus);return;}
        if(tab==0){
            for(History.Entry e:history.all())if(!e.done&&e.position>0){result.add(new Row(FILM,"继续观看 · "+e.name,e.detail(),e.uri));break;}
            if(!permitted()){result.add(cmd("access","读取本机影片","只读取视频，不更改或删除文件"));result.add(cmd("browse","浏览文件夹与 U 盘","也可以用系统文件选择器打开影片"));show(result,"允许读取后，这里会列出机顶盒收录的影片。",focus);return;}
            if(catalog!=null){libraryRows(result,focus);return;}
        }
        rows.clear();adapter.notifyDataSetChanged();caption.setText("正在读取…");
        if(focus)locations.focusActive();
        io.execute(()->{ArrayList<Row> loaded=null;try{loaded=section==0?indexed(this):folder==null?roots(this):folder(this,Uri.parse(folder));}catch(Exception ignored){} final ArrayList<Row> items=loaded;
            runOnUiThread(()->{if(isFinishing()||generation!=version)return;
                if(section==0&&items!=null){catalog=items;libraryRows(result,focus);return;}
                if(items!=null)result.addAll(items);
                if(section==1&&folder==null){if(!permitted())result.add(0,cmd("access","允许读取影片","授权后可以直接浏览存储设备"));if(Build.VERSION.SDK_INT>=21)result.add(cmd("tree","添加文件夹","用系统选择器授权一个视频目录"));result.add(cmd("file","选择视频文件","用系统选择器打开一个视频"));result.add(cmd("refresh","重新查找存储设备","插入 U 盘后选择这里"));}
                if(section==0&&items==null||section==1&&folder!=null&&(items==null||items.isEmpty())){
                    if(!permitted())result.add(cmd("access","允许读取影片","授予读取权限后重试"));
                    if(Build.VERSION.SDK_INT>=21)result.add(cmd("tree","选择其他文件夹","通过系统文件选择器授权访问"));
                    result.add(cmd("file","选择视频文件","通过系统文件选择器打开"));
                    if(section==1&&folder!=null)result.add(cmd("up","返回上一级","重新选择位置"));else result.add(cmd("refresh","重新读取","检查存储设备后重试"));
                }
                String msg=items==null?"无法读取。请检查 U 盘是否连接，或用系统选择器打开。":folder==null?"选择影片所在的位置。":items.isEmpty()?"这里没有找到可浏览的影片或文件夹。":"选择文件夹或影片。";
                show(result,msg,focus);
            });});
    }
    private void libraryRows(ArrayList<Row> result,boolean focus){result.addAll(catalog);result.add(cmd("browse","浏览文件夹与 U 盘","查找尚未被系统收录的影片"));result.add(cmd("refresh","刷新影库","重新读取本机影片"));show(result,catalog.isEmpty()?"还没有找到影片。插入 U 盘，或打开视频所在的文件夹。":"共 "+catalog.size()+" 部本机影片  ·  按片名排列",focus);}
    private void show(ArrayList<Row> data,String msg,boolean focus){rows.clear();rows.addAll(data);caption.setText(msg);adapter.notifyDataSetChanged();int at=0;for(int i=0;i<rows.size();i++)if(rows.get(i).id.equals(anchors[tab])){at=i;break;}if(focus)focusList();list.setSelection(at);}
    private void open(Row r){remember();if(r.type==FILM){History.Entry e=history.get(r.id);play(r.id,e==null?r.name:e.name);return;}
        if(r.type==FOLDER){path.add(r.id);names.add(r.name);anchors[1]=null;render(true);return;}
        switch(r.id){case "manage_history":setResult(MANAGE_HISTORY);finish();break;case "library":switchTo(0,true);break;case "browse":switchTo(1,true);break;case "refresh":catalog=null;render(true);break;case "up":onBackPressed();break;
            case "access":if(Build.VERSION.SDK_INT>=23){if(asked&&!shouldShowRequestPermissionRationale(permission())){new AlertDialog.Builder(this).setTitle("允许读取视频").setMessage("可以在应用设置的「权限」里允许读取视频，也可以不授权，直接选择文件。").setPositiveButton("应用设置",(d,w)->{try{startActivityForResult(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())),ACCESS);}catch(ActivityNotFoundException ex){notice("此机顶盒没有应用设置入口");}}).setNegativeButton("选择文件",(d,w)->picker(false)).show();}else{asked=true;requestPermissions(new String[]{permission()},ACCESS);}}break;
            case "tree":picker(true);break;case "file":picker(false);break;}
    }
    private void picker(boolean tree){Intent i=new Intent(tree?"android.intent.action.OPEN_DOCUMENT_TREE":Intent.ACTION_OPEN_DOCUMENT);i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);if(!tree){i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("video/*");}try{startActivityForResult(i,tree?TREE:FILE);}catch(ActivityNotFoundException e){notice("机顶盒没有系统文件选择器，请从「文件夹与 U 盘」直接浏览。");}}
    private void play(String uri,String name){startActivityForResult(new Intent(this,PlayerActivity.class).putExtra("uri",uri).putExtra("name",name),WATCH);}
    private void notice(String msg){new AlertDialog.Builder(this).setMessage(msg).setPositiveButton("知道了",null).show();}
    @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){super.onRequestPermissionsResult(r,p,g);if(r==ACCESS){catalog=null;render(true);}}
    @Override protected void onActivityResult(int req,int res,Intent data){super.onActivityResult(req,res,data);if(req==WATCH||req==ACCESS){if(req==ACCESS)catalog=null;render(true);return;}if(res!=RESULT_OK||data==null||data.getData()==null)return;
        Uri u=data.getData();try{getContentResolver().takePersistableUriPermission(u,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(SecurityException ignored){}
        if(req==TREE&&Build.VERSION.SDK_INT>=21){String id=DocumentsContract.getTreeDocumentId(u);path.clear();names.clear();path.add(DocumentsContract.buildDocumentUriUsingTree(u,id).toString());names.add(id);tab=1;anchors[1]=null;render(true);}
        if(req==FILE){String n="所选影片";try(Cursor c=getContentResolver().query(u,new String[]{"_display_name"},null,null,null)){if(c!=null&&c.moveToFirst()&&c.getString(0)!=null)n=MediaRules.title(c.getString(0));}catch(Exception ignored){} play(u.toString(),n);}
    }
    @Override public void onBackPressed(){if(tab==1&&!path.isEmpty()){anchors[1]=path.remove(path.size()-1);names.remove(names.size()-1);render(true);}else if(tab!=0){switchTo(0,true);}else super.onBackPressed();}
    @Override protected void onSaveInstanceState(Bundle b){super.onSaveInstanceState(b);remember();b.putInt("tab",tab);b.putStringArrayList("path",path);b.putStringArrayList("names",names);b.putStringArray("anchors",anchors);b.putBoolean("asked",asked);}
    @Override protected void onDestroy(){version++;io.shutdownNow();super.onDestroy();}
}
