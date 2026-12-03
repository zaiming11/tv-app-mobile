package cn.localvideo.mobile;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;
import org.json.*;
import java.io.*;
import java.util.*;

/** The shared LocalVideo/TV directory, with a copy bundled for offline use. */
final class TvCatalog {
    private static final String URL="https://localcinema-zaiming11.netlify.app/tvbox/resources.json";
    static final String FILE="resource-catalog.json";
    private final Context ctx;private final SharedPreferences prefs;
    static final class Item {
        final String name,url,status;
        Item(String n,String u,String s){name=n;url=u;status=s;}
    }
    TvCatalog(Context c){ctx=c.getApplicationContext();prefs=ctx.getSharedPreferences("tvbox_catalog",0);}
    static ArrayList<Item> parse(String raw)throws Exception{
        if(raw.length()>256*1024)throw new IOException("资源清单文件过大");JSONObject d=new JSONObject(raw.replaceFirst("^\ufeff",""));
        JSONArray a=d.optJSONArray("resources");if(d.optInt("schemaVersion")!=1||a==null||a.length()==0||a.length()>300)throw new IOException("资源清单格式不正确");
        ArrayList<Item> result=new ArrayList<>();HashSet<String> seen=new HashSet<>();
        for(int i=0;i<a.length();i++){JSONObject r=a.getJSONObject(i);String name=r.getString("name").trim(),url=r.getString("url").trim(),normalized=TvData.http(url,"");
            if(name.isEmpty()||name.length()>120||url.length()>4096||normalized.isEmpty()||url.matches(".*[\\x00-\\x20].*")||!seen.add(TvLiveCatalog.addressKey(normalized)))throw new IOException("资源清单包含无效或重复的地址");
            result.add(new Item(name,normalized,TvData.first(TvData.obj(r.opt("validation")).optString("label"),"未验证")));
        }return result;
    }
    private ArrayList<Item> read(){
        String cache=prefs.getString("catalog","");
        if(!cache.isEmpty())try{return parse(cache);}catch(Exception e){Log.w("TvCatalog","Invalid cached directory",e);}
        try(InputStream in=ctx.getAssets().open(FILE)){return parse(TvEngine.read(in,"UTF-8"));}
        catch(Exception e){Log.e("TvCatalog","Cannot read bundled directory",e);return new ArrayList<>();}
    }
    ArrayList<Item> items(){return vodItems(read());}
    static ArrayList<Item> vodItems(List<Item> shared){
        ArrayList<Item> result=new ArrayList<>();
        for(Item row:shared)if(TvLiveCatalog.liveName(row).isEmpty()&&!row.url.equals("https://live.hacks.tools/tv/iptv4.txt"))result.add(row);
        return result;
    }
    static String fetch()throws Exception{return TvEngine.request(URL+"?t="+System.currentTimeMillis(),new JSONObject()).text;}
    void refresh()throws Exception{
        String shared=fetch();
        if(vodItems(parse(shared)).isEmpty())throw new IOException("点播资源清单为空，已保留当前目录");
        prefs.edit().putString("catalog",shared).apply();
    }
}
