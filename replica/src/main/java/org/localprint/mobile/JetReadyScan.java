package org.localprint.mobile;

import java.io.ByteArrayOutputStream;

/** Baseline monochrome JPEG entropy scan. JetReady carries tables separately. */
final class JetReadyScan {
    static final int[] QUANTIZATION = {
        2,7,14,30,30,30,30,30, 7,21,30,48,30,48,30,48,
        14,30,30,30,30,30,30,30, 30,48,30,48,30,48,30,48,
        30,30,30,30,30,30,30,30, 30,48,30,48,30,48,30,48,
        30,30,30,30,30,30,30,30, 30,48,30,48,30,48,30,48
    };
    private static final int[] ORDER = {
        0,1,8,16,9,2,3,10,17,24,32,25,18,11,4,5,
        12,19,26,33,40,48,41,34,27,20,13,6,7,14,21,28,
        35,42,49,56,57,50,43,36,29,22,15,23,30,37,44,51,
        58,59,52,45,38,31,39,46,53,60,61,54,47,55,62,63
    };
    // JPEG Annex K baseline luminance tables.
    private static final int[] DC = huffman("00010501010101010100000000000000", "000102030405060708090a0b");
    private static final int[] AC = huffman("0002010303020403050504040000017d",
            "01020300041105122131410613516107227114328191a1082342b1c11552d1f02433627282090a" +
            "161718191a25262728292a3435363738393a434445464748494a535455565758595a636465666768696a" +
            "737475767778797a838485868788898a92939495969798999aa2a3a4a5a6a7a8a9aab2b3b4b5b6b7b8b9ba" +
            "c2c3c4c5c6c7c8c9cad2d3d4d5d6d7d8d9dae1e2e3e4e5e6e7e8e9eaf1f2f3f4f5f6f7f8f9fa");
    private static final double[][] BASIS = basis();
    private final BitStream bits = new BitStream();
    private final double[][] horizontal = new double[8][8];
    private int previousDc;

    static byte[] encode(byte[] packed, int stride, int rows) {
        JetReadyScan scan = new JetReadyScan();
        for (int y = 0; y < rows; y += 8) {
            for (int x = 0; x < stride; x++) scan.block(packed, y * stride + x, stride);
        }
        return scan.bits.finish();
    }

    private void block(byte[] source, int start, int stride) {
        int any = 0, every = 255;
        for (int y = 0; y < 8; y++) {
            int row = source[start + y * stride] & 255;
            any |= row;
            every &= row;
        }
        if (any == 0 || every == 255) {
            writeDc(any == 0 ? -512 : 508);
            bits.symbol(AC[0]);
            return;
        }

        for (int y = 0; y < 8; y++) {
            int row = source[start + y * stride] & 255;
            for (int f = 0; f < 8; f++) {
                double sum = 0;
                for (int x = 0; x < 8; x++) {
                    sum += BASIS[f][x] * ((row & (128 >>> x)) == 0 ? -128 : 127);
                }
                horizontal[y][f] = sum;
            }
        }
        writeDc(coefficient(0));
        int zeros = 0;
        for (int i = 1; i < ORDER.length; i++) {
            int value = coefficient(ORDER[i]);
            if (value == 0) {
                zeros++;
            } else {
                while (zeros >= 16) {
                    bits.symbol(AC[0xf0]);
                    zeros -= 16;
                }
                int size = size(value);
                bits.symbol(AC[zeros * 16 + size]);
                bits.amplitude(value, size);
                zeros = 0;
            }
        }
        if (zeros != 0) bits.symbol(AC[0]);
    }

    private int coefficient(int natural) {
        int col = natural & 7;
        double sum = 0;
        for (int y = 0; y < 8; y++) sum += horizontal[y][col] * BASIS[natural >>> 3][y];
        return (int) Math.round(sum / QUANTIZATION[natural]);
    }

    private void writeDc(int value) {
        int diff = value - previousDc;
        int size = size(diff);
        bits.symbol(DC[size]);
        bits.amplitude(diff, size);
        previousDc = value;
    }

    private static int size(int value) { return 32 - Integer.numberOfLeadingZeros(Math.abs(value)); }

    private static double[][] basis() {
        double[][] transform = new double[8][8];
        for (int f = 0; f < 8; f++) for (int x = 0; x < 8; x++) {
            double scale = f == 0 ? Math.sqrt(0.125) : 0.5;
            transform[f][x] = scale * Math.cos((2 * x + 1) * f * Math.PI / 16);
        }
        return transform;
    }

    private static int[] huffman(String sizes, String alphabet) {
        byte[] counts = hex(sizes), symbols = hex(alphabet);
        int[] result = new int[256];
        int code = 0, index = 0;
        for (int length = 1; length <= counts.length; length++) {
            for (int i = 0; i < (counts[length - 1] & 255); i++) {
                result[symbols[index++] & 255] = (length << 16) | code++;
            }
            code <<= 1;
        }
        if (index != symbols.length) throw new IllegalStateException("Invalid JPEG alphabet size");
        return result;
    }

    static byte[] hex(String text) {
        byte[] result = new byte[text.length() / 2];
        for (int i = 0; i < result.length; i++) result[i] = (byte) Integer.parseInt(text.substring(i * 2, i * 2 + 2), 16);
        return result;
    }

    private static final class BitStream {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();
        private int pending, length;

        void symbol(int packed) {
            if (packed == 0) throw new IllegalStateException("Unsupported JPEG symbol");
            write(packed & 0xffff, packed >>> 16);
        }

        void amplitude(int value, int count) {
            if (count != 0) write(value < 0 ? ((1 << count) - 1) + value : value, count);
        }

        private void write(int value, int count) {
            pending = (pending << count) | value;
            length += count;
            while (length >= 8) {
                length -= 8;
                int next = (pending >>> length) & 255;
                out.write(next);
                if (next == 255) out.write(0);
            }
            pending &= (1 << length) - 1;
        }

        byte[] finish() {
            if (length != 0) {
                int fill = 8 - length;
                write((1 << fill) - 1, fill);
            }
            out.write(0xff);
            out.write(0xd9);
            return out.toByteArray();
        }
    }
}

