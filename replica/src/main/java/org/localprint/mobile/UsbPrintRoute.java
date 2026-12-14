package org.localprint.mobile;

import android.content.Context;
import android.hardware.usb.*;
import android.net.Uri;
import java.io.*;
import java.util.*;

final class UsbPrintRoute {
    final UsbInterface face;
    final UsbIppFormat format;
    final UsbPrintLanguage.Driver raw;
    final String details;
    private final UsbPrintJob.PdfRenderer renderer;

    private UsbPrintRoute(UsbInterface face, UsbIppFormat format, UsbPrintLanguage.Driver raw, String details) {
        this(face, format, raw, details, null);
    }
    private UsbPrintRoute(UsbInterface face, UsbIppFormat format, UsbPrintLanguage.Driver raw,
                          String details, UsbPrintJob.PdfRenderer renderer) {
        this.face = face; this.format = format; this.raw = raw; this.details = details;
        this.renderer = renderer;
    }
    boolean supported() { return format != null || raw != UsbPrintLanguage.Driver.UNKNOWN; }
    private static boolean colorPostScript(UsbDevice device) {
        // The Pad has recorded the M153–M154 family on this USB identity.
        return device.getVendorId() == 0x03f0 && device.getProductId() == 0xae2a;
    }

    boolean usesM329Profile() { return raw == UsbPrintLanguage.Driver.PCL; }

    // Do not infer direct PDF support from a device name or an unrelated interface.
    UsbPrintRoute forDocument(UsbPdfPreview preview) {
        if (preview != null && preview.pdfX && format != null && format.alsoPdf)
            return new UsbPrintRoute(face, UsbIppFormat.pdf(), raw, details);
        return this;
    }

    boolean nativePdf() {
        return format == null ? raw == UsbPrintLanguage.Driver.PDF
                : UsbIppFormat.PDF.equals(format.mime);
    }

    File printSource(UsbPdfPreview preview) {
        return nativePdf() ? preview.original : preview.file;
    }

