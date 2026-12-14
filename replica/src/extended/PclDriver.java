package org.localprint.mobile;

import android.content.Context;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.util.AtomicFile;
import java.io.*;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.cert.CertificateFactory;
import java.util.Properties;
import javax.net.ssl.*;
import org.localprint.driver.pcl.PclRenderer;

final class PclDriver {
    private static final int MAX_PROFILE_BYTES = 4096;

    static boolean canDownload(Context app) { try { release(app); return true; } catch(IOException e) { return false; } }
    static boolean ready(Context app) {
        try { installedProfile(app); return true; }
        catch (IOException e) { return false; }
    }

    static InputStream open(Context app, Uri pdf) throws IOException {
        Profile profile = installedProfile(app);
        return UsbPrintJob.renderedPdf(app, pdf, (source, job) -> {
            try (OutputStream out = new BufferedOutputStream(new FileOutputStream(job))) {
                return PclRenderer.write(ParcelFileDescriptor.open(source,ParcelFileDescriptor.MODE_READ_ONLY), out,
                        profile.letterWidth, profile.letterHeight, profile.a4Width, profile.a4Height,
                        profile.offset, profile.threshold);
            }
        });
    }

    static String download(Context app) throws Exception {
        Properties config = release(app);
        String digest = config.getProperty("sha256", "");
        File file = DriverDownload.verifiedFile(app, config.getProperty("url",""), digest,
                MAX_PROFILE_BYTES, testTrust(app, config));
        try {
            byte[] bytes;
            try (InputStream in = new FileInputStream(file)) { bytes = readProfile(in); }
            new Profile(bytes);
            synchronized (PclDriver.class) {
                AtomicFile store = store(app);
                FileOutputStream writer = store.startWrite();
                try { writer.write(bytes); store.finishWrite(writer); }
                catch (IOException | RuntimeException failed) { store.failWrite(writer); throw failed; }
                installedProfile(app);
            }
            return digest;
        } finally { file.delete(); }
    }

    private static Properties release(Context app) throws IOException {
        Properties result = new Properties();
        try (InputStream in = app.getAssets().open("pcl-source.properties")) { result.load(in); }
        return result;
    }

    private static AtomicFile store(Context app) {
        return new AtomicFile(new File(app.getFilesDir(), "m329-pcl5.properties"));
    }

    private static synchronized Profile installedProfile(Context app) throws IOException {
        try (InputStream bundled = app.getAssets().open("m329-pcl5.properties")) {
            return new Profile(readProfile(bundled));
        } catch (FileNotFoundException absent) {
            // Builds with an explicit HTTPS source use the verified downloaded profile.
        }
        byte[] bytes;
        try (InputStream in = store(app).openRead()) { bytes = readProfile(in); }
        String expected = release(app).getProperty("sha256", "");
        if (!expected.equals(sha256(bytes))) throw new IOException("PCL 配置校验失败，请重新下载");
        return new Profile(bytes);
    }

    private static byte[] readProfile(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[1024];
        for (int count; (count = in.read(buffer)) != -1;) {
            if (out.size() + count > MAX_PROFILE_BYTES) throw new IOException("PCL 配置超过大小限制");
            out.write(buffer,0,count);
        }
        return out.toByteArray();
    }

    private static String sha256(byte[] bytes) throws IOException {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder hex = new StringBuilder(64);
            for (byte b : digest) {
                hex.append(Character.forDigit((b >>> 4) & 15,16));
                hex.append(Character.forDigit(b & 15,16));
            }
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException e) { throw new IOException(e); }
    }

    private static SSLSocketFactory testTrust(Context app, Properties config) throws Exception {
        if (!"true".equals(config.getProperty("testcert"))) return null;
        KeyStore store = KeyStore.getInstance(KeyStore.getDefaultType());
        store.load(null);
        try (InputStream file = app.getAssets().open("pcl-test-ca.crt")) {
            store.setCertificateEntry("pcl-test-source", CertificateFactory.getInstance("X.509").generateCertificate(file));
        }
        TrustManagerFactory trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trust.init(store);
        SSLContext tls = SSLContext.getInstance("TLS");
        tls.init(null, trust.getTrustManagers(), null);
        return tls.getSocketFactory();
    }

    private static final class Profile {
        final int letterWidth, letterHeight, a4Width, a4Height, offset, threshold;

        Profile(byte[] bytes) throws IOException {
            Properties fields = new Properties();
            try { fields.load(new ByteArrayInputStream(bytes)); }
            catch (IllegalArgumentException invalid) { throw new IOException("PCL 配置格式不正确", invalid); }
            if (!"localprint-pcl5-v1".equals(fields.getProperty("format"))
                    || !"03f0:df2a".equals(fields.getProperty("device"))) throw new IOException("PCL 配置与设备不符");
            offset = number(fields,"offset",0,100);
            letterWidth = number(fields,"letterWidth",8,2550 - 2 * offset);
            a4Width = number(fields,"a4Width",8,2480 - 2 * offset);
            letterHeight = number(fields,"letterHeight",1,3300 - 2 * offset);
            a4Height = number(fields,"a4Height",1,3508 - 2 * offset);
            threshold = number(fields,"threshold",1,255);
            if (letterWidth % 8 != 0 || a4Width % 8 != 0) throw new IOException("PCL 栅格宽度必须按字节对齐");
        }

        private static int number(Properties fields, String key, int minimum, int maximum) throws IOException {
            try {
                int value = Integer.parseInt(fields.getProperty(key,""));
                if (value >= minimum && value <= maximum) return value;
            } catch (NumberFormatException invalid) {
                throw new IOException("PCL 配置参数无效 " + key, invalid);
            }
            throw new IOException("PCL 配置参数超出范围 " + key);
        }
    }
}
