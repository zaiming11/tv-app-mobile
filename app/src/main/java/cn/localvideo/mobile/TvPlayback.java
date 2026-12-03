package cn.localvideo.mobile;

import org.json.JSONObject;
import java.io.IOException;
import java.net.URL;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import static cn.localvideo.mobile.TvData.*;

/** Resolves a selected episode without changing the player's controls or the TV navigation. */
final class TvPlayback {
    private static final int MAX_PARSERS=3;
    private static final long PARSER_BUDGET_MS=9000;
    interface ParserRequest {TvEngine.Response fetch(String url,JSONObject headers,long deadline)throws Exception;}
    interface Sniffer {Media find(String url,JSONObject headers)throws Exception;}
    static final class Resolved {
        final Media media;final String type;
        Resolved(Media media,String type){this.media=media;this.type=type;}
    }
    private static boolean enabled(Object value){return value!=null&&(Boolean.TRUE.equals(value)||"1".equals(value.toString())||"true".equalsIgnoreCase(value.toString()));}
    static long now(){return TimeUnit.NANOSECONDS.toMillis(System.nanoTime());}
    private static String path(String address){try{return new URL(address).getPath();}catch(Exception e){return "";}}
    static boolean webVideo(String url){return path(url).matches("(?i).*\\.(m3u8|mp4|m4v|webm)");}
    private static boolean directVideo(String url){return webVideo(url)||path(url).matches("(?i).*\\.mpd");}
    private static boolean webPage(String url){return path(url).matches("(?i).*\\.s?html?");}
    private static boolean parseNeeded(JSONObject value){return enabled(value.opt("parse"))||enabled(value.opt("jx"));}
    private static boolean drm(JSONObject value){
        String drm=value.optString("drm");return (!drm.isEmpty()&&!drm.matches("(?i)0|false|null"))
                ||!value.optString("licenseUrl").isEmpty()||!value.optString("licenseServer").isEmpty()||!value.optString("keySystem").isEmpty();
    }
    /** Map a plugin's authentication response to safe UI text without exposing its raw message. */
    private static String authorizationHint(JSONObject play,Line line){
        String message="";for(String field:new String[]{"msg","message","error","toast"}){message=play.optString(field,"").trim();if(!message.isEmpty())break;}
        if(message.isEmpty()||message.length()>2048)return "";
        String lower=message.toLowerCase(java.util.Locale.ROOT);
        boolean login=lower.matches("(?s).*(登录|登陆|扫码|未授权|授权失效|login|sign in|unauthori[sz]ed).*");
        boolean credential=lower.matches("(?s).*(cookie|token|凭证).*");
        String route=(line.name+" "+line.flag).toLowerCase(java.util.Locale.ROOT);
        String provider=route.matches("(?s).*(夸克|quark).*")?"夸克网盘":route.matches("(?s).*(百度|baidu).*")?"百度网盘":"";
        if(!login&&(!credential||provider.isEmpty()))return "";
        return (provider.isEmpty()?"这条线路":provider+"线路")+"需要在片源插件中登录或更新授权，未返回视频地址。请使用片源提供的授权入口，或切换播放线路。";
    }
    private static boolean sameOrigin(String a,String b){
        try{URL x=new URL(a),y=new URL(b);return x.getProtocol().equalsIgnoreCase(y.getProtocol())&&x.getHost().equalsIgnoreCase(y.getHost())
                &&(x.getPort()<0?x.getDefaultPort():x.getPort())==(y.getPort()<0?y.getDefaultPort():y.getPort());}
        catch(Exception e){return false;}
    }
    static JSONObject webHeaders(Map<String,String> headers){
        JSONObject safe=new JSONObject();
        for(String key:headers.keySet()){
            String value=headers.get(key);if(value==null||value.length()>4096||value.indexOf('\r')>=0||value.indexOf('\n')>=0)continue;
            String name=key.equalsIgnoreCase("User-Agent")?"User-Agent":key.equalsIgnoreCase("Referer")?"Referer":key.equalsIgnoreCase("Origin")?"Origin":"";
            if(name.isEmpty()||!name.equals("User-Agent")&&http(value,"").isEmpty())continue;
            try{safe.put(name,value);}catch(org.json.JSONException ignored){}
        }
        return safe;
    }
    static Resolved resolve(Config config,Site site,Line line,Episode episode,JSONObject play,boolean playApi,ParserRequest request,Sniffer sniff)throws Exception {
        if(drm(play))throw new IOException("这个节目需要 DRM 授权，当前播放器不支持此线路。");
        String base=first(http(site.url,""),config.base);
        Media item=media(play.optString("url"),base);
        if(playApi&&item.url.isEmpty()){
            String auth=authorizationHint(play,line);
            if(!auth.isEmpty())throw new TvCloudLogin.AuthRequired(auth);
        }
        boolean known=directVideo(item.url);
        boolean parse=parseNeeded(play)||webPage(item.url);
        if(!playApi&&!known)for(int i=0;i<config.flags.length();i++)if(line.flag.equals(config.flags.optString(i)))parse=true;
        if(!parse&&!item.url.isEmpty())return new Resolved(new Media(item.url,merge(site.headers,item.headers,headerObject(play))),play.optString("type"));
        if(!parse)throw new IOException("没有返回可播放的 HTTP 视频地址");
        String page=first(item.url,media(episode.value,base).url);
        if(page.isEmpty())throw new IOException("没有可用的解析页面，请切换播放线路。");
        if(known)return new Resolved(new Media(item.url,merge(site.headers,item.headers,headerObject(play))),play.optString("type"));
        JSONObject pageHeaders=webHeaders(headers(merge(site.headers,item.headers,headerObject(play))));
        long deadline=now()+PARSER_BUDGET_MS;int attempted=0;boolean protectedResult=false;
        for(Link parser:config.parsers){
            if(Thread.currentThread().isInterrupted())throw new InterruptedException();
            long now=now();if(now>=deadline||attempted++>=MAX_PARSERS)break;
            try{
                TvEngine.Response response=request.fetch(parser.url+encoded(page),headerObject(parser.raw),Math.min(deadline,now+4200));
                JSONObject payload=data(response.text);JSONObject nested=payload.optJSONObject("data");
                JSONObject answer=payload.optString("url").isEmpty()&&nested!=null?nested:payload;
                int code=payload.optInt("code",200);if(code<0||code>=400)continue;
                if(drm(payload)||drm(answer)){protectedResult=true;continue;}
                if(parseNeeded(payload)||parseNeeded(answer))continue;
                Media target=media(answer.optString("url"),response.url);
                if(target.url.isEmpty()||webPage(target.url)||target.url.equals(page))continue;
                JSONObject inherited=sameOrigin(page,target.url)?site.headers:webHeaders(headers(site.headers));
                return new Resolved(new Media(target.url,merge(inherited,target.headers,headerObject(answer))),answer.optString("type"));
            }catch(InterruptedException e){throw e;}catch(Exception e){if(Thread.currentThread().isInterrupted())throw new InterruptedException();}
        }
        if(protectedResult)throw new IOException("解析接口返回了 DRM 节目，当前播放器不支持此线路。");
        return new Resolved(sniff.find(page,pageHeaders),"");
    }
}
