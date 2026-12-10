package org.localprint.mobile;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.*;
import java.io.*;

public final class PdfLayoutActivity extends Activity {
    private static final String[] SIZES = {"Letter", "A4", "A3", "B4 (JIS)", "L 3.5×5", "Ledger", "Legal", "Photo 4×6"};
    private static final int[][] POINTS = {{612,792},{595,842},{842,1191},{729,1032},{252,360},{1224,792},{612,1008},{288,432}};
    private static final String[] N = {"1","2","4","6","9"};
    private Uri input;
    private File ready;
    private EditText ranges;
    private Spinner size, count;
    private CheckBox reverse;
    private TextView status;
    private Button export;
    private LinearLayout body;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        setTitle("PDF 排版与导出");
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(16 * getResources().getDisplayMetrics().density);
        body.setPadding(pad,pad,pad,pad);
        ScrollView scroll = new ScrollView(this); scroll.addView(body); setContentView(scroll);
        button("选择源 PDF", () -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("application/pdf"), 1));
        size = spinner("输出纸张", SIZES);
        ranges = new EditText(this); ranges.setSingleLine(true); ranges.setHint("页码范围，如 1,3-5；留空表示全部");
        body.addView(ranges);
        count = spinner("每张纸的页数", N);
        reverse = new CheckBox(this); reverse.setText("反序输出源页"); body.addView(reverse);
        export = button("生成并另存为 PDF", this::prepare);
        status = new TextView(this); body.addView(status);
        if (state != null) {
            input = state.getParcelable("input"); ranges.setText(state.getString("range"));
            size.setSelection(state.getInt("size")); count.setSelection(state.getInt("count"));
            reverse.setChecked(state.getBoolean("reverse"));
            if (state.getString("file") != null) ready = new File(getCacheDir(), state.getString("file"));
        }
        if (input != null) status.setText(input.getLastPathSegment());
    }

    private Button button(String title, Runnable action) {
        Button b = new Button(this); b.setText(title); body.addView(b); b.setOnClickListener(v -> action.run()); return b;
    }

    private Spinner spinner(String title, String[] options) {
        TextView label = new TextView(this); label.setText(title); body.addView(label);
        Spinner field = new Spinner(this);
        field.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, options));
        body.addView(field); return field;
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putParcelable("input", input);
        out.putString("range", ranges.getText().toString());
        out.putInt("size", size.getSelectedItemPosition()); out.putInt("count", count.getSelectedItemPosition());
        out.putBoolean("reverse", reverse.isChecked());
        if (ready != null) out.putString("file", ready.getName());
    }

    private static void copy(InputStream source, OutputStream destination) throws IOException {
        try (InputStream in = source; OutputStream out = destination) {
            if (in == null || out == null) throw new IOException("无法打开文件");
            byte[] bytes = new byte[32768]; int length;
            while ((length = in.read(bytes)) != -1) out.write(bytes, 0, length);
        }
    }

    private void prepare() {
        if (input == null) { status.setText("请先选择源 PDF"); return; }
        final Uri selected = input;
        final int[] paper = POINTS[size.getSelectedItemPosition()];
        final int n = Integer.parseInt(N[count.getSelectedItemPosition()]);
        final String range = ranges.getText().toString();
        final boolean reversed = reverse.isChecked();
        status.setText("正在排版…"); export.setEnabled(false);
        new Thread(() -> {
            File source = null, output = null;
            try {
                source = File.createTempFile("layout-src-", ".pdf", getCacheDir());
                output = File.createTempFile("layout-out-", ".pdf", getCacheDir());
                copy(getContentResolver().openInputStream(selected), new FileOutputStream(source));
                SheetRenderer.export(source, output, paper[0], paper[1], n, reversed, range);
                final File result = output;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) { result.delete(); return; }
                    ready = result;
                    startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/pdf")
                            .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"打印输出.pdf"), 2);
                });
            } catch (Exception e) {
                if (output != null) output.delete();
                runOnUiThread(() -> { export.setEnabled(true); status.setText("排版失败。 " + e.getMessage()); });
            } finally { if (source != null) source.delete(); }
        }, "pdf-layout").start();
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        Uri uri = result == RESULT_OK && data != null ? data.getData() : null;
        if (request == 1 && uri != null) {
            input = uri; status.setText(uri.getLastPathSegment()); return;
        }
        if (request == 2 && ready != null) {
            final File file = ready; ready = null;
            if (uri == null) {
                file.delete(); export.setEnabled(true); status.setText("已取消保存"); return;
            }
            export.setEnabled(false);
            new Thread(() -> {
                String resultText;
                try {
                    copy(new FileInputStream(file), getContentResolver().openOutputStream(uri, "wt"));
                    resultText = "已保存 PDF";
                } catch (Exception e) { resultText = "保存失败，请检查目标文件。 " + e.getMessage(); }
                finally { file.delete(); }
                final String message = resultText;
                runOnUiThread(() -> { export.setEnabled(true); status.setText(message); });
            }, "save-layout").start();
        }
    }
}
