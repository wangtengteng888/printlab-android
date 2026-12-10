package org.localprint.mobile;

import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** QPDL with independent monochrome bands and the GDI models' page headers. */
final class QpdlGdiJob {
    private static final int ROWS = QpdlJob.BAND_HEIGHT;
    private static final String UEL = "\u001b%-12345X";
    private final DataOutputStream out;
    private final QpdlProfile profile;

    QpdlGdiJob(DataOutputStream out, QpdlProfile profile) throws IOException {
        this.out = out;
        this.profile = profile;
        ascii(UEL + "@PJL SET DUPLEX=OFF\n@PJL SET PAPERTYPE=OFF\n@PJL ENTER LANGUAGE = QPDL\n");
    }

    Page beginPage(boolean letter) throws IOException {
        int wireWidth = letter ? 5104 : 4960;
        out.writeByte(0);
        out.writeByte(6);
        out.writeShort(1);
        out.writeByte(letter ? 0 : 2);
        out.writeShort(wireWidth);
        out.writeShort(letter ? 6475 : 6892);
        out.writeShort(0x0100);
        out.writeByte(1);
        out.writeShort(0);
        out.writeByte(profile.gdiVersion);
        out.writeByte(profile.gdiVersion - 1);
        out.writeByte(6);
        return new Page(letter ? 4921 : 4779, letter ? 6350 : 6767, wireWidth);
    }

    void endDocument() throws IOException {
        out.writeByte(9);
        ascii(UEL);
    }

    private void ascii(String value) throws IOException {
        out.write(value.getBytes(StandardCharsets.US_ASCII));
    }

    final class Page {
        final int width, height, stride;
        private final int wireWidth;
        private final byte[] band;
        private int rows;
        private boolean hasInk;

        private Page(int width, int height, int wireWidth) {
            this.width = width;
            this.height = height;
            this.wireWidth = wireWidth;
            this.stride = wireWidth / 8;
            this.band = new byte[stride * ROWS];
        }

        void writeRow(byte[] row) throws IOException {
            if (rows >= height) throw new IOException("QPDL 页面栅格行过多");
            System.arraycopy(row, 0, band, (rows % ROWS) * stride, stride);
            for (byte value : row) {
                if (value != 0) { hasInk = true; break; }
            }
            int ordinal = rows / ROWS;
            rows++;
            if (rows % ROWS == 0) writeBand(ordinal);
        }

        private void writeBand(int ordinal) throws IOException {
            if (!hasInk) return;
            int compression = 0x11;
            byte[] data;
            if (profile.dellRuns) {
                data = QpdlGdiCompression.runs(band, stride, width, ROWS);
                compression = data == null ? 0x0e : 0x0d;
                if (data == null) data = QpdlGdiCompression.dense(band, stride, ROWS);
            } else {
                data = QpdlGdiCompression.dictionary(band, stride, ROWS);
            }
            out.writeByte(12);
            out.writeByte(ordinal);
            out.writeShort(wireWidth);
            out.writeShort(ROWS);
            out.writeByte(compression);
            out.writeInt(data.length + 4);
            out.write(data);
            int checksum = 0;
            for (byte value : data) checksum += value & 255;
            out.writeInt(checksum);
            hasInk = false;
        }

        void endPage() throws IOException {
            if (rows != height) throw new IOException("QPDL 页面缺少栅格行");
            if (rows % ROWS != 0 && hasInk) {
                Arrays.fill(band, (rows % ROWS) * stride, band.length, (byte) 0);
                writeBand(rows / ROWS);
            }
            out.writeByte(1);
            out.writeShort(1);
        }
    }
}
