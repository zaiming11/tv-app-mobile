package cn.localvideo.mobile;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.Network;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import androidx.media3.common.*;
import androidx.media3.database.StandaloneDatabaseProvider;
import androidx.media3.datasource.*;
import androidx.media3.datasource.cache.*;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.offline.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

/** Opt-in, foreground-only episode downloads. Completed entries are read without upstream access. */
@androidx.media3.common.util.UnstableApi
final class EpisodeCache {
    private static final long LIMIT=3L*1024*1024*1024, RESERVE=256L*1024*1024;
    private static final String ALLOW_MOBILE_DATA="episodeCacheAllowMobileData";
    private static EpisodeCache instance;
    private final Context app;
    private final File directory;
    private final StandaloneDatabaseProvider database;
    private final DefaultDownloadIndex index;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private SimpleCache cache;
    private Task current;
    private boolean cleaned;

    static synchronized EpisodeCache get(Context context){if(instance==null)instance=new EpisodeCache(context.getApplicationContext());return instance;}
    private EpisodeCache(Context app){this.app=app;directory=new File(app.getFilesDir(),"episode-media");database=new StandaloneDatabaseProvider(app);index=new DefaultDownloadIndex(database,"episodes");}
    private synchronized SimpleCache disk(){if(cache==null)cache=new SimpleCache(directory,new NoOpCacheEvictor(),database);return cache;}
    private static String prefix(String key){return key+"/";}
    static boolean validKey(String key){return key!=null&&key.matches("[a-f0-9]{64}");}
    static boolean remote(Uri uri){return "http".equalsIgnoreCase(uri.getScheme())||"https".equalsIgnoreCase(uri.getScheme());}
    private NetworkCapabilities network(){
        ConnectivityManager manager=(ConnectivityManager)app.getSystemService(Context.CONNECTIVITY_SERVICE);
        Network active=manager.getActiveNetwork();return active==null?null:manager.getNetworkCapabilities(active);
    }
    boolean connected(){NetworkCapabilities n=network();return n!=null&&n.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);}
    static boolean allowsMobileData(Context context){return context.getSharedPreferences(TvBoxActivity.TV_PREFS,Context.MODE_PRIVATE).getBoolean(ALLOW_MOBILE_DATA,false);}
    static void setAllowsMobileData(Context context,boolean enabled){context.getSharedPreferences(TvBoxActivity.TV_PREFS,Context.MODE_PRIVATE).edit().putBoolean(ALLOW_MOBILE_DATA,enabled).apply();}
    private boolean allowsDownload(boolean mobileData){
        NetworkCapabilities n=network();
        if(n==null||!n.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))return false;
        return n.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)&&(mobileData||n.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))
            ||mobileData&&n.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR);
    }
    DownloadRequest completed(String key){
        if(!validKey(key)||!directory.isDirectory())return null;
        try{Download d=index.getDownload(key);return d!=null&&d.state==Download.STATE_COMPLETED?d.request:null;}
        catch(IOException e){return null;} // A missing/unreadable index must not block streaming.
    }
    TvData.Media offlineMedia(String key){DownloadRequest request=completed(key);return request==null?null:new TvData.Media(request.uri.toString(),new org.json.JSONObject());}
    private static DefaultHttpDataSource.Factory http(Map<String,String> headers){
        DefaultHttpDataSource.Factory factory=new DefaultHttpDataSource.Factory().setConnectTimeoutMs(12000).setReadTimeoutMs(16000);
        if(headers!=null)factory.setDefaultRequestProperties(headers);return factory;
    }
    private CacheDataSource.Factory data(String key){return new CacheDataSource.Factory().setCache(disk()).setCacheKeyFactory(spec->prefix(key)+CacheKeyFactory.DEFAULT.buildCacheKey(spec));}
    DataSource.Factory streaming(String key,Map<String,String> headers,boolean offline){
        if(!validKey(key))return http(headers);
        CacheDataSource.Factory factory=data(key).setCacheWriteDataSinkFactory(null);
        if(!offline)factory.setUpstreamDataSourceFactory(http(headers)).setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR);
        return factory;
    }
    void remove(String key,Runnable finished){worker.execute(()->{
        String error=null;try{index.removeDownload(key);removeSpans(key);}catch(IOException|RuntimeException e){error="无法删除缓存，请重试。";}
        String message=error;main.post(()->{if(message!=null)android.widget.Toast.makeText(app,message,android.widget.Toast.LENGTH_SHORT).show();finished.run();});
    });}
    private void removeSpans(String key){for(String resource:disk().getKeys())if(resource.startsWith(prefix(key)))disk().removeResource(resource);}
    private void tidy()throws IOException{
        if(cleaned)return;
        Set<String> entries=new HashSet<>();try(DownloadCursor cursor=index.getDownloads(Download.STATE_COMPLETED)){
            while(cursor.moveToNext())entries.add(cursor.getDownload().request.id);
        }
        for(String resource:disk().getKeys()){
            int split=resource.indexOf('/');if(split<0||!entries.contains(resource.substring(0,split)))disk().removeResource(resource);
        }
        cleaned=true;
    }
    interface Listener {void progress(long bytes,float percent);void finished(boolean success,String message);}
    Task start(String key,Uri uri,Map<String,String> headers,Listener listener)throws IOException{
        if(!validKey(key)||!remote(uri))throw new IOException("此地址不支持整集缓存。");
        boolean mobileData=allowsMobileData(app);
        if(!allowsDownload(mobileData))throw new IOException(mobileData?"请连接 Wi‑Fi 或开启移动数据后再缓存。":"默认仅用非计费 Wi‑Fi。可在「更多 → 缓存设置」允许移动数据。");
        if(current!=null)throw new IOException("上一次缓存还在结束，请稍后重试。");
        Task task=new Task(key,listener,mobileData);current=task;
        worker.execute(()->run(task,uri,headers));return task;
    }
    private void run(Task task,Uri uri,Map<String,String> headers){
        boolean done=false;String problem=null;
        try{
            tidy();removeSpans(task.key);task.check();
            long budget=Math.min(LIMIT-disk().getCacheSpace(),app.getFilesDir().getUsableSpace()-RESERVE);
            if(budget<=0)throw new CacheFailure("存储空间不足，请先删除不需要的缓存。");
            DataSource.Factory upstream=task.guard(http(headers),budget);
            MediaItem item=new MediaItem.Builder().setUri(uri).build();
            DownloadRequest request=prepare(task,item,upstream);
            task.check();
            CacheDataSource.Factory sink=data(task.key).setUpstreamDataSourceFactory(upstream);
            task.downloader=new DefaultDownloaderFactory(sink,Runnable::run).createDownloader(request);
            task.downloader.download((length,downloaded,percent)->task.report(downloaded,percent));
            task.check(); // Ensure committed spans exist before publishing the entry.
            if(disk().getKeys().stream().noneMatch(k->k.startsWith(prefix(task.key))))throw new IOException("empty cache");
            long now=System.currentTimeMillis();
            index.putDownload(new Download(request,Download.STATE_COMPLETED,now,now,C.LENGTH_UNSET,0,Download.FAILURE_REASON_NONE));
            done=true;
        }catch(InterruptedException e){Thread.currentThread().interrupt();}
        catch(Exception e){
            Throwable reason=e;while(reason.getCause()!=null&&!(reason instanceof CacheFailure))reason=reason.getCause();
            problem=reason instanceof CacheFailure?reason.getMessage():"未能缓存整集。片源可能不支持离线保存，或连接已中断。";
        }finally{
            if(!done)try{removeSpans(task.key);}catch(RuntimeException ignored){} // Leftovers are discarded next time the cache opens.
            boolean success=done;String message=problem;main.post(()->{
                if(current==task)current=null;
                task.listener.finished(success,success?"本集已缓存，可离线观看。":task.cancelled?null:message);
            });
        }
    }
    private DownloadRequest prepare(Task task,MediaItem item,DataSource.Factory upstream)throws Exception{
        CompletableFuture<DownloadRequest> result=new CompletableFuture<>();
        main.post(()->{
            if(task.cancelled){result.cancel(false);return;}
            try{
                DownloadHelper helper=new DownloadHelper.Factory().setDataSourceFactory(upstream).setRenderersFactory(new DefaultRenderersFactory(app))
                    .setTrackSelectionParameters(new TrackSelectionParameters.Builder(app).setMaxVideoSize(1920,1080).build()).create(item);
                task.helper=helper;
                helper.prepare(new DownloadHelper.Callback(){
                    @Override public void onPrepared(DownloadHelper h,boolean tracksInfoAvailable){try{result.complete(h.getDownloadRequest(task.key,null));}catch(RuntimeException e){result.completeExceptionally(e);}}
                    @Override public void onPrepareError(DownloadHelper h,IOException error){result.completeExceptionally(error);}
                });
            }catch(RuntimeException e){result.completeExceptionally(e);}
        });
        try{
            for(int i=0;i<30;i++){
                task.check();try{return result.get(1,TimeUnit.SECONDS);}catch(TimeoutException ignored){}
            }
            throw new CacheFailure("读取片源超时，请重试。");
        }finally{main.post(()->{if(task.helper!=null){task.helper.release();task.helper=null;}});}
    }
    private static final class CacheFailure extends IOException {CacheFailure(String message){super(message);}}
    final class Task {
        final String key;final Listener listener;
        volatile boolean cancelled;volatile Downloader downloader;
        DownloadHelper helper;
        private long lastReport;
        private final boolean mobileData;
        Task(String key,Listener listener,boolean mobileData){this.key=key;this.listener=listener;this.mobileData=mobileData;}
        void cancel(){cancelled=true;Downloader active=downloader;if(active!=null)active.cancel();}
        private void checkNetwork()throws IOException{
            if(!allowsDownload(mobileData))throw new CacheFailure(mobileData?"网络已断开，缓存已停止。":"非计费 Wi‑Fi 已断开，缓存已停止。");
        }
        private void check()throws IOException,InterruptedException{if(cancelled)throw new InterruptedException();checkNetwork();}
        void report(long bytes,float percent){long now=SystemClock.elapsedRealtime();if(now-lastReport<550&&percent<100)return;lastReport=now;main.post(()->{if(!cancelled)listener.progress(bytes,percent);});}
        DataSource.Factory guard(DataSource.Factory base,long limit){
            AtomicLong received=new AtomicLong();
            return ()->new DataSource(){
                private final DataSource delegate=base.createDataSource();
                private long checked;
                private void verify(boolean opening)throws IOException{
                    if(cancelled)throw new InterruptedIOException();long now=SystemClock.elapsedRealtime();
                    if(opening||now-checked>=600){checkNetwork();checked=now;}
                }
                @Override public void addTransferListener(TransferListener l){delegate.addTransferListener(l);}
                @Override public long open(DataSpec spec)throws IOException{verify(true);return delegate.open(spec);}
                @Override public int read(byte[] target,int offset,int count)throws IOException{
                    verify(false);int bytes=delegate.read(target,offset,count);
                    if(bytes>0&&received.addAndGet(bytes)>limit)throw new CacheFailure("缓存已达到空间上限，请删除其他缓存后重试。");return bytes;
                }
                @Override public Uri getUri(){return delegate.getUri();}
                @Override public Map<String,List<String>> getResponseHeaders(){return delegate.getResponseHeaders();}
                @Override public void close()throws IOException{delegate.close();}
            };
        }
    }
}
