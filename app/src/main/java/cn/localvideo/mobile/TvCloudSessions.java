package cn.localvideo.mobile;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import org.json.JSONObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Stores only explicit plugin session grants; credentials are never written to plaintext preferences. */
final class TvCloudSessions {
    private static final String ALIAS="lrc.tv.cloud.sessions.v1";
    private final SharedPreferences prefs;
    TvCloudSessions(Context app){prefs=app.getSharedPreferences("tv_cloud_sessions",Context.MODE_PRIVATE);}
    synchronized TvCloudLogin.Session read(String scope)throws Exception{
        if(Build.VERSION.SDK_INT<23)return null;
        String encoded=prefs.getString(scope,"");if(encoded.isEmpty())return null;
        try{
            if(encoded.length()>24000)throw new IOException("invalid size");
            byte[] bytes=Base64.decode(encoded,Base64.NO_WRAP);
            if(bytes.length<30||bytes[0]!=1)throw new IOException("invalid format");
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,bytes,1,12));
            cipher.updateAAD(scope.getBytes(StandardCharsets.UTF_8));
            JSONObject stored=new JSONObject(new String(cipher.doFinal(bytes,13,bytes.length-13),StandardCharsets.UTF_8));long now=System.currentTimeMillis();
            if(stored.optLong("expiresAt",0L)<=now)throw new TvCloudLogin.AuthRequired("本机网盘会话已过期，请重新扫码或登录。");
            TvCloudLogin.Session session=TvCloudLogin.session(stored,now);
            if(session==null)throw new IOException("invalid session");
            return session;
        }catch(TvCloudLogin.AuthRequired e){remove(scope);throw e;}
        catch(Exception e){remove(scope);throw new TvCloudLogin.AuthRequired("本机网盘会话无法读取，请重新扫码或登录。");}
    }
    synchronized TvCloudLogin.Session readShared(String shared,String legacy)throws Exception{
        try{
            TvCloudLogin.Session current=read(shared);
            if(current!=null||prefs.getBoolean("no_legacy_"+shared,false))return current;
            TvCloudLogin.Session old=read(legacy);
            if(old==null)return null;
            saveShared(shared,legacy,old);return old;
        }catch(TvCloudLogin.AuthRequired e){forgetShared(shared,legacy);throw e;}
    }
    synchronized void saveShared(String shared,String legacy,TvCloudLogin.Session session)throws Exception{
        save(shared,session);
        // Never resurrect a prior per-site grant after a shared grant has been replaced or cleared.
        prefs.edit().remove(legacy).putBoolean("no_legacy_"+shared,true).apply();
    }
    synchronized void forgetShared(String shared,String legacy){
        prefs.edit().remove(shared).remove(legacy).putBoolean("no_legacy_"+shared,true).apply();
    }
    synchronized void save(String scope,TvCloudLogin.Session session)throws Exception{
        if(Build.VERSION.SDK_INT<23)throw new IOException("此设备不支持加密保存网盘会话");
        try{
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key(true));
            byte[] iv=cipher.getIV();if(iv==null||iv.length!=12)throw new IOException("invalid iv");
            cipher.updateAAD(scope.getBytes(StandardCharsets.UTF_8));
            byte[] encrypted=cipher.doFinal(session.json().toString().getBytes(StandardCharsets.UTF_8));
            byte[] blob=new byte[encrypted.length+13];System.arraycopy(encrypted,0,blob,13,encrypted.length);blob[0]=1;System.arraycopy(iv,0,blob,1,12);
            if(!prefs.edit().putString(scope,Base64.encodeToString(blob,Base64.NO_WRAP)).commit())throw new IOException("persist failed");
        }catch(Exception e){throw new IOException("本机未能加密保存网盘会话，请重试");}
    }
    synchronized void remove(String scope){prefs.edit().remove(scope).apply();}
    private SecretKey key(boolean create)throws Exception{
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
        java.security.Key key=store.getKey(ALIAS,null);if(key instanceof SecretKey)return (SecretKey)key;
        if(!create)throw new IOException("key unavailable");
        KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return generator.generateKey();
    }
}
