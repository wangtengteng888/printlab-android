package org.localprint.mobile;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** HTTP/1.1 framing on a bidirectional IPP USB interface. */
final class IppUsbHttp {
    private static final int LIMIT = 512 * 1024;

    static UsbIppMessage.Reply exchange(InputStream input, OutputStream output, String format, File document) throws IOException {
        return exchange(input, output, format, document, "");
    }
    static UsbIppMessage.Reply exchange(InputStream input, OutputStream output, String format, File document, String media) throws IOException {
        if (document != null && format == null) throw new IOException("打印数据缺少格式");
        int op = format == null ? UsbIppMessage.GET_PRINTER_ATTRIBUTES :
                (document == null ? UsbIppMessage.VALIDATE_JOB : UsbIppMessage.PRINT_JOB);
        return exchange(input,output,format,document,media,op);
    }
    static UsbIppMessage.Reply exchange(InputStream input,OutputStream output,String format,File document,String media,int op) throws IOException {
        if ((op == UsbIppMessage.PRINT_JOB) != (document != null)) throw new IOException("作业数据与请求类型不一致");
        UsbIppMessage message = new UsbIppMessage();
        byte[] ipp = message.request(op, format, media);
        String framing = document == null ? "Content-Length: " + ipp.length : "Transfer-Encoding: chunked";
        String headers = "POST " + UsbIppMessage.PATH + " HTTP/1.1\r\nHost: localhost\r\n"
                + "Content-Type: application/ipp\r\nAccept: application/ipp\r\nConnection: close\r\n" + framing + "\r\n\r\n";
        output.write(headers.getBytes(StandardCharsets.US_ASCII));
        if (document == null) {
            output.write(ipp);
        } else {
            output.flush();
            writeChunk(output, ipp, ipp.length);
            try (InputStream file = new FileInputStream(document)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = file.read(buf)) != -1) writeChunk(output, buf, n);
            }
            output.write("0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
        }
        output.flush();
        return message.decode(response(new DataInputStream(new BufferedInputStream(input))));
    }

    private static void writeChunk(OutputStream output, byte[] bytes, int count) throws IOException {
        output.write((Integer.toHexString(count) + "\r\n").getBytes(StandardCharsets.US_ASCII));
        output.write(bytes, 0, count);
        output.write('\r');
        output.write('\n');
        output.flush();
    }

    private static String line(DataInputStream in) throws IOException {
        StringBuilder s = new StringBuilder();
        while (s.length() < 8192) {
            int ch = in.readUnsignedByte();
            if (ch == '\r') {
                if (in.readUnsignedByte() != '\n') break;
                return s.toString();
            }
            s.append((char)ch);
        }
        throw new IOException("无效的 HTTP 响应行");
    }

    static byte[] response(DataInputStream in) throws IOException {
        for (int i = 0; i < 5; i++) {
            String status = line(in);
            if (!status.matches("HTTP/1\\.[01] [0-9]{3}( .*|)")) throw new IOException("无效的 HTTP 状态行");
            int code = Integer.parseInt(status.substring(9, 12));
            int length = -1;
            boolean chunked = false;
            for (int n = 0; ; n++) {
                if (n == 128) throw new IOException("HTTP 响应头过多");
                String header = line(in);
                if (header.isEmpty()) break;
                String[] pair = header.split(":", 2);
                if (pair.length != 2) throw new IOException("无效的 HTTP 响应头");
                String name = pair[0].toLowerCase(Locale.ROOT), value = pair[1].trim();
                if (name.equals("content-length")) length = size(value, 10);
                if (name.equals("transfer-encoding")) {
                    if (!value.equalsIgnoreCase("chunked")) throw new IOException("无法解析响应传输编码");
                    chunked = true;
                }
            }
            if (code >= 100 && code < 200) continue;
            if (code != 200) throw new IOException("打印队列 HTTP " + code);
            if (chunked) return chunks(in);
            if (length < 0) throw new IOException("打印机未标明 HTTP 响应长度");
            byte[] result = new byte[length];
            in.readFully(result);
            return result;
        }
        throw new IOException("打印机未返回最终 HTTP 状态");
    }

    private static int size(String value, int radix) throws IOException {
        try {
            long n = Long.parseLong(value, radix);
            if (n >= 0 && n <= LIMIT) return (int)n;
        } catch (NumberFormatException ignored) {}
        throw new IOException("无效的 HTTP 响应长度");
    }

    private static byte[] chunks(DataInputStream in) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        while (true) {
            int n = size(line(in).split(";", 2)[0].trim(), 16);
            if (n == 0) {
                for (int i = 0; i < 128; i++) if (line(in).isEmpty()) return bytes.toByteArray();
                throw new IOException("HTTP 尾部字段过多");
            }
            if (n > LIMIT - bytes.size()) throw new IOException("IPP 响应过大");
            byte[] chunk = new byte[n];
            in.readFully(chunk);
            bytes.write(chunk);
            if (!line(in).isEmpty()) throw new IOException("HTTP 分块未结束");
        }
    }
}
