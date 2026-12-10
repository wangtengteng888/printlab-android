package org.localprint.mobile;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import android.os.SystemClock;
import javax.net.ssl.HttpsURLConnection;
import java.io.*;
import java.net.*;
import java.security.*;
import java.util.Locale;

/** The verified catalog is one SQLite row. Readers keep the old row until replacement commits. */
final class DriverCatalogStore extends SQLiteOpenHelper {
    private static DriverCatalogStore instance;
    private long generation;
    private Snapshot cached;

    static synchronized DriverCatalogStore get(Context c) {
        if (instance == null) instance = new DriverCatalogStore(c.getApplicationContext());
        return instance;
    }
    private DriverCatalogStore(Context c) { super(c, "driver-catalog.db", null, 1); }
    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE catalog (id INTEGER PRIMARY KEY CHECK(id=1), url TEXT NOT NULL, pin TEXT NOT NULL, body BLOB NOT NULL)");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int old,int next) {
        throw new IllegalStateException("未知机型目录数据库版本");
    }
    static final class Snapshot {
        final String url, pin;
        final DriverCatalog catalog;
        Snapshot(String url, String pin, DriverCatalog catalog) {
            this.url = url; this.pin = pin; this.catalog = catalog;
        }
    }
    static String digest(byte[] body) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(body);
            StringBuilder out = new StringBuilder(64);
            for (byte b : hash) out.append(Character.forDigit((b & 255) >> 4,16)).append(Character.forDigit(b & 15,16));
            return out.toString();
        } catch (NoSuchAlgorithmException e) { throw new AssertionError(e); }
    }
    synchronized Snapshot read() throws IOException {
        if (cached != null) return cached;
        try (Cursor c = getReadableDatabase().rawQuery("SELECT url,pin,body FROM catalog WHERE id=1", null)) {
            if (!c.moveToFirst()) return null;
            byte[] body = c.getBlob(2);
            String pin = c.getString(1);
            if (!digest(body).equals(pin)) throw new IOException("已缓存目录的 SHA-256 校验失败");
            cached = new Snapshot(c.getString(0),pin,DriverCatalog.parse(body));
            return cached;
        }
    }
    synchronized long beginUpdate() { return ++generation; }

    Snapshot update(long task, String address, String expected) throws Exception {
        String pin = expected.trim().toLowerCase(Locale.ROOT);
        if (!pin.matches("[a-f0-9]{64}")) throw new IOException("请输入独立渠道提供的 64 位 SHA-256");
        URL url = new URI(address.trim()).toURL();
        if (!"https".equalsIgnoreCase(url.getProtocol()) || url.getHost().isEmpty()
                || url.getUserInfo() != null || url.getRef() != null)
            throw new IOException("请输入不含账号、密码或片段的 HTTPS 文件地址");
        byte[] body = download(url);
        if (!digest(body).equals(pin)) throw new IOException("实际文件与给定 SHA-256 不匹配");
        Snapshot next = new Snapshot(url.toString(),pin,DriverCatalog.parse(body));
        synchronized (this) {
            if (task != generation) throw new IOException("更新已被较新的请求取代");
            ContentValues row = new ContentValues();
            row.put("id",1); row.put("url",next.url); row.put("pin",pin); row.put("body",body);
            if (getWritableDatabase().replaceOrThrow("catalog",null,row) != 1) throw new IOException("无法保存目录");
            cached = next;
        }
        return next;
    }

    private static byte[] download(URL url) throws IOException {
        HttpsURLConnection c = (HttpsURLConnection)url.openConnection();
        try {
            c.setConnectTimeout(8000); c.setReadTimeout(10000); c.setUseCaches(false);
            c.setInstanceFollowRedirects(false); c.setRequestProperty("Accept-Encoding","identity");
            int status = c.getResponseCode();
            if (status != 200) throw new IOException("目录服务器 HTTP " + status);
            if (c.getContentLength() > DriverCatalog.MAX_BYTES) throw new IOException("目录超过 1 MiB");
            long deadline = SystemClock.elapsedRealtime() + 45000;
            try (InputStream in = c.getInputStream(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                byte[] buf = new byte[8192]; int n;
                while ((n = in.read(buf)) != -1) {
                    if (SystemClock.elapsedRealtime() > deadline) throw new IOException("下载超时");
                    if (bytes.size() > DriverCatalog.MAX_BYTES - n) throw new IOException("目录超过 1 MiB");
                    bytes.write(buf,0,n);
                }
                return bytes.toByteArray();
            }
        } finally { c.disconnect(); }
    }
}