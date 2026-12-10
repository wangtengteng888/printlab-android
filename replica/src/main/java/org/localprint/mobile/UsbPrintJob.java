package org.localprint.mobile;

import android.content.Context;
import android.graphics.Paint;
import android.graphics.pdf.PdfDocument;
import android.hardware.usb.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Arrays;

final class UsbPrintJob {
    static boolean sameAttachment(UsbDevice expected, UsbDevice live) {
        return expected != null && live != null && expected.getDeviceName().equals(live.getDeviceName())
                && expected.getDeviceId() == live.getDeviceId() && expected.getVendorId() == live.getVendorId()
                && expected.getProductId() == live.getProductId();
    }

    static void requireAccess(UsbDevice expected, UsbDevice live, boolean allowed) throws IOException {
        if (live == null) throw new IOException("USB 打印机已断开");
        if (!sameAttachment(expected, live)) throw new IOException("USB 设备已更换，请重新识别");
        if (!allowed) throw new IOException("USB 访问权限已失效");
    }

    static String readDeviceId(UsbManager manager, UsbDevice device, UsbInterface iface, StringBuilder notes) throws IOException {
        UsbDevice live = manager.getDeviceList().get(device.getDeviceName());
        requireAccess(device, live, live != null && manager.hasPermission(live));
        UsbDeviceConnection connection = manager.openDevice(live);
        if (connection == null) throw new IOException("系统无法打开 USB 设备");
        try {
            if (!connection.claimInterface(iface, true)) throw new IOException("打印接口被占用，请退出其他打印应用");
            try {
                if (iface.getAlternateSetting() != 0 && !connection.setInterface(iface))
                    throw new IOException("无法启用所选 USB 接口");
                byte[] id = new byte[2048];
                int index = (iface.getId() << 8) | iface.getAlternateSetting();
                int n = connection.controlTransfer(0xa1, 0, 0, index, id, id.length, 1500);
                notes.append("设备标识返回 ").append(n).append(" 字节");
                if (n >= 2) notes.append("，声明 ").append(((id[0] & 255) << 8) | (id[1] & 255)).append(" 字节");
                notes.append("\n");
                return UsbPrintLanguage.deviceId(id, n);
            } finally { connection.releaseInterface(iface); }
        } finally { connection.close(); }
    }

    static long send(Context app, UsbDevice target, UsbPrintLanguage.Driver driver, Uri pdf) throws IOException {
        return send(app, target, driver, pdf, null);
    }

    static long send(Context app, UsbDevice target, UsbPrintLanguage.Driver driver, Uri pdf, PdfRenderer renderer) throws IOException {
        DirectHardware hw = new DirectHardware(app);
        UsbDevice live = hw.usb(target.getDeviceName());
        requireAccess(target, live, live != null && hw.manager().hasPermission(live));
        try (InputStream input = renderer == null ? openDocument(app, driver, pdf)
                : renderedPdf(app, pdf, renderer)) {
            if (driver == UsbPrintLanguage.Driver.PCL || driver == UsbPrintLanguage.Driver.PCL5
                    || driver == UsbPrintLanguage.Driver.PCLXL || driver == UsbPrintLanguage.Driver.PCL3GUI
                    || driver == UsbPrintLanguage.Driver.PCL3 || driver == UsbPrintLanguage.Driver.PCL3GUI6
                    || driver == UsbPrintLanguage.Driver.PTOUCH || driver == UsbPrintLanguage.Driver.PCL_LASER
                    || driver == UsbPrintLanguage.Driver.XQX || driver == UsbPrintLanguage.Driver.ZJSTREAM
                    || driver == UsbPrintLanguage.Driver.QPDL || driver == UsbPrintLanguage.Driver.LAVAFLOW
                    || driver == UsbPrintLanguage.Driver.HBPL2 || driver == UsbPrintLanguage.Driver.LIDIL
                    || driver == UsbPrintLanguage.Driver.JETREADY)
                return hw.sendUsb(target, input);
            boolean hp = UsbPrintLanguage.m329(live.getVendorId(),live.getProductId());
            if (!hp) return hw.sendUsb(target, input);
            String language = driver == UsbPrintLanguage.Driver.POSTSCRIPT ? "POSTSCRIPT" : "PDF";
            String uel = "\u001b%-12345X";
            try (InputStream job = new SequenceInputStream(Collections.enumeration(Arrays.asList(
                    ascii(uel + "@PJL ENTER LANGUAGE=" + language + "\r\n"), input, ascii(uel))))) {
                return hw.sendUsb(target, job);
            }
        }
    }

