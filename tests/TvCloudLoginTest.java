package cn.localvideo.mobile;

import org.json.*;
import static cn.localvideo.mobile.TvCloudLogin.*;

public final class TvCloudLoginTest {
    private static void check(boolean yes,String message){if(!yes)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        long now=1700000000000L;
        check(!url(Provider.QUARK,"https://pan.quark.cn/login?ticket=sample").isEmpty(),"quark HTTPS login link");
        check(!url(Provider.BAIDU,"https://passport.baidu.com/login").isEmpty(),"baidu HTTPS login link");
        for(String bad:new String[]{"http://pan.quark.cn/login","https://pan.quark.cn.bad.invalid/","https://pan.quark.cn@bad.invalid/","https://x@pan.quark.cn/","https://pan.quark.cn:8443/","https://passport.baidu.com/","file:///sdcard/scan"})
            check(url(Provider.QUARK,bad).isEmpty(),"reject unverified origin: "+bad);
        JSONObject fixture=new JSONObject().put("loginUrl","https://pan.quark.cn/login").put("actionId","test-qr").put("expiresIn",90);
        check(prompt(Provider.QUARK,fixture,now).expiresAt==now+90000,"bounded QR expiration");
        fixture.put("expiresAt",now-1);check(prompt(Provider.QUARK,fixture,now)==null,"expired QR rejected");
        TvData.Site a=new TvData.Site(new JSONObject().put("type",3).put("api","csp_Test").put("cloudLogin",new JSONArray().put(new JSONObject().put("provider","quark").put("action","begin"))));
        JSONObject home=new JSONObject().put("list",new JSONArray().put(new JSONObject().put("vod_name","百度网盘扫码登录").put("vod_tag","action").put("vod_id","login-baidu"))
            .put(new JSONObject().put("vod_name","百度网盘电影").put("vod_id","film-id")));
        check(actions(a,home).size()==1&&!actions(a,home).get(0).managed,"legacy advertised actions only; unpinned managed plugin is rejected");
        a.value.put("cloudJarSha256",TvEngine.hash("fixture"));
        check(actions(a,home).size()==2&&actions(a,home).get(0).managed,"known binary enables managed grant");
        JSONObject grant=new JSONObject().put("token","test-grant").put("restoreActionId","resume").put("expiresAt",now+60000);
        Session session=session(grant,now);check(session!=null&&session(session.json(),now)!=null,"grant serialization round trip");
        check(session(grant,now+60000)==null&&session(grant.put("token",new JSONObject()),now)==null,"expired and invalid grants rejected");
        String shared=sharedKey(a,Provider.QUARK);
        check(!shared.isEmpty()&&sharedKey(a,Provider.BAIDU).isEmpty(),"provider is limited to its declared flow");
        check(Provider.parse("百度和夸克")==null,"ambiguous line cannot receive a grant");
        JSONObject alias=new JSONObject(a.value.toString()).put("key","another-key").put("name","other site").put("jar","https://mirror.invalid/test.jar");
        TvData.Site other=new TvData.Site(alias);
        check(shared.equals(sharedKey(other,Provider.QUARK)),"other site name, key and JAR mirror share the same adapter grant");
        check(!legacyKey("one",a,Provider.QUARK).equals(legacyKey("two",other,Provider.QUARK)),"legacy grants remained unique to each site");
        for(String field:new String[]{"api","ext","cloudJarSha256"}){
            JSONObject changed=new JSONObject(alias.toString()).put(field,field.equals("api")?"csp_Other":field.equals("ext")?"other tenant":TvEngine.hash("other binary"));
            check(!shared.equals(sharedKey(new TvData.Site(changed),Provider.QUARK)),"distinct credential receiver: "+field);
        }
        JSONObject altered=new JSONObject(alias.toString());altered.getJSONArray("cloudLogin").getJSONObject(0).put("action","other-flow");
        check(!shared.equals(sharedKey(new TvData.Site(altered),Provider.QUARK)),"different login flow cannot receive grant");
        check(expired(new JSONObject().put("code",401))&&expired(new JSONObject().put("status","expired"))&&!expired(new JSONObject().put("code",503)),"expiration is not a temporary outage");
        System.out.println("PASS: cloud sign-in origins, actions, expiration and grant binding");
    }
}
