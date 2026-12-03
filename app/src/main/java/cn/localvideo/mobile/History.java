package cn.localvideo.mobile;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import java.util.ArrayList;
import java.util.Set;

/** Bounded, newest first. Completing a film clears its resume offset, not its history. */
final class History {
    static final class Entry {
        final String uri, name; final int position, duration; final boolean done;final long stamp;
        Entry(String u,String n,int p,int d,boolean f,long t){uri=u;name=n;position=p;duration=d;done=f;stamp=t;}
        String detail(){ return done ? "已看完" : "看到 " + MediaRules.time(position) + "  /  " + MediaRules.time(duration); }
    }
    private final SharedPreferences prefs;
    History(Context c){this(c,false);}
    History(Context c,boolean online){prefs=c.getSharedPreferences(online?"theater_online":"theater",0);}
    ArrayList<Entry> all(){
        ArrayList<Entry> out=new ArrayList<>();
        try { JSONArray a=new JSONArray(prefs.getString("history","[]"));
            for(int i=0;i<a.length();i++){JSONArray v=a.optJSONArray(i); if(v!=null && v.length()>=5)out.add(new Entry(v.getString(0),v.getString(1),v.getInt(2),v.getInt(3),v.getBoolean(4),v.optLong(5,0)));}
        } catch(JSONException ignored){} return out;
    }
    Entry get(String uri){for(Entry e:all())if(e.uri.equals(uri))return e;return null;}
    void clear(){prefs.edit().remove("history").apply();}
    void remove(Set<String> keys){
        if(keys.isEmpty())return;
        JSONArray remaining=new JSONArray();boolean removed=false;
        for(Entry e:all())if(keys.contains(e.uri))removed=true;else remaining.put(pack(e));
        if(removed){if(remaining.length()==0)clear();else prefs.edit().putString("history",remaining.toString()).apply();}
    }
    private static JSONArray pack(Entry e){return new JSONArray().put(e.uri).put(e.name).put(e.position).put(e.duration).put(e.done).put(e.stamp);}
    void save(String uri,String name,int position,int duration,boolean done){
        if(duration<=0)return;
        try { JSONArray next=new JSONArray().put(new JSONArray().put(uri).put(name).put(done?0:Math.min(duration,Math.max(position,0))).put(duration).put(done).put(System.currentTimeMillis()));
            for(Entry e:all()) if(!e.uri.equals(uri)&&next.length()<400) next.put(pack(e));
            prefs.edit().putString("history",next.toString()).apply();
        }catch(RuntimeException ignored){} // Playback must not depend on a writable history.
    }
}
