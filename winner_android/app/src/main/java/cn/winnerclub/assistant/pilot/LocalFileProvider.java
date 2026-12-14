package cn.winnerclub.assistant.pilot;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;

/** Read-only grants for exact public content-addressed files; no root/cache exposure. */
public final class LocalFileProvider extends ContentProvider {
    @Override public boolean onCreate(){return true;}
    private File file(Uri uri)throws FileNotFoundException{
        String path=uri.getPath();if(path==null||!path.matches("/public/[0-9a-f]{64}\\.(txt|md|csv|pdf)"))throw new FileNotFoundException();
        return new File(getContext().getFilesDir(),"public-library/files/"+uri.getLastPathSegment());
    }
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{if(!"r".equals(mode))throw new FileNotFoundException("Read only");return ParcelFileDescriptor.open(file(uri),ParcelFileDescriptor.MODE_READ_ONLY);}
    @Override public String getType(Uri uri){return uri.getPath()!=null&&uri.getPath().endsWith(".pdf")?"application/pdf":"text/plain";}
    @Override public Cursor query(Uri uri,String[] projection,String selection,String[] args,String order){try{File file=file(uri);MatrixCursor cursor=new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE});cursor.addRow(new Object[]{LocalPolicy.filename(uri.getQueryParameter("name")),file.length()});return cursor;}catch(Exception e){return null;}}
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
    @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
}
