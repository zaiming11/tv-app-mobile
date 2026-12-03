package cn.localvideo.mobile;

import org.json.*;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Locale;
import java.util.EnumSet;

/** Validates the portion of the Spider action protocol used for cloud sign-in. */
final class TvCloudLogin {
    static final int MAX_ACTION=16384;
    enum Provider {
        QUARK("夸克网盘"), BAIDU("百度网盘");
        final String label;
        Provider(String label){this.label=label;}
        static Provider parse(String s){
            String value=s.toLowerCase(Locale.ROOT);
            boolean quark=value.contains("夸克")||value.contains("quark");
            boolean baidu=value.contains("百度")||value.contains("baidu");
            return quark==baidu?null:quark?QUARK:BAIDU;
        }
        boolean owns(String host){
            if(this==QUARK)return host.equals("pan.quark.cn")||host.equals("account.quark.cn")||host.equals("su.quark.cn");
            return host.equals("passport.baidu.com")||host.equals("wappass.baidu.com")||host.equals("pan.baidu.com")||host.equals("openapi.baidu.com");
        }
    }
    static final class Action {
        final Provider provider;final String payload;final boolean managed;
        Action(Provider provider,String payload,boolean managed){this.provider=provider;this.payload=payload;this.managed=managed;}
    }
    static final class Prompt {
        final String url,actionId;final long expiresAt;
        Prompt(String u,String id,long time){url=u;actionId=id;expiresAt=time;}
    }
    static final class Session {
        final String token,restoreAction;final long expiresAt;
        Session(String t,String a,long e){token=t;restoreAction=a;expiresAt=e;}
        JSONObject json()throws JSONException{return new JSONObject().put("token",token).put("restoreActionId",restoreAction).put("expiresAt",expiresAt);}
    }
    static final class AuthRequired extends IOException {AuthRequired(String message){super(message);}}

    static boolean validAction(String value){return value!=null&&!value.trim().isEmpty()&&value.length()<=MAX_ACTION;}
    static boolean safeId(String value){return value.matches("[A-Za-z0-9_.:-]{1,128}");}
    static String url(Provider provider,String value){
        if(provider==null||value.isEmpty()||value.length()>2048)return "";
        try{
            URI uri=new URI(value);String host=uri.getHost();
            if(!"https".equalsIgnoreCase(uri.getScheme())||host==null||uri.getRawUserInfo()!=null||uri.getPort()!=-1&&uri.getPort()!=443||!provider.owns(host.toLowerCase(Locale.ROOT)))return "";
            return uri.toASCIIString();
        }catch(Exception ignored){return "";}
    }
    static JSONArray managedActions(TvData.Site site){
        return site.value.optString("cloudJarSha256").matches("(?i)[a-f0-9]{64}")?TvData.arr(site.value.opt("cloudLogin")):new JSONArray();
    }
    static ArrayList<Action> actions(TvData.Site site,JSONObject home){
        ArrayList<Action> parsed=new ArrayList<>();EnumSet<Provider> seen=EnumSet.noneOf(Provider.class);JSONArray managed=managedActions(site);
        for(int i=0;i<Math.min(8,managed.length());i++){
            JSONObject item=managed.optJSONObject(i);if(item==null)continue;
            Provider provider=Provider.parse(item.optString("provider"));String payload=item.optString("action");
            if(provider!=null&&validAction(payload)&&seen.add(provider))parsed.add(new Action(provider,payload,true));
        }
        JSONArray rows=home==null?new JSONArray():home.optJSONArray("list");
        for(int i=0;rows!=null&&i<Math.min(200,rows.length());i++){
            JSONObject item=rows.optJSONObject(i);if(item==null)continue;
            String label=item.optString("vod_name"), tag=TvData.first(item.optString("vod_tag"),item.optString("tag"));
            Provider provider=Provider.parse(label);String payload=item.optString("action");
            if(payload.isEmpty()&&"action".equalsIgnoreCase(tag))payload=item.optString("vod_id");
            if(provider==null||!label.matches("(?is).*(配置|登录|登陆|授权|扫码|login|auth).*")||!validAction(payload))continue;
            if(seen.add(provider))parsed.add(new Action(provider,payload,false));
        }
        return parsed;
    }
    static JSONObject object(String raw){
        if(raw==null||raw.isEmpty()||raw.length()>MAX_ACTION)return new JSONObject();
        try{return new JSONObject(raw);}catch(JSONException ignored){return new JSONObject();}
    }
    static Prompt prompt(Provider provider,JSONObject body,long now){
        for(String key:new String[]{"loginUrl","qrUrl","qrCode","qrcode","qr","url","webUrl"}){
            String link=url(provider,body.optString(key));if(link.isEmpty())continue;
            String id=body.optString("actionId");if(!safeId(id))return null;
            long deadline=body.optLong("expiresAt",0L);
            if(deadline==0){long seconds=body.optLong("expiresIn",body.optLong("timeout",120));deadline=now+Math.max(1L,Math.min(seconds,600L))*1000L;}
            if(deadline<=now||deadline-now>600000L)return null;
            return new Prompt(link,id,deadline);
        }
        return null;
    }
    static Session session(JSONObject value,long now){
        if(value==null)return null;
        if(!(value.opt("token") instanceof String)||!(value.opt("restoreActionId") instanceof String))return null;
        String token=value.optString("token"),action=value.optString("restoreActionId");long expires=value.optLong("expiresAt",0L);
        if(token.isEmpty()||token.length()>4096||token.matches("(?s).*[\\x00-\\x1f\\x7f].*")||!safeId(action)||expires<=now||expires-now>366L*86400000L)return null;
        return new Session(token,action,expires);
    }
    static boolean expired(JSONObject body){int code=body.optInt("code");return code==401||code==403||"expired".equals(body.optString("status"))||"login_required".equals(body.optString("status"));}
    static String legacyKey(String locator,TvData.Site site,Provider provider)throws Exception{
        return TvEngine.hash(locator+"\n"+site.value.toString()+"\n"+provider.name());
    }
    static String sharedKey(TvData.Site site,Provider provider)throws Exception{
        if(provider==null||site==null||site.type!=3||!site.url.matches("csp_[A-Za-z0-9_.$]+"))return "";
        for(Action action:actions(site,null))if(action.managed&&action.provider==provider){
            // Names, catalog URLs and JAR mirrors do not affect the credential receiver.
            // Pin the actual bytes, Spider entry point, init data and declared login flow instead.
            Object ext=site.value.opt("ext");String init=ext==null||ext==JSONObject.NULL?"":ext.toString();
            JSONArray scope=new JSONArray().put("cloud-shared-v2").put(provider.name())
                .put(site.value.getString("cloudJarSha256").toLowerCase(Locale.ROOT)).put(site.url).put(init).put(action.payload);
            return TvEngine.hash(scope.toString());
        }
        return "";
    }
}
