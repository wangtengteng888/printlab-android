package org.localprint.mobile;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/** Black-only, simplex laser jobs for LAVAFLOW mode 2 and HBPL2. */
final class LaserJbigJob {
    static final int BAND_ROWS = 128;
    private static final int LAVA_BLOCK = 65536;
    private static final String ESC = "\u001b";
    private static final String UEL = ESC + "%-12345X";
    private static final byte[] ZEROES = new byte[60];
    private final DataOutputStream out;
    private final boolean lavaflow;

    LaserJbigJob(DataOutputStream out, boolean lavaflow) throws IOException {
        this.out = out;
        this.lavaflow = lavaflow;
        if (lavaflow) {
            ascii(UEL + "@PJL JOB NAME=\"Local Print\"\n" + UEL + "@PJL ENTER LANGUAGE=LAVAFLOW\n" +
                    ESC + "E" + ESC + "&l0S" + ESC + "&l0G" + ESC + "&u1200D" + ESC + "&l1X" + ESC + "&x1X");
        } else {
            ascii(UEL + "@PJL JOB NAME=PRINTER\r\n@PJL JOBATTR=\"HOST:(none)\"\r\n" +
                    "@PJL SET JOBATTR=\"USER:\"\r\n@PJL SET JOBATTR=\"DOCU:\"\r\n@PJL SET JOBATTR=\"OWNR:\"\r\n" +
                    "@PJL SET DUPLEX=OFF\r\n@PJL SET IWAMANUALDUP=OFF\r\n@PJL SET MEDIASOURCE=0\r\n" +
                    "@PJL SET RENDERMODE=GRAYSCALE\r\n@PJL SET RESOLUTION=600\r\n@PJL SET BITSPERPIXEL=2\r\n" +
                    "@PJL SET COPIES=1\r\n@PJL ENTER LANGUAGE=HBPL\r\n");
            hbplRecord("JP");
            out.writeInt(0x01000001);
            out.write(ZEROES, 0, 56);
        }
    }

    Page beginPage(boolean letter) throws IOException {
        return new Page(letter);
    }

    void endDocument() throws IOException {
        ascii(lavaflow ? ESC + "E" + UEL : UEL + "@PJL EOJ\r\n");
    }

    final class Page {
        final int width, height, stride;
        private final int paper;
        private final LavaBlocks blocks;
        private final ByteArrayOutputStream hbplPayload;
        private final JbigBilevel encoder;
        private int rows, blackDots;

        private Page(boolean letter) throws IOException {
            height = letter ? 6400 : 6816;
            width = lavaflow ? (letter ? 9792 : 9504) : (letter ? 9900 : 9620);
            int columns = lavaflow ? width : (width + 127) & ~127;
            stride = columns / 8;
            paper = lavaflow ? (letter ? 2 : 26) : (letter ? 4 : 1);
            if (lavaflow) {
                ascii(ESC + "&l0O" + ESC + "*r1U" + ESC + "*g8W");
                out.write(new byte[]{2, 1, 4, (byte) 0xb0, 2, 0x58, 0, 2});
                ascii(ESC + "*b1234M" + ESC + "&l" + paper + "A" + ESC + "&l255H" + ESC + "&l0M" +
                        ESC + "&l0E" + ESC + "*r" + columns + "S" + ESC + "*r" + height + "T" +
                        ESC + "&l0U" + ESC + "&l0Z" + ESC + "*p200X" + ESC + "*p200Y" + ESC + "*r1A" + ESC + "*b20V");
                JbigBilevel.header(out, columns, height, 0);
                blocks = new LavaBlocks();
                hbplPayload = null;
                encoder = new JbigBilevel(blocks, columns, height);
            } else {
                blocks = null;
                hbplPayload = new ByteArrayOutputStream();
                JbigBilevel.header(new DataOutputStream(hbplPayload), columns, height, BAND_ROWS, 0x40);
                encoder = new JbigBilevel(hbplPayload, columns, height, BAND_ROWS, false);
            }
        }

        void writeRow(byte[] row) throws IOException {
            encoder.writeRow(row);
            if (lavaflow) {
                for (byte value : row) blackDots += Integer.bitCount(value & 255);
            }
            rows++;
        }

        void endPage() throws IOException {
            if (rows != height) throw new IOException("激光打印页面缺少栅格行");
            if (lavaflow) {
                blocks.writeBlock(true);
                int whiteDots = width * height - blackDots;
                ascii(ESC + "*x" + blackDots + "K" + ESC + "*x" + whiteDots + "W" + ESC + "*rC" + ESC + "&l0H");
            } else {
                hbplRecord("PS");
                ByteBuffer page = ByteBuffer.allocate(60).order(ByteOrder.LITTLE_ENDIAN);
                // The logical width is expressed in two-bit units, while JBIG sees individual bits.
                page.putInt(stride * 4).putInt(height).putInt(stride * height).putInt(hbplPayload.size());
                page.put((byte) paper).put((byte) 0).put((byte) 0).put((byte) 0).putShort((short) 600);
                page.position(34);
                page.putInt(hbplPayload.size());
                out.write(page.array());
                hbplPayload.writeTo(out);
                hbplRecord("PE");
                out.write(ZEROES);
            }
        }
    }

    private final class LavaBlocks extends OutputStream {
        private final byte[] data = new byte[LAVA_BLOCK];
        private int length;

        @Override public void write(int value) throws IOException {
            if (length == data.length) writeBlock(false);
            data[length++] = (byte) value;
        }

        private void writeBlock(boolean last) throws IOException {
            int padding = last ? ((-length) & 31) : 0;
            ascii(ESC + "*b" + (length + padding) + (last ? "W" : "V"));
            out.write(data, 0, length);
            out.write(ZEROES, 0, padding);
            length = 0;
        }
    }

    private void hbplRecord(String tag) throws IOException {
        ascii(ESC + tag);
        out.writeByte(60);
    }

    private void ascii(String header) throws IOException {
        out.write(header.getBytes(StandardCharsets.US_ASCII));
    }
}

