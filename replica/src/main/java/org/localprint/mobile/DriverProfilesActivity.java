package org.localprint.mobile;

import android.app.*;
import android.content.*;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.widget.*;
import java.util.List;

public final class DriverProfilesActivity extends Activity {
    private EditText url, checksum, model;
    private TextView status, catalogInfo;
    private Button download, match, browse;
    private DriverCatalogStore store;
    private DriverCatalogStore.Snapshot snapshot;
    private Update update;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        setTitle("服务器机型配置");
        store = DriverCatalogStore.get(this);
        update = (Update)getLastNonConfigurationInstance();
        if (update == null) update = new Update();
        update.screen = this;
        ScrollView scroll = new ScrollView(this);
        LinearLayout form = new LinearLayout(this);
        int pad = (int)(16*getResources().getDisplayMetrics().density);
        form.setPadding(pad,pad,pad,pad); form.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(form); setContentView(scroll);
        url = field(form,"HTTPS 目录文件地址");
        url.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        checksum = field(form,"由管理员另行提供的 SHA-256");
        checksum.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        download = button(form,"下载并验证",this::fetch);
        status = new TextView(this); form.addView(status);
        catalogInfo = new TextView(this); form.addView(catalogInfo);
        model = field(form,"完整型号或别名");
        match = button(form,"使用匹配机型",this::matchModel);
        browse = button(form,"从列表选择",this::choose);
        refresh();
        if (state != null) {
            url.setText(state.getString("url")); checksum.setText(state.getString("pin")); model.setText(state.getString("model"));
        } else if (snapshot != null) {
            url.setText(snapshot.url); checksum.setText(snapshot.pin);
        }
    }

    private EditText field(LinearLayout form,String hint) {
        EditText value = new EditText(this);
        value.setSingleLine(); value.setHint(hint); form.addView(value); return value;
    }
    private Button button(LinearLayout form,String label,Runnable action) {
        Button b = new Button(this); b.setText(label); form.addView(b); b.setOnClickListener(v -> action.run()); return b;
    }
    private void refresh() {
        snapshot = null;
        try { snapshot = store.read(); }
        catch (Exception e) { update.message = "无法读取缓存。 " + e.getMessage(); }
        String info = "尚未下载机型配置。";
        if (snapshot != null) info = "本地可用 " + snapshot.catalog.profiles.size() + " 项配置\n" + snapshot.url
                + "\nSHA-256 " + snapshot.pin;
        catalogInfo.setText(info);
        status.setText(update.message);
        download.setEnabled(!update.busy);
        match.setEnabled(!update.busy && snapshot != null);
        browse.setEnabled(!update.busy && snapshot != null);
    }
    private void fetch() {
        final String address = url.getText().toString(), pin = checksum.getText().toString();
        update.start(store, address, pin); refresh();
    }
    private void matchModel() {
        DriverCatalog.Profile p = snapshot.catalog.findModel(model.getText().toString());
        if (p == null) { status.setText("目录中没有匹配此型号的配置。请核对型号或更新目录。"); return; }
        apply(p);
    }
    private void choose() {
        List<DriverCatalog.Profile> list = snapshot.catalog.profiles;
        String[] labels = new String[list.size()];
        for (int i=0; i<labels.length; i++)
            labels[i] = list.get(i).label() + "\n" + android.text.TextUtils.join(" / ",list.get(i).models);
        new AlertDialog.Builder(this).setTitle("选择机型配置").setItems(labels,(d,i) -> apply(list.get(i)))
                .setNegativeButton("取消",null).show();
    }
    private void apply(DriverCatalog.Profile p) {
        try {
            DriverCatalogStore.Snapshot latest = store.read();
            if (latest == null || !latest.pin.equals(snapshot.pin)) {
                update.message = "目录已更新，请重新选择。"; refresh(); return;
            }
            SharedPreferences choice = getSharedPreferences("direct_driver",MODE_PRIVATE);
            if (!choice.edit().putString("id",p.id).putString("pin",snapshot.pin).commit()) {
                status.setText("无法保存所选机型"); return;
            }
            setResult(RESULT_OK); finish();
        } catch (Exception e) { status.setText("无法选择机型。 " + e.getMessage()); }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("url",url.getText().toString()); state.putString("pin",checksum.getText().toString());
        state.putString("model",model.getText().toString());
    }
    @Override public Object onRetainNonConfigurationInstance() { return update; }
    @Override protected void onDestroy() {
        if (update.screen == this) update.screen = null;
        super.onDestroy();
    }
    private static final class Update {
        DriverProfilesActivity screen;
        boolean busy;
        String message = "";
        void start(DriverCatalogStore store, String url, String pin) {
            if (busy) return;
            busy = true; message = "正在下载并核对目录…";
            long generation = store.beginUpdate();
            new Thread(() -> {
                String result;
                try {
                    DriverCatalogStore.Snapshot saved = store.update(generation,url,pin);
                    result = "已验证并缓存 " + saved.catalog.profiles.size() + " 项机型配置。";
                } catch (Exception e) { result = "更新失败。 " + e.getMessage(); }
                final String text = result;
                new Handler(Looper.getMainLooper()).post(() -> {
                    busy = false; message = text;
                    if (screen != null) screen.refresh();
                });
            }, "driver-catalog-download").start();
        }
    }
}