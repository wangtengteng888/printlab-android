package org.localprint.mobile;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

/** Print-Job for a user-selected queue that accepts PDF (RFC 8010/8011). */
public final class IppClient {
    private static final AtomicInteger NEXT = new AtomicInteger(1);

    static void attribute(DataOutputStream output, int tag, String name, String value) throws IOException {
        byte[] key = name.getBytes(StandardCharsets.US_ASCII);
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > 32767) throw new IOException("属性太长");
        output.writeByte(tag);
        output.writeShort(key.length);
        output.write(key);
        output.writeShort(bytes.length);
        output.write(bytes);
    }

    public static int printPdf(String queue, InputStream document, long length) throws IOException {
        return printPdf(queue, document, length, 1, null);
    }

    static int printPdf(String queue, InputStream document, long length, int copies, String media) throws IOException {
        if (copies < 1) throw new IOException("无效的打印份数");
        return request(queue, document, length, 2, 0, copies, media);
    }

    static int jobState(String queue, int jobId) throws IOException {
        return request(queue, null, 0, 9, jobId, 1, null);
    }

    static void cancelJob(String queue, int jobId) throws IOException {
        request(queue, null, 0, 8, jobId, 1, null);
    }

    static void binary(DataOutputStream out, int tag, String name, int value, int size) throws IOException {
        byte[] key = name.getBytes(StandardCharsets.US_ASCII);
        out.writeByte(tag); out.writeShort(key.length); out.write(key); out.writeShort(size);
        if (size == 1) out.writeByte(value); else out.writeInt(value);
    }

    private static int request(String queue, InputStream document, long length, int operation,
                               int jobId, int copies, String media) throws IOException {
        URI uri;
        try {
            uri = new URI(queue.trim());
        } catch (URISyntaxException error) {
            throw new IOException("打印机地址格式有误", error);
        }
        boolean tls = "ipps".equalsIgnoreCase(uri.getScheme());
        if ((!tls && !"ipp".equalsIgnoreCase(uri.getScheme())) || uri.getHost() == null
                || uri.getRawUserInfo() != null || uri.getRawFragment() != null || uri.getPort() > 65535) {
            throw new IOException("请输入完整的 ipp:// 或 ipps:// 打印队列地址");
        }
        String path = uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
        if (uri.getRawQuery() != null) path += "?" + uri.getRawQuery();
        URL url = new URL(tls ? "https" : "http", uri.getHost(), uri.getPort() < 0 ? 631 : uri.getPort(), path);
        int id = NEXT.getAndIncrement();
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        DataOutputStream header = new DataOutputStream(buffer);
        header.writeShort(0x0101);
        header.writeShort(operation);
        header.writeInt(id);
        header.writeByte(1);   // operation-attributes-tag
        attribute(header, 0x47, "attributes-charset", "utf-8");
        attribute(header, 0x48, "attributes-natural-language", "zh-cn");
        attribute(header, 0x45, "printer-uri", uri.toASCIIString());
        if (jobId > 0) binary(header, 0x21, "job-id", jobId, 4);
        attribute(header, 0x42, "requesting-user-name", "localprint");
        if (operation == 2) {
            attribute(header, 0x42, "job-name", "PDF");
            attribute(header, 0x49, "document-format", "application/pdf");
            if (copies > 1 || media != null) {
                binary(header, 0x22, "ipp-attribute-fidelity", 1, 1);
                header.writeByte(2);
                if (copies > 1) binary(header, 0x21, "copies", copies, 4);
                if (media != null) attribute(header, 0x44, "media", media);
            }
        } else if (operation == 9) {
            attribute(header, 0x44, "requested-attributes", "job-state");
        }
        header.writeByte(3);
        return transmit(url, buffer.toByteArray(), id, document, length, operation);
    }

    private static int transmit(URL url, byte[] header, int id, InputStream pdf, long length, int operation) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        try {
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(30000);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/ipp");
            conn.setDoOutput(true);
            if (length >= 0) conn.setFixedLengthStreamingMode(length + header.length);
            else conn.setChunkedStreamingMode(32768);
            try (OutputStream out = conn.getOutputStream()) {
                out.write(header);
                byte[] chunk = new byte[32768];
                int count;
                while (pdf != null && (count = pdf.read(chunk)) != -1) out.write(chunk, 0, count);
            }
            if (conn.getResponseCode() != 200) throw new IOException("HTTP " + conn.getResponseCode());
            try (DataInputStream in = new DataInputStream(new BufferedInputStream(conn.getInputStream()))) {
                return readResponse(in, id, operation);
            }
        } finally {
            conn.disconnect();
        }
    }

    static int readJob(DataInputStream in, int id) throws IOException {
        return readResponse(in, id, 2);
    }

    private static int readResponse(DataInputStream in, int id, int operation) throws IOException {
        int version = in.readUnsignedShort();
        int status = in.readUnsignedShort();
        if (in.readInt() != id || (version >> 8) < 1 || (version >> 8) > 2)
            throw new IOException("未收到本次作业的 IPP 响应");
        if (status > 0xff) throw new IOException(String.format(Locale.ROOT, "IPP 状态 0x%04x", status));
        int group = 0;
        int valueRead = 0;
        for (int attributes = 0; attributes < 1024; attributes++) {
            int tag = in.readUnsignedByte();
            if (tag == 3) {
                if (operation == 8) return 0;
                if (valueRead > 0) return valueRead;
                throw new IOException(operation == 2 ? "队列未返回作业编号，请在打印机端核对作业" : "队列未返回作业状态");
            }
            if (tag < 16) { group = tag; continue; }
            byte[] name = new byte[in.readUnsignedShort()];
            in.readFully(name);
            int len = in.readUnsignedShort();
            String key = new String(name, StandardCharsets.US_ASCII);
            if (group == 2 && len == 4 && ((operation == 2 && tag == 0x21 && key.equals("job-id"))
                    || (operation == 9 && tag == 0x23 && key.equals("job-state")))) {
                valueRead = in.readInt();
            } else {
                byte[] value = new byte[len];
                in.readFully(value);
            }
        }
        throw new IOException("IPP 响应缺少结束标记");
    }
}
