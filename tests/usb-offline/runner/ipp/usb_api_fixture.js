// HP 111nw fixture, synthetic USB printer responding to actual app HTTP+IPP traffic.
let printer, profile, application;
let allowed = false;
let job, bytes, writes, requests, reads, claims, releases, closes, failed;
let peek = [], replied = false;
Java.perform(function () {
    const Thread = Java.use('android.app.ActivityThread');
    const Manager = Java.use('android.hardware.usb.UsbManager');
    const Device = Java.use('android.hardware.usb.UsbDevice');
    const Configuration = Java.use('android.hardware.usb.UsbConfiguration');
    const Interface = Java.use('android.hardware.usb.UsbInterface');
    const Endpoint = Java.use('android.hardware.usb.UsbEndpoint');
    const Connection = Java.use('android.hardware.usb.UsbDeviceConnection');
    const File = Java.use('java.io.File');
    const FileOutputStream = Java.use('java.io.FileOutputStream');
    const Intent = Java.use('android.content.Intent');
    const JString = Java.use('java.lang.String');
    const HashMap = Java.use('java.util.HashMap');
    const signed = n => (n > 127 ? n - 256 : n);
    function sendReply(endpoint, buffer, length) {
        if (endpoint.getAddress() !== 129 || replied) throw Error('Unexpected bulk IN');
        const received = String.fromCharCode(...peek);
        const headerEnd = received.indexOf('\r\n\r\n');
        if (!received.startsWith('POST /ipp/print HTTP/1.1\r\n') || headerEnd < 0) throw Error('HTTP request framing');
        const chunked = received.slice(0,headerEnd).includes('Transfer-Encoding: chunked');
        let offset = headerEnd + 4;
        if (chunked) offset = received.indexOf('\r\n',offset) + 2;
        const op = (peek[offset + 2] << 8) + peek[offset + 3];
        if ((!chunked && op !== 11) || (chunked && op !== 2)) throw Error('unexpected IPP operation ' + op);
        const payload = [1,1,0,0].concat(peek.slice(offset + 4,offset + 8),op === 11 ? profile.caps : profile.replyJob);
        const header = 'HTTP/1.1 200 OK\r\nContent-Type: application/ipp\r\nContent-Length: ' + payload.length + '\r\n\r\n';
        const data = Array.from(header, c => c.charCodeAt(0)).concat(payload);
        if (data.length > length) throw Error('fixture buffer too short');
        data.forEach((byte,i) => buffer[i] = signed(byte));
        replied = true;
        reads++;
        return data.length;
    }
    Manager.getDeviceList.implementation = function () {
        const list = HashMap.$new();
        if (printer) list.put(JString.$new(printer.getDeviceName()),printer);
        return list;
    };
    Manager.hasPermission.overload('android.hardware.usb.UsbDevice').implementation = () => allowed;
    Manager.requestPermission.overload('android.hardware.usb.UsbDevice','android.app.PendingIntent').implementation = function (target, callback) {
        if (!printer || target.getDeviceName() !== printer.getDeviceName()) throw Error('permission target');
        requests++;
        allowed = true;
        callback.send();
    };
    Manager.openDevice.implementation = function (target) {
        if (!allowed || !printer || target.getDeviceName() !== printer.getDeviceName()) throw Error('open target');
        peek = [];
        replied = false;
        return Connection.$new(target);
    };
    Connection.claimInterface.implementation = function (port, force) {
        if (port.getId() !== 0 || port.getAlternateSetting() !== 1 || port.getInterfaceProtocol() !== 4 || !force) throw Error('invalid claim');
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
            if (type !== 0x81 || request !== 0x0a || value !== 0 || index !== 0 || limit !== 1 || timeout !== 3000) throw Error('GET_INTERFACE setup mismatch');
            response[0] = profile.altMismatch && closes !== 0 ? 0 : 1;
            return 1;
        };
    Connection.setInterface.implementation = p => p.getAlternateSetting() === 1;
    Connection.bulkTransfer.overload('android.hardware.usb.UsbEndpoint','[B','int','int').implementation =
        (endpoint, data, size) => sendReply(endpoint,data,size);
    Connection.bulkTransfer.overload('android.hardware.usb.UsbEndpoint','[B','int','int','int').implementation =
        function (endpoint, buffer, offset, length, timeout) {
            if (endpoint.getAddress() !== 2 || timeout !== 12000) throw Error('bulk OUT mismatch');
            const count = Math.min(profile.maxWrite, length);
            for (let i = 0; i < count && peek.length < 4096; i++) peek.push(buffer[offset+i] & 255);
            const record = closes === 0 ? 'caps-query.http' : profile.output;
            if (!job) job = Java.retain(FileOutputStream.$new(File.$new(application.getExternalFilesDir(null),record)));
            job.write(buffer,offset,count);
            if (closes !== 0) { writes++; bytes += count; }
            return count;
        };
    Connection.close.implementation = function () {
        closes++;
        if (job) { job.close(); job.$dispose(); job = null; }
    };
    rpc.exports.attach = function (data) {
        return new Promise((resolve,reject) => Java.scheduleOnMainThread(function () {
            try {
                application = Java.retain(Thread.currentApplication());
                profile = data;
                bytes = writes = requests = reads = claims = releases = closes = 0;
                failed = allowed = false;
                if (printer) printer.$dispose();
                printer = Device.$new('/dev/bus/usb/001/011',data.vid,data.pid,0,0,0,'HP',data.model,'1',data.serial);
                const legacy = Interface.$new(0,0,null,7,1,2);
                legacy.setEndpoints(Java.array('android.os.Parcelable',[Endpoint.$new(2,2,512,0)]));
                const ipp = Interface.$new(0,1,null,7,1,4);
                ipp.setEndpoints(Java.array('android.os.Parcelable',[Endpoint.$new(2,2,512,0),Endpoint.$new(129,2,512,0)]));
                const config = Configuration.$new(1,null,128,50);
                config.setInterfaces(Java.array('android.os.Parcelable',[legacy,ipp]));
                printer.setConfigurations(Java.array('android.os.Parcelable',[config]));
                printer = Java.retain(printer);
                const intent = Intent.$new();
                intent.setClassName(application,'org.localprint.mobile.UsbPrintActivity');
                intent.addFlags(0x34000000);
                intent.setAction('android.hardware.usb.action.USB_DEVICE_ATTACHED');
                intent.putExtra.overload('java.lang.String','android.os.Parcelable').call(intent,'device',printer);
                application.startActivity(intent);
                resolve(true);
            } catch (error) { reject(String(error)); }
        }));
    };
    rpc.exports.stats = () => ({bytes,writes,requests,reads,claims,releases,closes,failed,open:!!job});
    send('111nw IPP bulk fixture ready');
});
