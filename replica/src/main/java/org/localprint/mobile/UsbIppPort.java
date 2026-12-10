package org.localprint.mobile;

import android.hardware.usb.*;
import java.io.*;
import java.util.*;

final class UsbIppPort {
    static List<UsbInterface> interfaces(UsbDevice device) {
        List<UsbInterface> result = new ArrayList<>();
        if (device == null) return result;
        for (int i = 0; i < device.getInterfaceCount(); i++) {
            UsbInterface face = device.getInterface(i);
            if (face.getInterfaceClass() == 7 && face.getInterfaceSubclass() == 1
                    && face.getInterfaceProtocol() == 4 && bulkIn(face) != null && DirectHardware.bulkOut(face) != null)
                result.add(face);
        }
        return result;
    }

    private static UsbEndpoint bulkIn(UsbInterface face) {
        for (int i = 0; i < face.getEndpointCount(); i++) {
            UsbEndpoint ep = face.getEndpoint(i);
            if (ep.getDirection() == UsbConstants.USB_DIR_IN && ep.getType() == UsbConstants.USB_ENDPOINT_XFER_BULK) return ep;
        }
        return null;
    }

    static UsbIppMessage.Reply exchange(UsbManager manager, UsbDevice device, UsbInterface face,
                                         String format, File doc) throws IOException {
        return exchange(manager, device, face, format, doc, "");
    }
    static UsbIppMessage.Reply exchange(UsbManager manager, UsbDevice device, UsbInterface face,
                                         String format, File doc, String media) throws IOException {
        int operation = format==null ? UsbIppMessage.GET_PRINTER_ATTRIBUTES :
                doc==null ? UsbIppMessage.VALIDATE_JOB : UsbIppMessage.PRINT_JOB;
        return exchange(manager,device,face,format,doc,media,operation);
    }
    static UsbIppMessage.Reply history(UsbManager manager,UsbDevice device,UsbInterface face) throws IOException {
        return exchange(manager,device,face,null,null,"",UsbIppMessage.GET_JOBS);
    }
    private static UsbIppMessage.Reply exchange(UsbManager manager,UsbDevice device,UsbInterface face,
                                                String format,File doc,String media,int op) throws IOException {
        UsbDevice live = manager.getDeviceList().get(device.getDeviceName());
        UsbPrintJob.requireAccess(device, live, live != null && manager.hasPermission(live));
        UsbDeviceConnection conn = manager.openDevice(live);
        if (conn == null) throw new IOException("无法打开 USB 打印机");
        try {
            if (!conn.claimInterface(face, true)) throw new IOException("USB 打印接口被占用");
            try {
                if (!conn.setInterface(face)) throw new IOException("无法启用 IPP 接口备用设置");
                if (face.getAlternateSetting() != 0) {
                    // A single endpoint address can be shared by IPP and another alternate setting.
                    byte[] active = new byte[1];
                    int n = conn.controlTransfer(0x81, 0x0a, 0, face.getId(), active, 1, 3000);
                    if (n != 1 || (active[0] & 255) != face.getAlternateSetting())
                        throw new IOException("未确认 IPP 接口当前设置，已停止发送。接口 " + face.getId()
                                + "，期望 " + face.getAlternateSetting() + "，设备返回 " + (n == 1 ? active[0] & 255 : n));
                }
                final UsbEndpoint out = DirectHardware.bulkOut(face);
                final String action = format == null ? "查询" : doc == null ? "校验" : "打印";
                final long[] written = {0};
                OutputStream sink = new OutputStream() {
                    public void write(int value) throws IOException { write(new byte[]{(byte)value}); }
                    public void write(byte[] b, int off, int len) throws IOException {
                        for (int end = off + len; off < end;) {
                            int attempted = Math.min(16384,end-off);
                            int n = conn.bulkTransfer(out, b, off, attempted, 12000);
                            if (n <= 0) throw new IOException("USB " + action + "写入未完成。接口 " + face.getId()
                                    + "/" + face.getAlternateSetting() + "，已确认写入 " + written[0]
                                    + " 字节，本次请求 " + attempted + " 字节，USB 返回 " + n);
                            off += n;
                            written[0] += n;
                        }
                    }
                };
                InputStream source = new InputStream() {
                    final byte[] packet = new byte[16384];
                    int pos, available;
                    public int read() throws IOException {
                        byte[] single = new byte[1]; read(single, 0, 1); return single[0] & 255;
                    }
                    public int read(byte[] b, int off, int len) throws IOException {
                        if (len == 0) return 0;
                        if (pos == available) {
                            pos = 0;
                            for (int i = 0; i < 8; i++) {
                                available = conn.bulkTransfer(bulkIn(face), packet, packet.length, format == null ? 3500 : 30000);
                                if (available != 0) break;
                            }
                            if (available <= 0) throw new IOException("已写入 " + written[0] + " 字节，未收到完整的 USB " + action + "响应");
                        }
                        int n = Math.min(len, available-pos);
                        System.arraycopy(packet, pos, b, off, n); pos += n; return n;
                    }
                };
                return IppUsbHttp.exchange(source, new BufferedOutputStream(sink, 16384), format, doc, media, op);
            } finally { conn.releaseInterface(face); }
        } finally { conn.close(); }
    }
}
