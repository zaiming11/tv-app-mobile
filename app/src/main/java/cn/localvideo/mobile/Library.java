package cn.localvideo.mobile;

import android.content.ContentUris;
import android.content.Context;
import android.content.UriPermission;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;

/** All enumeration is called off the UI thread; media is never copied or modified. */
final class Library {
    static final int FILM=0, FOLDER=1, COMMAND=2;
    static final class Row {
        final int type; final String name, detail, id;
        Row(int t,String n,String d,String i){type=t;name=n;detail=d;id=i;}
    }
    static ArrayList<Row> indexed(Context c) throws IOException {
        ArrayList<Row> out=new ArrayList<>(); Uri source=MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
        String[] cols={"_id","_display_name","duration","_data"};
        try(Cursor q=c.getContentResolver().query(source,cols,null,null,null)){
            if(q==null)throw new IOException();
            while(q.moveToNext()){
                String name=q.getString(1),path=q.getString(3); if(name==null)name="未命名影片";
                Uri uri=ContentUris.withAppendedId(source,q.getLong(0));
                if(Build.VERSION.SDK_INT<29 && path!=null && new File(path).canRead())uri=Uri.fromFile(new File(path));
                File parent=path==null?null:new File(path).getParentFile();
                String detail=parent==null?"本机视频":parent.getName(); if(q.getInt(2)>0)detail+="   ·   "+MediaRules.time(q.getInt(2));
                out.add(new Row(FILM,MediaRules.title(name),detail,uri.toString()));
            }
        }sort(out);return out;
    }
    private static void root(ArrayList<Row> out,HashSet<String> seen, File f,String name){
        try{ if(f!=null&&f.isDirectory()&&f.canRead()&&seen.add(f.getCanonicalPath()))out.add(new Row(FOLDER,name,"打开文件夹",Uri.fromFile(f).toString())); }catch(IOException|SecurityException ignored){}
    }
    static ArrayList<Row> roots(Context c){
        ArrayList<Row> out=new ArrayList<>();HashSet<String> seen=new HashSet<>();
        File internal=Environment.getExternalStorageDirectory();root(out,seen,internal,"机顶盒存储");
        for(File dir:c.getExternalFilesDirs(null))if(dir!=null){String p=dir.getAbsolutePath(); int cut=p.indexOf("/Android/");if(cut>0){File v=new File(p.substring(0,cut));root(out,seen,v,"外接存储 · "+v.getName());}}
        for(String base:new String[]{"/storage","/mnt/usb_storage","/mnt/usb","/mnt/media_rw"}){
            File[] devices=new File(base).listFiles(); if(devices!=null)for(File v:devices){String n=v.getName(); if(!n.equals("emulated")&&!n.equals("self")&&!n.startsWith("."))root(out,seen,v,"外接存储 · "+n);}
        }
        if(Build.VERSION.SDK_INT>=21) Trees.saved(c,out);
        return out;
    }
    static ArrayList<Row> folder(Context c,Uri uri) throws IOException {
        if(!"file".equals(uri.getScheme())) { if(Build.VERSION.SDK_INT>=21)return Trees.list(c,uri);throw new IOException(); }
        ArrayList<Row> out=new ArrayList<>();File[] files=new File(uri.getPath()).listFiles(); if(files==null)throw new IOException();
        for(File f:files){String n=f.getName();if(n.startsWith(".")||n.equals("LOST.DIR")||n.equals("Android"))continue;
            boolean dir=f.isDirectory();if(!dir&&!MediaRules.video(n,null))continue;
            out.add(new Row(dir?FOLDER:FILM,dir?n:MediaRules.title(n),dir?"文件夹":n,Uri.fromFile(f).toString()));
        } sort(out);return out;
    }
    static void sort(ArrayList<Row> out){Collections.sort(out,(a,b)->a.type!=b.type ? b.type-a.type : MediaRules.compare(a.name,b.name));}
    private static class Trees {
        static void saved(Context c,ArrayList<Row> out){
            for(UriPermission g:c.getContentResolver().getPersistedUriPermissions()){
                Uri tree=g.getUri();if(!g.isReadPermission()||!tree.getPathSegments().contains("tree"))continue;
                String id=DocumentsContract.getTreeDocumentId(tree);Uri root=DocumentsContract.buildDocumentUriUsingTree(tree,id);
                out.add(new Row(FOLDER,id,"已授权的文件夹",root.toString()));
            }
        }
        static ArrayList<Row> list(Context c,Uri root)throws IOException{
            ArrayList<Row> out=new ArrayList<>();Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(root,DocumentsContract.getDocumentId(root));
            try(Cursor q=c.getContentResolver().query(children,new String[]{"document_id","_display_name","mime_type"},null,null,null)){
                if(q==null)throw new IOException();while(q.moveToNext()){
                    String id=q.getString(0),n=q.getString(1),mime=q.getString(2);if(id==null||n==null)continue;
                    boolean d=DocumentsContract.Document.MIME_TYPE_DIR.equals(mime); if(!d&&!MediaRules.video(n,mime))continue;
                    out.add(new Row(d?FOLDER:FILM,d?n:MediaRules.title(n),d?"文件夹":n,DocumentsContract.buildDocumentUriUsingTree(root,id).toString()));
                }
            } sort(out);return out;
        }
    }
}
