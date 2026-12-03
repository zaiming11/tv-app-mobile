package cn.localvideo.mobile;

import android.content.SharedPreferences;
import org.json.*;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import static cn.localvideo.mobile.TvData.*;

/** Separate live subscriptions, bounded playlist loading and a process-local player queue. */
final class TvLive {
    static final int MAX_FEEDS=24;
    private static final String PREF="liveFeeds";
    static final class Feed {
        final Link link;final boolean enabled;final String catalogId;
        Feed(Link link,boolean enabled){this(link,enabled,"");}
        Feed(Link link,boolean enabled,String catalogId){this.link=link;this.enabled=enabled;this.catalogId=catalogId;}
        Feed withEnabled(boolean value){return new Feed(link,value,catalogId);}
    }
    static final class Channel {
        final String name,group,key;final ArrayList<Link> lines=new ArrayList<>();
        private final Set<String> seen=new HashSet<>();
        Channel(String name,String group,String key){this.name=name;this.group=group;this.key=key;}
        void add(Link link){if(lines.size()<32&&seen.add(link.url+"\n"+headerObject(link.raw)))lines.add(link);}
    }
    static final class Queue {
        final ArrayList<Channel> channels;final long id;
        Queue(ArrayList<Channel> c){channels=c;id=System.nanoTime();}
        int initial(String remembered){for(int i=0;i<channels.size();i++)if(channels.get(i).key.equals(remembered))return i;return 0;}
    }
    private static volatile Queue playback;
    static void publish(Queue queue){playback=queue;}
    static Queue queue(long id){Queue current=playback;return current!=null&&current.id==id?current:null;}
    static void close(long id){Queue current=playback;if(current!=null&&current.id==id)playback=null;}
    static ArrayList<Feed> read(SharedPreferences prefs,List<Feed> bundled){
        if(prefs.contains(PREF))try{
            JSONArray data=new JSONArray(prefs.getString(PREF,"[]"));ArrayList<Feed> feeds=new ArrayList<>();
            for(int i=0;i<Math.min(MAX_FEEDS,data.length());i++){
                JSONObject item=data.getJSONObject(i),raw=obj(item.opt("raw"));String url=http(item.optString("url"),"");
                if(!url.isEmpty()||arr(raw.opt("channels")).length()>0||!raw.optString("playlist").isEmpty()){
                    String name=item.getString("name"),id=item.has("catalogId")?item.optString("catalogId"):TvLiveCatalog.legacyId(name,url,raw,bundled);
                    feeds.add(new Feed(new Link(name,url,raw),item.optBoolean("enabled",true),id));
                }
            }return feeds;
        }catch(JSONException ignored){}
        ArrayList<Feed> defaults=new ArrayList<>(bundled);
        try{
            JSONObject old=new JSONObject(prefs.getString("liveSource","{}")),raw=obj(old.opt("raw"));String u=http(old.optString("url"),"");
            boolean previousCustom=!u.isEmpty()&&!"https://live.hacks.tools/tv/iptv4.txt".equals(u);
            for(Feed feed:defaults)if(feed.link.url.equals(u))previousCustom=false;
            if(previousCustom||u.isEmpty()&&(arr(raw.opt("channels")).length()>0||!raw.optString("playlist").isEmpty()))
                defaults.add(0,new Feed(new Link(first(old.optString("name"),"原有直播源"),u,raw),true));
        }catch(JSONException ignored){}
        save(prefs,defaults);return defaults;
    }
    static void save(SharedPreferences prefs,List<Feed> feeds){
        try{
            JSONArray data=new JSONArray();for(Feed feed:feeds)data.put(new JSONObject().put("name",feed.link.name).put("url",feed.link.url).put("enabled",feed.enabled).put("raw",feed.link.raw).put("catalogId",feed.catalogId));
            prefs.edit().putString(PREF,data.toString()).apply();
        }catch(JSONException e){throw new IllegalStateException(e);}
    }
    interface Loader {ArrayList<Link> load(Link link,long deadline)throws Exception;}
    static Queue load(List<Feed> feeds,List<Link> fallback,Loader loader)throws Exception {
        ArrayList<Link> enabled=new ArrayList<>();for(Feed feed:feeds)if(feed.enabled)enabled.add(feed.link);
        if(enabled.isEmpty())throw new IOException("请在直播源管理中启用至少一个直播源。");
        long deadline=TvPlayback.now()+8500;
        List<ArrayList<Link>> responses=batch(enabled,loader,deadline);
        Queue queue=mergeChannels(responses);
        if(queue.channels.isEmpty()&&!fallback.isEmpty())queue=mergeChannels(batch(fallback,loader,TvPlayback.now()+5000));
        if(queue.channels.isEmpty())throw new IOException("已启用的直播源没有返回频道，请重试或到设置更换直播源。");
        return queue;
    }
    private static List<ArrayList<Link>> batch(List<Link> sources,Loader loader,long deadline)throws InterruptedException {
        int count=Math.min(MAX_FEEDS,sources.size());List<ArrayList<Link>> result=new ArrayList<>(Collections.nCopies(count,null));
        ExecutorService pool=Executors.newFixedThreadPool(Math.min(8,count));
        CompletionService<Integer> pending=new ExecutorCompletionService<>(pool);
        try{
            for(int i=0;i<count;i++){final int index=i;pending.submit(()->{
                ArrayList<Link> out=loader.load(sources.get(index),deadline);
                synchronized(result){result.set(index,out);}return index;
            });}
            for(int i=0;i<count;i++){
                long left=deadline-TvPlayback.now();if(left<=0||pending.poll(left,TimeUnit.MILLISECONDS)==null)break;
            }
            synchronized(result){return new ArrayList<>(result);}
        }finally{pool.shutdownNow();}
    }
    static Queue mergeChannels(List<ArrayList<Link>> lists){
        LinkedHashMap<String,Channel> named=new LinkedHashMap<>();LinkedHashMap<String,ArrayList<Channel>> groups=new LinkedHashMap<>();
        for(ArrayList<Link> list:lists)if(list!=null)for(Link link:list){
            String name=first(clean(link.name),"未命名频道"), key=name.replaceAll("\\s+","").toLowerCase(Locale.ROOT);
            Channel channel=named.get(key);
            if(channel==null){if(named.size()>=5000)continue;String group=first(clean(link.raw.optString("group")),"直播");channel=new Channel(name,group,key);named.put(key,channel);
                if(!groups.containsKey(group))groups.put(group,new ArrayList<>());groups.get(group).add(channel);}
            channel.add(link);
        }
        ArrayList<Channel> channels=new ArrayList<>();for(ArrayList<Channel> group:groups.values())channels.addAll(group);
        return new Queue(channels);
    }
}
