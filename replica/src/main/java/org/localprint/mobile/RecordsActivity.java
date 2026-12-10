package org.localprint.mobile;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.os.Bundle;
import android.provider.*;
import android.net.Uri;
import android.util.SparseBooleanArray;
import android.widget.*;
import java.text.DateFormat;
import java.util.*;

/** User chooses which device records to include in their printable document. */
public final class RecordsActivity extends Activity {
    private ListView list;
    private TextView status;
    private Button include;
    private String source, permission, title;
    private final Calendar month = Calendar.getInstance();
    private Cursor records;
    private int generation;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        source = getIntent().getStringExtra("source");
        if ("calendar".equals(source)) { title = "日历"; permission = Manifest.permission.READ_CALENDAR; }
        else if ("calls".equals(source)) { title = "通话记录"; permission = Manifest.permission.READ_CALL_LOG; }
        else if ("sms".equals(source)) { title = "短信"; permission = Manifest.permission.READ_SMS; }
        else { finish(); return; }
        setTitle(title);
        if (state != null) month.setTimeInMillis(state.getLong("month", month.getTimeInMillis()));
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        setContentView(body);
        if ("calendar".equals(source)) {
            LinearLayout bar = new LinearLayout(this);
            body.addView(bar);
            for (int delta : new int[]{-1,1}) {
                Button change = new Button(this);
                change.setText(delta < 0 ? "上个月" : "下个月");
                bar.addView(change);
                change.setOnClickListener(v -> { month.add(Calendar.MONTH, delta); load(); });
            }
        }
        status = new TextView(this);
        body.addView(status);
        list = new ListView(this);
        list.setChoiceMode(ListView.CHOICE_MODE_MULTIPLE);
        body.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        include = new Button(this);
        include.setText("预览所选记录");
        include.setEnabled(false);
        include.setOnClickListener(v -> accept());
        body.addView(include);
        if (android.os.Build.VERSION.SDK_INT >= 23 && checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{permission}, 1);
        else load();
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(request, permissions, grants);
        if (request == 1 && grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED) load();
        else status.setText("未取得读取权限。可在系统设置中授权后重新打开。");
    }

    private Cursor query(long monthTime) {
        Uri uri;
        String[] fields;
        String order;
        if ("calendar".equals(source)) {
            Calendar start = Calendar.getInstance();
            start.setTimeInMillis(monthTime);
            start.set(Calendar.DAY_OF_MONTH, 1);
            start.set(Calendar.HOUR_OF_DAY, 0);
            start.set(Calendar.MINUTE, 0);
            start.set(Calendar.SECOND, 0);
            start.set(Calendar.MILLISECOND, 0);
            Uri.Builder builder = CalendarContract.Instances.CONTENT_URI.buildUpon();
            ContentUris.appendId(builder, start.getTimeInMillis());
            start.add(Calendar.MONTH, 1);
            ContentUris.appendId(builder, start.getTimeInMillis() - 1);
            uri = builder.build();
            fields = new String[]{"_id", "begin", "title", "eventLocation", "end", "allDay"};
            order = "begin ASC";
        } else if ("calls".equals(source)) {
            uri = CallLog.Calls.CONTENT_URI;
            fields = new String[]{"_id", "date", "number", "name", "duration", "type"};
            order = "date DESC";
        } else {
            uri = Telephony.Sms.CONTENT_URI;
            fields = new String[]{"_id", "date", "address", "body", "type"};
            order = "date DESC";
        }
        return getContentResolver().query(uri, fields, null, null, order);
    }

    private void load() {
        int task = ++generation;
        include.setEnabled(false);
        list.setAdapter(null);
        if (records != null) { records.close(); records = null; }
        status.setText("正在读取…");
        long when = month.getTimeInMillis();
        new Thread(() -> {
            Cursor result = null;
            try {
                result = query(when);
                if (result == null) throw new IllegalStateException("设备未提供此类记录");
                int count = result.getCount();
                Cursor cursor = result;
                runOnUiThread(() -> display(task, cursor, count));
            } catch (Exception e) {
                if (result != null) result.close();
                runOnUiThread(() -> { if (task == generation) status.setText("读取失败。 " + e.getMessage()); });
            }
        }, "record-query").start();
    }

    private void display(int task, Cursor cursor, int count) {
        if (task != generation) { cursor.close(); return; }
        records = cursor;
        list.clearChoices();
        String prefix = "calendar".equals(source)
                ? month.get(Calendar.YEAR) + " 年 " + (1 + month.get(Calendar.MONTH)) + " 月 · " : "";
        status.setText(prefix + count + " 条记录");
        list.setAdapter(new ResourceCursorAdapter(this, android.R.layout.simple_list_item_multiple_choice,
                cursor, 0) {
            @Override public void bindView(android.view.View row, Context context, Cursor item) {
                ((TextView) row).setText(format(item));
            }
        });
        include.setEnabled(count > 0);
    }

    private String format(Cursor c) {
        DateFormat date = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT);
        boolean allDay = "calendar".equals(source) && c.getInt(5) == 1;
        if (allDay) {
            date = DateFormat.getDateInstance();
            date.setTimeZone(TimeZone.getTimeZone("UTC"));
        }
        String start = date.format(new Date(c.getLong(1)));
        String label = c.isNull(2) ? "" : c.getString(2);
        String detail = c.isNull(3) ? "" : c.getString(3);
        if ("calendar".equals(source))
            return label + "\n" + start + " – " + date.format(new Date(c.getLong(4) - (allDay ? 1 : 0))) + " " + detail;
        if ("calls".equals(source)) {
            String[] types = {"", "来电", "去电", "未接", "语音留言", "拒接", "拦截", "转接"};
            int type = c.getInt(5);
            return start + "  " + (type > 0 && type < types.length ? types[type] : "通话")
                    + "  " + label + " " + detail + "  " + c.getLong(4) + " 秒";
        }
        return start + "  " + (c.getInt(4) == 1 ? "收到" : "发送/草稿") + "  " + label + "\n" + detail;
    }

    private void accept() {
        StringBuilder text = new StringBuilder();
        SparseBooleanArray checked = list.getCheckedItemPositions();
        for (int i = 0; i < checked.size(); i++) {
            if (checked.valueAt(i) && records.moveToPosition(checked.keyAt(i))) text.append(format(records)).append("\n\n");
            if (text.length() > 120000) { status.setText("所选内容太长，请分批打印"); return; }
        }
        if (text.length() == 0) { status.setText("请勾选要打印的记录"); return; }
        setResult(RESULT_OK, new Intent().putExtra(Intent.EXTRA_TITLE, title).putExtra(Intent.EXTRA_TEXT, text.toString()));
        finish();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state); state.putLong("month", month.getTimeInMillis());
    }
    @Override protected void onDestroy() {
        generation++; list.setAdapter(null); if (records != null) records.close(); super.onDestroy();
    }
}
