package org.localprint.mobile;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** Writes the ordinary-paper monochrome variants of the big-endian ZjStream format. */
final class ZjStreamJob {
    private static final String UEL = "\u001b%-12345X";
    private static final int START_DOCUMENT = 0, END_DOCUMENT = 1, START_PAGE = 2, END_PAGE = 3;
    private static final int JBIG_HEADER = 4, JBIG_DATA = 5, END_JBIG = 6, HP_STRIPE = 12;
    private static final int BLOCK_SIZE = 65536;
    static final int STRIPE_ROWS = 100;

    private final DataOutputStream out;
    private final ZjStreamProfile profile;

    ZjStreamJob(DataOutputStream out, ZjStreamProfile profile) throws IOException {
        this.out = out;
        this.profile = profile;
        if (!profile.striped()) ascii(UEL + "@PJL JOB\n@PJL SET JAMRECOVERY=OFF\n@PJL SET DENSITY=3\n"
                + "@PJL SET ECONOMODE=OFF\n@PJL SET RET=MEDIUM\n" + UEL);
        ascii("JZJZ");
        if (profile.format == ZjStreamProfile.Format.MONO_2) integers(START_DOCUMENT, 1, 0, 2, 1);
        else integers(START_DOCUMENT, 1, 0, 2, 1, 0, 0);
    }

    Page beginPage(boolean letter) throws IOException {
        int width = profile.width(letter), rows = profile.height(letter), paper = letter ? 1 : 9;
        int padded = (width + 127) & ~127;
        int video = width / profile.horizontalSamples;
        if (profile.striped()) {
            integers(START_PAGE, 0x14, 1, 3, paper, 4, 1, 5, 7, 6, 1, 7, 1, 8, 600, 9, 600,
                    0xc, width, 0xd, rows, 0x10, 1, 0x11, video, 0x12, rows);
            header(HP_STRIPE, 8, 116, 0);
            item(0x65, 1); item(0x68, padded); item(0x6b, padded); item(0x69, STRIPE_ROWS);
            item(0x6a, 1); item(0x10, 1); item(0x14, 4);
            out.writeInt(32); out.writeShort(0x66); out.writeShort(0x0400); out.writeInt(20);
            JbigBilevel.header(out, padded, STRIPE_ROWS, profile.maxAdaptiveX);
        } else {
            int rasterWidth = profile.format == ZjStreamProfile.Format.CP1025 ? padded : width;
            header(START_PAGE, 13, 156, 0);
            if (profile.format == ZjStreamProfile.Format.MONO_1) item(0x17, 0);
            if (profile.format == ZjStreamProfile.Format.CP1025) item(0x14, 1);
            item(0x11, video); item(0x12, rows); item(0x10, profile.horizontalSamples);
            item(0xc, rasterWidth); item(0xd, rows); item(7, 1); item(8, 600); item(9, 600);
            if (profile.format == ZjStreamProfile.Format.MONO_2) item(0x16, 1);
            item(5, 7); item(4, 1); item(3, paper); item(6, 1);
            header(JBIG_HEADER, 0, 0, 20);
            JbigBilevel.header(out, padded, rows, profile.maxAdaptiveX);
        }
        return new Page(padded, rows);
    }

    void endDocument() throws IOException {
        integers(END_DOCUMENT);
        if (!profile.striped()) ascii(UEL + "@PJL EOJ\n" + UEL);
    }

    final class Page {
        final int paddedWidth;
        private final int rows;
        private final Blocks blocks;
        private final ByteArrayOutputStream strip;
        private JbigBilevel jbig;
        private int rowIndex, stripRows, black;

        private Page(int paddedWidth, int rows) {
            this.paddedWidth = paddedWidth;
            this.rows = rows;
            blocks = profile.striped() ? null : new Blocks();
            strip = profile.striped() ? new ByteArrayOutputStream(8192) : null;
            if (blocks != null) jbig = new JbigBilevel(blocks, paddedWidth, rows);
        }

        void writeRow(byte[] data) throws IOException {
            if (strip != null && rowIndex % STRIPE_ROWS == 0) {
                strip.reset();
                stripRows = Math.min(rows - rowIndex, STRIPE_ROWS);
                jbig = new JbigBilevel(strip, paddedWidth, stripRows);
            }
            jbig.writeRow(data);
            if (profile.format == ZjStreamProfile.Format.CP1025) {
                for (byte value : data) black += Integer.bitCount(value & 255);
            }
            rowIndex++;
            if (strip != null && (rowIndex % STRIPE_ROWS == 0 || rowIndex == rows)) writeStripe(rowIndex == rows);
        }

        private void writeStripe(boolean last) throws IOException {
            int pad = (-strip.size()) & 3;
            header(HP_STRIPE, last ? 3 : 1, last ? 36 : 12, strip.size() + pad);
            item(0x14, 4);
            if (last) { item(0x69, stripRows); item(0x67, 1); }
            strip.writeTo(out);
            zeros(pad);
        }

        void endPage() throws IOException {
            if (rowIndex != rows) throw new IOException("ZjStream 页面缺少栅格行");
            if (blocks != null) {
                blocks.writeBlock(true);
                integers(END_JBIG);
            }
            if (profile.striped() || profile.format == ZjStreamProfile.Format.CP1025) {
                int k = profile.striped() ? 1 : black;
                integers(END_PAGE, 0x8200, 0, 0x8201, 0, 0x8202, 0, 0x8203, k,
                        0x8204, 0, 0x8205, 0, 0x8206, 0, 0x8207, k);
            } else integers(END_PAGE);
        }
    }

    private final class Blocks extends OutputStream {
        private final byte[] bytes = new byte[BLOCK_SIZE];
        private int length;

        @Override public void write(int value) throws IOException {
            if (length == bytes.length) writeBlock(false);
            bytes[length++] = (byte) value;
        }

        private void writeBlock(boolean last) throws IOException {
            int pad = last ? 16 + ((-length) & 3) : 0;
            header(JBIG_DATA, 0, 0, length + pad);
            out.write(bytes, 0, length);
            zeros(pad);
            length = 0;
        }
    }

    private void integers(int kind, int... pairs) throws IOException {
        header(kind, pairs.length / 2, pairs.length * 6, 0);
        for (int i = 0; i < pairs.length; i += 2) item(pairs[i], pairs[i + 1]);
    }

    private void header(int kind, int count, int itemsBytes, int payload) throws IOException {
        out.writeInt(16 + itemsBytes + payload);
        out.writeInt(kind);
        out.writeInt(count);
        out.writeShort(itemsBytes);
        out.writeShort(0x5a5a);
    }

    private void item(int key, int number) throws IOException {
        out.writeInt(12);
        out.writeShort(key);
        out.writeShort(0x0100);
        out.writeInt(number);
    }

    private void zeros(int count) throws IOException { for (int i = 0; i < count; i++) out.write(0); }
    private void ascii(String value) throws IOException { out.write(value.getBytes(StandardCharsets.US_ASCII)); }
}
