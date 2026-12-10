package org.localprint.mobile;

import android.content.*;
import android.net.Uri;
import android.text.TextUtils;
import java.io.*;
import java.nio.charset.*;

final class DocumentReader {
    static File cache(Context context,Uri uri,String suffix) throws IOException {
        File f=File.createTempFile("document-",suffix,context.getCacheDir());
        boolean finished=false;
        try (InputStream in=context.getContentResolver().openInputStream(uri); OutputStream out=new FileOutputStream(f)) {
            if (in==null) throw new IOException("文档提供方没有返回数据。");
            byte[] buf=new byte[65536]; int n;
            while ((n=in.read(buf))!=-1) out.write(buf,0,n);
            finished=true; return f;
        } finally { if (!finished) f.delete(); }
    }
    static byte[] bytes(InputStream in,int limit) throws IOException {
        if (in==null) throw new IOException("文档提供方没有返回数据。");
        ByteArrayOutputStream out=new ByteArrayOutputStream(); byte[] chunk=new byte[8192]; int n;
        while ((n=in.read(chunk))!=-1) {
            if (out.size()>limit-n) throw new IOException("文件超出当前文本预览容量。");
            out.write(chunk,0,n);
        }
        return out.toByteArray();
    }
    static String readText(InputStream in) throws IOException {
        byte[] b=bytes(in,12*1024*1024); Charset enc=StandardCharsets.UTF_8; int start=0;
        if (b.length>=2 && b[0]==-1 && b[1]==-2) { enc=StandardCharsets.UTF_16LE; start=2; }
        else if (b.length>=2 && b[0]==-2 && b[1]==-1) { enc=StandardCharsets.UTF_16BE; start=2; }
        else if (b.length>=3 && b[0]==-17 && b[1]==-69 && b[2]==-65) start=3;
        return new String(b,start,b.length-start,enc);
    }
    static String plain(String body) {
        return "<meta charset='utf-8'><meta name='viewport' content='width=device-width'><style>"
            +"body{font:16px sans-serif;margin:1em;color:#111}pre{white-space:pre-wrap;overflow-wrap:anywhere;font:inherit}</style>"
            +"<pre>"+TextUtils.htmlEncode(body)+"</pre>";
    }
    static String html(Context c,Uri uri,String lower,String mime) throws Exception {
        if (lower.matches(".*\\.(docx|xlsx|pptx|odt|ods|odp)$")) {
            File f=cache(c,uri,".zip");
            try { return OfficeText.html(f); } finally { f.delete(); }
        }
        try (InputStream in=c.getContentResolver().openInputStream(uri)) {
            if (lower.endsWith(".eml") || "message/rfc822".equals(mime))
                return plain(EmailBody.read(bytes(in,18*1024*1024)));
            if (lower.endsWith(".html") || lower.endsWith(".htm") || "text/html".equals(mime)) return readText(in);
            if ((mime!=null && mime.startsWith("text/")) || lower.matches(".*\\.(txt|csv|md|log|xml|json|vcf|ics)$")) return plain(readText(in));
            throw new IOException("暂不支持此格式，请从原文档应用导出 PDF 后打印。");
        }
    }
}