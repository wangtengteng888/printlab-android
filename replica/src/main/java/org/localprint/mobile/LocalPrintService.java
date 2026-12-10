package org.localprint.mobile;

import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.print.*;
import android.printservice.PrintJob;
import android.printservice.PrintService;
import android.printservice.PrinterDiscoverySession;

import java.io.IOException;
import java.io.InputStream;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Receives a spooler-rendered PDF and follows that job on the explicitly configured IPP queue. */
public final class LocalPrintService extends PrintService {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService workers = Executors.newCachedThreadPool();
    private final Map<PrintJobId, Entry> active = new HashMap<>();
    private boolean destroyed;
    private String configured() { return getSharedPreferences("print_service", 0).getString("queue", ""); }

    @Override protected PrinterDiscoverySession onCreatePrinterDiscoverySession() {
        return new PrinterDiscoverySession() {
            final SharedPreferences prefs = getSharedPreferences("print_service", 0);
            final SharedPreferences.OnSharedPreferenceChangeListener changed = (p,k) -> { if ("queue".equals(k)) refresh(); };
            void refresh() {
                if (isDestroyed()) return;
                String queue = configured();
                List<PrinterId> removed = new ArrayList<>();
                for (PrinterInfo printer : getPrinters()) {
                    if (!queue.equals(printer.getId().getLocalId())) removed.add(printer.getId());
                }
                if (!removed.isEmpty()) removePrinters(removed);
                if (queue.isEmpty()) return;
                PrinterId id = generatePrinterId(queue);
                PrinterCapabilitiesInfo caps = new PrinterCapabilitiesInfo.Builder(id)
                        .addMediaSize(PrintAttributes.MediaSize.ISO_A4, true)
                        .addMediaSize(PrintAttributes.MediaSize.NA_LETTER, false)
                        .addResolution(new PrintAttributes.Resolution("pdf", "PDF", 300, 300), true)
                        .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
                        .setColorModes(PrintAttributes.COLOR_MODE_COLOR, PrintAttributes.COLOR_MODE_COLOR)
                        .build();
                addPrinters(Collections.singletonList(new PrinterInfo.Builder(id, "本地打印 · IPP", PrinterInfo.STATUS_IDLE)
                        .setDescription(queue).setCapabilities(caps).build()));
            }
            public void onStartPrinterDiscovery(List<PrinterId> ignored) { prefs.registerOnSharedPreferenceChangeListener(changed); refresh(); }
            public void onStopPrinterDiscovery() { prefs.unregisterOnSharedPreferenceChangeListener(changed); }
            public void onValidatePrinters(List<PrinterId> ids) { refresh(); }
            public void onStartPrinterStateTracking(PrinterId id) { refresh(); }
            public void onStopPrinterStateTracking(PrinterId id) {}
            public void onDestroy() { prefs.unregisterOnSharedPreferenceChangeListener(changed); }
        };
    }

    private static final class Entry {
        final PrintJob job;
        final String queue;
        int id;
        boolean cancelRequested, busy;
        Entry(PrintJob job) { this.job = job; queue = job.getInfo().getPrinterId().getLocalId(); }
    }

    @Override protected void onConnected() {
        super.onConnected();
        for (PrintJob job : getActivePrintJobs()) follow(job);
    }
    @Override protected void onPrintJobQueued(PrintJob job) { follow(job); }

    private void follow(PrintJob job) {
        if (active.containsKey(job.getId())) return;
        Entry e = new Entry(job);
        active.put(job.getId(), e);
        String tag = job.getTag();
        try {
            if (tag != null && tag.startsWith("ipp/")) {
                e.id = Integer.parseInt(tag.substring(4)); poll(e); return;
            }
            if (tag != null) throw new IOException("之前的提交结果未知，请在打印机上核对后再打印。");
            if (!e.queue.equals(configured()) || e.queue.isEmpty()) throw new IOException("队列设置已改变，请重新选择打印机。");
            if (!job.start()) throw new IOException("无法开始系统打印作业");
            int copies = job.getInfo().getCopies();
            PrintAttributes.MediaSize paper = job.getInfo().getAttributes().getMediaSize();
            String media = paper != null && PrintAttributes.MediaSize.NA_LETTER.getId().equals(paper.getId())
                    ? "na_letter_8.5x11in" : "iso_a4_210x297mm";
            if (!job.setTag("submitting")) throw new IOException("无法保存提交状态");
            ParcelFileDescriptor data = job.getDocument().getData();
            if (data == null) throw new IOException("系统未提供作业 PDF");
            e.busy = true;
            workers.execute(() -> {
                try (InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(data)) {
                    int id = IppClient.printPdf(e.queue, in, data.getStatSize(), copies, media);
                    main.post(() -> {
                        if (destroyed) return;
                        e.busy = false; e.id = id;
                        job.setTag("ipp/" + id); poll(e);
                    });
                } catch (Exception ex) {
                    main.post(() -> fail(e, "提交结果未确认，请核对打印机。 " + ex.getMessage()));
                }
            });
        } catch (Exception ex) { fail(e, ex.getMessage()); }
    }

    private void poll(Entry e) {
        if (destroyed || e.busy || !active.containsKey(e.job.getId())) return;
        e.busy = true;
        boolean cancel = e.cancelRequested;
        workers.execute(() -> {
            String warning = null;
            if (cancel) {
                try { IppClient.cancelJob(e.queue, e.id); }
                catch (Exception ex) { warning = "取消结果待确认。 "; }
            }
            try {
                int state = IppClient.jobState(e.queue, e.id);
                String prefix = warning == null ? "" : warning;
                main.post(() -> update(e, state, prefix, cancel));
            } catch (Exception ex) {
                main.post(() -> {
                    if (destroyed) return;
                    e.busy = false;
                    e.job.block("无法查询队列作业 " + e.id + "。将再次查询。");
                    main.postDelayed(() -> poll(e), 15000);
                });
            }
        });
    }

    private void update(Entry e, int state, String prefix, boolean handledCancel) {
        if (destroyed) return;
        e.busy = false;
        if (handledCancel) e.cancelRequested = false;
        if (state == 7) { e.job.cancel(); active.remove(e.job.getId()); return; }
        if (state == 8) { fail(e, "IPP 队列已中止作业 " + e.id); return; }
        if (e.job.isBlocked() || e.job.isQueued()) e.job.start();
        if (state == 9) { e.job.complete(); active.remove(e.job.getId()); return; }
        if (state == 4 || state == 6) e.job.block(prefix + "队列暂停或保留作业 " + e.id);
        else e.job.setStatus(prefix + "IPP 作业 " + e.id + "，状态 " + state);
        main.postDelayed(() -> poll(e), e.cancelRequested ? 0 : 4000);
    }

    private void fail(Entry e, String message) {
        if (destroyed) return;
        e.job.fail(message); active.remove(e.job.getId());
    }

    @Override protected void onRequestCancelPrintJob(PrintJob job) {
        Entry e = active.get(job.getId());
        if (e == null) {
            if (job.getTag() == null && job.isQueued()) { job.cancel(); return; }
            follow(job); e = active.get(job.getId());
        }
        if (e == null) return;
        e.cancelRequested = true; job.setStatus("正在确认队列取消结果");
        if (e.id > 0) poll(e);
    }

    @Override public void onDestroy() {
        destroyed = true; main.removeCallbacksAndMessages(null); workers.shutdown(); super.onDestroy();
    }
}
