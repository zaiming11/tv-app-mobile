package cn.localvideo.mobile;

import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.*;
import android.net.Uri;
import android.os.Build;
import org.json.*;
import java.io.*;
import java.net.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.FutureTask;
import java.util.regex.*;

/** Mobile releases use their own package, manifest entry and download channels. */
final class TvUpdates {
    private static final String NETLIFY="https://livingroom-cinema-mobile.netlify.app/updates/";
    private static final String GITHUB="https://github.com/zaiming11/tv-app-mobile/releases/";
    private static final String AUTO_MIRROR="https://gh-proxy.com/";
    static final Pattern VERSION=Pattern.compile("^v?(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)(?:-([0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*))?(?:\\+[0-9A-Za-z.-]+)?$");
    static final String APK_TYPE="application/vnd.android.package-archive";
    private static final String INSTALL_PREFIX="LivingRoomCinema-Mobile-";
    private static final Pattern INSTALL_NAME=Pattern.compile(INSTALL_PREFIX+"([0-9A-Za-z.+-]{1,120})-[a-f0-9]{64}\\.apk");
    private final Context ctx;private final SharedPreferences prefs;
    TvUpdates(Context c){ctx=c.getApplicationContext();prefs=ctx.getSharedPreferences("tv_update",0);}
    enum Channel {
        GITHUB_RELEASES("GitHub",GITHUB+"latest/download/version.json"),
        NETLIFY_SITE("Netlify",NETLIFY+"version.json");
        final String label,manifestUrl;
        Channel(String label,String manifestUrl){this.label=label;this.manifestUrl=manifestUrl;}
    }
    static final class Release {
        final JSONObject spec;final String version,url,sha,file;final long size;final int code;final Channel channel;
        Release(JSONObject r,String url,Channel channel){spec=r;this.url=url;this.channel=channel;version=r.optString("version");file=r.optString("file");sha=r.optString("sha256").toLowerCase(Locale.ROOT);size=r.optLong("size");code=r.optInt("versionCode");}
    }
    private static final class ChannelResult {
        final Channel channel;final Release release;final boolean failed;
        ChannelResult(Channel channel,Release release,boolean failed){this.channel=channel;this.release=release;this.failed=failed;}
        String summary(){return channel.label+"："+(failed?"检查失败":release==null?"无可用更新":"有新版 "+release.version);}
    }
    static final class CheckResult {
        private final ChannelResult github,netlify;
        final Release selected;
        private CheckResult(ChannelResult github,ChannelResult netlify,boolean preferGithub)throws Exception{
            this.github=github;this.netlify=netlify;
            Release gh=github.release,nl=netlify.release;
            if(gh==null||nl==null){selected=gh!=null?gh:nl;return;}
            int order=compare(gh.version,nl.version);
            if(order==0)order=Integer.compare(gh.code,nl.code);
            selected=(order>0||(order==0&&preferGithub))?gh:nl;
        }
        boolean failed(Channel channel){return (channel==Channel.GITHUB_RELEASES?github:netlify).failed;}
        String summary(){return github.summary()+"\n"+netlify.summary();}
    }
    interface Progress {void update(long bytes,long total);}
    PackageInfo installed()throws Exception{return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(),PackageManager.GET_SIGNATURES);}
    boolean automatic(){return prefs.getBoolean("auto",true);}void automatic(boolean v){prefs.edit().putBoolean("auto",v).apply();}
    static final long REMINDER_DELAY_MS=24*60*60*1000L;
    boolean ignored(Release r){return prefs.getInt("ignoredUpdateCode",0)==r.code;}
    void ignore(Release r){prefs.edit().putInt("ignoredUpdateCode",r.code).apply();}
    long reminderDelay(Release r){
        if(prefs.getInt("remindUpdateCode",0)!=r.code)return 0;
        long remaining=prefs.getLong("remindUpdateAt",0)-System.currentTimeMillis();
        return remaining>0&&remaining<=REMINDER_DELAY_MS?remaining:0;
    }
    void remindLater(Release r){prefs.edit().putInt("remindUpdateCode",r.code).putLong("remindUpdateAt",System.currentTimeMillis()+REMINDER_DELAY_MS).apply();}
    boolean github(){return prefs.getBoolean("github",false);}void github(boolean v){prefs.edit().putBoolean("github",v).apply();}
    String mode(){return prefs.getString("mode","auto");}String mirror(){return prefs.getString("mirror","");}
    void network(String mode,String prefix)throws Exception{
        if("custom".equals(mode)){URL u=new URL(prefix);if(!secure(u)||u.getQuery()!=null||u.getRef()!=null||u.getPath().contains("https:"))throw new IOException("镜像须为 HTTPS 前缀，不含账号、参数或锚点。");prefix=u.toString().replaceAll("/+$","")+"/";}
        prefs.edit().putString("mode",mode).putString("mirror",prefix).apply();
    }
    private static boolean secure(URL u){return "https".equals(u.getProtocol())&&u.getUserInfo()==null&&!u.getHost().isEmpty();}
    private List<String> routes(String url){String mode=mode();return url.startsWith(GITHUB)&&!"direct".equals(mode)?Arrays.asList(("custom".equals(mode)?mirror():AUTO_MIRROR)+url,url):Collections.singletonList(url);}
    private static HttpURLConnection connect(String url)throws Exception{
        URL u=new URL(url);for(int hop=0;hop<6;hop++){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();if(!secure(u))throw new IOException("更新只允许 HTTPS");
            HttpURLConnection h=(HttpURLConnection)u.openConnection();h.setConnectTimeout(12000);h.setReadTimeout(18000);h.setInstanceFollowRedirects(false);h.setRequestProperty("User-Agent","LocalVideo-Updater/1");h.setRequestProperty("Cache-Control","no-cache");h.setRequestProperty("Accept-Encoding","identity");
            try{int code=h.getResponseCode();if(code>=300&&code<400){String redirect=h.getHeaderField("Location");if(redirect==null)throw new IOException("更新重定向地址缺失");u=new URL(u,redirect);h.disconnect();continue;}
                if(code<200||code>=300)throw new IOException("更新服务器返回 HTTP "+code);return h;
            }catch(Exception e){h.disconnect();throw e;}}
        throw new IOException("更新重定向次数过多");
    }
    CheckResult check()throws Exception{
        PackageInfo info=installed();boolean preferGithub=github();
        FutureTask<ChannelResult> netlify=new FutureTask<>(()->checkChannel(Channel.NETLIFY_SITE,info));
        new Thread(netlify,"update-netlify").start();
        try{
            ChannelResult github=checkChannel(Channel.GITHUB_RELEASES,info);
            return new CheckResult(github,netlify.get(),preferGithub);
        }finally{netlify.cancel(true);}
    }
    private ChannelResult checkChannel(Channel channel,PackageInfo info)throws Exception{
        String url=channel.manifestUrl;
        // Check the official GitHub manifest first; mirrors are only a fallback for a failed request.
        List<String> targets=new ArrayList<>(routes(url));
        if(targets.size()>1)Collections.reverse(targets);
        for(String target:targets)try{
            HttpURLConnection h=connect(target);try(InputStream in=h.getInputStream();ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
                byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){if(bytes.size()+n>1024*1024)throw new IOException("版本文件过大");if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();bytes.write(buf,0,n);}
                Release candidate=decode(bytes.toString("UTF-8"),info.packageName,info.versionName,info.versionCode,channel);
                return new ChannelResult(channel,candidate,false);
            }finally{h.disconnect();}
        }catch(Exception e){if(Thread.currentThread().isInterrupted())throw e;}
        return new ChannelResult(channel,null,true);
    }
    static Release decode(String value,String packageName,String current,int code,Channel channel)throws Exception{
        JSONObject m=new JSONObject(value.replaceFirst("^\ufeff",""));JSONObject platforms=m.optJSONObject("platforms");if(m.optInt("schemaVersion")!=1||platforms==null)throw new IOException("版本文件格式不正确");
        JSONObject r=platforms.optJSONObject("androidMobile");if(r==null)return null;
        if(!packageName.equals(r.optString("packageName")))throw new IOException("手机版更新的应用包名不一致");
        String f=r.optString("file"),sha=r.optString("sha256");long size=r.optLong("size");int releaseCode=r.optInt("versionCode");
        if(!"LivingRoomCinema-Mobile.apk".equals(f)||!sha.matches("[A-Fa-f0-9]{64}")||size<=0||size>2147483647L||releaseCode<=0)throw new IOException("手机版更新缺少 APK 文件、大小、SHA-256 或版本号");
        String target=r.optString("downloadUrl",NETLIFY+f);URL u=new URL(target);String[] gh=u.getPath().split("/",-1);
        if(!secure(u)||u.getQuery()!=null||u.getRef()!=null||u.getPort()!=-1&&u.getPort()!=443||!(target.equals(NETLIFY+f)||target.startsWith(GITHUB+"download/")&&gh.length==7&&gh[5].matches("[A-Za-z0-9][A-Za-z0-9._-]*")&&gh[6].equals(f)))throw new IOException("更新包必须属于受支持的 Netlify 或 GitHub Releases 渠道");
        int cmp=compare(r.optString("version"),current);return cmp>0&&releaseCode>code?new Release(r,target,channel):null;
    }
    static int compare(String a,String b)throws Exception{
        Matcher l=VERSION.matcher(a),r=VERSION.matcher(b);if(a.length()>120||b.length()>120||!l.matches()||!r.matches())throw new IOException("版本号格式不正确");
        for(int i=1;i<=3;i++){int d=num(l.group(i),r.group(i));if(d!=0)return d;}
        String x=l.group(4),y=r.group(4);if(x==null||y==null)return x==y?0:x==null?1:-1;
        String[] xa=x.split("\\."),ya=y.split("\\.");for(int i=0;i<Math.min(xa.length,ya.length);i++){String e=xa[i],f=ya[i];boolean en=e.matches("[0-9]+"),fn=f.matches("[0-9]+");int cmp=en&&fn?num(e,f):en!=fn?en?-1:1:e.compareTo(f);if(cmp!=0)return cmp;}return xa.length-ya.length;
    }
    private static int num(String a,String b){return a.length()!=b.length()?a.length()-b.length():a.compareTo(b);}
    static File updateDirectory(Context c){return new File(c.getFilesDir(),"updates");}
    static String displayName(String storedName){
        Matcher match=INSTALL_NAME.matcher(storedName);
        return match.matches()&&VERSION.matcher(match.group(1)).matches()?INSTALL_PREFIX+match.group(1)+".apk":null;
    }
    private File ready(Release r)throws IOException{
        // Give the installer a distinct URI for each version and exact set of bytes.
        String name=INSTALL_PREFIX+r.version+"-"+r.sha+".apk";
        if(displayName(name)==null)throw new IOException("更新包文件名不正确");
        return new File(updateDirectory(ctx),name);
    }
    private static void discardOlderPackages(File dir,File keep){
        File[] files=dir.listFiles();if(files==null)return;
        for(File file:files){String name=file.getName();
            if(!file.equals(keep)&&file.isFile()&&(name.equals("ready.apk")||displayName(name)!=null))file.delete();
        }
    }
    void verify(File f,Release r)throws Exception{
        if(!f.isFile()||f.length()!=r.size||!sha(f).equals(r.sha))throw new IOException("APK 大小或 SHA-256 不符合清单，已阻止安装");
        PackageInfo cur=installed(),candidate=ctx.getPackageManager().getPackageArchiveInfo(f.getAbsolutePath(),PackageManager.GET_SIGNATURES);
        if(candidate==null||!cur.packageName.equals(candidate.packageName)||!r.version.equals(candidate.versionName)||candidate.versionCode!=r.code||r.code<=cur.versionCode)throw new IOException("APK 包名或版本不一致，已阻止安装");
        if(candidate.signatures==null||cur.signatures==null||!new HashSet<>(Arrays.asList(candidate.signatures)).equals(new HashSet<>(Arrays.asList(cur.signatures))))throw new IOException("APK 签名与当前手机版不同，已阻止安装");
    }
    private static String sha(File f)throws Exception{MessageDigest md=MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(f)){byte[] b=new byte[32768];int n;while((n=in.read(b))!=-1){if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();md.update(b,0,n);}}return String.format(Locale.ROOT,"%064x",new java.math.BigInteger(1,md.digest()));}
    synchronized void download(Release r,Progress progress)throws Exception{
        File f=ready(r);File dir=f.getParentFile();if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("更新缓存不可用");File tmp=new File(dir,"download.part");Exception last=null;
        for(String route:routes(r.url)){try{
            HttpURLConnection h=connect(route);try(InputStream in=h.getInputStream();OutputStream out=new FileOutputStream(tmp)){
                byte[] b=new byte[32768];int n;long bytes=0,reported=0;while((n=in.read(b))!=-1){if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();bytes+=n;if(bytes>r.size)throw new IOException("安装包大于清单标记的大小");out.write(b,0,n);if(bytes-reported>=256*1024){reported=bytes;progress.update(bytes,r.size);}}
            }finally{h.disconnect();}
            // PackageManager expects the .apk suffix when verifying an archive.
            File verified=new File(dir,"check.apk");if(verified.exists()&&!verified.delete()||!tmp.renameTo(verified))throw new IOException("无法保存更新包");
            try{verify(verified,r);if(!verified.renameTo(f))throw new IOException("无法保存更新包");}finally{if(verified.exists())verified.delete();}
            discardOlderPackages(dir,f);
            return;
        }catch(Exception e){last=e;if(Thread.currentThread().isInterrupted())throw e;}finally{if(tmp.exists())tmp.delete();}}
        throw last==null?new IOException("下载失败"):last;
    }
    synchronized Intent installer(Release r)throws Exception{
        File f=ready(r);verify(f,r);
        Uri uri=new Uri.Builder().scheme("content").authority(ctx.getPackageName()+".update").appendPath(f.getName()).build();
        Intent intent=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,APK_TYPE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.setClipData(ClipData.newRawUri(displayName(f.getName()),uri));
        return intent;
    }
}
