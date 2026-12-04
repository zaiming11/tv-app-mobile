package cn.localvideo.mobile;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;

/** Only the pre-verified private APK is shared, and only with the system installer via a read grant. */
public final class UpdatePackageProvider extends ContentProvider {
    @Override public boolean onCreate(){return true;}
    private File file(Uri u)throws FileNotFoundException{
        if(u.getPathSegments().size()!=1||u.getQuery()!=null||u.getFragment()!=null)throw new FileNotFoundException();
        String name=u.getLastPathSegment();
        if(TvUpdates.displayName(name)==null)throw new FileNotFoundException();
        File f=new File(TvUpdates.updateDirectory(getContext()),name);
        if(!f.isFile())throw new FileNotFoundException();return f;
    }
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{
        if(!"r".equals(mode))throw new FileNotFoundException();return ParcelFileDescriptor.open(file(uri),ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public String getType(Uri uri){return TvUpdates.APK_TYPE;}
    @Override public Cursor query(Uri uri,String[] columns,String selection,String[] args,String sort){
        try{File f=file(uri);String[] cols=columns==null?new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE}:columns;
            MatrixCursor c=new MatrixCursor(cols);Object[] values=new Object[cols.length];for(int i=0;i<cols.length;i++){
                if(OpenableColumns.DISPLAY_NAME.equals(cols[i]))values[i]=TvUpdates.displayName(f.getName());
                else if(OpenableColumns.SIZE.equals(cols[i]))values[i]=f.length();}
            c.addRow(values);return c;
        }catch(FileNotFoundException e){return null;}
    }
    @Override public Uri insert(Uri uri,ContentValues values){throw new UnsupportedOperationException();}
    @Override public int update(Uri uri,ContentValues values,String s,String[] a){throw new UnsupportedOperationException();}
    @Override public int delete(Uri uri,String s,String[] a){throw new UnsupportedOperationException();}
}
