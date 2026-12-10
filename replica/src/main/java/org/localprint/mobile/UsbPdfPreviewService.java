package org.localprint.mobile;

import android.app.Service;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Message;
import android.os.Messenger;
import android.os.Process;
import android.os.RemoteException;
import android.util.Log;

public final class UsbPdfPreviewService extends Service {
    private HandlerThread worker;
    private Messenger requests;

    @Override public void onCreate() {
        super.onCreate();
        worker = new HandlerThread("usb-pdf-preview");
        worker.start();
        requests = new Messenger(new Handler(worker.getLooper(), this::preview));
    }

    @Override public IBinder onBind(Intent intent) { return requests.getBinder(); }
    @Override public void onDestroy() { worker.quitSafely(); super.onDestroy(); }

    private boolean preview(Message request) {
        if (request.replyTo == null) return true;
        Uri uri = request.getData().getParcelable("uri");
        UsbPdfPreview pdf = null;
        Message reply = Message.obtain();
        try {
            pdf = UsbPdfPreview.read(getApplicationContext(), uri);
            reply.setData(pdf.encode());
        } catch (Exception error) {
            Log.w("LocalPrintUSB", "PDF preview failed", error);
        }
        try { request.replyTo.send(reply); }
        catch (RemoteException closed) {
            if (pdf != null) pdf.file.delete();
            pdf = null;
        }
        // Some older Android renderers can fail on the next document after rejecting a broken PDF.
        if (pdf == null) Process.killProcess(Process.myPid());
        return true;
    }
}
