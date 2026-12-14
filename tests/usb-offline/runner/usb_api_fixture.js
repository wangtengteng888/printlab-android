// Synthetic USB peripheral for the isolated API 25 LocalPrint AVD.
let printer, profile, application;
let allowed = false;
let job, bytes, writes, requests, reads, claims, releases, closes, failed;

Java.perform(function () {
    const Thread = Java.use('android.app.ActivityThread');
    const UsbManager = Java.use('android.hardware.usb.UsbManager');
    const UsbDevice = Java.use('android.hardware.usb.UsbDevice');
    const UsbConfiguration = Java.use('android.hardware.usb.UsbConfiguration');
    const UsbInterface = Java.use('android.hardware.usb.UsbInterface');
    const UsbEndpoint = Java.use('android.hardware.usb.UsbEndpoint');
    const Connection = Java.use('android.hardware.usb.UsbDeviceConnection');
    const File = Java.use('java.io.File');
    const FileOutputStream = Java.use('java.io.FileOutputStream');
    const Intent = Java.use('android.content.Intent');
    const JString = Java.use('java.lang.String');
    const HashMap = Java.use('java.util.HashMap');

    UsbManager.getDeviceList.implementation = function () {
        const devices = HashMap.$new();
        if (printer) devices.put(JString.$new(printer.getDeviceName()), printer);
        return devices;
    };
    UsbManager.hasPermission.overload('android.hardware.usb.UsbDevice').implementation = () => allowed;
    UsbManager.requestPermission.overload('android.hardware.usb.UsbDevice', 'android.app.PendingIntent')
        .implementation = function (target, callback) {
            if (!printer || target.getDeviceName() !== printer.getDeviceName()) throw Error('permission target');
            requests++;
            allowed = true;
            callback.send();
        };
    UsbManager.openDevice.implementation = function (target) {
        if (!allowed || !printer || target.getDeviceName() !== printer.getDeviceName()) throw Error('open target');
        return Connection.$new(target);
    };
    Connection.claimInterface.implementation = function (port, force) {
        if (port.getId() !== 0 || port.getInterfaceProtocol() !== 2 || !force) throw Error('invalid claim');
        claims++;
        return true;
    };
    Connection.releaseInterface.implementation = function (port) {
        if (port.getId() !== 0) throw Error('invalid release');
        releases++;
        return true;
    };
    Connection.controlTransfer.overload('int','int','int','int','[B','int','int').implementation =
        function (type, request, value, index, response, limit, timeout) {
            if (type !== 0xa1 || request !== 0 || value !== 0 || index !== 1 || limit !== 2048 || timeout !== 1500)
                throw Error('GET_DEVICE_ID setup mismatch');
            const id = profile.device_id;
            response[0] = (id.length + 2) >>> 8;
            response[1] = (id.length + 2) & 255;
            for (let i = 0; i < id.length; i++) response[i + 2] = id.charCodeAt(i);
            reads++;
            return id.length + 2;
        };
    Connection.setInterface.implementation = (port) => port.getAlternateSetting() === 1;
    Connection.bulkTransfer.overload('android.hardware.usb.UsbEndpoint','[B','int','int','int').implementation =
        function (endpoint, buffer, offset, length, timeout) {
            if (endpoint.getAddress() !== 2 || timeout !== 10000) throw Error('bulk OUT mismatch');
            if (++writes === profile.failAt) { failed = true; return -1; }
            if (!job) job = Java.retain(FileOutputStream.$new(File.$new(application.getExternalFilesDir(null), profile.output)));
            const count = Math.min(profile.maxWrite || 997, length);
            job.write(buffer, offset, count);
            bytes += count;
            return count;
        };
    Connection.close.implementation = function () {
        closes++;
        if (job) { job.close(); job.$dispose(); job = null; }
    };

    rpc.exports = {
        attach: function (data) {
            return new Promise((resolve, reject) => Java.scheduleOnMainThread(function () {
                try {
                    if (job) throw Error('USB job still open');
                    application = Java.retain(Thread.currentApplication());
                    profile = data;
                    if (printer) printer.$dispose();
                    printer = null;
                    allowed = false;
                    bytes = writes = requests = reads = claims = releases = closes = 0;
                    failed = false;
                    const intent = Intent.$new();
                    intent.setClassName(application, 'org.localprint.mobile.UsbPrintActivity');
                    intent.addFlags(0x34000000); // NEW_TASK, CLEAR_TOP, SINGLE_TOP.
                    if (data) {
                        const name = '/dev/bus/usb/001/' + ('00' + (data.pid & 255)).slice(-3);
                        const dev = UsbDevice.$new(name, data.vid || 0x1209, data.pid, 0, 0, 0,
                            'LocalPrint fixture', data.model, '1', data.serial);
                        const iface = UsbInterface.$new(0, 1, null, 7, 1, 2);
                        iface.setEndpoints(Java.array('android.os.Parcelable', [UsbEndpoint.$new(2, 2, 512, 0)]));
                        const config = UsbConfiguration.$new(1, null, 128, 50);
                        config.setInterfaces(Java.array('android.os.Parcelable', [iface]));
                        dev.setConfigurations(Java.array('android.os.Parcelable', [config]));
                        printer = Java.retain(dev);
                        intent.setAction('android.hardware.usb.action.USB_DEVICE_ATTACHED');
                        intent.putExtra.overload('java.lang.String','android.os.Parcelable').call(intent, 'device', dev);
                    }
                    application.startActivity(intent);
                    resolve(true);
                } catch (error) { reject(String(error)); }
            }));
        },
        stats: () => ({bytes, writes, requests, reads, claims, releases, closes, failed, open: !!job})
    };
    send('USB fixture ready');
});
