package cn.localvideo.mobile;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.IOException;
import java.util.BitSet;
import java.util.regex.*;
import java.util.List;
import org.json.JSONException;
import org.json.JSONObject;
import static cn.localvideo.mobile.TvData.*;

/** A single TVBox playback line. Resolve only the episode about to play. */
final class TvEpisodeQueue {
    static final String EXTRA_QUEUE="episodeQueue", EXTRA_INDEX="episodeIndex", EXTRA_TRIED="episodeTried";
    private static final int MAX_AUTOMATIC_LINES=4;
    private static final Pattern EPISODE_NUMBER=Pattern.compile("(?i)^(?:第|EP(?:ISODE)?\\s*)?\\s*([0-9]{1,5})\\s*(?:集|话|話)?$");
    final long id;
    final String title,sourceLabel,lineName;
    private final Context app;
    private final TvEngine engine;
    private final TvSources.Loaded source;
    private final Site site;
    private final String vodId;
    private final List<Line> lines;private final Line line;
    final int lineIndex;
    private final boolean pluginEnabled;
    private final Media art;
    private static volatile TvEpisodeQueue current;

    TvEpisodeQueue(Context context,TvEngine engine,TvSources.Loaded source,Site site,String vodId,String title,List<Line> lines,int lineIndex,boolean pluginEnabled,Media art){
        this(System.nanoTime(),context.getApplicationContext(),engine,source,site,vodId,title,lines,lineIndex,pluginEnabled,art);
    }
    private TvEpisodeQueue(long id,Context app,TvEngine engine,TvSources.Loaded source,Site site,String vodId,String title,List<Line> lines,int lineIndex,boolean pluginEnabled,Media art){
        this.id=id;this.app=app;this.engine=engine;this.source=source;this.site=site;this.vodId=vodId;this.title=title;this.lines=lines;this.lineIndex=lineIndex;
        line=lines.get(lineIndex);this.pluginEnabled=pluginEnabled;this.art=art;
        lineName=line.name;sourceLabel=site.name+" / "+lineName;
    }
    int lineCount(){return lines.size();}
    String lineLabel(int index){return lines.get(index).name;}
    TvEpisodeQueue onLine(int index){return index==lineIndex?this:new TvEpisodeQueue(id,app,engine,source,site,vodId,title,lines,index,pluginEnabled,art);}
    int matchingEpisode(TvEpisodeQueue from,int index){
        if(size()==1&&from.size()==1)return 0;
        String label=from.label(index);int match=-1;
        for(int i=0;i<size();i++)if(label.equals(label(i))){if(match>=0)return -1;match=i;}
        if(match>=0)return match;
        int number=episodeNumber(label);if(number<0)return -1;
        for(int i=0;i<size();i++)if(episodeNumber(label(i))==number){if(match>=0)return -1;match=i;}
        return match;
    }
    private static int episodeNumber(String label){Matcher m=EPISODE_NUMBER.matcher(label.trim());return m.matches()?Integer.parseInt(m.group(1)):-1;
    }
    static void publish(TvEpisodeQueue queue){current=queue;}
    static TvEpisodeQueue get(long id){TvEpisodeQueue queue=current;return queue!=null&&queue.id==id?queue:null;}
    static void close(long id){if(get(id)!=null)current=null;}
    int size(){return line.items.size();}
    String label(int index){return line.items.get(index).name;}
    String name(int index){return title+" · "+label(index);}
    boolean has(int index){return index>=0&&index<size();}

    static final class Resolved {
        final int index;final Media media;final String key,name;
        Resolved(int index,Media media,String key,String name){this.index=index;this.media=media;this.key=key;this.name=name;}
    }
    Resolved resolve(int index)throws Exception{return resolve(index,historyKey(source.locator,site.key,vodId,lineIndex,index));}
    Resolved resolve(int index,String key)throws Exception{
        Media media=EpisodeCache.get(app).offlineMedia(key);
        if(media==null)media=engine.playback(source.locator,source.config,site,line,line.items.get(index),pluginEnabled);
        return new Resolved(index,media,key,name(index));
    }
    static final class Attempt {
        final TvEpisodeQueue queue;final Resolved episode;final BitSet tried;
        Attempt(TvEpisodeQueue queue,Resolved episode,BitSet tried){this.queue=queue;this.episode=episode;this.tried=tried;}
    }
    boolean hasFallback(int episode,BitSet tried){
        if(tried.cardinality()>=MAX_AUTOMATIC_LINES)return false;
        for(int i=0;i<lineCount();i++)if(i!=lineIndex&&!tried.get(i)&&onLine(i).matchingEpisode(this,episode)>=0)return true;
        return false;
    }
    Attempt tryLines(int index,String preferredKey,BitSet tried)throws Exception{
        Exception first=null;
        for(int j=0;j<lineCount()&&tried.cardinality()<MAX_AUTOMATIC_LINES;j++){
            if(Thread.currentThread().isInterrupted())throw new InterruptedException();
            int candidate=(lineIndex+j)%lineCount();if(tried.get(candidate))continue;
            TvEpisodeQueue route=onLine(candidate);int episode=j==0?index:route.matchingEpisode(this,index);
            if(episode<0)continue;tried.set(candidate);
            try{return new Attempt(route,j==0&&preferredKey!=null?route.resolve(episode,preferredKey):route.resolve(episode),tried);}
            catch(InterruptedException e){throw e;}
            catch(LinkageError e){if(first==null)first=new IOException("线路暂不可用。",e);}
            catch(Exception e){if(first==null)first=e;}
        }
        if(first!=null)throw first;
        throw new IOException("没有其他可播放的同集线路。");
    }
    static String historyKey(String locator,String site,String id,int line,int episode){
        try{return TvEngine.hash(locator+"\n"+site+"\n"+id+"\n"+line+"\n"+episode);}catch(Exception e){throw new IllegalStateException(e);}
    }
    static JSONObject recipes(SharedPreferences prefs){
        try{return new JSONObject(prefs.getString("recipes","{}"));}catch(JSONException e){return new JSONObject();}
    }
    void remember(SharedPreferences prefs,History history,Resolved selected){
        try{
            JSONObject recipe=new JSONObject().put("cfg",source.locator).put("site",site.key).put("siteName",site.name).put("lineName",lineName)
                .put("id",vodId).put("line",lineIndex).put("flag",line.flag).put("ep",selected.index).put("epName",label(selected.index));
            if(art!=null)recipe.put("art",new JSONObject().put("url",art.url).put("headers",art.headers));
            JSONObject old=recipes(prefs),next=new JSONObject().put(selected.key,recipe);
            for(History.Entry entry:history.all()){
                if(next.length()>=400)break;
                if(!selected.key.equals(entry.uri)&&old.has(entry.uri))next.put(entry.uri,old.opt(entry.uri));
            }
            prefs.edit().putString("recipes",next.toString()).putString("line:"+historyKey(source.locator,site.key,vodId,0,0),lineName).apply();
        }catch(JSONException ignored){} // Artwork/history should not prevent playing an episode.
    }
}
