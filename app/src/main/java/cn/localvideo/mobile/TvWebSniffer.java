package cn.localvideo.mobile;

import android.annotation.TargetApi;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.webkit.*;
import org.json.JSONObject;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import static cn.localvideo.mobile.TvData.*;

/** A short-lived WebView for observing clear video requests, not a browser or DRM player. */
@TargetApi(21)
final class TvWebSniffer {
    private static final int TIMEOUT_SECONDS=12;
    static Media find(Context context,String url,JSONObject headers)throws Exception {
        if(Build.VERSION.SDK_INT<21)throw new IOException("这条线路需要网页嗅探（Android 5.0 起），请换一条线路。");
        Session session=new Session(context,url,headers);
        session.ui.post(session::open);
        try{
            if(!session.done.await(TIMEOUT_SECONDS,TimeUnit.SECONDS))throw new IOException("没有在网页中找到可直接播放的视频，请切换线路。");
            if(session.result==null)throw new IOException(session.error);
            return session.result;
        }finally{session.closed.set(true);session.ui.post(session::dispose);}
    }
    private static final class Session {
        final Context context;final String page;final JSONObject headers;
        final Handler ui=new Handler(Looper.getMainLooper());final CountDownLatch done=new CountDownLatch(1);
        final AtomicBoolean closed=new AtomicBoolean();
        final AtomicBoolean complete=new AtomicBoolean();
        WebView view;volatile Media result;volatile String error;
        Session(Context c,String page,JSONObject headers){context=c;this.page=page;this.headers=headers;}
        void finish(Media media,String problem){
            if(!closed.get()&&complete.compareAndSet(false,true)){result=media;error=problem;done.countDown();}
        }
        void open(){
            if(closed.get())return;
            try{
                view=new WebView(context);
                WebSettings cfg=view.getSettings();cfg.setJavaScriptEnabled(true);
                cfg.setAllowFileAccess(false);cfg.setAllowContentAccess(false);
                cfg.setAllowFileAccessFromFileURLs(false);cfg.setAllowUniversalAccessFromFileURLs(false);
                cfg.setJavaScriptCanOpenWindowsAutomatically(false);cfg.setSupportMultipleWindows(false);
                cfg.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
                cfg.setMediaPlaybackRequiresUserGesture(false);
                CookieManager.getInstance().setAcceptThirdPartyCookies(view,false);
                if(headers.has("User-Agent"))cfg.setUserAgentString(headers.optString("User-Agent"));
                view.setWebChromeClient(new WebChromeClient(){@Override public void onPermissionRequest(PermissionRequest request){request.deny();}});
                view.setWebViewClient(new WebViewClient(){
                    @Override public boolean shouldOverrideUrlLoading(WebView web,String address){return http(address,"").isEmpty();}
                    @Override public void onPageStarted(WebView web,String address,Bitmap icon){
                        if(http(address,"").isEmpty()){web.stopLoading();finish(null,"网页地址无效，请切换播放线路。");}
                    }
                    @Override public WebResourceResponse shouldInterceptRequest(WebView web,WebResourceRequest request){
                        if(closed.get()||complete.get()||request.isForMainFrame()||!"GET".equalsIgnoreCase(request.getMethod()))return null;
                        String url=http(request.getUrl().toString(),"");if(!TvPlayback.webVideo(url))return null;
                        HashMap<String,String> replay=new HashMap<>();
                        replay.put("User-Agent",headers.optString("User-Agent"));
                        for(String key:request.getRequestHeaders().keySet()){
                            if(key.equalsIgnoreCase("Authorization")||key.equalsIgnoreCase("Cookie"))return null;
                            if(key.equalsIgnoreCase("User-Agent"))replay.remove("User-Agent");
                            replay.put(key,request.getRequestHeaders().get(key));
                        }
                        finish(new Media(url,TvPlayback.webHeaders(replay)),null);
                        return new WebResourceResponse("text/plain","UTF-8",new ByteArrayInputStream(new byte[0]));
                    }
                });
                HashMap<String,String> nav=new HashMap<>();if(headers.has("Referer"))nav.put("Referer",headers.optString("Referer"));
                if(!closed.get())view.loadUrl(page,nav);
            }catch(RuntimeException|LinkageError e){finish(null,"此设备的 WebView 无法进行网页嗅探，请切换线路。");}
        }
        void dispose(){if(view!=null){view.stopLoading();view.destroy();view=null;}}
    }
}
