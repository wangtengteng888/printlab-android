package org.localprint.mobile;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.*;
import android.content.pm.PackageManager;
import android.hardware.usb.*;
import android.net.Uri;
import android.os.*;
import android.text.InputType;
import android.widget.*;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

public final class DirectDeviceActivity extends Activity {
    private static final String USB_ACCESS = "org.localprint.mobile.direct.USB_ACCESS";
    private static final int PICK = 1, BLUETOOTH_ACCESS = 2;
    private Uri file;
    private String kind = "", device = "", display = "";
    private int port = 9100;
    private DirectHardware hardware;
    private LinearLayout form;
    private TextView summary;
    private Button send;
    private Spinner format, dots;
    private TextView profileInfo;
    private Button manual;
    private DriverCatalog.Profile profile;
    private boolean requireProfile;
    private Job job;
    private final BroadcastReceiver usbPermission = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (USB_ACCESS.equals(intent.getAction())) {
                job.message = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                        ? "USB 已授权，请点发送。" : "未获得 USB 权限。";
                refresh();
            }
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        setTitle("直连打印机");
        hardware = new DirectHardware(this);
        job = (Job) getLastNonConfigurationInstance();
        if (job == null) job = new Job();
        job.screen = this;
        if (state != null) {
            file = state.getParcelable("file");
            kind = state.getString("kind", ""); device = state.getString("device", "");
            display = state.getString("display", ""); port = state.getInt("port", 9100);
        }
        ScrollView scroll = new ScrollView(this);
        form = new LinearLayout(this); form.setOrientation(LinearLayout.VERTICAL);
        int pad = (int)(16 * getResources().getDisplayMetrics().density);
        form.setPadding(pad,pad,pad,pad); scroll.addView(form); setContentView(scroll);
        TextView note = new TextView(this);
        note.setText("按打印机支持的语言发送文件。ESC/POS 和 ZPL 使用黑白点阵；PostScript 由已安装的驱动转换。");
        form.addView(note);
        format = choices(new String[]{"原样传送 PDF / 文本", "ESC/POS 点阵（GS v 0）", "ZPL 标签", "使用已安装的 PostScript 驱动"});
        dots = choices(new String[]{"384 点纸宽", "576 点纸宽", "832 点纸宽"});
        format.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> p, android.view.View v, int position, long id) {
                if (send != null) refresh();
            }
            public void onNothingSelected(AdapterView<?> p) {}
        });
        if (state != null) { format.setSelection(state.getInt("fmt")); dots.setSelection(state.getInt("dots")); }
        button("服务器机型配置", () -> startActivity(new Intent(this,DriverProfilesActivity.class)));
        button("安装或管理 PostScript 驱动", () -> startActivity(new Intent(this,DriverInstallActivity.class)));
        profileInfo = new TextView(this); form.addView(profileInfo);
        manual = button("改用手动设置", () -> {
            getSharedPreferences("direct_driver",MODE_PRIVATE).edit().clear().apply();
            loadSelectedProfile(); refresh();
        });
        button("输入 TCP 打印机地址", this::chooseTcp);
        button("选择已配对的蓝牙设备（SPP）", () -> chooseDevice(true));
        button("USB 自动识别与驱动安装", () -> startActivity(new Intent(this,UsbPrintActivity.class)));
        button("手动选择 USB 打印设备和语言", () -> chooseDevice(false));
        button("选择 PDF 或纯文本", () -> {
            Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE);
            if (requireProfile || format.getSelectedItemPosition() != 0) picker.setType("application/pdf");
            else picker.setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/pdf","text/plain"});
            startActivityForResult(picker, PICK);
        });
        summary = new TextView(this); form.addView(summary);
        send = button("发送所选文件", this::submit); refresh();
        IntentFilter filter = new IntentFilter(USB_ACCESS);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(usbPermission, filter, RECEIVER_NOT_EXPORTED);
        else registerReceiver(usbPermission, filter);
    }

    private Button button(String label, Runnable action) {
        Button b = new Button(this); b.setText(label); form.addView(b);
        b.setOnClickListener(v -> { if (!job.busy) action.run(); });
        return b;
    }

    private Spinner choices(String[] values) {
        Spinner s = new Spinner(this);
        s.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, values));
        form.addView(s);
        return s;
    }

    private void select(String mode, String key, String name) {
        kind = mode; device = key; display = name; job.message = ""; refresh();
    }

    private void chooseTcp() {
        LinearLayout fields = new LinearLayout(this); fields.setOrientation(LinearLayout.VERTICAL);
        EditText host = new EditText(this); host.setSingleLine(true); host.setHint("主机名或 IP");
        host.setText(getPreferences(0).getString("host", ""));
        EditText number = new EditText(this); number.setInputType(InputType.TYPE_CLASS_NUMBER);
        number.setText(Integer.toString(getPreferences(0).getInt("port", 9100)));
        fields.addView(host); fields.addView(number);
        new AlertDialog.Builder(this).setTitle("RAW TCP 地址").setView(fields)
                .setNegativeButton("取消", null).setPositiveButton("使用", (d,w) -> {
                    String h = host.getText().toString().trim();
                    try {
                        int value = Integer.parseInt(number.getText().toString());
                        if (h.isEmpty() || h.contains("/") || value < 1 || value > 65535) throw new NumberFormatException();
                        port = value; getPreferences(0).edit().putString("host", h).putInt("port", port).apply();
                        select("tcp", h, h + " · TCP " + port);
                    } catch (NumberFormatException e) { message("请输入主机名或 IP，以及 1 到 65535 的端口。"); }
                }).show();
    }

    private void chooseDevice(boolean bt) {
        if (bt && Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, BLUETOOTH_ACCESS);
            return;
        }
        try {
            List<DirectHardware.Target> choices = hardware.devices(bt);
            if (choices.isEmpty()) { message(bt ? "未发现已配对设备，请先在系统设置中配对。" : "未连接具有打印接口的 USB 设备。"); return; }
            String[] labels = new String[choices.size()];
            for (int i = 0; i < labels.length; i++) labels[i] = choices.get(i).name;
            new AlertDialog.Builder(this).setTitle(bt ? "已配对设备" : "USB 打印设备").setItems(labels, (d,i) ->
                select(bt ? "bt" : "usb", choices.get(i).key, labels[i])).show();
        } catch (Exception e) { message(e.getMessage()); }
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request,permissions,results);
        if (request == BLUETOOTH_ACCESS && results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) chooseDevice(true);
        else if (request == BLUETOOTH_ACCESS) message("读取已配对设备需要“附近的设备”权限。");
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request,result,data);
        if (request == PICK && result == RESULT_OK && data != null && data.getData() != null) {
            file = data.getData(); job.message = ""; refresh();
        }
    }

    private void submit() {
        if (job.busy || file == null || kind.isEmpty()) return;
        try {
            loadSelectedProfile(); refresh();
            if (requireProfile && profile == null) return;
            if (kind.equals("usb")) {
                UsbDevice usb = hardware.usb(device);
                if (!hardware.manager().hasPermission(usb)) {
                    Intent intent = new Intent(USB_ACCESS).setPackage(getPackageName());
                    int flags = Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0;
                    hardware.manager().requestPermission(usb, PendingIntent.getBroadcast(this, 0, intent, flags));
                    message("请在系统对话框中授权 USB 访问。"); return;
                }
            }
            int mode = profile != null ? profile.mode : format.getSelectedItemPosition();
            int width = profile != null ? profile.width : new int[]{384,576,832}[dots.getSelectedItemPosition()];
            if (mode == 3 && !PluginDriver.installed(this)) {
                message("先通过「安装或管理 PostScript 驱动」安装匹配签名的驱动。"); return;
            }
            job.start(this,file,kind,device,port,mode,width,profile != null && mode == 0);
        } catch (Exception e) { message(e.getMessage()); }
    }

    private void message(String s) { job.message = s == null ? "操作失败" : s; refresh(); }

    @Override protected void onResume() {
        super.onResume(); loadSelectedProfile(); refresh();
    }
    private void loadSelectedProfile() {
        SharedPreferences choice = getSharedPreferences("direct_driver",MODE_PRIVATE);
        String id = choice.getString("id","");
        profile = null; requireProfile = !id.isEmpty();
        String label = "手动选择打印语言";
        if (requireProfile) {
            label = "所选机型的目录已变化，请重新选择机型或改用手动设置。";
            try {
                DriverCatalogStore.Snapshot s = DriverCatalogStore.get(this).read();
                if (s != null && s.pin.equals(choice.getString("pin",""))) profile = s.catalog.findId(id);
                if (profile != null) {
                    label = "使用机型配置　" + profile.label() + "（" + profile.id + "）";
                    format.setSelection(profile.mode);
                    if (profile.mode != 0) dots.setSelection(profile.width == 384 ? 0 : (profile.width == 576 ? 1 : 2));
                }
            } catch (Exception e) { label = "机型缓存无法读取。 " + e.getMessage(); }
        }
        profileInfo.setText(label);
    }

    private void refresh() {
        summary.setText("目标：" + (display.isEmpty() ? "待选择" : display) + "\n文件：" +
                (file == null ? "待选择" : file.getLastPathSegment()) + "\n" + job.message);
        for (int i = 0; i < form.getChildCount(); i++) {
            if (form.getChildAt(i) instanceof Button) form.getChildAt(i).setEnabled(!job.busy);
        }
        manual.setVisibility(requireProfile ? android.view.View.VISIBLE : android.view.View.GONE);
        format.setEnabled(!job.busy && !requireProfile);
        int formatIndex = format.getSelectedItemPosition();
        dots.setEnabled(!job.busy && !requireProfile && (formatIndex == 1 || formatIndex == 2));
        send.setEnabled(!job.busy && file != null && !kind.isEmpty() && (!requireProfile || profile != null));
    }

    @Override protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b); b.putParcelable("file",file); b.putString("kind",kind);
        b.putString("device",device); b.putString("display",display); b.putInt("port",port);
        b.putInt("fmt",format.getSelectedItemPosition()); b.putInt("dots",dots.getSelectedItemPosition());
    }
    @Override public Object onRetainNonConfigurationInstance() { return job; }
    @Override protected void onDestroy() {
        unregisterReceiver(usbPermission); if (job.screen == this) job.screen = null; super.onDestroy();
    }

    private static final class Job {
        DirectDeviceActivity screen;
        boolean busy;
        String message = "";
        void start(Context context, Uri uri, String kind, String key, int port, int mode, int width, boolean pdfOnly) {
            busy = true; message = "正在发送…"; screen.refresh();
            Context app = context.getApplicationContext();
            new Thread(() -> {
                String result;
                try (InputStream input = mode == 3 ? PluginDriver.open(app,uri) : ThermalRaster.open(app, uri, mode, width)) {
                    if (input == null) throw new IOException("打不开所选文档");
                    java.io.BufferedInputStream buffered = new java.io.BufferedInputStream(input);
                    if (pdfOnly) {
                        buffered.mark(5);
                        for (char ch : "%PDF-".toCharArray())
                            if (buffered.read() != ch) throw new IOException("此机型配置需要 PDF 文件");
                        buffered.reset();
                    }
                    long n = kind.equals("tcp") ? DirectStream.tcp(buffered, key, port)
                            : new DirectHardware(app).send(kind.equals("bt"), key, buffered);
                    result = "已写入传输通道 " + n + " 字节。请在打印机确认输出。";
                } catch (Exception e) { result = "发送未完成，请检查设备再重试。 " + e.getMessage(); }
                final String text = result;
                new Handler(Looper.getMainLooper()).post(() -> { busy=false; message=text; if(screen!=null) screen.refresh(); });
            }, "direct-print").start();
        }
    }
}
