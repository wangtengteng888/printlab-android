package org.localprint.mobile;

import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** XQX monochrome document, page and plane records. Numeric fields are big-endian. */
final class XqxJob {
    private static final String UEL = "\u001b%-12345X";
    private static final int START_DOCUMENT = 1, END_DOCUMENT = 2;
    private static final int START_PAGE = 3, END_PAGE = 4;
    private static final int START_PLANE = 5, END_PLANE = 6, JBIG_DATA = 7;
    private static final int ITEM_TABLE_SIZE = 0x80000000, ITEM_END = 0x80000001;
    private static final int BLOCK_SIZE = 65536;

    private final DataOutputStream out;

    XqxJob(DataOutputStream out) throws IOException {
        this.out = out;
        ascii(UEL + "@PJL JOB\n@PJL SET JAMRECOVERY=OFF\n@PJL SET DENSITY=3\n"
                + "@PJL SET ECONOMODE=OFF\n@PJL SET RET=MEDIUM\n" + UEL + ",XQX");
        record(START_DOCUMENT, 7);
        number(ITEM_TABLE_SIZE, 84);
        number(0x10000005, 1);
        number(0x10000001, 0);
        number(0x10000002, 0); // Simplex.
        number(0x10000000, 0);
        number(0x10000003, 1);
        endTable();
    }

    Plane beginPage(int paper, int width, int height, int paddedWidth) throws IOException {
        record(START_PAGE, 15);
        number(ITEM_TABLE_SIZE, 180);
        number(0x20000005, 1); // Copies.
        number(0x20000006, 7); // Automatic paper source.
        number(0x20000000, 1); // Plain paper.
        number(0x20000007, 1); // Single black plane.
        number(0x20000008, 600);
        number(0x20000009, 600);
        number(0x2000000d, paddedWidth);
        number(0x2000000e, height);
        number(0x2000000a, 1); // Bits per pixel.
        number(0x2000000f, width);
        number(0x20000010, height);
        number(0x20000011, 0); // Economy mode off.
        number(0x20000001, paper);
        endTable();
        return new Plane(paddedWidth, height);
    }

    void endDocument() throws IOException {
        record(END_DOCUMENT, 0);
        ascii(UEL + "@PJL EOJ\n" + UEL);
    }

    final class Plane extends OutputStream {
        private final int columns, rows;
        private final byte[] buffer = new byte[BLOCK_SIZE];
        private int length;
        private boolean first = true;

        private Plane(int columns, int rows) {
            this.columns = columns;
            this.rows = rows;
        }

        @Override public void write(int value) throws IOException {
            buffer[length++] = (byte) value;
            if (length == buffer.length) writeBlock();
        }

        private void writeBlock() throws IOException {
            record(START_PLANE, 4);
            number(ITEM_TABLE_SIZE, first ? 64 : 48);
            number(0x40000000, 0);
            if (first) {
                out.writeInt(0x40000002); // JBIG image header, only on the first block.
                out.writeInt(20);
                JbigBilevel.header(out, columns, rows);
            } else number(0x40000003, 1); // Continuation.
            endTable();
            record(JBIG_DATA, length);
            out.write(buffer, 0, length);
            record(END_PLANE, 0);
            first = false;
            length = 0;
        }

        void endPage() throws IOException {
            if (length != 0) writeBlock();
            record(END_PAGE, 0);
        }
    }

    private void record(int kind, int size) throws IOException {
        out.writeInt(kind);
        out.writeInt(size);
    }

    private void number(int item, int value) throws IOException {
        out.writeInt(item);
        out.writeInt(4);
        out.writeInt(value);
    }

    private void endTable() throws IOException { number(ITEM_END, 0xdeadbeef); }

    private void ascii(String text) throws IOException { out.write(text.getBytes(StandardCharsets.US_ASCII)); }
}
