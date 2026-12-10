package org.localprint.mobile;

import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;

public final class DriverApkProvider extends ContentProvider {
    static final String AUTH="org.localprint.mobile.driverapk";
    static final String MIME="application/vnd.android.package-archive";
    static File file(Context c,String key) {
        if (key==null || !key.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("无效的驱动标识");
        return new File(c.getCacheDir(),"postscript-"+key+".apk");
    }
    private File target(Uri u) {
        if(!AUTH.equals(u.getAuthority()) || u.getPathSegments().size()!=1) throw new IllegalArgumentException();
        return file(getContext(),u.getLastPathSegment());
    }
    public boolean onCreate() { return true; }
    public String getType(Uri u) { target(u); return MIME; }
    public ParcelFileDescriptor openFile(Uri u,String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("只读");
        return ParcelFileDescriptor.open(target(u),ParcelFileDescriptor.MODE_READ_ONLY);
    }
    public Cursor query(Uri u,String[] fields,String s,String[] args,String order) {
        File f=target(u);
        if(fields==null) fields=new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE};
        MatrixCursor cursor=new MatrixCursor(fields); Object[] row=new Object[fields.length];
        for(int i=0;i<fields.length;i++) {
            if(OpenableColumns.DISPLAY_NAME.equals(fields[i])) row[i]="localprint-postscript.apk";
            if(OpenableColumns.SIZE.equals(fields[i])) row[i]=f.length();
        }
        cursor.addRow(row); return cursor;
    }
    public Uri insert(Uri u,ContentValues v) { throw new UnsupportedOperationException(); }
    public int delete(Uri u,String s,String[] a) { throw new UnsupportedOperationException(); }
    public int update(Uri u,ContentValues v,String s,String[] a) { throw new UnsupportedOperationException(); }
}
