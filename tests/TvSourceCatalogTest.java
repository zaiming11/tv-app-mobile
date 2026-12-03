package cn.localvideo.mobile;

import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import static cn.localvideo.mobile.TvData.*;

public final class TvSourceCatalogTest {
    private static final String A="{\"name\":\"直播 · 频道甲\",\"url\":\"https://tv.invalid/old.m3u\"}";
    private static final String B="{\"name\":\"直播 · 频道乙\",\"url\":\"https://tv.invalid/b.m3u\"}";
    private static final String VOD="{\"name\":\"点播源\",\"url\":\"https://tv.invalid/vod.json\",\"public\":false}";
    private static String directory(String... rows){
        return "{\"schemaVersion\":1,\"resources\":["+VOD+(rows.length==0?"":","+String.join(",",rows))+"]}";
    }
    private static String read(String path)throws Exception{return new String(Files.readAllBytes(Paths.get(path)),StandardCharsets.UTF_8);}
    private static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);}
    private interface Work {void run()throws Exception;}
    private static void reject(Work work,String label)throws Exception{
        try{work.run();}catch(java.io.IOException|org.json.JSONException expected){return;}
        throw new AssertionError(label);
    }
    private static TvLive.Feed custom(String url){return new TvLive.Feed(new Link("手动添加",url,new JSONObject()),false);}
    public static void main(String[] args)throws Exception{
        String shared=args.length>0?read(args[0]):read("app/src/main/assets/resource-catalog.json");
        JSONObject doc=new JSONObject(shared);ArrayList<TvCatalog.Item> catalog=TvCatalog.parse(shared);
        List<TvCatalog.Item> vod=TvCatalog.vodItems(catalog);
        List<TvLive.Feed> live=TvLiveCatalog.parse(shared);
        check(catalog.size()==doc.getJSONArray("resources").length()&&catalog.size()==vod.size()+live.size(),"shared catalog splits cleanly into VOD and live entries");
        check(TvCatalog.vodItems(TvCatalog.parse(directory(A))).size()==1,"old public flag never hides a VOD entry");
        check(http("https://例子.测试/","").startsWith("https://xn--"),"internationalized host normalizes");
        reject(()->TvCatalog.parse("{\"schemaVersion\":1,\"resources\":[]}"),"empty directory must not erase cached VOD");

        ArrayList<TvLive.Feed> installed=TvLiveCatalog.parse(directory(A,B));
        TvLive.Feed local=custom("https://tv.invalid/local.m3u");
        List<TvLive.Feed> current=Arrays.asList(local,installed.get(0).withEnabled(false),installed.get(1));
        String rotated=A.replace("old.m3u","new.m3u");
        String add=B.replace("频道乙","频道丙").replace("b.m3u","c.m3u");
        ArrayList<TvLive.Feed> update=TvLiveCatalog.parse(directory(add,rotated));
        List<TvLive.Feed> result=TvLiveCatalog.merge(current,update);
        check(result.size()==3&&result.get(0)==local,"custom source retained in its original position");
        check(!result.get(1).enabled&&result.get(1).link.url.endsWith("new.m3u")&&result.get(1).link.name.equals("频道甲"),"stable ID updates URL while retaining disabled preference and order");
        check(result.get(2).catalogId.equals("频道丙"),"removed managed entries are replaced by new entries at the end");
        TvLive.Feed collision=custom("https://tv.invalid/new.m3u");
        check(TvLiveCatalog.merge(Arrays.asList(local,collision),update).size()==3,"prefer custom record over duplicate remote URL");
        check(TvLiveCatalog.legacyId("频道甲","https://tv.invalid/old.m3u",new JSONObject(),installed).equals("频道甲"),"migrate known preset without changing enabled state");
        check(TvLiveCatalog.legacyId("自己改过的名字","https://tv.invalid/old.m3u",new JSONObject(),installed).isEmpty(),"legacy user changes stay local");
        reject(()->TvLiveCatalog.parse(directory()),"refuse empty live directory");
        reject(()->TvLiveCatalog.parse(directory(A,A.replace("old.m3u","other.m3u"))),"refuse duplicate live names");
        reject(()->TvLiveCatalog.parse(directory(A,A.replace("频道甲","不同名字"))),"refuse duplicate URLs with different names");
        reject(()->TvLiveCatalog.parse(directory(A.replace("https://","https://user:pw@"))),"no userinfo credentials in catalog URLs");
        ArrayList<TvLive.Feed> full=new ArrayList<>();for(int i=0;i<TvLive.MAX_FEEDS;i++)full.add(custom("https://tv.invalid/"+i));
        reject(()->TvLiveCatalog.merge(full,update),"do not discard custom sources to make room");
        check(full.size()==TvLive.MAX_FEEDS&&current.get(1).link.url.endsWith("old.m3u"),"failures and merges leave input unmodified");
        System.out.printf("PASS: %d shared VOD entries, %d shared live entries, public live catalog validation and safe refresh merge%n",vod.size(),live.size());
    }
}
