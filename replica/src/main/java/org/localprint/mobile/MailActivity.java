package org.localprint.mobile;

import android.accounts.*;
import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import android.util.Base64;
import android.view.View;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

public class MailActivity extends Activity {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private static final String SCOPE="oauth2:https://www.googleapis.com/auth/gmail.readonly";
    private Account account;
    private String token,nextPage="";
    private EditText query;
    private LinearLayout rows;
    private TextView status;
    private Button next,search;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state); setTitle("Gmail 邮件");
        LinearLayout top=new LinearLayout(this); top.setOrientation(1); setContentView(top);
        status=new TextView(this); top.addView(status);
        query=new EditText(this); query.setSingleLine(); query.setHint("搜索 Gmail 邮件"); top.addView(query);
        search=new Button(this); search.setText("搜索"); top.addView(search); search.setOnClickListener(v -> list(""));
        ScrollView scroll=new ScrollView(this); rows=new LinearLayout(this); rows.setOrientation(1); scroll.addView(rows);
        top.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        next=new Button(this); next.setText("下一页"); top.addView(next); next.setOnClickListener(v -> list(nextPage)); next.setEnabled(false);
        choose();
    }
    private void choose() {
        status.setText("请选择允许读取邮件的 Google 账号。"); search.setEnabled(false);
        try {
            Intent picker=AccountManager.newChooseAccountIntent(null,null,new String[]{"com.google"},null,null,null,null);
            startActivityForResult(picker,1);
        } catch (RuntimeException e) { status.setText("设备未提供 Google 账号服务。可在邮件入口打开 .eml 文件。"); }
    }
    @Override protected void onActivityResult(int code,int result,Intent data) {
        super.onActivityResult(code,result,data);
        if (code!=1 || result!=RESULT_OK || data==null) { status.setText("账号选择已取消。"); return; }
        String name=data.getStringExtra(AccountManager.KEY_ACCOUNT_NAME);
        if (name==null || !"com.google".equals(data.getStringExtra(AccountManager.KEY_ACCOUNT_TYPE))) { status.setText("没有可用的 Google 账号。"); return; }
        account=new Account(name,"com.google");
        authorize();
    }
    private void authorize() {
        status.setText("等待 Google 账号授权…");
        try {
            AccountManager.get(this).getAuthToken(account,SCOPE,null,this,f -> {
                if (isDestroyed()) return;
                try {
                    token=f.getResult().getString(AccountManager.KEY_AUTHTOKEN);
                    if (token==null) { status.setText("账号服务没有授予 Gmail 只读访问。"); return; }
                    list("");
                } catch (Exception e) { status.setText("授权未完成。请检查 Google 服务及此包名和签名的 OAuth 注册。"); }
            },null);
        } catch (RuntimeException e) { status.setText("设备账号服务不支持 Gmail 只读授权。"); }
    }
    private JSONObject api(String suffix) throws Exception {
        URL url=new URL("https://gmail.googleapis.com/gmail/v1/users/me/messages"+suffix);
        HttpsURLConnection c=(HttpsURLConnection)url.openConnection();
        try {
            c.setConnectTimeout(12000); c.setReadTimeout(20000); c.setInstanceFollowRedirects(false);
            c.setRequestProperty("Authorization","Bearer "+token);
            int statusCode=c.getResponseCode();
            if (statusCode!=200) throw new IOException("Gmail HTTP "+statusCode);
            try (InputStream in=c.getInputStream()) { return new JSONObject(new String(DocumentReader.bytes(in,22*1024*1024),StandardCharsets.UTF_8)); }
        } finally { c.disconnect(); }
    }
    private void list(String page) {
        String q=query.getText().toString(); busy("正在读取邮件…");
        worker.execute(() -> {
            try {
                JSONObject response=api("?maxResults=12&q="+Uri.encode(q)+"&pageToken="+Uri.encode(page));
                JSONArray items=response.optJSONArray("messages");
                String[][] info=new String[items==null?0:items.length()][2];
                for (int i=0;i<info.length;i++) {
                    String id=items.getJSONObject(i).getString("id");
                    JSONObject details=api("/"+Uri.encode(id)+"?format=metadata&metadataHeaders=Subject");
                    String title="（无主题）";
                    JSONArray headers=details.getJSONObject("payload").optJSONArray("headers");
                    for (int h=0;headers!=null && h<headers.length();h++)
                        if ("Subject".equalsIgnoreCase(headers.getJSONObject(h).optString("name")))
                            title=headers.getJSONObject(h).optString("value",title);
                    info[i]=new String[]{id,title};
                }
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    rows.removeAllViews();
                    for (String[] item:info) {
                        Button b=new Button(this); b.setText(item[1]); rows.addView(b);
                        b.setOnClickListener(v -> read(item[0],item[1]));
                    }
                    status.setText(info.length==0?"未找到邮件。":info.length+" 封邮件");
                    nextPage=response.optString("nextPageToken",""); next.setEnabled(!nextPage.isEmpty()); search.setEnabled(true);
                });
            } catch (Exception e) { error(e); }
        });
    }
    private void read(String id,String title) {
        busy("正在读取邮件正文…");
        worker.execute(() -> {
            try {
                String raw=api("/"+Uri.encode(id)+"?format=raw").getString("raw");
                String body=EmailBody.read(Base64.decode(raw,Base64.URL_SAFE));
                File f=File.createTempFile("body-",".txt",getCacheDir());
                try (OutputStream out=new FileOutputStream(f)) { out.write(body.getBytes(StandardCharsets.UTF_8)); }
                runOnUiThread(() -> {
                    if (isDestroyed()) { f.delete(); return; }
                    setResult(RESULT_OK,new Intent().putExtra(Intent.EXTRA_TITLE,title).putExtra("localText",f.getName())); finish();
                });
            } catch (Exception e) { error(e); }
        });
    }
    private void busy(String s) { rows.removeAllViews(); status.setText(s); search.setEnabled(false); next.setEnabled(false); }
    private void error(Exception e) { runOnUiThread(() -> {
        if (!isDestroyed()) { status.setText("读取失败　"+e.getMessage()); search.setEnabled(true); }
    }); }
    @Override public void onDestroy() { super.onDestroy(); worker.shutdownNow(); token=null; }
}