    static InputStream openDocument(Context app, UsbPrintLanguage.Driver driver, Uri pdf) throws IOException {
        switch (driver) {
            case PCL: return PclDriver.open(app, pdf);
            case PCL_LASER: return renderedPdf(app, pdf, PclLaserDocument::write);
            case JETREADY: return renderedPdf(app, pdf, JetReadyDocument::write);
            case LIDIL: return renderedPdf(app, pdf, LidilDocument::write);
            case XQX: return renderedPdf(app, pdf, XqxDocument::write);
            case PCLXL: return renderedPdf(app, pdf, PclXlDocument::write);
            case PCL5: return renderedPdf(app, pdf, (source, job) -> {
                try (OutputStream bytes = new BufferedOutputStream(new FileOutputStream(job))) {
                    return org.localprint.driver.pcl.PclRenderer.writeGeneric(
                            ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY), bytes);
                }
            });
            case POSTSCRIPT:
                return renderedPdf(app, pdf, org.localprint.driver.postscript.HostPostScript::write);
            case ESCP2:
                return renderedPdf(app, pdf, Escp2RasterDocument::write);
            case ESCPR:
                return renderedPdf(app, pdf, EscprRasterDocument::write);
            case PDF:
                InputStream input = app.getContentResolver().openInputStream(pdf);
                if (input == null) throw new IOException("无法读取 PDF");
                return input;
            default: throw new IOException("尚未匹配驱动");
        }
    }

    interface PdfRenderer { int write(File source, File job) throws IOException; }

    static InputStream renderedPdf(Context app, Uri pdf, PdfRenderer renderer) throws IOException {
        File source = File.createTempFile("usb-source-", ".pdf", app.getCacheDir());
        File job = null;
        boolean opened = false;
        try {
            try (InputStream in = app.getContentResolver().openInputStream(pdf);
                 OutputStream out = new FileOutputStream(source)) {
                if (in == null) throw new IOException("无法读取 PDF");
                byte[] buffer = new byte[32768];
                for (int count; (count = in.read(buffer)) != -1;) out.write(buffer, 0, count);
            }
            job = File.createTempFile("usb-job-", ".prn", app.getCacheDir());
            if (renderer.write(source, job) < 1 || job.length() == 0) throw new IOException("本地驱动未生成页面");
            File output = job;
            InputStream result = new FileInputStream(output) {
                @Override public void close() throws IOException { try { super.close(); } finally { output.delete(); } }
            };
            opened = true;
            return result;
        } finally {
            source.delete();
            if (!opened && job != null) job.delete();
        }
    }

    private static InputStream ascii(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.US_ASCII));
    }

    static void makeTest(File file, String code) throws IOException {
        PdfDocument doc = new PdfDocument();
        try (OutputStream out = new FileOutputStream(file)) {
            PdfDocument.Page page = doc.startPage(new PdfDocument.PageInfo.Builder(595,842,1).create());
            Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
            ink.setTextSize(23);
            page.getCanvas().drawText("USB direct print / " + code, 35, 100, ink);
            ink.setStyle(Paint.Style.STROKE); ink.setStrokeWidth(2);
            page.getCanvas().drawRect(40,140,360,340,ink);
            page.getCanvas().drawLine(40,140,360,340,ink);
            page.getCanvas().drawLine(40,340,360,140,ink);
            doc.finishPage(page); doc.writeTo(out);
        } finally { doc.close(); }
    }
}
