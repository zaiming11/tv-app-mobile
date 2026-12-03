package com.github.catvod.spider;
import android.app.Application;
import android.content.Context;
import java.util.*;
import org.json.*;
/** Local test fixture, never included in the APK. */
public final class LivingRoomTest {
    private String base;
    public void init(Context c,String ext){if(!(c instanceof Application))throw new IllegalArgumentException("expected Application");base=ext;}
    private JSONObject payload()throws Exception{
        return new JSONObject().put("class",new JSONArray().put(new JSONObject().put("type_id","1").put("type_name","插件分类")))
            .put("list",new JSONArray().put(new JSONObject().put("vod_id","spider-sample").put("vod_name","JAR 插件测试样片").put("vod_play_from","测试线路").put("vod_play_url","测试剧集$opaque")));
    }
    public String homeContent(boolean filter)throws Exception{return payload().toString();}
    public String homeVideoContent()throws Exception{return payload().toString();}
    public String categoryContent(String id,String page,boolean filter,HashMap<String,String> ext)throws Exception{return payload().toString();}
    public String detailContent(List<String> ids)throws Exception{return payload().toString();}
    public String searchContent(String keyword,boolean quick)throws Exception{return payload().toString();}
    public String playerContent(String flag,String id,List<String> flags)throws Exception{return new JSONObject().put("url",base+"/movie.mp4?plugin=1").put("parse",0).toString();}
}
