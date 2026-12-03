package cn.localvideo.mobile;

import android.content.Context;
import android.util.Log;
import org.json.JSONObject;
import java.io.*;
import java.util.*;
import static cn.localvideo.mobile.TvData.*;

/** The live portion of the public shared directory. Its distinct names identify subscriptions across address changes. */
final class TvLiveCatalog {
    private static final String PREFIX="直播 · ";

    static ArrayList<TvLive.Feed> bundled(Context context){
        try(InputStream in=context.getAssets().open(TvCatalog.FILE)){return parse(TvEngine.read(in,"UTF-8"));}
        catch(Exception e){Log.e("TvLiveCatalog","Cannot read bundled live directory",e);return new ArrayList<>();}
    }
    static ArrayList<TvLive.Feed> refresh()throws Exception{
        return parse(TvCatalog.fetch());
    }
    static String liveName(TvCatalog.Item row){
        return row.name.startsWith(PREFIX)?row.name.substring(PREFIX.length()).trim():"";
    }
    static ArrayList<TvLive.Feed> parse(String raw)throws Exception{
        ArrayList<TvLive.Feed> feeds=new ArrayList<>();Set<String> names=new HashSet<>();
        for(TvCatalog.Item row:TvCatalog.parse(raw)){
            String name=liveName(row);if(name.isEmpty())continue;
            if(!names.add(name))throw new IOException("直播源目录包含重名条目");
            feeds.add(new TvLive.Feed(new Link(name,row.url,new JSONObject()),true,name));
        }
        if(feeds.isEmpty()||feeds.size()>TvLive.MAX_FEEDS)throw new IOException("直播源目录必须有 1–"+TvLive.MAX_FEEDS+" 条直播源");
        return feeds;
    }
    static String addressKey(String url){
        // HTTP uses '/' for an empty path; other trailing slashes can identify different playlists.
        return url.matches("(?i)https?://[^/?#]+")?url+"/":url;
    }
    static ArrayList<TvLive.Feed> merge(List<TvLive.Feed> existing,List<TvLive.Feed> incoming)throws IOException{
        if(incoming.isEmpty())throw new IOException("直播源清单为空，已保留当前列表");
        Set<String> occupied=new HashSet<>();for(TvLive.Feed feed:existing)if(feed.catalogId.isEmpty())occupied.add(addressKey(feed.link.url));
        Map<String,TvLive.Feed> remaining=new LinkedHashMap<>();for(TvLive.Feed feed:incoming)if(!occupied.contains(addressKey(feed.link.url)))remaining.put(feed.catalogId,feed);
        ArrayList<TvLive.Feed> updated=new ArrayList<>();
        for(TvLive.Feed feed:existing){
            if(feed.catalogId.isEmpty()){updated.add(feed);continue;}
            TvLive.Feed remote=remaining.remove(feed.catalogId);
            if(remote!=null)updated.add(remote.withEnabled(feed.enabled));
        }
        updated.addAll(remaining.values());
        if(updated.size()>TvLive.MAX_FEEDS)throw new IOException("保留自定义源后超过 "+TvLive.MAX_FEEDS+" 条，请删除不需要的直播源再更新");
        return updated;
    }
    static String legacyId(String name,String url,JSONObject raw,List<TvLive.Feed> defaults){
        if(raw.length()!=0)return "";
        for(TvLive.Feed feed:defaults)if(feed.link.name.equals(name)&&addressKey(feed.link.url).equals(addressKey(url)))return feed.catalogId;
        return "";
    }
}
