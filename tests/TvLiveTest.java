package cn.localvideo.mobile;

import org.json.JSONObject;
import java.util.*;
import static cn.localvideo.mobile.TvData.*;

public final class TvLiveTest {
    private static Link link(String name,String path,String group)throws Exception{return new Link(name,"https://tv.invalid/"+path,new JSONObject().put("group",group));}
    private static ArrayList<Link> links(Link... values){return new ArrayList<>(Arrays.asList(values));}
    private static void check(boolean yes,String message){if(!yes)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        ArrayList<TvLive.Feed> defaults=TvLiveCatalog.parse(new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("app/src/main/assets/resource-catalog.json")),java.nio.charset.StandardCharsets.UTF_8));
        for(TvLive.Feed feed:defaults)check(feed.enabled&&!http(feed.link.url,"").isEmpty(),"enabled HTTP(S) preset");
        Link a=link("测试一台","a","测试组"), second=link("测试一台","b","同名分组"), b=link("测试二台","c","另一个组");
        TvLive.Queue queue=TvLive.mergeChannels(Arrays.asList(links(a,b),links(second,a)));
        check(queue.channels.size()==2&&queue.channels.get(0).lines.size()==2,"duplicate channels merge; duplicate URLs do not");
        check(queue.channels.get(0).lines.get(0)==a&&queue.channels.get(0).group.equals("测试组"),"configured source order wins");
        check(queue.initial(queue.channels.get(1).key)==1&&queue.initial("gone")==0,"remember channel, falling back to first");
        List<TvLive.Feed> configured=Arrays.asList(new TvLive.Feed(link("broken","failed","x"),true),new TvLive.Feed(link("disabled","disabled","x"),false));
        java.util.concurrent.atomic.AtomicBoolean disabledAccessed=new java.util.concurrent.atomic.AtomicBoolean();
        queue=TvLive.load(configured,links(b),(source,until)->{
            if(source.url.endsWith("disabled"))disabledAccessed.set(true);
            if(source.url.endsWith("failed"))throw new java.io.IOException("test outage");return links(b);
        });
        check(!disabledAccessed.get(),"disabled source is not fetched");
        check(queue.channels.size()==1&&queue.channels.get(0).name.equals(b.name),"fall back when enabled sources fail");
        System.out.println("PASS: live presets, dedup, preferred route order, resume and live fallback");
    }
}
