package org.localprint.mobile;

import java.io.IOException;
import java.io.OutputStream;

final class Escp2PackBits {
    static void write(OutputStream out, byte[] data) throws IOException {
        int pos = 0;
        while (pos < data.length) {
            int count = repeated(data, pos);
            if (count >= 3) {
                out.write(257 - count);
                out.write(data[pos]);
                pos += count;
                continue;
            }
            int start = pos++;
            while (pos < data.length && pos - start < 128 && repeated(data, pos) < 3) pos++;
            out.write(pos - start - 1);
            out.write(data, start, pos - start);
        }
    }

    private static int repeated(byte[] data, int start) {
        int end = start + 1;
        while (end < data.length && end - start < 128 && data[start] == data[end]) end++;
        return end - start;
    }
}
