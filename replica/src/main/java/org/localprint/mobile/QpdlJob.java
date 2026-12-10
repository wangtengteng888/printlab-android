package org.localprint.mobile;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** Monochrome QPDL with whole-page JBIG or independently encoded 128-line bands. */
final class QpdlJob {
    static final int BAND_HEIGHT = 128;
    private static final int FULL_PAGE_BLOCK = 0x80000;
    private static final int BLOCK_MAGIC = 0x39abcdef;
    private static final String UEL = "\u001b%-12345X";

    private final DataOutputStream out;
    private final QpdlProfile profile;

    QpdlJob(DataOutputStream out, QpdlProfile profile) throws IOException {
        this.out = out;
        this.profile = profile;
        ascii(UEL + "@PJL SET COLORMODE=MONO\r\n");
        if (profile.pageTrailer) ascii("@PJL SET RESOLUTION=600\r\n@PJL SET BITSPERPIXEL=1\r\n");
        ascii("@PJL SET PAPERTYPE = NORMAL\r\n@PJL ENTER LANGUAGE = QPDL\r\n");
    }

    Page beginPage(boolean letter) throws IOException {
        int width = letter ? 4950 : 4810;
        int height = letter ? 6400 : 6816;
        int paddedWidth = (width + 127) & ~127;
        out.writeByte(0);
        out.writeByte(6); // 600 dpi vertical.
        out.writeShort(1);
        out.writeByte(letter ? 0 : 2);
        out.writeShort(letter ? 2550 : 2480);
        out.writeShort(letter ? 3300 : 3508);
        out.writeByte(1); // Automatic paper source.
        out.writeInt(0);
        out.writeByte(profile.banded ? 5 : 2);
        out.writeShort(0x0106);
        if (profile.banded) {
            out.writeByte(0x13);
            out.writeInt(0x23);
            out.writeByte(0x15);
            out.writeLong(0);
            out.writeByte(0);
            out.writeByte(0x14);
            JbigBilevel.header(out, paddedWidth, BAND_HEIGHT, BAND_HEIGHT, 0x40);
            out.write(new byte[]{0, 0, 1, (byte) ((paddedWidth >> 8) + 65)});
        }
        return new Page(width, height, paddedWidth);
    }

    void endDocument() throws IOException {
        out.writeByte(9);
        ascii(UEL);
    }

    final class Page {
        final int width, height, stride;
        private final ByteArrayOutputStream band;
        private final WholePageBlocks blocks;
        private JbigBilevel jbig;
        private int rows, bands;

        private Page(int width, int height, int paddedWidth) throws IOException {
            this.width = width;
            this.height = height;
            this.stride = paddedWidth / 8;
            band = profile.banded ? new ByteArrayOutputStream(8192) : null;
            blocks = profile.banded ? null : new WholePageBlocks(stride);
            if (blocks != null) {
                ByteArrayOutputStream header = new ByteArrayOutputStream(20);
                JbigBilevel.header(new DataOutputStream(header), paddedWidth, height, height, 0x48);
                byte[] data = header.toByteArray();
                wholePageBlock(0, stride, 0, data, data.length);
                jbig = new JbigBilevel(blocks, paddedWidth, height, height, true);
            }
        }

        void writeRow(byte[] row) throws IOException {
            if (rows >= height) throw new IOException("QPDL 页面栅格行过多");
            if (band != null && rows % BAND_HEIGHT == 0) {
                band.reset();
                jbig = new JbigBilevel(band, stride * 8, BAND_HEIGHT, BAND_HEIGHT, false);
            }
            jbig.writeRow(row);
            rows++;
            if (band != null && rows % BAND_HEIGHT == 0) writeBand();
        }

        private void writeBand() throws IOException {
            byte[] data = band.toByteArray();
            bandHeader(bands++, stride, 0x15, data.length + 4);
            out.write(data);
            out.writeInt(sum(data, data.length));
        }

        void endPage() throws IOException {
            if (rows != height) throw new IOException("QPDL 页面缺少栅格行");
            if (blocks != null) blocks.writeBlock(true);
            else if (rows % BAND_HEIGHT != 0) {
                byte[] white = new byte[stride];
                for (int i = rows % BAND_HEIGHT; i < BAND_HEIGHT; i++) jbig.writeRow(white);
                writeBand();
            }
            if (profile.pageTrailer) out.write(new byte[]{0x14, 0x10, 0x16, 4, 15, 0, 0, 0});
            out.writeByte(1);
            out.writeShort(1);
        }
    }

    private final class WholePageBlocks extends OutputStream {
        private final byte[] data = new byte[FULL_PAGE_BLOCK];
        private final int stride;
        private int length, ordinal = 1;

        private WholePageBlocks(int stride) { this.stride = stride; }

        @Override public void write(int value) throws IOException {
            if (length == data.length) writeBlock(false);
            data[length++] = (byte) value;
        }

        private void writeBlock(boolean last) throws IOException {
            wholePageBlock(ordinal++, stride, last ? 0x02000000 : 0x01000000, data, length);
            length = 0;
        }
    }

    private void wholePageBlock(int ordinal, int stride, int flags, byte[] data, int length) throws IOException {
        bandHeader(ordinal, stride, 0x13, length + 36);
        out.writeInt(BLOCK_MAGIC);
        out.writeInt(length);
        out.writeInt(flags);
        out.writeLong(0); out.writeLong(0); out.writeInt(0);
        out.write(data, 0, length);
        out.writeInt(sum(BLOCK_MAGIC) + sum(length) + sum(flags) + sum(data, length));
    }

    private void bandHeader(int ordinal, int stride, int compression, int length) throws IOException {
        out.writeByte(12);
        out.writeByte(ordinal);
        out.writeShort(stride);
        out.writeShort(BAND_HEIGHT);
        out.writeByte(4); // Black plane.
        out.writeByte(compression);
        out.writeInt(length);
    }

    private static int sum(int value) {
        return (value >>> 24) + ((value >>> 16) & 255) + ((value >>> 8) & 255) + (value & 255);
    }

    private static int sum(byte[] data, int length) {
        int checksum = 0;
        for (int i = 0; i < length; i++) checksum += data[i] & 255;
        return checksum;
    }

    private void ascii(String value) throws IOException { out.write(value.getBytes(StandardCharsets.US_ASCII)); }
}
