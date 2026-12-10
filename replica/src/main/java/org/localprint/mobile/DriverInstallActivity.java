package org.localprint.mobile;

import android.app.Activity;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.widget.*;
import java.util.Locale;

public final class DriverInstallActivity extends Activity {
    private EditText url, sha;
    private TextView state, current, cache;
    private Button download, install;
    private SharedPreferences prefs;
    private final DriverUpdate update = DriverUpdate.INSTANCE;
    private final Runnable refreshListener = this::refresh;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved); setTitle("安装 PostScript 驱动");
        prefs=getSharedPreferences("postscript-source",0);
        String address = update.busy() ? update.address() : prefs.getString("url","");
        String digest = update.busy() ? update.digest() : prefs.getString("verified","");
        if (saved != null) { address=saved.getString("address",address); digest=saved.getString("digest",digest); }
        LinearLayout body=new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL);
        int pad=Math.round(16*getResources().getDisplayMetrics().density); body.setPadding(pad,pad,pad,pad);
        ScrollView scroll=new ScrollView(this); scroll.addView(body); setContentView(scroll);
        current=new TextView(this); body.addView(current);
        Button bundled=new Button(this); bundled.setText("从主程序安装内置 PostScript 驱动"); body.addView(bundled);
        bundled.setOnClickListener(v -> {
            try { BundledPostScript.install(this); }
            catch(Exception e) { state.setText("内置驱动安装未启动。 "+e.getMessage()); }
        });
        url=entry(body,"HTTPS 驱动 APK 地址",address);
        sha=entry(body,"管理员提供的 SHA-256",digest);
        download=new Button(this); download.setText("下载并校验驱动"); body.addView(download);
        install=new Button(this); install.setText("安装已校验驱动"); body.addView(install);
        state=new TextView(this); body.addView(state);
        cache=new TextView(this); body.addView(cache);
        download.setOnClickListener(v->fetch());
        install.setOnClickListener(v->launchInstaller());
    }

    private EditText entry(LinearLayout body,String hint,String value) {
        EditText edit=new EditText(this); edit.setSingleLine(); edit.setHint(hint); edit.setText(value);
        body.addView(edit); return edit;
    }

    @Override protected void onResume() {
        super.onResume();
        refresh();
    }
    @Override protected void onStart() {
        super.onStart();
        update.observe(refreshListener);
    }
    @Override protected void onStop() {
        update.remove(refreshListener);
        super.onStop();
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("address",url.getText().toString()); out.putString("digest",sha.getText().toString());
    }
    private void refresh() {
        String verified=prefs.getString("verified",null);
        boolean available=verified!=null && DriverApkProvider.file(this,verified).isFile();
        current.setText(PluginDriver.installed(this)?"同签名 PostScript 驱动已安装":"尚未安装配套 PostScript 驱动");
        download.setEnabled(!update.busy()); install.setEnabled(!update.busy() && available);
        url.setEnabled(!update.busy()); sha.setEnabled(!update.busy());
        cache.setText(available ? "可安装的缓存 SHA-256\n" + verified : "尚无已校验的驱动缓存");
        state.setText(update.status());
    }

    private void fetch() {
        String address=url.getText().toString().trim(), digest=sha.getText().toString().trim().toLowerCase(Locale.ROOT);
        if(!digest.matches("[0-9a-f]{64}")) { state.setText("请输入完整的 64 位 SHA-256"); return; }
        update.start(this,address,digest);
    }

    private void launchInstaller() {
        String verified=prefs.getString("verified",null);
        if(update.busy() || verified==null) return;
        try {
            PluginDriver.verifyApk(this,DriverApkProvider.file(this,verified));
            if(Build.VERSION.SDK_INT>=26 && !getPackageManager().canRequestPackageInstalls()) {
                state.setText("请允许本应用安装配套驱动，然后返回并再次点安装。");
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName())));
                return;
            }
            Uri file=new Uri.Builder().scheme("content").authority(DriverApkProvider.AUTH).appendPath(verified).build();
            Intent i=new Intent(Intent.ACTION_VIEW).setDataAndType(file,DriverApkProvider.MIME);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            i.setClipData(ClipData.newRawUri("PostScript",file));
            startActivity(i);
        } catch(Exception e) {state.setText("安装未启动。 "+e.getMessage());}
    }
}
