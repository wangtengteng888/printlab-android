package org.localprint.driver.postscript;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;

public final class RenderProvider extends ContentProvider {
    public boolean onCreate() { return true; }

    @Override public Bundle call(String method, String arg, Bundle files) {
        if (!"org.localprint.mobile".equals(getCallingPackage()) ||
                getContext().getPackageManager().checkSignatures(Binder.getCallingUid(),
                        android.os.Process.myUid()) != android.content.pm.PackageManager.SIGNATURE_MATCH)
            throw new SecurityException("需要同签名的本地打印客户端");
        if (!"pdf-to-postscript-v1".equals(method) || files == null) throw new IllegalArgumentException();
        Bundle reply = new Bundle();
        try (ParcelFileDescriptor pdf = files.getParcelable("input");
             ParcelFileDescriptor ps = files.getParcelable("output")) {
            if (pdf == null || ps == null) throw new IllegalArgumentException("缺少文件");
            reply.putInt("pages", PostScriptRenderer.write(pdf, ps));
        } catch (Exception ex) { reply.putString("error", ex.toString()); }
        return reply;
    }

    public Cursor query(Uri u, String[] p, String s, String[] a, String o) { throw new UnsupportedOperationException(); }
    public Uri insert(Uri u, ContentValues v) { throw new UnsupportedOperationException(); }
    public int delete(Uri u, String s, String[] a) { throw new UnsupportedOperationException(); }
    public int update(Uri u, ContentValues v, String s, String[] a) { throw new UnsupportedOperationException(); }
    public String getType(Uri u) { return null; }
}
