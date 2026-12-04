package cn.localvideo.mobile;

import android.content.Context;
import android.os.Build;
import android.os.SystemClock;
import dalvik.system.DexClassLoader;
import org.json.*;
import java.io.*;
import java.lang.reflect.*;
import java.math.BigInteger;
import java.net.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static cn.localvideo.mobile.TvData.*;

/** Transport and Android Spider adapter. Plain HTTP/XML sites also work without the DEX host. */
final class TvEngine {
    private static final String BRIDGE_SHA="3b958db93ff226250990e5c33a1bdd6ea7c7e52caa74d8910d161abb74ae6cda";
    private static final String JS_SHA="5cce2f4fa593f1acaa50b613a1e35cba9ded90253258fcf6cb9aafd51047f395";
    private static final String PY_SHA="fb5f575f4db03fda8208f25708abb4ce0aca650afdf42033a31338d35383ca57";
    private static final AtomicInteger IDS=new AtomicInteger();
    private static Object bridge;
    private final Context app;
    private final TvCloudSessions cloudSessions;
    TvEngine(Context c){app=c.getApplicationContext();cloudSessions=new TvCloudSessions(app);}
    static final class Response {final String text,url; Response(String t,String u){text=t;url=u;}}
    private static Object call(Object host,String method,Class<?>[] types,Object...args)throws Exception{
        try{return host.getClass().getMethod(method,types).invoke(host,args);}catch(InvocationTargetException e){Throwable cause=e.getCause();throw new IOException(cause==null?e.getMessage():cause.getMessage(),cause);}
    }
    private Object host()throws Exception {
        if(Build.VERSION.SDK_INT<23)throw new IOException("这个功能需要 Android 6.0 或更新版本");
        synchronized(TvEngine.class){if(bridge!=null)return bridge;
            File dir=app.getDir("spider",0),lib=new File(dir,"bridge-"+BRIDGE_SHA.substring(0,16)+".jar");
            if(!lib.isFile()||!hash(lib).equals(BRIDGE_SHA)){
                File temp=File.createTempFile("bridge-",".jar",dir);
                try{
                    try(InputStream in=app.getAssets().open("tvbox-native/bridge.jar");FileOutputStream out=new FileOutputStream(temp)){
                        if(!temp.setReadOnly())throw new IOException("无法设置插件宿主文件为只读");byte[] buf=new byte[16384];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);
                    }
                    if(!hash(temp).equals(BRIDGE_SHA))throw new IOException("内置 TVBox 组件完整性校验失败");
                    if(lib.exists()&&!lib.delete()||!temp.renameTo(lib))throw new IOException("无法保存 TVBox 组件");
                }finally{if(temp.exists())temp.delete();}
            }
            Object obj=new DexClassLoader(lib.getAbsolutePath(),dir.getAbsolutePath(),null,app.getClassLoader()).loadClass("io.localvideo.tvbox.Bridge").newInstance();
            call(obj,"configure",new Class<?>[]{Context.class,String.class},app,dir.getAbsolutePath());
            call(obj,"configureJavascript",new Class<?>[]{String.class,String.class},"/android_asset/tvbox-js",JS_SHA);
            call(obj,"configurePython",new Class<?>[]{String.class,String.class},"/android_asset/tvbox-python",PY_SHA);bridge=obj;return obj;
        }
    }
    private static String hash(File file)throws Exception{MessageDigest md=MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(file)){byte[] b=new byte[16384];int n;while((n=in.read(b))!=-1)md.update(b,0,n);}return String.format(Locale.ROOT,"%064x",new BigInteger(1,md.digest()));}
    static String hash(String s)throws Exception{return String.format(Locale.ROOT,"%064x",new BigInteger(1,MessageDigest.getInstance("SHA-256").digest(s.getBytes("UTF-8"))));}
    private Object invoke(JSONObject payload,boolean request,long time)throws Exception{
        Object h=host();String id="tv-"+IDS.incrementAndGet();call(h,request?"enqueueRequest":"enqueue",new Class<?>[]{String.class,String.class},id,payload.toString());
        long until=SystemClock.elapsedRealtime()+time;while(SystemClock.elapsedRealtime()<until){
            String answer=(String)call(h,"poll",new Class<?>[]{String.class},id);
            if(!answer.isEmpty()){JSONObject result=new JSONObject(answer);if(result.optBoolean("ok"))return result.opt("body");throw new IOException(result.optString("error","TVBox 插件执行失败"));}
            Thread.sleep(120);
        }throw new IOException("站点等待超时，请重试或切换片源。");
    }
    JSONObject folder(String value,boolean restore)throws Exception {
        return obj(invoke(new JSONObject().put("action",restore?"localRestore":"localImport").put("args",new JSONObject().put(restore?"id":"uri",value)),true,45000));
    }
    static Response request(String address,JSONObject extra)throws Exception{return request(address,extra,12000,14000,Long.MAX_VALUE);}
    private static Response request(String address,JSONObject extra,int connectMs,int readMs,long deadline)throws Exception{
        String url=http(address,"");if(url.isEmpty())throw new IOException("只支持 HTTP 或 HTTPS 地址");
        JSONObject combined=merge(new JSONObject().put("User-Agent","okhttp/3.12.13"),extra);
        for(int jumps=0;jumps<6;jumps++){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            long remaining=deadline==Long.MAX_VALUE?Long.MAX_VALUE:deadline-TvPlayback.now();if(remaining<=0)throw new SocketTimeoutException("解析接口超时");
            HttpURLConnection h=(HttpURLConnection)new URL(url).openConnection();h.setConnectTimeout((int)Math.min(connectMs,remaining));h.setReadTimeout((int)Math.min(readMs,remaining));h.setInstanceFollowRedirects(false);
            for(Map.Entry<String,String> e:headers(combined).entrySet())h.setRequestProperty(e.getKey(),e.getValue());
            try{int code=h.getResponseCode();if(code>=300&&code<400){String n=http(h.getHeaderField("Location"),url);if(n.isEmpty())throw new IOException("接口重定向地址无效");URL a=new URL(url),b=new URL(n);if(!a.getAuthority().equalsIgnoreCase(b.getAuthority())||!a.getProtocol().equalsIgnoreCase(b.getProtocol())){ArrayList<String> remove=new ArrayList<>();Iterator<String> it=combined.keys();while(it.hasNext()){String key=it.next();if(key.equalsIgnoreCase("Authorization")||key.equalsIgnoreCase("Cookie"))remove.add(key);}for(String k:remove)combined.remove(k);}url=n;continue;}
                if(code<200||code>=300)throw new IOException("接口返回 HTTP "+code);
                String type=h.getContentType(),charset="UTF-8";if(type!=null){int i=type.toLowerCase(Locale.ROOT).indexOf("charset=");if(i>=0)charset=type.substring(i+8).split(";",2)[0].replace("\"","").trim();}
                try(InputStream in=h.getInputStream()){return new Response(read(in,charset,deadline),url);}
            }finally{h.disconnect();}
        }throw new IOException("接口重定向次数过多");
    }
    static String read(InputStream in,String charset)throws Exception{return read(in,charset,Long.MAX_VALUE);}
    private static String read(InputStream in,String charset,long deadline)throws Exception{
        if(in==null)throw new IOException("文件无法读取");
        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[16384];int n;
        while((n=in.read(b))!=-1){if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();if(TvPlayback.now()>=deadline)throw new SocketTimeoutException("解析接口超时");if(out.size()+n>8*1024*1024)throw new IOException("配置或接口数据超过 8 MB");out.write(b,0,n);}
        try{return out.toString(charset);}catch(UnsupportedEncodingException e){return out.toString("UTF-8");}
    }
    static JSONObject homePosterDetails(Site s,String ids)throws Exception{
        String url=apiUrl(s,"detail",new JSONObject().put("id",ids));
        return data(request(url,s.headers,3500,4500,TvPlayback.now()+5500).text);
    }
    JSONObject site(Site s,String action,JSONObject args,boolean pluginEnabled)throws Exception{
        String reason=s.unsupported();if(!reason.isEmpty())throw new IOException(reason);
        if(s.type!=3)return data(request(apiUrl(s,action,args),s.headers).text);
        if(!pluginEnabled)throw new IOException("请先在影视站点列表选择这个插件站点。");
        Object body=invoke(new JSONObject().put("site",s.value).put("action",action).put("args",args),false,s.url.matches("(?i).*\\.py(?:[?#].*)?")?240000:60000);
        JSONObject d=data(body);if("pending".equals(d.optString("hostAdmission")))throw new IOException("插件未能初始化，请尝试其他站点。");return d;
    }
    boolean supportsCloud(Site s){return Build.VERSION.SDK_INT>=23&&s!=null&&s.type==3&&s.url.startsWith("csp_")&&s.unsupported().isEmpty();}
    String cloudAction(Site s,String payload,boolean enabled)throws Exception{
        if(!enabled||!supportsCloud(s)||!TvCloudLogin.validAction(payload))throw new IOException("当前站点无法处理网盘授权");
        Object raw=invoke(new JSONObject().put("site",s.value).put("action","cloudAction").put("args",new JSONObject().put("payload",payload)),false,35000);
        String value=raw==null||raw==JSONObject.NULL?"":String.valueOf(raw);
        if(value.length()>TvCloudLogin.MAX_ACTION)throw new IOException("网盘授权响应格式不受支持");
        return value;
    }
    android.graphics.Bitmap cloudQr(String url,int size)throws Exception{return (android.graphics.Bitmap)call(host(),"cloudQr",new Class<?>[]{String.class,int.class},url,size);}
    void keepCloudSession(String locator,Site s,TvCloudLogin.Provider provider,TvCloudLogin.Session session)throws Exception{
        String scope=TvCloudLogin.sharedKey(s,provider);
        if(scope.isEmpty())throw new IOException("此站点未声明可复用的网盘授权方式");
        cloudSessions.saveShared(scope,TvCloudLogin.legacyKey(locator,s,provider),session);
    }
    void forgetCloud(String locator,Site s,TvCloudLogin.Provider provider)throws Exception{
        String scope=TvCloudLogin.sharedKey(s,provider),legacy=TvCloudLogin.legacyKey(locator,s,provider);
        if(scope.isEmpty())cloudSessions.remove(legacy);else cloudSessions.forgetShared(scope,legacy);
    }
    private void restoreCloud(String locator,Site s,TvCloudLogin.Provider provider,String scope)throws Exception{
        TvCloudLogin.Session saved=cloudSessions.readShared(scope,TvCloudLogin.legacyKey(locator,s,provider));
        if(saved==null)return;
        JSONObject restored=TvCloudLogin.object(cloudAction(s,new JSONObject().put("actionId",saved.restoreAction).put("token",saved.token).toString(),true));
        if(TvCloudLogin.expired(restored)){forgetCloud(locator,s,provider);throw new TvCloudLogin.AuthRequired(provider.label+"会话已失效，请重新登录。");}
        if(!restored.optBoolean("ok",false))throw new IOException("未能恢复网盘会话，请重试或重新登录。");
    }
    Media playback(String locator,Config c,Site s,Line line,Episode e,boolean pluginEnabled)throws Exception {
        TvCloudLogin.Provider provider=TvCloudLogin.Provider.parse(line.name+" "+line.flag);
        String scope=pluginEnabled&&supportsCloud(s)?TvCloudLogin.sharedKey(s,provider):"";
        boolean restore=!scope.isEmpty();
        if(restore)restoreCloud(locator,s,provider,scope);
        JSONObject arguments=new JSONObject().put("url",e.value).put("flag",line.flag).put("flags",c.flags);
        boolean playApi=s.type==3||s.type==4;
        JSONObject out=playApi?site(s,"play",arguments,pluginEnabled):new JSONObject().put("url",e.value);
        if(restore&&TvCloudLogin.expired(out)&&out.optString("url").isEmpty()){
            forgetCloud(locator,s,provider);throw new TvCloudLogin.AuthRequired(provider.label+"会话已失效，请重新登录。");
        }
        try{
            TvPlayback.Resolved result=TvPlayback.resolve(c,s,line,e,out,playApi,
                    (url,headers,deadline)->request(url,headers,2800,3000,deadline),
                    (url,headers)->TvWebSniffer.find(app,url,headers));
            return prepare(result.media,result.type);
        }catch(TvCloudLogin.AuthRequired auth){if(restore)forgetCloud(locator,s,provider);throw auth;}
    }
    Media prepare(Media m,String type)throws Exception {
        boolean plugin=m.url.startsWith("http://127.0.0.1:9978/proxy"),hls=m.url.matches("(?i).*\\.m3u8(?:[?#].*)?")||type.matches("(?i).*hls.*|.*m3u8.*");
        if(plugin||Build.VERSION.SDK_INT>=23&&hls&&m.headers.length()>0){
            Object h=host();String proxied=(String)call(h,"playbackUrl",new Class<?>[]{String.class,String.class},m.url,m.headers.toString());return new Media(proxied,new JSONObject());
        }return m;
    }
    ArrayList<Link> channels(Link link)throws Exception{return channels(link,Long.MAX_VALUE);}
    ArrayList<Link> channels(Link link,long deadline)throws Exception{return channels(link,deadline,new HashSet<>(),0);}
    private ArrayList<Link> channels(Link link,long deadline,Set<String> visited,int depth)throws Exception{
        ArrayList<Link> results=new ArrayList<>();JSONArray entries=arr(link.raw.opt("channels"));
        for(int i=0;i<entries.length();i++){JSONObject o=obj(entries.opt(i));JSONArray urls=o.optJSONArray("urls");String n=first(o.optString("name"),"频道 "+(i+1));
            for(int j=0;j<(urls==null?1:urls.length());j++){Media m=media(urls==null?o.optString("url"):urls.optString(j),link.url);if(!m.url.isEmpty())results.add(new Link(n+(j==0?"":" · 线路 "+(j+1)),m.url,new JSONObject().put("group",first(o.optString("group"),"直播")).put("header",merge(headerObject(link.raw),headerObject(o),m.headers))));}}
        String inline=link.raw.optString("playlist");
        if(!inline.isEmpty()||!link.url.isEmpty()&&visited.add(link.url)){
            Response r;
            try{r=!inline.isEmpty()?new Response(inline,link.url):request(link.url,headerObject(link.raw),4500,5200,deadline);}
            catch(Exception e){if(results.isEmpty()||Thread.currentThread().isInterrupted())throw e;return results;}
            for(Link channel:playlist(r.text,r.url))results.add(new Link(channel.name,channel.url,channel.raw.put("header",merge(headerObject(link.raw),headerObject(channel.raw)))));
            if(results.isEmpty()&&depth<2&&r.text.replaceFirst("^\\ufeff", "").trim().startsWith("{")){
                Config nested=config(r.text,r.url);int attempted=0;
                for(Link child:nested.lives){
                    if(attempted++>=8||TvPlayback.now()>=deadline||results.size()>=5000)break;
                    try{results.addAll(channels(child,deadline,visited,depth+1));}catch(Exception e){if(Thread.currentThread().isInterrupted())throw e;}
                }
            }
        }return results;
    }
}
