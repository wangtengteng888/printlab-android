// App test only. Extends usb_api_fixture.js in the isolated Android guest.
Java.perform(function () {
    const UsbActivity = Java.use('org.localprint.mobile.UsbPrintActivity');
    const File = Java.use('java.io.File');
    const FileOutputStream = Java.use('java.io.FileOutputStream');
    const FileInputStream = Java.use('java.io.FileInputStream');
    const Digest = Java.use('java.security.MessageDigest');
    const Uri = Java.use('android.net.Uri');
    const Base64 = Java.use('android.util.Base64');
    const resume = UsbActivity.onResume.overload();
    const Preview = Java.use('org.localprint.mobile.UsbPdfPreview');
    let active = null, source = null;

    resume.implementation = function () {
        if (active) active.$dispose();
        active = Java.retain(this);
        resume.call(this);
    };

    function main(work) {
        return new Promise((resolve, reject) => Java.scheduleOnMainThread(function () {
            try { resolve(work()); }
            catch (error) { reject(String(error)); }
        }));
    }

    async function waitFor(work, limit) {
        const deadline = Date.now() + limit;
        do {
            const value = await main(work);
            if (value) return value;
            await new Promise(resolve => setTimeout(resolve, 12));
        } while (Date.now() < deadline);
        throw Error('UI state timeout');
    }

    function digest(file) {
        const sum = Digest.getInstance('SHA-256');
        const input = FileInputStream.$new(file);
        const buffer = Java.array('byte', Array(16384).fill(0));
        try {
            let n;
            while ((n = input.read(buffer)) !== -1) sum.update(buffer, 0, n);
        } finally { input.close(); }
        return Array.from(sum.digest(), b => ('0' + (b & 255).toString(16)).slice(-2)).join('');
    }

    const attach = rpc.exports.attach;
    rpc.exports.auditcase = async function (fixture, encodedPdf) {
        await attach(fixture);
        const selected = await waitFor(function () {
            if (!active || !reads || !active.route.value || active.probing.value) return null;
            return active.route.value.raw.value.toString();
        }, 5500);
        if (selected === 'UNKNOWN')
            return {outcome: 'unmatched', route: selected, reads, requests, writes};
        await main(function () {
            if (active.ordinary.value.getVisibility() !== 0 || active.ordinaryAccepted.value)
                throw Error('Expected an unconfirmed printer');
            active.ordinary.value.performClick();
            if (!active.test.value.isEnabled() || !active.document.value.isEnabled()
                    || active.install.value.getVisibility() === 0)
                throw Error('Printing requires a download or the device is not ready');
            if (!source) {
                source = Java.retain(File.$new(application.getCacheDir(), 'offline-audit-source.pdf'));
                const file = FileOutputStream.$new(source);
                try { file.write(Base64.decode(encodedPdf, 0)); }
                finally { file.close(); }
            }
            active.pickerDevice.value = active.device.value;
            active.pdfPreview.value = Preview.read(active, Uri.fromFile(source));
            active.refresh();
            if (!active.confirm.value.isEnabled() || !active.confirm.value.performClick())
                throw Error('Preview confirmation was unavailable');
        });
        const result = await waitFor(function () {
            const last = application.getSharedPreferences('usb-print', 0).getString('last', '').toString();
            return last.includes('正在准备作业') ? null : last;
        }, 8500);
        const counters = rpc.exports.stats();
        if (!result.includes(' · ' + selected + ' · USB 已写入') || job || failed
                || reads !== 1 || requests !== 1 || claims !== 2 || releases !== 2 || closes !== 2 || !bytes)
            return {outcome: 'failed', route: selected, result, ...counters};
        const hash = await main(() => digest(File.$new(application.getExternalFilesDir(null), fixture.output)));
        return {outcome: 'submitted', route: selected, hash, ...counters};
    };
});
