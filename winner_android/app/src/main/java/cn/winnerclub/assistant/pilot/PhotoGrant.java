package cn.winnerclub.assistant.pilot;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.*;

/** One write-only camera grant, independent of downloadable files. */
public final class PhotoGrant extends ContentProvider {
    static volatile Uri active;
    @Override public boolean onCreate(){return true;}
    @Override public ParcelFileDescriptor openFile(Uri u,String mode)throws FileNotFoundException{
        if(!u.equals(active)||!mode.contains("w")||!u.getLastPathSegment().matches("shot-[a-f0-9]{64}\\.jpg"))
            throw new FileNotFoundException();
        return ParcelFileDescriptor.open(new File(getContext().getCacheDir(),u.getLastPathSegment()),
                ParcelFileDescriptor.MODE_WRITE_ONLY|ParcelFileDescriptor.MODE_CREATE|ParcelFileDescriptor.MODE_TRUNCATE);
    }
    @Override public String getType(Uri u){return "image/jpeg";}
    @Override public Cursor query(Uri u,String[] p,String s,String[] a,String o){return null;}
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
    @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
}