    static UsbPrintRoute probe(UsbManager manager, UsbDevice device) {
        StringBuilder notes = new StringBuilder();
        UsbInterface traditional = DirectHardware.printerInterface(device);
        if (traditional != null && UsbPrintLanguage.m329(device.getVendorId(), device.getProductId())) {
            try {
                String commands = UsbPrintLanguage.commands(UsbPrintJob.readDeviceId(manager,device,traditional,notes));
                boolean pcl = Arrays.stream(commands.split(",")).map(String::trim)
                        .anyMatch(cmd -> cmd.matches("PCL(?: ?[56]?[EC]?| ?XL)(?: EMULATION)?"));
                if (pcl || commands.isEmpty())
                    return new UsbPrintRoute(traditional,null,UsbPrintLanguage.Driver.PCL,
                            notes + "传统 USB · HP M329 · 通用 PCL 5 · CMD=" + commands);
            } catch (IOException | SecurityException e) { notes.append(e.getMessage()).append('\n'); }
        }
        for (UsbInterface face : UsbIppPort.interfaces(device)) {
            notes.append("IPP 接口 ").append(face.getId()).append("/").append(face.getAlternateSetting()).append(" · ");
            try {
                UsbIppMessage.Reply caps = UsbIppPort.exchange(manager,device,face,null,null);
                for (String key : UsbIppMessage.FIELDS) {
                    if (!key.equals("printer-device-id") && !caps.values(key).isEmpty()) {
                        String text = caps.values(key).toString().replaceAll("[\\p{Cntrl}]"," ");
                        notes.append(key).append("=").append(text.substring(0,Math.min(400,text.length()))).append("\n");
                    }
                }
                UsbIppFormat selected = UsbIppFormat.select(caps);
                if (selected != null) {
                    notes.append("普通打印作业格式：").append(selected.mime);
                    if (selected.width > 0) notes.append(selected.rgb ? " · 彩色 " : " · 灰度 ")
                            .append(selected.dpi).append(" dpi · ").append(selected.media);
                    if (selected.mime.equals(UsbIppFormat.PS))
                        notes.append(colorPostScript(device) ? " · 彩色 · 300 dpi" : " · 灰度 · 300 dpi");
                    if (selected.mime.equals(UsbIppFormat.JPEG)) notes.append(" · 仅单页 PDF");
                    return new UsbPrintRoute(face,selected,UsbPrintLanguage.Driver.UNKNOWN,notes.toString());
                }
                notes.append("此队列未提供客户端可生成的格式。\n");
            } catch (IOException | SecurityException e) { notes.append(e.getMessage()).append('\n'); }
        }
        UsbInterface face = traditional;
        UsbPrintLanguage.Driver driver = UsbPrintLanguage.Driver.UNKNOWN;
        UsbPrintJob.PdfRenderer renderer = null;
        if (face != null) {
            notes.append("传统接口 ").append(face.getId()).append("/").append(face.getAlternateSetting()).append(" · ");
            try {
                String id = UsbPrintJob.readDeviceId(manager,device,face,notes);
                String cmd = UsbPrintLanguage.commands(id);
                driver = UsbPrintLanguage.chooseForId(device.getVendorId(),device.getProductId(),id);
                notes.append(cmd.isEmpty() ? "未读到 CMD" : "CMD="+cmd).append("\n");
                if (driver != UsbPrintLanguage.Driver.UNKNOWN) {
                    notes.append(cmd.isEmpty() ? "按 M329 型号规则选择 " : "按命令集选择 ").append(driver);
                    if (driver == UsbPrintLanguage.Driver.POSTSCRIPT) {
                        boolean color = colorPostScript(device);
                        renderer = (source, job) -> org.localprint.driver.postscript.HostPostScript.write(source, job, color);
                        notes.append(color ? " · 彩色 · 300 dpi" : " · 灰度 · 300 dpi");
                    }
                    if (driver == UsbPrintLanguage.Driver.PCL5) notes.append(" · 黑白单面 · 300 dpi · A4/Letter");
                    if (driver == UsbPrintLanguage.Driver.PCL_LASER)
                        notes.append(" · PCL Mode 2 · 黑白单面 · 600 dpi · A4/Letter");
                    if (driver == UsbPrintLanguage.Driver.XQX)
                        notes.append(" · XQX · 黑白单面 · 600 dpi · A4/Letter");
                    if (driver == UsbPrintLanguage.Driver.ZJSTREAM) {
                        ZjStreamProfile profile = UsbPrintLanguage.zjStreamProfile(id);
                        renderer = (source, job) -> ZjStreamDocument.write(source, job, profile);
                        notes.append(" · ZjStream · 黑白单面 · ").append(profile.resolution()).append(" · A4/Letter");
                    }
                    if (driver == UsbPrintLanguage.Driver.QPDL) {
                        QpdlProfile profile = UsbPrintLanguage.qpdlProfile(id);
                        renderer = (source, job) -> QpdlDocument.write(source, job, profile);
                        notes.append(" · QPDL · 黑白单面 · 600 dpi · A4/Letter");
                    }
                    if (driver == UsbPrintLanguage.Driver.LAVAFLOW || driver == UsbPrintLanguage.Driver.HBPL2) {
                        boolean lavaflow = driver == UsbPrintLanguage.Driver.LAVAFLOW;
                        renderer = (source, job) -> LaserJbigDocument.write(source, job, lavaflow);
                        notes.append(" · ").append(driver).append(" · 黑白单面 · 1200×600 dpi · A4/Letter");
                    }
                    if (driver == UsbPrintLanguage.Driver.LIDIL)
                        notes.append(" · LIDIL · 黑白单面 · 300 dpi · A4/Letter");
                    if (driver == UsbPrintLanguage.Driver.JETREADY)
                        notes.append(" · JetReady · 黑白单面 · 600 dpi · A4/Letter");
                    if (driver == UsbPrintLanguage.Driver.PCLXL) notes.append(" · PCL XL · 黑白单面 · 300 dpi · A4/Letter");
                    if (driver == UsbPrintLanguage.Driver.PTOUCH) {
                        PtouchProfile profile = UsbPrintLanguage.ptouchProfile(id);
                        renderer = (source, job) -> PtouchDocument.write(source, job, profile);
                        notes.append(" · ").append(profile.description());
                    }
                    if (driver == UsbPrintLanguage.Driver.PCL3GUI6) {
                        Pcl3Gui6Profile profile = UsbPrintLanguage.pcl3Gui6Profile(id);
                        renderer = (source, job) -> Pcl3Gui6Document.write(source, job, profile);
                        notes.append(" · PCL 3 GUI Format 6 · 黑白单面 · 600 dpi · ")
                                .append(profile.photo ? "4×6 英寸相纸" : "A4/Letter");
                    }
                    if (driver == UsbPrintLanguage.Driver.PCL3) {
                        int a4Width = UsbPrintLanguage.pcl3Mode9A4Width(id);
                        renderer = (source, job) -> Pcl3Mode9Document.write(source, job, a4Width);
                        notes.append(" · PCL 3 · 黑白单面 · 300 dpi · A4/Letter");
                    }
                    if (driver == UsbPrintLanguage.Driver.PCL3GUI) {
                        int origin = UsbPrintLanguage.pcl3GuiOrigin(id);
                        renderer = (source, job) -> Pcl3GuiDocument.write(source, job, origin);
                        notes.append(" · PCL 3 GUI · 黑白单面 · 300 dpi · A4/Letter");
                    }
                    if (driver == UsbPrintLanguage.Driver.ESCP2) {
                        Escp2PlainProfile plain = UsbPrintLanguage.escp2PlainProfile(id);
                        if (plain != null) {
                            renderer = (source, job) -> Escp2PlainDocument.write(source, job, plain);
                            notes.append(" · Epson ESC/P2 · 黑白单面 · 360×").append(plain.verticalDpi).append(" dpi · A4/Letter");
                        } else notes.append(" · Epson ESC/P2 · 黑白单面 · 360 dpi · A4");
                    }
                    if (driver == UsbPrintLanguage.Driver.ESCPR) {
                        EscprModelProfile profile = UsbPrintLanguage.escprProfile(id);
                        renderer = (source, job) -> EscprRasterDocument.write(source, job, profile);
                        notes.append(" · ").append(profile.description());
                    }
                }
            } catch (IOException | SecurityException e) { notes.append(e.getMessage()).append('\n'); }
        }
        if (driver == UsbPrintLanguage.Driver.UNKNOWN) notes.append("未找到可用的普通打印方式。请核对上面的接口应答与格式。");
        return new UsbPrintRoute(face,null,driver,notes.toString(),renderer);
    }

