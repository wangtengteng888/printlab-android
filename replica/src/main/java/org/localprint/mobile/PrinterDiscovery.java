package org.localprint.mobile;

import android.app.*;
import android.content.Context;
import android.net.nsd.*;
import android.widget.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class PrinterDiscovery {
    interface Selection { void use(String address); }
    private final Activity ui;
    private final Selection selection;
    private final NsdManager nsd;
    private NsdManager.DiscoveryListener session;
    private int generation;

    PrinterDiscovery(Activity ui, Selection selection) {
        this.ui = ui;
        this.selection = selection;
        nsd = (NsdManager) ui.getSystemService(Context.NSD_SERVICE);
    }

    void show() {
        stop();
        final int token = generation;
        ArrayAdapter<String> names = new ArrayAdapter<>(ui, android.R.layout.simple_list_item_1);
        Map<String, NsdServiceInfo> services = new HashMap<>();
        ListView list = new ListView(ui);
        list.setAdapter(names);
        AlertDialog dialog = new AlertDialog.Builder(ui).setTitle("正在查找 IPP 队列")
                .setView(list).setNegativeButton("关闭", null).create();
        dialog.setOnDismissListener(d -> stop());
        dialog.show();
        list.setOnItemClickListener((parent, row, index, id) -> {
            NsdServiceInfo target = services.get(names.getItem(index));
            if (target == null) return;
            list.setEnabled(false);
            resolve(target, dialog, list, token);
        });
        session = new NsdManager.DiscoveryListener() {
            public void onDiscoveryStarted(String type) {}
            public void onDiscoveryStopped(String type) {}
            public void onStopDiscoveryFailed(String type, int code) {}
            public void onStartDiscoveryFailed(String type, int code) {
                ui.runOnUiThread(() -> { if (generation == token) dialog.setTitle("查找失败 " + code); });
            }
            public void onServiceFound(NsdServiceInfo info) {
                ui.runOnUiThread(() -> {
                    if (generation == token && services.put(info.getServiceName(), info) == null)
                        names.add(info.getServiceName());
                });
            }
            public void onServiceLost(NsdServiceInfo info) {
                ui.runOnUiThread(() -> {
                    if (generation != token) return;
                    services.remove(info.getServiceName());
                    names.remove(info.getServiceName());
                });
            }
        };
        try { nsd.discoverServices("_ipp._tcp.", NsdManager.PROTOCOL_DNS_SD, session); }
        catch (RuntimeException e) { dialog.setTitle("查找失败，可手工输入队列地址"); }
    }

    private void resolve(NsdServiceInfo target, AlertDialog dialog, ListView list, int token) {
        NsdManager.ResolveListener callback = new NsdManager.ResolveListener() {
            public void onResolveFailed(NsdServiceInfo info, int code) {
                ui.runOnUiThread(() -> {
                    if (generation != token) return;
                    dialog.setTitle("读取队列失败 " + code);
                    list.setEnabled(true);
                });
            }
            public void onServiceResolved(NsdServiceInfo info) {
                ui.runOnUiThread(() -> {
                    if (generation != token) return;
                    try {
                        byte[] path = info.getAttributes().get("rp");
                        String resource = path == null ? "ipp/print" : new String(path, StandardCharsets.UTF_8);
                        if (!resource.startsWith("/")) resource = "/" + resource;
                        String address = new URI("ipp", null, info.getHost().getHostAddress(),
                                info.getPort(), resource, null, null).toASCIIString();
                        selection.use(address);
                        dialog.dismiss();
                    } catch (Exception error) { onResolveFailed(info, -1); }
                });
            }
        };
        try { nsd.resolveService(target, callback); }
        catch (RuntimeException e) { callback.onResolveFailed(target, -1); }
    }

    void stop() {
        generation++;
        if (session != null) {
            try { nsd.stopServiceDiscovery(session); }
            catch (RuntimeException ignored) { /* Already stopped by the OS. */ }
            session = null;
        }
    }
}
