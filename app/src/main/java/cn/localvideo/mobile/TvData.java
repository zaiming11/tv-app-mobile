package cn.localvideo.mobile;

import android.net.Uri;
import android.os.Build;
import android.util.Xml;
import org.json.*;
import org.xmlpull.v1.XmlPullParser;
import java.io.*;
import java.net.URL;
import java.net.URLEncoder;
import java.util.*;
import java.util.regex.*;

/** Ports TVBox wire formats and episode resolution rules from LocalVideo core/tvbox/engine.mjs. */
final class TvData {
    static final class Link {
        final String name,url; final JSONObject raw;
        Link(String name,String url,JSONObject raw){this.name=name;this.url=url;this.raw=raw;}
    }
    static final class Site {
        final JSONObject value,headers;final String name,url,key;final int type;
        Site(JSONObject v){value=v;type=v.optInt("type",-1);name=v.optString("name");url=v.optString("api");key=v.optString("key");headers=headerObject(v);}
        boolean search(){return !"0".equals(value.optString("searchable"))&&!"false".equals(value.optString("searchable"));}
        String unsupported(){
            if(type==0||type==1||type==4)return url.isEmpty()?"没有可用的接口地址":"";
            if(type!=3)return "当前不支持此站点类型";
            if(Build.VERSION.SDK_INT<23)return "插件需 Android 6.0 或更新版本";
            if(url.matches("csp_[A-Za-z0-9_.$]+"))return value.optString("jar").isEmpty()?"配置没有提供可用的 Spider JAR":"";
            if(url.matches("(?i)https?://.*\\.m?js(?:[?#].*)?"))return Build.VERSION.SDK_INT<24?"JS 片源需 Android 7.0 和较新的 WebView":"";
            if(url.matches("(?i)https?://.*\\.py(?:[?#].*)?")){
                if(Build.VERSION.SDK_INT<24)return "Python 片源需 Android 7.0 或更新版本";
                String abi=android.os.Process.is64Bit()?"arm64-v8a":"armeabi-v7a";
                return Arrays.asList(Build.SUPPORTED_ABIS).contains(abi)?"":"Python 片源仅支持 ARM 设备";
            }
            return "当前不支持此插件格式";
        }
    }
    static final class Config {
        final String base;final ArrayList<Link> warehouses=new ArrayList<>(),lives=new ArrayList<>();final ArrayList<Site> sites=new ArrayList<>();final JSONArray flags;final ArrayList<Link> parsers=new ArrayList<>();
        Config(String base,JSONArray flags){this.base=base;this.flags=flags;}
    }
    static final class Media {
        final String url;final JSONObject headers;
        Media(String u,JSONObject h){url=u;headers=h;}
    }
    static final class Episode {
        final String name,value;Episode(String n,String u){name=n;value=u;}
    }
    static final class Line {
        final String name,flag;final ArrayList<Episode> items=new ArrayList<>();Line(String n,String f){name=n;flag=f;}
    }
    private static final Pattern MEDIA_HEADER=Pattern.compile("(?i)@(User-Agent|Referer|Origin|Cookie|Authorization|Accept|Accept-Language|Accept-Encoding)=");
    private static final Pattern LIVE_GROUP=Pattern.compile("group-title=\"([^\"]*)\"");
    static JSONObject obj(Object o){return o instanceof JSONObject?(JSONObject)o:new JSONObject();}
    static JSONArray arr(Object o){return o instanceof JSONArray?(JSONArray)o:o instanceof JSONObject?new JSONArray().put(o):new JSONArray();}
    static String first(String a,String b){return a==null||a.trim().isEmpty()?b:a;}
    static String clean(String s){return s.replaceAll("<[^>]*>","").replace("&nbsp;"," ").trim();}
    static String http(String s,String base){
        if(s==null||s.trim().isEmpty())return "";
        try{URL u=new URL(base==null||base.isEmpty()?null:new URL(base),s.trim());if(!(u.getProtocol().equals("http")||u.getProtocol().equals("https"))||u.getHost().isEmpty()||u.getUserInfo()!=null)return "";if(!u.getHost().matches("[\\x00-\\x7f]+"))u=new URL(u.getProtocol(),java.net.IDN.toASCII(u.getHost()),u.getPort(),u.getFile()+(u.getRef()==null?"":"#"+u.getRef()));return u.toExternalForm();}catch(Exception e){return "";}
    }
    static Media media(String s,String base)throws JSONException {
        Matcher m=MEDIA_HEADER.matcher(s);JSONObject h=new JSONObject();int start=-1,split=s.length();String name=null;
        while(m.find()){if(start<0)split=m.start();else putHeader(h,name,s.substring(start,m.start()).trim());name=m.group(1);start=m.end();}
        if(start>=0)putHeader(h,name,s.substring(start).trim());return new Media(http(s.substring(0,split),base),h);
    }
    static JSONObject headerObject(JSONObject v){
        Object h=v.opt("header");if(h==null||h==JSONObject.NULL)h=v.opt("headers");
        if(h instanceof JSONObject)return (JSONObject)h;
        if(h instanceof String)try{return new JSONObject((String)h);}catch(JSONException ignored){}
        return new JSONObject();
    }
    private static void putHeader(JSONObject h,String key,String value)throws JSONException{
        if(!key.matches("[A-Za-z0-9_-]{1,80}")||value.isEmpty()||value.indexOf('\n')>=0||value.indexOf('\r')>=0||key.matches("(?i)host|connection|content-length|transfer-encoding"))return;
        Iterator<String> it=h.keys();while(it.hasNext()){String old=it.next();if(old.equalsIgnoreCase(key)){it.remove();break;}}h.put(key,value);
    }
    static JSONObject merge(JSONObject... parts)throws JSONException{JSONObject out=new JSONObject();for(JSONObject p:parts){Iterator<String> it=p.keys();while(it.hasNext()){String k=it.next();putHeader(out,k,p.optString(k));}}return out;}
    static Map<String,String> headers(JSONObject p){Map<String,String> out=new LinkedHashMap<>();Iterator<String> it=p.keys();while(it.hasNext()){String k=it.next();out.put(k,p.optString(k));}return out;}
    static JSONObject data(Object body)throws Exception {
        if(body instanceof JSONObject)return (JSONObject)body;
        String s=body==null?"":body.toString().trim();if(s.startsWith("\ufeff"))s=s.substring(1).trim();
        if(s.regionMatches(true,0,"<rss",0,4)||s.regionMatches(true,0,"<?xml",0,5))return rss(s);
        try{Object o=new JSONTokener(withoutTrailingCommas(s)).nextValue();if(o instanceof JSONObject)return (JSONObject)o;}catch(JSONException ignored){}
        throw new IOException("数据不是可读取的 TVBox JSON 或影视 XML；请检查配置地址。");
    }
    // Android's JSONTokener accepts JSON5-style comments, bare keys and single quotes. Handle trailing separators too.
    private static String withoutTrailingCommas(String s){
        StringBuilder b=new StringBuilder(s.length());char quote=0;boolean escaped=false;int comma=-1;
        for(int i=0;i<s.length();i++){char c=s.charAt(i);
            if(quote!=0){b.append(c);if(escaped)escaped=false;else if(c=='\\')escaped=true;else if(c==quote)quote=0;continue;}
            if(c=='/'&&i+1<s.length()&&(s.charAt(i+1)=='/'||s.charAt(i+1)=='*')){
                if(s.charAt(i+1)=='/'){int end=s.indexOf('\n',i+2);i=end<0?s.length():end;}else{int end=s.indexOf("*/",i+2);i=end<0?s.length():end+1;}b.append(' ');continue;}
            if((c==']'||c=='}')&&comma>=0)b.setCharAt(comma,' ');
            if(c==',' )comma=b.length();else if(!Character.isWhitespace(c))comma=-1;
            if(c=='"'||c=='\'')quote=c;
            b.append(c);
        }return b.toString();
    }
    static Config config(Object body,String base)throws Exception {
        JSONObject d;
        try{d=data(body);}catch(Exception error){if(playlist(String.valueOf(body),base).isEmpty())throw error;Config c=new Config(base,new JSONArray());c.lives.add(new Link("电视直播",base,new JSONObject().put("playlist",String.valueOf(body))));return c;}
        Config c=new Config(base,arr(d.opt("flags")));JSONArray w=arr(d.opt("urls")),si=arr(d.opt("sites")),li=arr(d.opt("lives")),pa=arr(d.opt("parses"));
        for(int i=0;i<Math.min(2000,w.length());i++){JSONObject v=obj(w.opt(i));String u=http(v.optString("url"),base);if(!u.isEmpty())c.warehouses.add(new Link(first(v.optString("name"),"配置 "+(i+1)),u,v));}
        if(si.length()==0&&(d.has("class")||d.has("list"))&&!http(base,"").isEmpty())si.put(new JSONObject().put("name","影视接口").put("key","direct").put("api",base).put("type",String.valueOf(body).trim().startsWith("<")?0:1));
        for(int i=0;i<Math.min(2000,si.length());i++){
            JSONObject v=obj(si.opt(i)),s=new JSONObject(v.toString());String api=v.optString("api").trim(), ext=v.optString("ext");
            String[] split=first(v.optString("jar"),d.optString("spider")).split(";md5;",2);String jar=http(split[0],base);
            if(!jar.isEmpty()&&split.length>1)jar+=";md5;"+split[1];
            s.put("name",first(v.optString("name"),first(v.optString("key"),"站点 "+(i+1)))).put("key",first(v.optString("key"),String.valueOf(i))).put("api",api.startsWith("csp_")?api:http(api,base)).put("jar",jar);
            if(v.opt("ext") instanceof String&&(ext.matches("^(?:\\.{1,2}/|/).*" )||base.matches("http://127\\.0\\.0\\.1:[0-9]+/local/.*")&&ext.matches("[^:{}\\[\\]\\n]+\\.(json5?|m?js|py|txt|conf)(?:[?#].*)?")))s.put("ext",first(http(ext,base),ext));
            c.sites.add(new Site(s));
        }
        for(int i=0;i<li.length();i++){JSONObject v=obj(li.opt(i));String u=http(v.optString("url"),base);if(!u.isEmpty()||arr(v.opt("channels")).length()>0)c.lives.add(new Link(first(v.optString("name"),"直播 "+(i+1)),u,v));}
        for(int i=0;i<pa.length();i++){JSONObject v=obj(pa.opt(i));if(v.optInt("type",-1)==1){String u=http(v.optString("url"),base);if(!u.isEmpty())c.parsers.add(new Link(first(v.optString("name"),"解析 "+(i+1)),u,v));}}
        if(c.sites.isEmpty()&&c.warehouses.isEmpty()&&c.lives.isEmpty())throw new IOException(first(clean(d.optString("errmsg")),"没有找到影视站点、仓库或直播列表。"));
        return c;
    }
    static String apiUrl(Site site,String action,JSONObject args){
        Uri u=Uri.parse(site.url),b=u;Uri.Builder out=b.buildUpon().clearQuery();Map<String,String> q=new LinkedHashMap<>();
        switch(action){case "home":q.put(site.type==4?"filter":"ac",site.type==4?"true":"list");break;
            case "category":q.put("t",args.optString("id"));q.put("pg",args.optString("page","1"));break;
            case "search":q.put("wd",args.optString("keyword"));q.put("pg",args.optString("page","1"));break;
            case "detail":q.put("ids",args.optString("id"));break;
            case "play":q.put("play",args.optString("url"));q.put("flag",args.optString("flag"));break;}
        if(!"home".equals(action)&&!"play".equals(action))q.put("ac",site.type==0?"videolist":"detail");
        for(String n:u.getQueryParameterNames())if(!q.containsKey(n))for(String v:u.getQueryParameters(n))out.appendQueryParameter(n,v);
        for(Map.Entry<String,String> e:q.entrySet())out.appendQueryParameter(e.getKey(),e.getValue());return out.toString();
    }
    static ArrayList<Line> episodes(JSONObject vod){
        String[] flags=vod.optString("vod_play_from").split("\\$\\$\\$",-1), groups=vod.optString("vod_play_url").split("\\$\\$\\$",-1);
        ArrayList<Line> out=new ArrayList<>();for(int j=0;j<groups.length;j++){
            String flag=j<flags.length?flags[j]:"";Line line=new Line(first(flag,"线路 "+(j+1)),flag);
            for(String s:groups[j].split("#")){int d=s.indexOf('$');String v=d<0?s:s.substring(d+1);if(!v.trim().isEmpty())line.items.add(new Episode(d<0?"第 "+(line.items.size()+1)+" 集":first(s.substring(0,d),"播放"),v.trim()));}
            if(!line.items.isEmpty())out.add(line);
        }return out;
    }
    static ArrayList<Link> playlist(String text,String base)throws Exception{
        ArrayList<Link> out=new ArrayList<>();String group="直播",pending=null,pendingGroup="";
        for(String row:text.split("\\r?\\n")){
            if(out.size()>=5000)break;String s=row.trim();if(s.startsWith("\ufeff"))s=s.substring(1);if(s.isEmpty())continue;
            if(s.startsWith("#EXTINF:")){int i=s.indexOf(',');if(i<0)continue;Matcher m=LIVE_GROUP.matcher(s.substring(0,i));pending=first(s.substring(i+1).trim(),"未命名频道");pendingGroup=m.find()?m.group(1):group;}
            else if(!s.startsWith("#")){
                String name,target,g=group;if(pending!=null){name=pending;target=s;g=pendingGroup;pending=null;}else{int comma=s.indexOf(',');if(comma<0)continue;name=s.substring(0,comma).trim();target=s.substring(comma+1).trim();if(target.equals("#genre#")){group=name;continue;}}
                Media u=media(target,base);if(!u.url.isEmpty())out.add(new Link(name,u.url,new JSONObject().put("group",g).put("header",u.headers)));
            }
        }return out;
    }
    private static JSONObject rss(String s)throws Exception {
        if(s.toUpperCase(Locale.ROOT).contains("<!DOCTYPE"))throw new IOException("不支持含外部定义的 XML");
        XmlPullParser p=Xml.newPullParser();p.setInput(new StringReader(s));JSONArray cls=new JSONArray(),list=new JSONArray();JSONObject out=new JSONObject().put("class",cls).put("list",list),vod=null;StringBuilder play=null,flags=null;
        Map<String,String> fields=new HashMap<>();fields.put("id","vod_id");fields.put("name","vod_name");fields.put("pic","vod_pic");fields.put("note","vod_remarks");fields.put("des","vod_content");fields.put("dt","vod_remarks");
        int t=p.getEventType();while(t!=XmlPullParser.END_DOCUMENT){
            if(t==XmlPullParser.START_TAG){String n=p.getName();switch(n){case "list":out.put("page",p.getAttributeValue(null,"page"));out.put("pagecount",p.getAttributeValue(null,"pagecount"));break;
                case "video":vod=new JSONObject();play=new StringBuilder();flags=new StringBuilder();break;
                case "ty":String id=p.getAttributeValue(null,"id");cls.put(new JSONObject().put("type_id",id).put("type_name",p.nextText()));break;
                case "dd":if(vod!=null){String flag=first(p.getAttributeValue(null,"flag"),"默认线路");if(play.length()>0){play.append("$$$");flags.append("$$$");}flags.append(flag);play.append(p.nextText());}break;
                default:if(vod!=null&&fields.containsKey(n)){String k=fields.get(n),v=p.nextText();if(!vod.has(k)||n.equals("note"))vod.put(k,v);}break;
            }}else if(t==XmlPullParser.END_TAG&&"video".equals(p.getName())&&vod!=null){list.put(vod.put("vod_play_from",flags.toString()).put("vod_play_url",play.toString()));vod=null;}
            t=p.next();
        }return out;
    }
    static String encoded(String s)throws Exception{return URLEncoder.encode(s,"UTF-8").replace("+","%20");}
}
