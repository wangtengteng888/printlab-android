package org.localprint.mobile;

import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.*;
import java.io.*;
import java.util.Arrays;

final class PluginDriver {
    static final String PACKAGE = "org.localprint.driver.postscript";
    static final String AUTHORITY = PACKAGE + ".render";
    static boolean installed(Context c) {
        return installed(c, PACKAGE);
    }

    static boolean installed(Context c, String driverPackage) {
        PackageManager pm=c.getPackageManager();
        ProviderInfo provider=pm.resolveContentProvider(driverPackage + ".render",0);
        return provider!=null && driverPackage.equals(provider.packageName)
                && pm.checkSignatures(c.getPackageName(),driverPackage)==PackageManager.SIGNATURE_MATCH;
    }

    static void verifyApk(Context c, File apk) throws Exception {
        verifyApk(c, apk, PACKAGE, 0);
    }

    static void verifyApk(Context c, File apk, String driverPackage, int expectedVersion) throws Exception {
        PackageManager pm=c.getPackageManager();
        PackageInfo candidate=pm.getPackageArchiveInfo(apk.getPath(),PackageManager.GET_SIGNATURES);
        PackageInfo host=pm.getPackageInfo(c.getPackageName(),PackageManager.GET_SIGNATURES);
        if (candidate==null || !driverPackage.equals(candidate.packageName) || candidate.versionCode<1
                || (expectedVersion > 0 && candidate.versionCode != expectedVersion)
                || host.signatures==null || host.signatures.length!=1
                || !Arrays.equals(host.signatures,candidate.signatures))
            throw new IOException("驱动包名、版本或签名不符合要求");
    }

    static InputStream open(Context c, Uri doc) throws IOException {
        return open(c, doc, PACKAGE, "pdf-to-postscript-v1");
    }

    static InputStream open(Context c, Uri doc, String driverPackage, String method) throws IOException {
        if (!installed(c,driverPackage)) throw new IOException("请先安装配套打印驱动");
        File input=File.createTempFile("ps-input-", ".pdf",c.getCacheDir());
        File result=null;
        try {
            try (InputStream source=c.getContentResolver().openInputStream(doc); OutputStream file=new FileOutputStream(input)) {
                if (source==null) throw new IOException("PDF 不可读");
                byte[] buf=new byte[32768]; int n;
                while ((n=source.read(buf))!=-1) file.write(buf,0,n);
            }
            result=File.createTempFile("ps-output-", ".ps",c.getCacheDir());
            try (ParcelFileDescriptor a=ParcelFileDescriptor.open(input,ParcelFileDescriptor.MODE_READ_ONLY);
                 ParcelFileDescriptor b=ParcelFileDescriptor.open(result,ParcelFileDescriptor.MODE_WRITE_ONLY)) {
                Bundle files=new Bundle(); files.putParcelable("input",a); files.putParcelable("output",b);
                ContentProviderClient provider=c.getContentResolver().acquireContentProviderClient(
                        Uri.parse("content://" + driverPackage + ".render"));
                if(provider==null) {
                    if (!PACKAGE.equals(driverPackage)) throw new IOException("系统未开放驱动进程");
                    android.util.Log.i("LocalPrintUSB","配套驱动已安装，系统未开放其进程；使用主程序内的同源 PostScript 渲染器");
                    if (org.localprint.driver.postscript.HostPostScript.write(input,result)<1 || result.length()==0)
                        throw new IOException("本地驱动未生成页面");
                } else {
                    try {
                        Bundle reply=provider.call(method,null,files);
                        if(reply==null || reply.getInt("pages")<1 || result.length()==0)
                            throw new IOException(reply==null?"驱动未响应":reply.getString("error","驱动未生成页面"));
                    } finally { provider.release(); }
                }
            }
            final File job=result;
            return new FileInputStream(job) {
                @Override public void close() throws IOException { try {super.close();} finally {job.delete();} }
            };
        } catch (Exception e) {
            if(result!=null) result.delete();
            throw new IOException("配套驱动转换失败。 "+e.getMessage(),e);
        } finally {input.delete();}
    }
}
