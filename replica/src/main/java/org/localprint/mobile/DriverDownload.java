package org.localprint.mobile;

import android.content.Context;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.Locale;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSocketFactory;

final class DriverDownload {
    static File fetch(Context c, String address,String digest) throws Exception {
        File temp = verifiedFile(c, address, digest, 32 * 1024 * 1024, null);
        try {
            PluginDriver.verifyApk(c,temp);
            File ready = DriverApkProvider.file(c,digest);
            if (!temp.renameTo(ready)) throw new IOException("无法保存验证后的驱动");
            return ready;
        } finally { temp.delete(); }
    }

    static File verifiedFile(Context c, String address, String digest, int sizeLimit,
                             SSLSocketFactory trust) throws Exception {
        if (!digest.matches("[0-9a-f]{64}")) throw new IOException("驱动摘要无效");
        URI uri=new URI(address);
        if(!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost()==null || uri.getUserInfo()!=null
                || uri.getFragment()!=null) throw new IOException("请输入 HTTPS 驱动文件地址");
        HttpsURLConnection connection=(HttpsURLConnection)uri.toURL().openConnection();
        if (trust != null) connection.setSSLSocketFactory(trust);
        File temp=File.createTempFile("driver-download-", ".part",c.getCacheDir());
        boolean verified = false;
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(10000); connection.setReadTimeout(20000);
            if(connection.getResponseCode()!=200) throw new IOException("下载服务 HTTP "+connection.getResponseCode());
            MessageDigest hash=MessageDigest.getInstance("SHA-256");
            try(InputStream input=connection.getInputStream(); OutputStream out=new FileOutputStream(temp)) {
                int n,total=0; byte[] buf=new byte[32768];
                while((n=input.read(buf))!=-1) {
                    total+=n;
                    if(total>sizeLimit) throw new IOException("驱动文件超过大小限制");
                    out.write(buf,0,n); hash.update(buf,0,n);
                }
            }
            StringBuilder actual=new StringBuilder();
            for(byte b:hash.digest()) actual.append(String.format(Locale.ROOT,"%02x",b&255));
            if(!digest.contentEquals(actual)) throw new IOException("SHA-256 不匹配");
            verified = true;
            return temp;
        } finally {
            connection.disconnect();
            if (!verified) temp.delete();
        }
    }
}
