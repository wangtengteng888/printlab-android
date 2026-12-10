package org.localprint.mobile;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.hardware.usb.*;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

final class DirectHardware {
    static final UUID SERIAL_PORT = UUID.fromString("00001101-0000-1000-8000-00805f9b34fb");
    final Context context;

    DirectHardware(Context context) { this.context = context.getApplicationContext(); }

    BluetoothAdapter bluetooth() throws IOException {
        BluetoothManager manager = (BluetoothManager) context.getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
        if (adapter == null || !adapter.isEnabled()) throw new IOException("请先启用设备上的蓝牙");
        return adapter;
    }

    UsbManager manager() throws IOException {
        UsbManager manager = (UsbManager) context.getSystemService(Context.USB_SERVICE);
        if (manager == null) throw new IOException("此设备未提供 USB 主机功能");
        return manager;
    }

    static final class Target {
        final String key;
        final String name;
        Target(String key, String name) { this.key = key; this.name = name; }
        public String toString() { return name; }
    }

    List<Target> devices(boolean bluetooth) throws IOException {
        List<Target> result = new ArrayList<>();
        if (bluetooth) {
            for (BluetoothDevice dev : bluetooth().getBondedDevices()) {
                result.add(new Target(dev.getAddress(), dev.getName() + " · " + dev.getAddress()));
            }
        } else {
            for (UsbDevice dev : manager().getDeviceList().values()) {
                if (printerInterface(dev) != null) {
                    String name = String.format(java.util.Locale.ROOT, "USB %04x:%04x · %s",
                            dev.getVendorId(), dev.getProductId(), dev.getDeviceName());
                    result.add(new Target(dev.getDeviceName(), name));
                }
            }
        }
        return result;
    }

    static UsbEndpoint bulkOut(UsbInterface iface) {
        for (int i = 0; i < iface.getEndpointCount(); i++) {
            UsbEndpoint ep = iface.getEndpoint(i);
            if (ep.getType() == UsbConstants.USB_ENDPOINT_XFER_BULK && ep.getDirection() == UsbConstants.USB_DIR_OUT) return ep;
        }
        return null;
    }

    static UsbInterface printerInterface(UsbDevice dev) {
        UsbInterface best = null;
        int priority = 0;
        for (int i = 0; i < dev.getInterfaceCount(); i++) {
            UsbInterface iface = dev.getInterface(i);
            int rank = UsbPrintLanguage.rawPriority(iface.getInterfaceClass(), iface.getInterfaceSubclass(),
                    iface.getInterfaceProtocol(), bulkOut(iface) != null);
            if (rank > priority) { best = iface; priority = rank; }
        }
        return best;
    }

    UsbDevice usb(String key) throws IOException {
        UsbDevice dev = manager().getDeviceList().get(key);
        if (dev == null || printerInterface(dev) == null) throw new IOException("USB 打印机已断开");
        return dev;
    }

    long send(boolean bluetooth, String key, InputStream input) throws IOException {
        if (bluetooth) {
            BluetoothSocket sock = bluetooth().getRemoteDevice(key).createRfcommSocketToServiceRecord(SERIAL_PORT);
            return DirectStream.socket(input, sock, () -> { sock.connect(); return sock.getOutputStream(); });
        }
        return sendUsb(usb(key), input);
    }

    long sendUsb(UsbDevice expected, InputStream input) throws IOException {
        UsbManager mgr = manager();
        UsbDevice dev = mgr.getDeviceList().get(expected.getDeviceName());
        UsbPrintJob.requireAccess(expected, dev, dev != null && mgr.hasPermission(dev));
        UsbInterface iface = printerInterface(dev);
        if (iface == null) throw new IOException("缺少传统 USB 打印接口");
        UsbDeviceConnection conn = mgr.openDevice(dev);
        if (conn == null) throw new IOException("无法打开 USB 打印机");
        try {
            if (!conn.claimInterface(iface, true)) throw new IOException("USB 打印接口被占用");
            try {
                if (iface.getAlternateSetting() != 0 && !conn.setInterface(iface)) throw new IOException("无法启用打印接口");
                UsbEndpoint dest = bulkOut(iface);
                return DirectStream.copy(input, (buf, len) -> {
                    for (int offset = 0; offset < len;) {
                        int n = conn.bulkTransfer(dest, buf, offset, len - offset, 10000);
                        if (n <= 0) throw new IOException("USB 传输中断或超时");
                        offset += n;
                    }
                });
            } finally { conn.releaseInterface(iface); }
        } finally { conn.close(); }
    }
}
