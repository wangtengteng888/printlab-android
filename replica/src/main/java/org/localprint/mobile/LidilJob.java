package org.localprint.mobile;

import java.io.DataOutputStream;
import java.io.IOException;

/** LIDIL version 1 draft grayscale on the verified 300 dpi HP inkjet profiles. */
final class LidilJob {
    static final int WIDTH = 2400, STRIDE = WIDTH / 8, MAX_ROWS = 100;
    private static final int SYNC = 0x24, TOP = 296, JOB_ID = 1;
    private static final int LOAD_PAGE = 1, EJECT_PAGE = 2, SWEEP = 3, SWEEP_DATA = 4;
    private static final byte[] ZEROES = new byte[2048];

    private final DataOutputStream out;
    private int sequence = 6;
    private int direction;

    LidilJob(DataOutputStream out) throws IOException {
        this.out = out;
        handshake();
        jobControl(false);
    }

    Page beginPage(boolean letter) throws IOException {
        header(LOAD_PAGE, 32, 0);
        out.write(new byte[]{0, 0, 0, (byte) 0xff, 0}); // Plain, main tray, draft.
        out.writeInt(letter ? 20400 : 19832);
        out.writeInt(letter ? 26400 : 28032);
        out.writeInt(7);
        out.writeShort(0x0400);
        out.writeShort(200);
        out.writeByte(SYNC);
        return new Page(letter);
    }

    void endDocument() throws IOException {
        jobControl(true);
        handshake();
    }

    final class Page {
        final int height;
        private final int margin;
        private final byte[] band = new byte[STRIDE * MAX_ROWS];
        private int row, bandRows, widest, lastInkRow;

        private Page(boolean letter) {
            height = letter ? 3113 : 3320;
            margin = letter ? 600 : 296;
        }

        void writeRow(byte[] raster) throws IOException {
            if (row >= height || raster.length != STRIDE) throw new IOException("LIDIL 栅格尺寸不符");
            System.arraycopy(raster, 0, band, bandRows * STRIDE, STRIDE);
            int length = STRIDE;
            while (length > 0 && raster[length - 1] == 0) length--;
            if (length != 0) {
                widest = Math.max(length, widest);
                lastInkRow = bandRows + 1;
            }
            row++;
            if (++bandRows == MAX_ROWS) flushBand();
        }

        void endPage() throws IOException {
            if (row != height) throw new IOException("LIDIL 页面缺少栅格行");
            flushBand();
            header(EJECT_PAGE, 16, 0);
            out.writeInt(1);
            out.writeByte(15);
            out.writeByte(SYNC);
            sequence = 6;
        }

        private void flushBand() throws IOException {
            if (widest > 0) {
                int columns = (widest + 1) / 2;
                writeSweep(columns, lastInkRow, TOP + 8 * (row - bandRows), margin);
                writeSweepData(columns, lastInkRow);
                direction ^= 1;
            }
            bandRows = widest = lastInkRow = 0;
        }

        private void writeSweepData(int columns, int rows) throws IOException {
            int bytesPerColumn = rows * 4;
            int columnsPerPacket = ZEROES.length / bytesPerColumn;
            byte[] payload = new byte[columnsPerPacket * bytesPerColumn];
            for (int first = 0; first < columns; first += columnsPerPacket) {
                int count = Math.min(columns - first, columnsPerPacket);
                int length = count * bytesPerColumn;
                int offset = 0;
                for (int group = 0; group < count; group++) {
                    int col = first + group;
                    if (direction != 0) col = columns - 1 - col;
                    for (int y = 0; y < rows; y++) {
                        int start = y * STRIDE + col * 2;
                        payload[offset] = band[start];
                        payload[offset + 1] = band[start + 1];
                        // The two remaining bytes are the unused subscan at 300 dpi.
                        offset += 4;
                    }
                }
                header(SWEEP_DATA, 16, length);
                out.writeShort(length);
                out.write(new byte[]{(byte) 0xff, (byte) 0xff, (byte) 0xff});
                out.writeByte(SYNC);
                out.write(payload, 0, length);
            }
        }
    }

    private void writeSweep(int columns, int rows, int vertical, int margin) throws IOException {
        int right = columns * 128 - 8;
        header(SWEEP, 63, 0);
        out.writeInt(columns * rows * 4);
        out.writeInt(vertical);
        out.writeInt(margin);
        out.writeByte(0); // Uncompressed sweep.
        out.writeByte(direction);
        out.writeInt(19);
        out.write(new byte[]{25, 4, 1}); // Carriage speed, startup speed, precise position.
        out.writeShort(1); // Active black pen.
        out.writeInt(0);
        out.writeInt(right);
        out.writeInt(0);
        out.writeInt(right);
        out.writeShort(600); out.writeShort(1200);
        out.writeShort(300); out.writeShort(600);
        out.writeShort(1);
        out.writeShort(rows * 4);
        out.writeByte(0);
        out.writeByte(SYNC);
    }

    private void jobControl(boolean end) throws IOException {
        header(0, 16, 0);
        out.writeByte(end ? 1 : 0);
        out.writeInt(JOB_ID);
        out.writeByte(SYNC);
    }

    private void handshake() throws IOException {
        frameHeader(7, 0, 0, 256, ZEROES.length);
        out.write(ZEROES, 0, 245);
        out.writeByte(SYNC);
        out.write(ZEROES);
        controlFrame(8);
        controlFrame(6);
    }

    private void controlFrame(int marker) throws IOException {
        frameHeader(marker, 0, 0, 16, 0);
        for (int i = 0; i < 5; i++) out.writeByte(0xff);
        out.writeByte(SYNC);
    }

    private void header(int op, int length, int payload) throws IOException {
        frameHeader(0, op, sequence++, length, payload);
    }

    private void frameHeader(int marker, int op, int ref, int length, int payload) throws IOException {
        out.writeByte(SYNC);
        out.writeShort(length);
        out.writeByte(0);
        out.writeByte(marker);
        out.writeByte(op);
        out.writeShort(ref);
        out.writeShort(payload);
    }
}

