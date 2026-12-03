package cn.localvideo.mobile;

import android.content.Context;
import android.net.Uri;
import org.json.*;
import java.io.*;
import static cn.localvideo.mobile.TvData.*;

final class TvSources {
    static final class Loaded {
        final String locator, treeBase; final Config config;
        Loaded(String locator,String treeBase,Config config){this.locator=locator;this.treeBase=treeBase;this.config=config;}
        String child(String url){return !treeBase.isEmpty()&&url.startsWith(treeBase)?locator.substring(0,locator.indexOf('/')+1)+Uri.decode(url.substring(treeBase.length())):url;}
    }
    static Loaded load(Context c,TvEngine engine,String locator)throws Exception {
        if(locator.startsWith("tree:")){
            int s=locator.indexOf('/');String id=locator.substring(5,s),file=locator.substring(s+1);String root=engine.folder(id,true).getString("baseUrl");
            StringBuilder suffix=new StringBuilder();for(String segment:file.split("/")){if(suffix.length()>0)suffix.append('/');suffix.append(Uri.encode(segment));}
            TvEngine.Response r=TvEngine.request(root+suffix,new JSONObject());return new Loaded(locator,root,config(r.text,r.url));
        }
        if(locator.startsWith("content:")||locator.startsWith("file:")){
            try(InputStream in=c.getContentResolver().openInputStream(Uri.parse(locator))){return new Loaded(locator,"",config(TvEngine.read(in,"UTF-8"),""));}
        }
        TvEngine.Response r=TvEngine.request(locator,new JSONObject());return new Loaded(locator,"",config(r.text,r.url));
    }
    static boolean configFile(String filename){return filename.matches("(?i).*\\.(json5?|txt|conf|m3u8?|xml)$");}
}