    String send(Context app, UsbDevice target, Uri source) throws IOException {
        if (format == null) return raw+" · USB 已写入 "+UsbPrintJob.send(app,target,raw,source,renderer)+" 字节，请核对纸面。";
        UsbManager manager = (UsbManager)app.getSystemService(Context.USB_SERVICE);
        UsbDevice live = manager.getDeviceList().get(target.getDeviceName());
        UsbPrintJob.requireAccess(target, live, live != null && manager.hasPermission(live));
        File input = File.createTempFile("usb-source-", ".pdf", app.getCacheDir());
        File encoded = null;
        try {
            try (InputStream in = app.getContentResolver().openInputStream(source); OutputStream out = new FileOutputStream(input)) {
                if (in == null) throw new IOException("无法读取 PDF");
                byte[] buf = new byte[32768]; int n;
                while ((n = in.read(buf)) != -1) out.write(buf,0,n);
            }
            File payload = input;
            if (!format.mime.equals(UsbIppFormat.PDF)) {
                encoded = File.createTempFile("usb-encoded-", ".job", app.getCacheDir());
                if (format.mime.equals(UsbIppFormat.PS))
                    org.localprint.driver.postscript.HostPostScript.write(input, encoded, colorPostScript(live));
                else UsbRasterDocument.convert(input,encoded,format);
                payload = encoded;
            }
            UsbIppMessage.Reply reply = UsbIppPort.exchange(manager,live,face,format.mime,payload,format.media);
            if (reply.jobId <= 0) throw new IOException("打印机未返回有效作业号，请先核对队列及出纸");
            return format.mime+" · 打印机已接受作业 "+reply.jobId+"，请核对纸面。";
        } finally { input.delete(); if (encoded != null) encoded.delete(); }
    }
}
