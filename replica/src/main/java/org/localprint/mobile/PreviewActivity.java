package org.localprint.mobile;

import android.app.Activity;
import android.content.*;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.print.*;
import android.provider.OpenableColumns;
import android.webkit.*;
import android.widget.*;
import android.view.View;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

public class PreviewActivity extends Activity {
    private LinearLayout root,actions;
    private TextView status;
    private Button print,prev,next;
    private WebView web;
    private ImageView image;
    private Pages pages;
    private String jobName="打印文档";
    private int current;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private File localText, cachedPdf;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        current=state==null?0:state.getInt("page");
        setTitle("打印预览");
        root=new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
        status=new TextView(this); status.setPadding(16,8,16,8); status.setText("正在读取…"); root.addView(status);
        actions=new LinearLayout(this); root.addView(actions);
        prev=button("上一页",v -> showPage(current-1)); next=button("下一页",v -> showPage(current+1));
        prev.setVisibility(View.GONE); next.setVisibility(View.GONE);
        print=button("打印",v -> submit()); print.setEnabled(false);
        setContentView(root);
        String url=getIntent().getStringExtra("url");
        if (url!=null) { jobName=url; html(null,url); return; }
        worker.execute(() -> {
            try {
                ArrayList<Uri> files=getIntent().getParcelableArrayListExtra("files");
                if (files==null) {
                    jobName=getIntent().getStringExtra("title");
                    if (jobName==null || jobName.trim().isEmpty()) jobName="打印文本";
                    localText=new File(getCacheDir(),getIntent().getStringExtra("localText"));
                    String body;
                    try (InputStream in=new FileInputStream(localText)) { body=DocumentReader.readText(in); }
                    showHtml(DocumentReader.plain(body)); return;
                }
                Uri first=files.get(0);
                jobName=name(first);
                String mime=getContentResolver().getType(first);
                String lower=jobName.toLowerCase(Locale.ROOT);
                if (files.size()>1 || (mime!=null && mime.startsWith("image/")) || lower.matches(".*\\.(png|jpg|jpeg|gif|bmp|webp|heic|heif)$")) {
                    pages=new Pages(this,files,null);
                    if (files.size()>1) jobName=files.size()+" 张照片";
                } else if ("application/pdf".equals(mime) || lower.endsWith(".pdf")) {
                    cachedPdf=DocumentReader.cache(this,first,".pdf");
                    pages=new Pages(this,null,cachedPdf);
                } else {
                    showHtml(DocumentReader.html(this,first,lower,mime)); return;
                }
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    image=new ImageView(this); image.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    root.addView(image,new LinearLayout.LayoutParams(-1,0,1));
                    prev.setVisibility(View.VISIBLE); next.setVisibility(View.VISIBLE);
                    showPage(Math.min(current,pages.count-1));
                });
            } catch (Exception e) { fail(e); }
        });
    }

    private String name(Uri uri) {
        try (Cursor c=getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)) {
            if (c!=null && c.moveToFirst() && !c.isNull(0)) return c.getString(0);
        }
        return "打印文档";
    }

    private Button button(String text,View.OnClickListener listener) {
        Button b=new Button(this); b.setText(text); b.setOnClickListener(listener); actions.addView(b); return b;
    }

    private void showPage(int index) {
        if (index<0 || index>=pages.count) return;
        current=index; print.setEnabled(false); prev.setEnabled(false); next.setEnabled(false);
        status.setText(jobName+"　"+(index+1)+" / "+pages.count);
        worker.execute(() -> {
            try {
                Bitmap bmp=pages.render(index,1440,false);
                runOnUiThread(() -> {
                    if (isDestroyed()) { bmp.recycle(); return; }
                    image.setImageBitmap(bmp); print.setEnabled(true);
                    prev.setEnabled(index>0); next.setEnabled(index+1<pages.count);
                });
            } catch (Exception e) { fail(e); }
        });
    }

    private void showHtml(String content) { runOnUiThread(() -> { if (!isDestroyed()) html(content,null); }); }

    private void html(String content,String url) {
        web=new WebView(this);
        web.getSettings().setAllowFileAccess(false); web.getSettings().setAllowContentAccess(false);
        web.getSettings().setBlockNetworkLoads(url==null); web.getSettings().setBuiltInZoomControls(true);
        web.getSettings().setDisplayZoomControls(false);
        web.setWebViewClient(new WebViewClient() {
            boolean failed;
            @Override public boolean shouldOverrideUrlLoading(WebView view,String address) {
                String scheme=Uri.parse(address).getScheme();
                return url==null || !("http".equals(scheme) || "https".equals(scheme));
            }
            @Override public void onPageStarted(WebView v,String s,Bitmap icon) {
                failed=false; print.setEnabled(false);
            }
            @Override public void onReceivedError(WebView v,WebResourceRequest request,WebResourceError e) {
                if (request.isForMainFrame()) { failed=true; status.setText("网页未加载　"+e.getDescription()); }
            }
            @Override public void onPageFinished(WebView v,String s) {
                if (!failed) { status.setText(jobName); print.setEnabled(true); }
            }
        });
        root.addView(web,new LinearLayout.LayoutParams(-1,0,1));
        if (url==null) web.loadDataWithBaseURL(null,content,"text/html","UTF-8",null); else web.loadUrl(url);
    }

    private void submit() {
        SharedPreferences prefs=getSharedPreferences("printing",MODE_PRIVATE); int paper=prefs.getInt("paper",0);
        PrintAttributes.MediaSize size=paper<2?PrintAttributes.MediaSize.ISO_A4:PrintAttributes.MediaSize.NA_LETTER;
        PrintAttributes attrs=new PrintAttributes.Builder().setMediaSize(paper%2==0?size.asPortrait():size.asLandscape())
            .setColorMode(prefs.getBoolean("mono",false)?PrintAttributes.COLOR_MODE_MONOCHROME:PrintAttributes.COLOR_MODE_COLOR).build();
        PrintManager manager=(PrintManager)getSystemService(PRINT_SERVICE);
        if (manager==null) { status.setText("设备没有提供系统打印服务。"); return; }
        try { manager.print(jobName,web!=null?web.createPrintDocumentAdapter(jobName):new PageAdapter(this,pages,jobName),attrs); }
        catch (RuntimeException e) { fail(e); }
    }

    private void fail(Exception e) { runOnUiThread(() -> { if (!isDestroyed()) status.setText("无法预览或打印　"+e.getMessage()); }); }
    @Override public void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); out.putInt("page",current); }
    @Override public void onDestroy() {
        super.onDestroy();
        worker.shutdown();
        if (web!=null) web.destroy();
        if (cachedPdf!=null) cachedPdf.delete();
        if (localText!=null && isFinishing()) localText.delete();
    }
}