package org.localprint.mobile;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Set;

/** Download ownership is process-wide. Visible activities observe the result on the main thread. */
final class DriverUpdate {
    static final DriverUpdate INSTANCE = new DriverUpdate();
    private final Set<Runnable> observers = new LinkedHashSet<>();
    private boolean busy;
    private String address = "", digest = "", status = "";

    boolean busy() { return busy; }
    String address() { return address; }
    String digest() { return digest; }
    String status() { return status; }
    void observe(Runnable observer) { observers.add(observer); }
    void remove(Runnable observer) { observers.remove(observer); }

    // All state transitions, including completion, run on the main thread.
    void start(Context context, String source, String expected) {
        if (busy) return;
        Context app = context.getApplicationContext();
        busy = true;
        address = source;
        digest = expected;
        status = "正在下载和校验…";
        notifyObservers();
        new Thread(() -> {
            String result;
            try {
                DriverDownload.fetch(app,source,expected);
                SharedPreferences prefs = app.getSharedPreferences("postscript-source", Context.MODE_PRIVATE);
                if (!prefs.edit().putString("url",source).putString("verified",expected).commit())
                    throw new IOException("无法保存验证记录");
                result = "包名、签名及 SHA-256 已通过，可安装。";
            } catch (Exception e) { result = "下载未完成。 " + e.getMessage(); }
            final String message = result;
            new Handler(Looper.getMainLooper()).post(() -> {
                busy = false;
                status = message;
                notifyObservers();
            });
        }, "driver-download").start();
    }
    private void notifyObservers() {
        for (Runnable observer : new ArrayList<>(observers)) observer.run();
    }
}