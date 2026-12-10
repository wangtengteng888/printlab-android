package org.localprint.mobile;

import java.io.ByteArrayOutputStream;

final class QpdlGdiCompression {
    static final int DELL_COLUMNS = 4960;
    private static final int DELL_STRIDE = DELL_COLUMNS / 8;
    private static final int DELL_RUN_BYTES_PER_ROW = 122;
    private static final int[] MATCH_DISTANCES = {1, 2, 4, 8, 16, 32, 48, 64};

    private QpdlGdiCompression() {}

    static byte[] dictionary(byte[] band, int stride, int rows) {
        byte[] columns = new byte[band.length];
        for (int column = 0; column < stride; column++) {
            for (int row = 0; row < rows; row++) {
                columns[column * rows + row] = (byte) ~band[row * stride + column];
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0xef); out.write(0xcd); out.write(0xab); out.write(0x09);
        out.write(64); out.write(0); out.write(0); out.write(0);
        for (int distance = 1; distance <= 64; distance++) {
            out.write(distance);
            out.write(0);
        }
        out.write(columns, 0, 64);
        int literalStart = 64;
        int pos = literalStart;
        while (pos < columns.length) {
            int bestCount = 0;
            int bestDistance = 0;
            int limit = Math.min(514, columns.length - pos);
            for (int distance : MATCH_DISTANCES) {
                if (columns[pos + bestCount] != columns[pos + bestCount - distance]) continue;
                int count = 0;
                while (count < limit && columns[pos + count] == columns[pos - distance + count]) count++;
                if (count > bestCount) {
                    bestCount = count;
                    bestDistance = distance;
                    if (count == limit) break;
                }
            }
            if (bestCount >= 3) {
                literals(out, columns, literalStart, pos);
                int count = bestCount - 3;
                out.write(0x80 | (count & 127));
                out.write(((count >>> 1) & 0xc0) | (bestDistance - 1));
                pos += bestCount;
                literalStart = pos;
            } else {
                pos++;
                if (pos - literalStart == 128) {
                    literals(out, columns, literalStart, pos);
                    literalStart = pos;
                }
            }
        }
        literals(out, columns, literalStart, pos);
        return out.toByteArray();
    }

    private static void literals(ByteArrayOutputStream out, byte[] data, int start, int end) {
        if (start == end) return;
        out.write(end - start - 1);
        out.write(data, start, end - start);
    }

    static byte[] runs(byte[] band, int stride, int width, int rows) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int previousX = 0;
        int previousY = 0;
        for (int y = 0; y < rows; y++) {
            int rowStart = out.size();
            int base = y * stride;
            for (int x = 0; x < width;) {
                if (!ink(band, base, x)) {
                    x++;
                    continue;
                }
                int first = x++;
                while (x < width && ink(band, base, x)) x++;
                writeRun(out, first - previousX, y - previousY, x - first);
                if (out.size() - rowStart > DELL_RUN_BYTES_PER_ROW) return null;
                previousX = first;
                previousY = y;
            }
        }
        int padding = 4 - (out.size() & 3);
        for (int i = 0; i < padding; i++) out.write(0);
        return out.toByteArray();
    }

    private static boolean ink(byte[] band, int base, int x) {
        return (band[base + (x >>> 3)] & (0x80 >>> (x & 7))) != 0;
    }

    private static void writeRun(ByteArrayOutputStream out, int dx, int dy, int count) {
        if (dy <= 1 && dx >= -128 && dx <= 127 && count <= 63) {
            out.write((dy << 6) | count);
            out.write(dx);
        } else if (dy <= 3 && count <= 4095) {
            out.write(0x80 | ((dx >>> 8) & 63));
            out.write(dx);
            out.write(0x80 | (dy << 4) | (count >>> 8));
            out.write(count);
        } else {
            int offset = dy * DELL_COLUMNS + dx;
            out.write(0xc0);
            out.write(offset >>> 16); out.write(offset >>> 8); out.write(offset);
            out.write(0xc0 | (count >>> 8)); out.write(count);
        }
    }

    static byte[] dense(byte[] band, int stride, int rows) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int row = 0; row < rows; row++) {
            int base = row * stride;
            int length = DELL_STRIDE;
            while (length > 0 && band[base + length - 1] == 0) length--;
            int white = DELL_STRIDE - length;
            if (white == 1) { length++; white = 0; }
            if (length > 0) {
                int control = 0x8000 | (length - 1);
                out.write(control >>> 8); out.write(control);
                for (int i = 0; i < length; i++) out.write(~band[base + i]);
            }
            if (white >= 2) {
                int control = 65537 - white;
                if (white > 65) out.write(control >>> 8);
                out.write(white > 65 ? control : control & 127);
                out.write(255);
            }
        }
        while ((out.size() & 3) != 0) out.write(0);
        return out.toByteArray();
    }
}
