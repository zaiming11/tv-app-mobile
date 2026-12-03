package cn.localvideo.mobile;

import android.content.Context;
import android.graphics.*;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;
import java.io.*;
import java.net.*;
import java.util.Map;
import java.util.concurrent.*;

/** Small, bounded in-memory poster cache; no storage permission or image framework dependency. */
final class TvArtwork {
    private static final Handler UI=new Handler(Looper.getMainLooper());
    private static final ExecutorService IO=Executors.newFixedThreadPool(3,r->{Thread t=new Thread(r,"tv-poster");t.setDaemon(true);return t;});
    private static final LruCache<String,Bitmap> CACHE=new LruCache<String,Bitmap>(8*1024*1024){protected int sizeOf(String key,Bitmap value){return value.getByteCount();}};
    static void load(ImageView image,TvData.Media art){
        if(art==null)return;String key=art.url+"\n"+art.headers;Bitmap cached=CACHE.get(key);if(cached!=null){image.setImageBitmap(cached);return;}
        java.lang.ref.WeakReference<ImageView> ref=new java.lang.ref.WeakReference<>(image);
        IO.execute(()->{try{
            ImageView before=ref.get();if(before==null||!before.isAttachedToWindow())return;
            Bitmap b=art.url.startsWith("content:")||art.url.startsWith("file:")?thumbnail(before.getContext().getApplicationContext(),art.url):fetch(art);if(b==null)return;CACHE.put(key,b);UI.post(()->{ImageView iv=ref.get();if(iv!=null&&iv.isAttachedToWindow())iv.setImageBitmap(b);});
        }catch(Exception ignored){}});
    }
    private static Bitmap thumbnail(Context context,String uri){
        MediaMetadataRetriever retriever=new MediaMetadataRetriever();
        try{
            retriever.setDataSource(context,Uri.parse(uri));
            int width=dimension(retriever,MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH),height=dimension(retriever,MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
            int largest=Math.max(width,height);if(width<=0||height<=0)return null;
            double scale=Math.min(1.0,320.0/largest);
            int w=Math.max(1,(int)(width*scale)),h=Math.max(1,(int)(height*scale));
            if(Build.VERSION.SDK_INT>=27)return retriever.getScaledFrameAtTime(-1,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,w,h);
            if((long)width*height>1920L*1080)return null; // Legacy decoders extract a full frame first.
            Bitmap frame=retriever.getFrameAtTime();if(frame==null)return null;
            double factor=Math.min(1.0,320.0/Math.max(frame.getWidth(),frame.getHeight()));if(factor==1)return frame;
            Bitmap small=Bitmap.createScaledBitmap(frame,Math.max(1,(int)(frame.getWidth()*factor)),Math.max(1,(int)(frame.getHeight()*factor)),true);
            if(small!=frame)frame.recycle();return small;
        }finally{try{retriever.release();}catch(Exception ignored){}}
    }
    private static int dimension(MediaMetadataRetriever retriever,int key){
        try{return Integer.parseInt(retriever.extractMetadata(key));}catch(NumberFormatException ignored){return 0;}
    }
    private static Bitmap fetch(TvData.Media art)throws Exception{
        URL url=new URL(art.url);HttpURLConnection h=(HttpURLConnection)url.openConnection();h.setConnectTimeout(5500);h.setReadTimeout(7000);h.setInstanceFollowRedirects(false);
        for(Map.Entry<String,String> e:TvData.headers(art.headers).entrySet())h.setRequestProperty(e.getKey(),e.getValue());
        try{if(h.getResponseCode()!=200||h.getContentLength()>2*1024*1024)return null;
            byte[] bytes;try(InputStream in=h.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(out.size()+n>2*1024*1024)return null;out.write(b,0,n);}bytes=out.toByteArray();}
            BitmapFactory.Options options=new BitmapFactory.Options();options.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(bytes,0,bytes.length,options);
            if(options.outWidth<=0||options.outHeight<=0)return null;
            options.inSampleSize=1;while(Math.max(options.outWidth,options.outHeight)/options.inSampleSize>480)options.inSampleSize*=2;
            options.inJustDecodeBounds=false;options.inPreferredConfig=Bitmap.Config.ARGB_8888;return BitmapFactory.decodeByteArray(bytes,0,bytes.length,options);
        }finally{h.disconnect();}
    }
}
