package org.localprint.driver.pcl;

import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import java.io.*;

public final class RenderProvider extends ContentProvider {
    public boolean onCreate() { return true; }

    @Override public Bundle call(String method, String arg, Bundle files) {
        if (!"org.localprint.mobile".equals(getCallingPackage()) ||
                getContext().getPackageManager().checkSignatures(Binder.getCallingUid(),
                       android.os.Process.myUid()) != PackageManager.SIGNATURE_MATCH)
            throw new SecurityException("需要同签名的本地打印客户端");
        if (!"pdf-to-pcl-v1".equals(method) || files == null) throw new IllegalArgumentException();
        Bundle reply = new Bundle();
        ParcelFileDescriptor input = files.getParcelable("input");
        ParcelFileDescriptor output = files.getParcelable("output");
        try (ParcelFileDescriptor pdf = input;
             OutputStream pcl = new BufferedOutputStream(new ParcelFileDescriptor.AutoCloseOutputStream(output))) {
            if (pdf == null) throw new IllegalArgumentException("缺少 PDF");
            reply.putInt("pages", PclRenderer.write(ParcelFileDescriptor.dup(pdf.getFileDescriptor()), pcl));
            pcl.flush();
        } catch (Exception error) {
            reply.remove("pages");
            reply.putString("error", error.toString());
        }
        return reply;
    }

    public Cursor query(Uri u, String[] p, String s, String[] a, String o) { throw new UnsupportedOperationException(); }
    public Uri insert(Uri u, ContentValues v) { throw new UnsupportedOperationException(); }
    public int delete(Uri u, String s, String[] a) { throw new UnsupportedOperationException(); }
    public int update(Uri u, ContentValues v, String s, String[] a) { throw new UnsupportedOperationException(); }
    public String getType(Uri u) { return null; }
}
