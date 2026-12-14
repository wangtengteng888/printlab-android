package org.localprint.mobile;

import android.app.*;
import android.content.*;
import android.hardware.usb.*;
import android.net.Uri;
import android.os.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

import static android.view.View.GONE;
import static android.view.View.VISIBLE;

public final class UsbPrintActivity extends Activity {
    private static final String PERMISSION = "org.localprint.mobile.USB_PRINT_PERMISSION";
    private static final String FINISHED = "org.localprint.mobile.USB_PRINT_FINISHED";
    private static final AtomicBoolean sending = new AtomicBoolean();
    private static final AtomicBoolean fetchingPcl = new AtomicBoolean();
    private UsbManager manager;
    private UsbDevice device;
    private UsbPrintRoute route;
    private int generation;
    private String selection = "", lastRequested = "", probeLabel = "";
    private UsbDevice pickerDevice;
    private UsbDevice restoredDevice;
    private String restoredMode;
    private boolean probing, ordinaryAccepted;
    private String ordinaryKey;
    private UsbPrintScreen ui;
    private Button scan, rescan, permit, install, ordinary, validate, test, document, confirm, diagnostics;
    private boolean showDiagnostics;
    private Uri pdf;
    private Uri incomingPdf;
    private Button shared;
    private UsbPdfPreview pdfPreview;
    private UsbPdfPreviewConnection previewConnection;
    private String previewError = "";
    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        public void onReceive(Context c, Intent i) {
            if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(i.getAction())) {
                UsbDevice detached = i.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                if (UsbPrintJob.sameAttachment(device,detached) || UsbPrintJob.sameAttachment(pickerDevice,detached)) reset();
            }
            refresh();
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        manager = (UsbManager)getSystemService(USB_SERVICE);
        if (state != null) { selection=state.getString("selection",""); lastRequested=state.getString("asked","");
            pickerDevice=state.getParcelable("pickerAttachment");
            restoredDevice=state.getParcelable("ordinaryAttachment");
            restoredMode=state.getString("ordinaryMode");
            showDiagnostics=state.getBoolean("diagnostics"); }
        ui = new UsbPrintScreen(this);
        scan=ui.button(ui.printer,"重新识别",false,() -> { reset(); choose(); });
        permit=ui.button(ui.printer,"授权访问 USB 打印机",true,this::requestAccess);
        ordinary=ui.button(ui.printer,"使用普通",true,() -> {
            if (device == null || route == null || !route.supported()
                    || !manager.hasPermission(device) || !UsbPrintJob.sameAttachment(device, manager.getDeviceList().get(selection))) {
                reset(); refresh(); return;
            }
            ordinaryAccepted = true;
            if (ordinaryKey != null) getSharedPreferences("usb-print",0).edit().putBoolean(ordinaryKey,true).apply();
            refresh();
        });
        install=ui.button(ui.printer,"下载机型配置",true,this::downloadPcl);
        shared=ui.button(ui.picker,"预览分享的 PDF",true,() -> {
            if(incomingPdf==null || device==null || sending.get()) return;
            pickerDevice=device;
            Uri uri=incomingPdf;
            incomingPdf=null;
            openPreview(uri);
            refresh();
        });
        document=ui.button(ui.picker,"选择 PDF",true,() -> {
            pickerDevice=device;
            try {
                startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/pdf")
                        .addCategory(Intent.CATEGORY_OPENABLE),1);
            } catch(ActivityNotFoundException unavailable) {
                pickerDevice=null;
                summary("未找到文件选择器。请从文件管理器分享 PDF。");
                refresh();
            }
        });
        confirm=ui.button(ui.previewActions,"打印",true,this::confirmPrint);
        ui.button(ui.previewActions,"返回",false,() -> { clearPreview(); refresh(); });
        diagnostics=ui.button(ui.header,"诊断",false,() -> { showDiagnostics=!showDiagnostics; refresh(); });
        test=ui.button(ui.diagnostics,"打印一张 USB 测试页",false,() -> send(null));
        validate=ui.button(ui.diagnostics,"校验打印设置",false,this::validateSettings);
        rescan=ui.button(ui.diagnostics,"重新识别",false,() -> { reset(); choose(); });
        IntentFilter f=new IntentFilter(PERMISSION); f.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        f.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED); f.addAction(FINISHED);
        if(Build.VERSION.SDK_INT>=33) registerReceiver(receiver,f,RECEIVER_NOT_EXPORTED);
        else registerReceiver(receiver,f);
        if(state!=null) incomingPdf=state.getParcelable("incomingPdf");
        if (state==null) selectAttached(getIntent());
        else if (state.getParcelable("pdf") instanceof Uri) openPreview(state.getParcelable("pdf"));
    }
    private void selectAttached(Intent intent) {
        if(Intent.ACTION_VIEW.equals(intent.getAction()) || Intent.ACTION_SEND.equals(intent.getAction())) {
            incomingPdf=null;
            try {
                Object value=Intent.ACTION_VIEW.equals(intent.getAction()) ? intent.getData()
                        : intent.getParcelableExtra(Intent.EXTRA_STREAM);
                if(value instanceof Uri && "content".equals(((Uri)value).getScheme())
                        && "application/pdf".equalsIgnoreCase(intent.getType())) incomingPdf=(Uri)value;
            } catch(RuntimeException malformed) { /* Remain on manual PDF selection. */ }
            if(incomingPdf==null) summary("请选择可读取的 PDF 文件。");
            return;
        }
        if (!UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(intent.getAction())) return;
        UsbDevice attached=intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
        if (attached!=null) selection=attached.getDeviceName();
    }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); reset(); selectAttached(i); refresh(); }
    @Override protected void onResume() { super.onResume(); refresh(); }
    @Override protected void onDestroy() { generation++; clearPreview(); unregisterReceiver(receiver); super.onDestroy(); }
    @Override protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b); b.putString("selection",selection); b.putString("asked",lastRequested);
        b.putParcelable("pickerAttachment",pickerDevice);
        b.putParcelable("pdf",pdf);
        b.putParcelable("incomingPdf",incomingPdf);
        b.putBoolean("diagnostics",showDiagnostics);
        if (ordinaryAccepted && route != null) {
            b.putParcelable("ordinaryAttachment", device);
            b.putString("ordinaryMode", printMode(route));
        }
    }
    @Override public void onBackPressed() {
        if (pdf == null) { super.onBackPressed(); return; }
        clearPreview(); refresh();
    }
    private void reset() {
        generation++; device=null; selection=""; lastRequested=""; probing=false;
        probeLabel=""; route=null; clearPreview();
        ordinaryAccepted=false; ordinaryKey=null;
        restoredDevice=null; restoredMode=null;
    }
    private List<UsbDevice> printers() {
        List<UsbDevice> result=new ArrayList<>();
        if(manager!=null) for(UsbDevice d:manager.getDeviceList().values()) {
            for(int i=0;i<d.getInterfaceCount();i++) if(d.getInterface(i).getInterfaceClass()==7) { result.add(d); break; }
        }
        return result;
    }
    private void choose() {
        List<UsbDevice> options=printers();
        if(options.size()<2) { refresh(); return; }
        String[] labels=new String[options.size()];
        for(int i=0;i<labels.length;i++) labels[i]=label(options.get(i));
        refresh();
        new AlertDialog.Builder(this).setTitle("选择 USB 打印机").setItems(labels,(dlg,i)->{
            selection=options.get(i).getDeviceName(); refresh();
        }).show();
    }
    private static String label(UsbDevice d) {
        return String.format(Locale.ROOT,"%s · USB %04x:%04x",d.getProductName(),d.getVendorId(),d.getProductId());
    }
    private void requestAccess() {
        if (device==null) return;
        lastRequested=device.getDeviceName();
        Intent action=new Intent(PERMISSION).setPackage(getPackageName());
        PendingIntent callback=PendingIntent.getBroadcast(this,0,action,PendingIntent.FLAG_IMMUTABLE);
        manager.requestPermission(device,callback);
    }
    private void record(String value) { getSharedPreferences("usb-print",0).edit().putString("last",value).apply(); }
    private void summary(String value) { getSharedPreferences("usb-print",0).edit().putString("summary",value).apply(); }
    private void refresh() {
        List<UsbDevice> found=printers();
        UsbDevice next=null;
        for(UsbDevice d:found) if(found.size()==1 || d.getDeviceName().equals(selection)) next=d;
        if(device!=null && !UsbPrintJob.sameAttachment(device,next)) reset();
        device=next;
        boolean hasPort=device!=null && (DirectHardware.printerInterface(device)!=null || !UsbIppPort.interfaces(device).isEmpty());
        boolean allowed=device!=null && manager.hasPermission(device);
        if (!allowed && (probing || route!=null || !probeLabel.isEmpty() || pickerDevice!=null)) {
            generation++; probing=false; route=null; probeLabel=""; clearPreview();
            ordinaryAccepted=false; ordinaryKey=null;
        }
        if (pickerDevice!=null && !UsbPrintJob.sameAttachment(pickerDevice,device)) clearPreview();
        boolean pclMissing=route!=null && route.usesM329Profile() && !PclDriver.ready(this);
        if (device!=null) selection=device.getDeviceName();
        render(found.size(), hasPort, allowed, pclMissing);
        android.content.SharedPreferences prefs=getSharedPreferences("usb-print",0);
        String savedProbe=prefs.getString("probe","");
        String validation=prefs.getString("validation","");
        String previous=prefs.getString("last","");
        ui.last.setText((savedProbe.isEmpty()?"":"设备识别\n"+savedProbe)
                +(previous.isEmpty()?"":"\n上次操作\n"+previous)
                +(validation.isEmpty()?"":"\n"+validation));
        if (hasPort && !allowed && !selection.equals(lastRequested)) requestAccess();
        if (hasPort && allowed && !probing && probeLabel.isEmpty() && !sending.get()) probe(device);
    }

    private void render(int count, boolean hasPort, boolean allowed, boolean pclMissing) {
        boolean busy = sending.get(), downloading = fetchingPcl.get();
        boolean matched = hasPort && allowed && route != null && route.supported();
        boolean ready = matched && ordinaryAccepted && !pclMissing && !busy;
        boolean inspecting = hasPort && allowed && probeLabel.isEmpty();
        boolean reviewing = pdf != null;

        String badge = count == 0 ? "未连接" : ready ? "可打印" : "已连接";
        ui.showConnection(badge, count != 0, ready);
        String model = device == null ? (count == 0 ? "连接打印机" : "发现多台打印机") : device.getProductName();
        ui.model.setText(model == null || model.trim().isEmpty() ? "USB 打印机" : model);
        String hint;
        if (busy) hint = "正在处理 USB 作业…";
        else if (device == null) hint = count == 0 ? "打开打印机电源，用 USB OTG 线接上手机或平板。" : "请选择要使用的打印机。";
        else if (!hasPort) hint = "这台设备没有可用的 USB 打印接口。";
        else if (!allowed) hint = "请在系统提示中允许访问打印机。";
        else if (inspecting) hint = "正在识别打印机…";
        else if (route == null) hint = "读取失败，请重新识别。";
        else if (!matched) hint = "未找到此机型可用的普通打印方式。";
        else if (!ordinaryAccepted) hint = "已识别。点「使用普通」确认此次打印方式。";
        else if (downloading) hint = "正在下载机型配置…";
        else if (pclMissing) hint = PclDriver.canDownload(this) ? "安装机型配置后即可打印。"
                : "内置机型配置不可用，请重新安装完整的离线版。";
        else hint = "普通打印已就绪，可断网打印。";
        ui.status.setText(hint);
        ui.progress.setVisibility(busy || downloading || inspecting ? VISIBLE : GONE);
        scan.setText(count > 1 ? "选择打印机" : "重新识别");
        scan.setVisibility(!busy && !reviewing && (count != 1 || !matched) ? VISIBLE : GONE);
        permit.setVisibility(hasPort && !allowed && !busy ? VISIBLE : GONE);
        ordinary.setVisibility(matched && !ordinaryAccepted && !busy ? VISIBLE : GONE);
        install.setVisibility(matched && pclMissing && PclDriver.canDownload(this)
                && ordinaryAccepted && !downloading && !busy ? VISIBLE : GONE);
        shared.setVisibility(ready && incomingPdf!=null ? VISIBLE : GONE);
        document.setVisibility(ready ? VISIBLE : GONE);
        ui.pickHint.setText(incomingPdf!=null ? (ready ? "请先预览分享的 PDF，再确认打印。"
                : "已收到 PDF，请先连接并确认打印机。") :
                ready ? "先预览首页，再确认打印。" : "打印机就绪后可选文件。");
        ui.printer.setVisibility(!reviewing || ui.wide ? VISIBLE : GONE);
        ui.picker.setVisibility(reviewing ? GONE : VISIBLE);
        ui.document.setVisibility(reviewing ? VISIBLE : GONE);
        ui.previewActions.setVisibility(reviewing ? VISIBLE : GONE);
        diagnostics.setVisibility(reviewing ? GONE : VISIBLE);
        ui.diagnostics.setVisibility(!reviewing && showDiagnostics ? VISIBLE : GONE);
        diagnostics.setText(showDiagnostics ? "收起诊断" : "诊断");
        ui.last.setVisibility(showDiagnostics ? VISIBLE : GONE);
        test.setVisibility(showDiagnostics && ready ? VISIBLE : GONE);
        validate.setVisibility(showDiagnostics && matched && route.format != null && !busy ? VISIBLE : GONE);
        rescan.setVisibility(showDiagnostics && matched && count == 1 && !busy ? VISIBLE : GONE);
        String summary = getSharedPreferences("usb-print",0).getString("summary", "");
        ui.result.setText(summary);
        ui.resultCard.setVisibility(reviewing || summary.isEmpty() ? GONE : VISIBLE);
        if (reviewing) renderPreview(ready, ui.model.getText());
    }
    private void downloadPcl() {
        if (!ordinaryAccepted || route == null || !route.usesM329Profile() || device == null || !manager.hasPermission(device)
                || !fetchingPcl.compareAndSet(false,true)) return;
        Context app = getApplicationContext();
        summary("");
        refresh();
        new Thread(() -> {
            try {
                String digest = PclDriver.download(app);
                record("PCL 配置已下载并校验，可打印");
                android.util.Log.i("LocalPrintUSB","PCL 配置就绪 SHA-256 " + digest);
            } catch (Exception e) {
                record("PCL 配置下载失败：" + e.getMessage());
                summary("机型配置下载失败。请检查连接后重试，详情见诊断。");
                android.util.Log.w("LocalPrintUSB","PCL 配置下载失败",e);
            } finally {
                fetchingPcl.set(false);
                app.sendBroadcast(new Intent(FINISHED).setPackage(app.getPackageName()));
            }
        },"pcl-driver-download").start();
    }
    private void probe(UsbDevice d) {
        probing=true; final int ticket=++generation;
        new Thread(()->{
            String info;
            UsbPrintRoute matched=null;
            try {
                synchronized(UsbPrintJob.class) { matched=UsbPrintRoute.probe(manager,d); }
                info=matched.details;
            } catch(Exception e) { info="读取失败："+e.getMessage()+"。可点重新识别。"; }
            final String result=info; final UsbPrintRoute pick=matched;
            runOnUiThread(()->finishProbe(ticket,d,pick,result));
        },"usb-probe").start();
    }
    private void finishProbe(int ticket, UsbDevice target, UsbPrintRoute match, String details) {
        if (ticket!=generation) return;
        probing=false; route=match; probeLabel=details;
        ordinaryKey=match!=null && match.supported() ? ordinaryKey(target,match) : null;
        ordinaryAccepted=(ordinaryKey!=null && getSharedPreferences("usb-print",0).getBoolean(ordinaryKey,false))
                || (match!=null && match.supported() && UsbPrintJob.sameAttachment(restoredDevice,target)
                && printMode(match).equals(restoredMode));
        restoredDevice=null; restoredMode=null;
        String trace=new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss",Locale.ROOT).format(new Date())+
                " · "+label(target)+"\n"+details;
        getSharedPreferences("usb-print",0).edit().putString("probe",trace).apply();
        android.util.Log.i("LocalPrintUSB",trace); refresh();
    }
    private static String ordinaryKey(UsbDevice device, UsbPrintRoute route) {
        String serial;
        try { serial=device.getSerialNumber(); } catch(SecurityException e) { return null; }
        if (serial==null || serial.trim().isEmpty()) return null;
        return "ordinary/"+device.getVendorId()+"/"+device.getProductId()+"/"+serial+"/"+printMode(route);
    }
    private static String printMode(UsbPrintRoute route) {
        return route.format==null ? "raw/"+route.raw : "ipp/"+route.format.mime;
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if (request != 1) return;
        refresh();
        if (result != RESULT_OK || data == null || data.getData() == null) { clearPreview(); return; }
        if (UsbPrintJob.sameAttachment(pickerDevice,device)) {
            incomingPdf=null;
            openPreview(data.getData());
        }
        else summary("打印机已断开或更换，请重新连接并选择 PDF。");
        refresh();
    }

    private void openPreview(Uri uri) {
        pdf = uri;
        previewConnection = new UsbPdfPreviewConnection(this, uri, loaded -> {
            previewConnection = null;
            pdfPreview = loaded;
            if (loaded == null) previewError = "无法预览此 PDF。请返回并选择可读取的文件。";
            refresh();
        });
        previewConnection.start();
    }

    private void clearPreview() {
        if (previewConnection != null) previewConnection.close();
        previewConnection = null;
        if (pdfPreview != null) pdfPreview.delete();
        pdfPreview = null; pdf = null; pickerDevice = null; previewError = "";
        if (ui != null) ui.preview.setImageDrawable(null);
    }

    private void renderPreview(boolean ready, CharSequence model) {
        UsbPdfPreview preview = pdfPreview;
        ui.fileName.setText(preview == null ? "" : preview.name);
        String details = preview == null ? (previewError.isEmpty() ? "正在读取 PDF…" : previewError)
                : "共 " + preview.pages + " 页 · 预览首页\n" + model;
        if (preview != null && !ready) details += "\n等待打印机就绪。";
        if (preview != null && ready && preview.pdfX && route != null) {
            details += route.forDocument(preview).nativePdf()
                    ? "\nPDF/X · 将原文件发送给打印机。预览和实际印色可能不同。"
                    : "\nPDF/X · 本机转换可能改变叠印、透明效果和颜色。请先核对样张。";
        }
        ui.fileSummary.setText(details);
        ui.paper.setVisibility(preview == null ? GONE : VISIBLE);
        if (preview != null) ui.preview.setImageBitmap(preview.firstPage);
        confirm.setVisibility(preview == null ? GONE : VISIBLE);
        confirm.setEnabled(preview != null && ready);
    }

    private void confirmPrint() {
        if (pdfPreview != null && UsbPrintJob.sameAttachment(pickerDevice, device)) send(pdfPreview);
    }
    private void validateSettings() {
        UsbDevice target=device; UsbPrintRoute use=route;
        if (target==null || use==null || use.format==null || !manager.hasPermission(target)
                || !sending.compareAndSet(false,true)) return;
        refresh();
        new Thread(()->{
            String result;
            boolean canQuery=true;
            try {
                UsbIppMessage.Reply reply;
                synchronized(UsbPrintJob.class) {
                    reply=UsbIppPort.exchange(manager,target,use.face,use.format.mime,null,use.format.media);
                }
                result=reply.status==0 ? "打印机接受此作业设置" : String.format(Locale.ROOT,"打印机返回 IPP 0x%04x",reply.status);
            } catch(Exception e) {
                result="未通过：" + e.getMessage();
                canQuery=e instanceof UsbIppMessage.StatusException;
            }
            String history="USB 通信未完成，未继续读取队列";
            if(canQuery) try {
                synchronized(UsbPrintJob.class) {
                    history=UsbIppPort.history(manager,target,use.face).localJobSummary();
                }
            } catch(Exception e) { history="队列历史不可读："+e.getMessage(); }
            String trace="设置校验 · "+label(target)+" · "+result+"（未发送页面）\n"+history;
            getSharedPreferences("usb-print",0).edit().putString("validation",trace).apply();
            android.util.Log.i("LocalPrintUSB",trace); sending.set(false);
            sendBroadcast(new Intent(FINISHED).setPackage(getPackageName()));
        },"usb-validate").start();
    }
    private void send(UsbPdfPreview selected) {
        UsbDevice target=device; UsbPrintRoute use=route == null ? null : route.forDocument(selected);
        if(target==null || use==null || !use.supported() || !ordinaryAccepted
                || (use.usesM329Profile() && !PclDriver.ready(this))
                || !manager.hasPermission(target) || !sending.compareAndSet(false,true)) return;
        pdfPreview = null;
        clearPreview();
        Context app=getApplicationContext();
        String code="USB-"+new java.text.SimpleDateFormat("MMdd-HHmmss",Locale.ROOT).format(new Date());
        summary("");
        record(code+" 正在准备作业"); refresh();
        new Thread(()->{
            File page = selected == null ? null : use.printSource(selected);
            String result;
            try {
                if (page == null) {
                    page=File.createTempFile("usb-test-",".pdf",app.getCacheDir());
                    UsbPrintJob.makeTest(page,code);
                }
                synchronized(UsbPrintJob.class) { result=code+" · "+label(target)+" · "+use.send(app,target,Uri.fromFile(page)); }
                summary("已发送到打印机 · " + code + "\n请查看打印机的出纸情况。");
            } catch(Exception e) {
                result=code+" · "+label(target)+" · 未确认提交："+e.getMessage()+"。请先核对队列和出纸，勿直接重发。";
                summary("未能确认作业提交 · " + code + "\n请先检查出纸和打印队列，详情见诊断。");
            }
            finally {
                if (selected != null) selected.delete();
                else if (page != null) page.delete();
            }
            record(result); android.util.Log.i("LocalPrintUSB",result); sending.set(false);
            app.sendBroadcast(new Intent(FINISHED).setPackage(app.getPackageName()));
        },"usb-print").start();
    }
}
