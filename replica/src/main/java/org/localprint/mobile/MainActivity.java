package org.localprint.mobile;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.view.View;
import android.widget.*;
import java.util.ArrayList;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final int FILE = 1, PHOTO = 2, CONTACT = 3, RECORD = 4;
    private LinearLayout list;
    private android.content.SharedPreferences prefs;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("printing", MODE_PRIVATE);
        setTitle(getApplicationInfo().loadLabel(getPackageManager()));
        ScrollView scroll = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        int pad = (int)(16 * getResources().getDisplayMetrics().density);
        list.setPadding(pad, pad, pad, pad);
        scroll.addView(list);
        setContentView(scroll);
        button("USB 直连打印", v -> startActivity(new Intent(this,UsbPrintActivity.class)));
        button("照片", v -> pick(PHOTO, "image/*", true));
        button("文档", v -> pick(FILE, "*/*", false));
        button("网页", v -> askUrl());
        button("邮件", v -> new AlertDialog.Builder(this).setTitle("邮件来源")
            .setItems(new String[]{"Gmail 邮件", "打开本地邮件文件"}, (d,i) -> {
                if (i == 0) startActivityForResult(new Intent(this, MailActivity.class), RECORD);
                else pick(FILE, "*/*", false);
            }).show());
        button("联系人", v -> {
            if (checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                requestPermissions(new String[]{android.Manifest.permission.READ_CONTACTS}, CONTACT);
            else chooseContact();
        });
        button("日历", v -> records("calendar"));
        button("短信", v -> records("sms"));
        button("通话记录", v -> records("calls"));
        button("打印文本", v -> editText());
        button("打印测试页", v -> previewText("测试页", getTitle() + "测试页\n\nABCDEFGHIJKLMNOPQRSTUVWXYZ\nabcdefghijklmnopqrstuvwxyz\n0123456789\n\n中文测试　红　绿　蓝\n\n横线 ───────────────────"));
        button("选择 IPP 打印机并发送 PDF", v -> startActivity(new Intent(this,IppActivity.class)));
        button("直连 TCP、蓝牙或 USB 设备", v -> startActivity(new Intent(this,DirectDeviceActivity.class)));
        button("PDF 排版与导出", v -> startActivity(new Intent(this,PdfLayoutActivity.class)));
        button("打印选项", v -> options());
        button("系统打印服务", v -> {
            try { startActivity(new Intent(Settings.ACTION_PRINT_SETTINGS)); }
            catch (ActivityNotFoundException e) { message("设备没有提供打印设置入口。"); }
        });
        if (state == null) incoming(getIntent());
    }

    private void button(String label, View.OnClickListener handler) {
        Button b = new Button(this); b.setText(label); b.setOnClickListener(handler); list.addView(b);
    }

    private void incoming(Intent in) {
        ArrayList<Uri> items = new ArrayList<>();
        try {
            if (Intent.ACTION_SEND_MULTIPLE.equals(in.getAction())) {
                ArrayList<Uri> streams = in.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
                if (streams != null) items.addAll(streams);
            } else if (Intent.ACTION_SEND.equals(in.getAction())) {
                Uri item = in.getParcelableExtra(Intent.EXTRA_STREAM);
                if (item != null) items.add(item);
                else {
                    CharSequence value = in.getCharSequenceExtra(Intent.EXTRA_TEXT);
                    if (value != null) previewText("分享内容", value.toString());
                }
            } else if (Intent.ACTION_VIEW.equals(in.getAction())) items.add(in.getData());
            if (!items.isEmpty()) openFiles(items);
        } catch (RuntimeException e) { message("无法读取分享内容。"); }
    }

    private void options() {
        String[] labels = {"A4 纵向","A4 横向","Letter 纵向","Letter 横向"};
        new AlertDialog.Builder(this).setTitle("默认纸张").setSingleChoiceItems(labels,prefs.getInt("paper",0),
            (d,i) -> { prefs.edit().putInt("paper",i).apply(); d.dismiss();
                new AlertDialog.Builder(this).setTitle("默认颜色").setSingleChoiceItems(
                    new String[]{"彩色","黑白"},prefs.getBoolean("mono",false)?1:0,
                    (c,n) -> { prefs.edit().putBoolean("mono",n==1).apply(); c.dismiss(); }).show();
            }).show();
    }

    private void records(String source) {
        startActivityForResult(new Intent(this, RecordsActivity.class).putExtra("source",source),RECORD);
    }

    private void pick(int code,String mime,boolean multi) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(mime).putExtra(Intent.EXTRA_ALLOW_MULTIPLE,multi);
        launchFor(intent,code);
    }

    private void launchFor(Intent intent,int code) {
        try { startActivityForResult(intent,code); }
        catch (ActivityNotFoundException e) { message("设备没有可处理此操作的应用。"); }
    }

    private void chooseContact() {
        launchFor(new Intent(Intent.ACTION_PICK, ContactsContract.Contacts.CONTENT_URI), CONTACT);
    }

    @Override public void onRequestPermissionsResult(int request, String[] names, int[] grants) {
        super.onRequestPermissionsResult(request,names,grants);
        if (request == CONTACT) chooseContact();
    }

    private void askUrl() {
        EditText input = new EditText(this);
        input.setSingleLine(); input.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        input.setHint("https://"); input.setText(prefs.getString("lastUrl",""));
        new AlertDialog.Builder(this).setTitle("输入网页地址").setView(input).setNegativeButton("取消",null)
            .setPositiveButton("预览",(d,w) -> {
                String value = input.getText().toString().trim();
                if (value.isEmpty()) return;
                if (!value.contains("://")) value = "https://" + value;
                Uri u=Uri.parse(value);
                if (!("http".equals(u.getScheme()) || "https".equals(u.getScheme())) || u.getHost()==null) {
                    message("请输入有效的 HTTP 或 HTTPS 网页地址。"); return;
                }
                prefs.edit().putString("lastUrl",value).apply();
                startActivity(new Intent(this,PreviewActivity.class).putExtra("url",value));
            }).show();
    }

    private void editText() {
        EditText input = new EditText(this); input.setMinLines(4);
        new AlertDialog.Builder(this).setTitle("打印文本").setView(input).setNegativeButton("取消",null)
            .setPositiveButton("预览",(d,w) -> previewText("文本",input.getText().toString())).show();
    }

    private void previewText(String title,String body) {
        if (body == null || body.trim().isEmpty()) { message("内容为空。"); return; }
        try {
            java.io.File tmp = java.io.File.createTempFile("body-", ".txt", getCacheDir());
            try (java.io.OutputStreamWriter out = new java.io.OutputStreamWriter(
                    new java.io.FileOutputStream(tmp), java.nio.charset.StandardCharsets.UTF_8)) { out.write(body); }
            startActivity(new Intent(this,PreviewActivity.class).putExtra("localText",tmp.getName()).putExtra("title",title));
        } catch (java.io.IOException e) { message("无法暂存预览文本。"); }
    }

    private void openFiles(ArrayList<Uri> files) {
        for (Uri u : files) if (u==null || !"content".equals(u.getScheme())) { message("来源未提供可读取的内容 URI。"); return; }
        startActivity(new Intent(this,PreviewActivity.class).putParcelableArrayListExtra("files",files));
    }

    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if (result!=RESULT_OK || data==null) return;
        if (request==RECORD) {
            if (data.hasExtra("localText")) startActivity(new Intent(this,PreviewActivity.class)
                .putExtra("localText",data.getStringExtra("localText")).putExtra("title",data.getStringExtra(Intent.EXTRA_TITLE)));
            else previewText(data.getStringExtra(Intent.EXTRA_TITLE),data.getStringExtra(Intent.EXTRA_TEXT));
            return;
        }
        Uri uri=data.getData();
        if (request==CONTACT && uri!=null) {
            try (Cursor c=getContentResolver().query(uri,new String[]{ContactsContract.Contacts.DISPLAY_NAME},null,null,null)) {
                if (c!=null && c.moveToFirst()) previewText("联系人",ContactDetails.describe(this,uri,c.getString(0)));
                else message("选中的联系人为空。");
            } catch (RuntimeException e) { message("无法读取联系人。"); }
        } else if (request==FILE || request==PHOTO) {
            ArrayList<Uri> files=new ArrayList<>();
            if (data.getClipData()!=null) for (int i=0;i<data.getClipData().getItemCount();i++) files.add(data.getClipData().getItemAt(i).getUri());
            else if (uri!=null) files.add(uri);
            if (!files.isEmpty()) openFiles(files);
        }
    }
    private void message(String value) { Toast.makeText(this,value,Toast.LENGTH_LONG).show(); }
}
