package org.localprint.mobile;

import android.app.Activity;
import android.content.*;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import java.io.*;
import java.security.MessageDigest;
import java.util.Locale;

final class BundledPostScript {
    static void install(Activity activity) throws Exception {
        if (Build.VERSION.SDK_INT >= 26 && !activity.getPackageManager().canRequestPackageInstalls()) {
            activity.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + activity.getPackageName())));
            return;
        }
        File temp = File.createTempFile("usb-driver-", ".apk", activity.getCacheDir());
        try {
            MessageDigest hash = MessageDigest.getInstance("SHA-256");
            try (InputStream in = activity.getAssets().open("usb-postscript.apk");
                 OutputStream out = new FileOutputStream(temp)) {
                byte[] buffer = new byte[16384]; int n;
                while ((n = in.read(buffer)) != -1) { out.write(buffer,0,n); hash.update(buffer,0,n); }
            }
            PluginDriver.verifyApk(activity,temp);
            StringBuilder digest = new StringBuilder();
            for (byte b : hash.digest()) digest.append(String.format(Locale.ROOT,"%02x", b & 255));
            if (!temp.renameTo(DriverApkProvider.file(activity,digest.toString())))
                throw new IOException("无法准备 USB 驱动安装包");
            Uri uri = new Uri.Builder().scheme("content").authority(DriverApkProvider.AUTH)
                    .appendPath(digest.toString()).build();
            Intent installer = new Intent(Intent.ACTION_VIEW).setDataAndType(uri,DriverApkProvider.MIME);
            installer.setClipData(ClipData.newRawUri("USB driver",uri));
            installer.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            activity.startActivity(installer);
        } finally { temp.delete(); }
    }
}
