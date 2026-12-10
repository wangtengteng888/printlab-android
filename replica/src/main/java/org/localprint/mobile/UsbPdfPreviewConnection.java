package org.localprint.mobile;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;

final class UsbPdfPreviewConnection implements ServiceConnection {
    interface Result { void delivered(UsbPdfPreview pdf); }

    private final Context context;
    private final Uri source;
    private final Result result;
    private final Messenger response = new Messenger(new Handler(Looper.getMainLooper(), this::receive));
    private boolean bound;

    UsbPdfPreviewConnection(Context context, Uri source, Result result) {
        this.context = context;
        this.source = source;
        this.result = result;
    }

    void start() {
        bound = context.bindService(new Intent(context, UsbPdfPreviewService.class), this, Context.BIND_AUTO_CREATE);
        if (!bound) result.delivered(null);
    }

    void close() {
        if (bound) context.unbindService(this);
        bound = false;
    }

    @Override public void onServiceConnected(ComponentName name, IBinder endpoint) {
        if (!bound) return;
        Bundle data = new Bundle();
        data.putParcelable("uri", source);
        Message request = Message.obtain();
        request.setData(data);
        request.replyTo = response;
        try { new Messenger(endpoint).send(request); }
        catch (RemoteException unavailable) { onServiceDisconnected(name); }
    }

    @Override public void onServiceDisconnected(ComponentName name) {
        if (!bound) return;
        close();
        result.delivered(null);
    }

    private boolean receive(Message message) {
        UsbPdfPreview pdf = UsbPdfPreview.decode(message.getData());
        if (bound) { close(); result.delivered(pdf); }
        else if (pdf != null) pdf.file.delete();
        return true;
    }
}
