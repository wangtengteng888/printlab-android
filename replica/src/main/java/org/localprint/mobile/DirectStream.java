package org.localprint.mobile;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Transfers the original bytes, without a printer-language conversion. */
final class DirectStream {
    interface Sink { void write(byte[] bytes, int count) throws IOException; }
    interface Output { OutputStream open() throws IOException; }

    static long copy(InputStream input, Sink sink) throws IOException {
        byte[] buffer = new byte[8192];
        long count = 0;
        for (int n; (n = input.read(buffer)) != -1;) {
            if (n == 0) continue;
            sink.write(buffer, n);
            count += n;
        }
        if (count == 0) throw new IOException("文件为空");
        return count;
    }

    static long socket(InputStream input, Closeable socket, Output connect) throws IOException {
        // Closing the transport also unblocks a stalled connect/write on RFCOMM.
        long[] lastProgress = { System.nanoTime() };
        ScheduledExecutorService watchdog = Executors.newSingleThreadScheduledExecutor();
        watchdog.scheduleAtFixedRate(() -> {
            synchronized (lastProgress) {
                if (System.nanoTime() - lastProgress[0] < TimeUnit.SECONDS.toNanos(45)) return;
            }
            try { socket.close(); } catch (IOException ignored) {}
        }, 5, 5, TimeUnit.SECONDS);
        try (Closeable closeSocket = socket; OutputStream output = connect.open()) {
            long bytes = copy(input, (buffer, length) -> {
                output.write(buffer, 0, length);
                synchronized (lastProgress) { lastProgress[0] = System.nanoTime(); }
            });
            output.flush();
            return bytes;
        } finally {
            watchdog.shutdownNow();
        }
    }

    static long tcp(InputStream input, String host, int port) throws IOException {
        if (host.trim().isEmpty() || port < 1 || port > 65535) throw new IOException("请输入有效的主机和端口");
        Socket socket = new Socket();
        return socket(input, socket, () -> {
            socket.connect(new InetSocketAddress(host.trim(), port), 10000);
            return socket.getOutputStream();
        });
    }

    private DirectStream() {}
}
