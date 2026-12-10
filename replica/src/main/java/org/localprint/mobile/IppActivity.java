package org.localprint.mobile;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.widget.*;
import java.io.*;

public final class IppActivity extends Activity {
    private EditText queue;
    private TextView selected, status;
    private Button send;
    private Uri pdf;
    private PrinterDiscovery discovery;
    private Submission submission;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        setTitle("网络打印机 · IPP");
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(16 * getResources().getDisplayMetrics().density);
        body.setPadding(pad, pad, pad, pad);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(body);
        setContentView(scroll);
        queue = new EditText(this);
        queue.setSingleLine(true);
        queue.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        queue.setHint("ipp://打印机地址/ipp/print");
        queue.setText(state == null ? getSharedPreferences("print_service", 0).getString("queue", "") : state.getString("queue"));
        body.addView(queue);
        discovery = new PrinterDiscovery(this, address -> queue.setText(address));
        button(body, "查找局域网 IPP 打印机", () -> discovery.show());
        button(body, "保存为系统打印服务队列", () -> {
            String value = queue.getText().toString().trim();
            try {
                java.net.URI endpoint = new java.net.URI(value);
                if (!("ipp".equalsIgnoreCase(endpoint.getScheme()) || "ipps".equalsIgnoreCase(endpoint.getScheme()))
                        || endpoint.getHost() == null || endpoint.getUserInfo() != null
                        || endpoint.getRawFragment() != null || endpoint.getPort() > 65535)
                    throw new IllegalArgumentException();
                getSharedPreferences("print_service", 0).edit().putString("queue", value).apply();
                status.setText("已保存队列。可在系统打印设置中启用本地打印。");
            } catch (Exception invalid) { status.setText("请输入有效的 ipp:// 或 ipps:// 队列地址"); }
        });
        button(body, "选择 PDF", () -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/pdf");
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(intent, 1);
        });
        selected = new TextView(this);
        body.addView(selected);
        pdf = state == null ? null : state.getParcelable("pdf");
        showDocument();
        send = button(body, "发送到此队列", this::submit);
        status = new TextView(this);
        body.addView(status);
        submission = (Submission) getLastNonConfigurationInstance();
        if (submission == null) submission = new Submission();
        submission.screen = this;
        showStatus();
    }

    private Button button(LinearLayout body, String caption, Runnable action) {
        Button button = new Button(this);
        button.setText(caption);
        body.addView(button);
        button.setOnClickListener(v -> action.run());
        return button;
    }

    private void showDocument() {
        selected.setText(pdf == null ? "尚未选择文件" : pdf.getLastPathSegment());
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == 1 && result == RESULT_OK && data != null && data.getData() != null) {
            pdf = data.getData();
            showDocument();
        }
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("queue", queue.getText().toString());
        out.putParcelable("pdf", pdf);
    }

    @Override public Object onRetainNonConfigurationInstance() { return submission; }
    @Override protected void onDestroy() {
        discovery.stop();
        submission.screen = null;
        super.onDestroy();
    }

    private void showStatus() {
        send.setEnabled(!submission.busy);
        status.setText(submission.message);
    }

    private void submit() {
        if (pdf == null) { status.setText("请先选择一个 PDF"); return; }
        String address = queue.getText().toString().trim();
        submission.start(getApplicationContext().getContentResolver(), pdf, address);
    }

    private static final class Submission {
        IppActivity screen;
        boolean busy;
        String message = "";
        void start(ContentResolver files, Uri uri, String queue) {
            if (busy) return;
            busy = true;
            message = "正在提交…";
            screen.showStatus();
            new Thread(() -> {
                String result;
                try (android.content.res.AssetFileDescriptor file = files.openAssetFileDescriptor(uri, "r")) {
                    if (file == null) throw new IOException("文档不可用");
                    try (InputStream input = file.createInputStream()) {
                        result = "队列已接受，作业编号 " + IppClient.printPdf(queue, input, file.getLength());
                    }
                } catch (Exception e) { result = "提交未确认，请检查队列后再重试。 " + e.getMessage(); }
                final String text = result;
                new Handler(Looper.getMainLooper()).post(() -> {
                    busy = false; message = text; if (screen != null) screen.showStatus();
                });
            }, "ipp-submit").start();
        }
    }
}
