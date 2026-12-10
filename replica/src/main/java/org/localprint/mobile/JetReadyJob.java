package org.localprint.mobile;

import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** HP JetReady grayscale sheets with 128-line JPEG strips. */
final class JetReadyJob {
    static final int STRIP = 128;
    private static final byte[] SESSION = JetReadyScan.hex("c000f886c003f88fd158025802f88941");
    private static final byte[] PAGE_ORIGIN = JetReadyScan.hex("43d364006400f82a75d300000000f84c6bc008f8036a");
    private static final byte[] BEGIN_IMAGE = JetReadyScan.hex("c200407068f891");
    private static final byte[] TABLES_HEADER = JetReadyScan.hex("c18000f894c000f897c000f898c200000400f895c238030000f89246008000030000");
    private static final byte[] COLOR_SETUP = JetReadyScan.hex("01802c00000005e0000000000000" +
            "0020000000000000000000000020000000e0000000000000002000000000000000e00000");
    private static final byte[] READ_IMAGE = JetReadyScan.hex("c201407068f891");
    private static final byte[] STRIP_SETTINGS = JetReadyScan.hex("c18000f863c000f896c200000400f895c2");
    private static final byte[] END_PAGE = JetReadyScan.hex("c202407068f891c200000400f8954644");
    private static final String UEL = "\u001b%-12345X";
    private final DataOutputStream out;

    JetReadyJob(DataOutputStream out) throws IOException {
        this.out = out;
        ascii("\u001bE" + UEL + "@PJL SET COPIES=1\n@PJL SET PLANESINUSE=1\n@PJL SET RESOLUTION=600\n" +
                "@PJL ENTER LANGUAGE=PCLXL\n) HP-PCL XL;3;0;Comment, JetReady\n");
        out.write(SESSION);
    }

    Page beginPage(boolean letter) throws IOException { return new Page(letter); }

    void endDocument() throws IOException {
        out.writeByte(0x42);
        ascii(UEL + "@PJL EOJ\n" + UEL);
    }

    final class Page {
        final int width, height, stride;
        private final byte[] buffer;
        private int row, rowsInStrip, start;

        private Page(boolean letter) throws IOException {
            width = letter ? 4864 : 4736;
            height = letter ? 6360 : 6774;
            stride = width / 8;
            buffer = new byte[stride * STRIP];
            int strips = (height + STRIP - 1) / STRIP;
            int padded = strips * STRIP;

            out.write(new byte[]{(byte) 0xc0, 0, (byte) 0xf8, 0x28, (byte) 0xc0, (byte) (letter ? 0 : 2),
                    (byte) 0xf8, 0x25, (byte) 0xd1});
            little16(width);
            little16(padded);
            attribute(0x74);
            out.write(PAGE_ORIGIN);
            out.write(BEGIN_IMAGE);
            word(0x6c, width);
            word(0x6b, padded);
            word(0x93, strips);
            out.write(TABLES_HEADER);
            for (int i = 0; i < 3; i++) for (int q : JetReadyScan.QUANTIZATION) little32(q);
            out.write(COLOR_SETUP);
        }

        void writeRow(byte[] bits) throws IOException {
            if (row >= height || bits.length != stride) throw new IOException("JetReady 栅格尺寸不符");
            System.arraycopy(bits, 0, buffer, rowsInStrip * stride, stride);
            row++;
            if (++rowsInStrip == STRIP) writeStrip();
        }

        void endPage() throws IOException {
            if (row != height) throw new IOException("JetReady 页面缺少栅格行");
            if (rowsInStrip != 0) {
                Arrays.fill(buffer, rowsInStrip * stride, buffer.length, (byte) 0);
                writeStrip();
            }
            out.write(END_PAGE);
        }

        private void writeStrip() throws IOException {
            byte[] jpeg = JetReadyScan.encode(buffer, stride, STRIP);
            out.write(READ_IMAGE);
            word(0x6d, start);
            out.write(STRIP_SETTINGS);
            little32(jpeg.length + 6);
            out.write(new byte[]{(byte) 0xf8, (byte) 0x92, 0x46, 0x21, (byte) 0x90});
            little32(jpeg.length);
            out.write(jpeg);
            start += STRIP;
            rowsInStrip = 0;
        }
    }

    private void word(int tag, int value) throws IOException {
        out.writeByte(0xc1);
        little16(value);
        attribute(tag);
    }

    private void attribute(int tag) throws IOException {
        out.writeByte(0xf8);
        out.writeByte(tag);
    }

    private void little16(int value) throws IOException { out.writeShort(Short.reverseBytes((short) value)); }
    private void little32(int value) throws IOException { out.writeInt(Integer.reverseBytes(value)); }
    private void ascii(String value) throws IOException { out.write(value.getBytes(StandardCharsets.US_ASCII)); }
}

