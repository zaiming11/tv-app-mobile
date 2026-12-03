package cn.localvideo.mobile;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.Arrays;
import org.json.JSONObject;
import static cn.localvideo.mobile.TvData.*;

/** JVM smoke test for route selection; fake parsers/WebView keep it deterministic and offline. */
public final class TvPlaybackTest {
    private static final String PAGE="https://site.invalid/watch.html?id=sample";
    private static final String VIDEO="https://cdn.invalid/stream.m3u8?key=file";
    private static final Line LINE=new Line("测试线路","web");
    private static final Site SITE=new Site(new JSONObject().put("api","https://site.invalid/api").put("header",new JSONObject().put("Cookie","site-only").put("Referer","https://site.invalid/")));
    private static final Episode EP=new Episode("正片",PAGE);
    private static final TvPlayback.Sniffer NO_SNIFF=(url,h)->{throw new AssertionError("Unexpected WebView for "+url);};
    private static final TvPlayback.ParserRequest NO_REQUEST=(url,h,end)->{throw new AssertionError("Unexpected parser for "+url);};
    private static void check(boolean yes,String text){if(!yes)throw new AssertionError(text);}
    private static Config input()throws Exception {
        return config("{sites:[{type:1,api:'./api'}],flags:['web'],parses:[{type:0,url:'./web='},{type:1,url:'./one?url='}, {type:1,url:'./two?url='},{type:1,url:'./three?url='},{type:1,url:'./four?url='}]}","https://parser.invalid/config.json");
    }
    public static void main(String[] args)throws Exception{
        Config c=input();check(c.parsers.size()==4,"keep Type 1 parsers in configuration order");
        TvPlayback.Resolved result=TvPlayback.resolve(c,SITE,LINE,EP,new JSONObject().put("url",VIDEO).put("parse",0),true,NO_REQUEST,NO_SNIFF);
        check(VIDEO.equals(result.media.url),"direct link");
        check(!TvPlayback.webVideo("https://site.invalid/watch?id=clip.mp4"),"query string is not the media path");
        ArrayList<String> attempts=new ArrayList<>();
        result=TvPlayback.resolve(c,SITE,LINE,EP,new JSONObject().put("url",PAGE).put("parse",true),true,(url,h,end)->{
            String path=new java.net.URL(url).getPath();attempts.add(path);
            if("/one".equals(path))throw new SocketTimeoutException();
            check(url.equals("https://parser.invalid/two?url="+encoded(PAGE)),"encoded parser input");
            return new TvEngine.Response("{code:200,data:{url:'/stream.m3u8?key=file',header:{'User-Agent':'SamplePlayer'}}}","https://cdn.invalid/api/result");
        },NO_SNIFF);
        check(attempts.equals(Arrays.asList("/one","/two")),"fall through and stop at the first playable result");
        check(VIDEO.equals(result.media.url)&&"SamplePlayer".equals(result.media.headers.optString("User-Agent"))&&!result.media.headers.has("Cookie"),"resolve relative URL against final parser response and avoid copying site cookie to a new origin");
        attempts.clear();
        result=TvPlayback.resolve(c,SITE,LINE,EP,new JSONObject().put("url",PAGE),false,(url,h,end)->{
            attempts.add(url);return new TvEngine.Response("{code:200,url:'/not-ready.html',parse:1}",url);
        },(url,h)->{
            check(PAGE.equals(url)&&!h.has("Cookie")&&h.has("Referer"),"WebView starts at the original page with only eligible headers");return new Media(VIDEO,new JSONObject());
        });
        check(attempts.size()==3&&VIDEO.equals(result.media.url),"cap parser retries before web fallback");
        try{TvPlayback.resolve(c,SITE,LINE,EP,new JSONObject().put("url",VIDEO).put("drm","widevine"),true,NO_REQUEST,NO_SNIFF);throw new AssertionError("DRM must not be sent to the clear-media player");}
        catch(IOException expected){}
        for(String name:Arrays.asList("夸克原画","百度原画","百度原画(无限)")){
            JSONObject denied=new JSONObject().put("parse",0).put("jx",0).put("msg","请先登录并配置 Cookie=sample-private-value");
            try{TvPlayback.resolve(c,SITE,new Line(name,name),EP,denied,true,NO_REQUEST,NO_SNIFF);throw new AssertionError("auth is not a media address");}
            catch(IOException expected){check(expected.getMessage().contains(name.startsWith("夸克")?"夸克网盘":"百度网盘")&&!expected.getMessage().contains("sample-private-value"),"provider-specific authorization note without leaking plugin data");}
        }
        try{TvPlayback.resolve(c,SITE,LINE,EP,new JSONObject().put("msg","线路暂时失效"),true,NO_REQUEST,NO_SNIFF);throw new AssertionError("missing media");}
        catch(IOException expected){check("没有返回可播放的 HTTP 视频地址".equals(expected.getMessage()),"do not label unrelated failures as login");}
        System.out.println("PASS: direct stream, ordered parsers, bounded fallback, sanitized headers, provider auth and DRM boundary");
    }
}
