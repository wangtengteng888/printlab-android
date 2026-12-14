package org.localprint.mobile;

import android.content.Context;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.*;
import java.util.Properties;
import org.localprint.driver.pcl.PclRenderer;

final class PclDriver {
    private static final int MAX_PROFILE_BYTES = 4096;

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

    static boolean canDownload(Context app) { return false; }

    static String download(Context app) throws IOException {
        throw new IOException("离线版不支持下载配置。");
    }

    private static Profile installedProfile(Context app) throws IOException {
        try (InputStream in=app.getAssets().open("m329-pcl5.properties")) {
            return new Profile(readProfile(in));
        }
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
