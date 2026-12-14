package org.localprint.mobile;

import android.content.Context;
import android.net.Uri;
import java.io.*;

final class DocumentCache {
    static File copy(Context context,Uri uri,String suffix) throws IOException {
        File file=File.createTempFile("document-",suffix,context.getCacheDir());
        try (InputStream in=context.getContentResolver().openInputStream(uri);
             OutputStream out=new FileOutputStream(file)) {
            if(in==null) throw new IOException("文档提供方没有返回数据。");
            byte[] block=new byte[65536];
            for(int n;(n=in.read(block))!=-1;) out.write(block,0,n);
        } catch(IOException | RuntimeException problem) {
            file.delete();
            throw problem;
        }
        return file;
    }
}
