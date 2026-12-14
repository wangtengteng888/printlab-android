package org.localprint.driver.pcl;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public final class PclRenderer {
    private static final String ESC = "\u001b";
    private static final String UEL = ESC + "%-12345X";
    private static final int[][] HALFTONE = {
        { 8, 136,  40, 168}, {200,  72, 232, 104},
        {56, 184,  24, 152}, {248, 120, 216,  88}
    };

    static int write(ParcelFileDescriptor pdf, OutputStream out) throws IOException {
        return write(pdf, out, 2400, 3150, 2336, 3350, 65, 128);
    }

    public static int write(ParcelFileDescriptor pdf, OutputStream out, int letterWidth, int letterHeight,
                            int a4Width, int a4Height, int offset, int threshold) throws IOException {
        return write(pdf, out, letterWidth, letterHeight, a4Width, a4Height, offset, threshold, true);
    }

    public static int writeGeneric(ParcelFileDescriptor pdf, OutputStream out) throws IOException {
        return write(pdf, out, 2368, 3120, 2288, 3320, 88, 128, false);
    }

    private static int write(ParcelFileDescriptor pdf, OutputStream out, int letterWidth, int letterHeight,
                             int a4Width, int a4Height, int offset, int threshold, boolean pjl) throws IOException {
        PdfRenderer renderer;
        try { renderer = new PdfRenderer(pdf); }
        catch (IOException | RuntimeException error) { pdf.close(); throw error; }
        try (PdfRenderer document = renderer) {
            int count = document.getPageCount();
            if (count == 0) throw new IOException("PDF 没有页面");
            if (pjl) ascii(out, UEL + "@PJL SET RESOLUTION=300\r\n@PJL SET DUPLEX=OFF\r\n"
                    + "@PJL ENTER LANGUAGE=PCL\r\n");
            ascii(out, ESC + "E");
            for (int i = 0; i < count; i++) {
                try (PdfRenderer.Page page = document.openPage(i)) {
                    int longer = Math.max(page.getWidth(), page.getHeight());
                    int shorter = Math.min(page.getWidth(), page.getHeight());
                    boolean letter = Math.abs(longer - 792) <= 3 && Math.abs(shorter - 612) <= 3;
                    writePage(page, out, letter, letter ? letterWidth : a4Width,
                            letter ? letterHeight : a4Height, offset, threshold);
                }
            }
            ascii(out, ESC + "E" + (pjl ? UEL : ""));
            return count;
        }
    }

    private static void writePage(PdfRenderer.Page page, OutputStream out, boolean letter,
                                  int width, int height, int offset, int threshold) throws IOException {
        // PCL X starts at the logical page origin. Keep raster rows byte-aligned.
        int logicalWidth = letter ? 2400 : 2338;
        width = Math.min(width, logicalWidth & ~7);
        int horizontalOffset = (logicalWidth - width) / 2;
        float scale = Math.min((float) width / page.getWidth(), (float) height / page.getHeight());
        Matrix placement = new Matrix();
        placement.setScale(scale, scale);
        placement.postTranslate((width - page.getWidth() * scale) / 2,
                (height - page.getHeight() * scale) / 2);
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        try {
            bitmap.eraseColor(Color.WHITE);
            page.render(bitmap, null, placement, PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
            ascii(out, ESC + "&l" + (letter ? 2 : 26) + "a0o0s0E" + ESC + "&u300D"
                    + ESC + "*p" + horizontalOffset + "x" + offset + "Y" + ESC + "*t300R" + ESC + "*r" + width + "S"
                    + ESC + "*r" + height + "T" + ESC + "*r1A" + ESC + "*b0M");
            RowHalftone halftone = new RowHalftone(width, threshold);
            halftone.start(bitmap, 0, 0, height);
            byte[] row = new byte[width / 8];
            byte[] header = (ESC + "*b" + row.length + "W").getBytes(StandardCharsets.US_ASCII);
            for (int y = 0; y < height; y++) {
                halftone.pack(row, 0, 1);
                out.write(header);
                out.write(row);
            }
            ascii(out, ESC + "*rC\f");
        } finally { bitmap.recycle(); }
    }

    /** Packs sequential page rows. Banded callers render two extra rows on each side. */
    public static final class RowHalftone {
        public static final int OVERLAP = 2;
        private final int[] pixels;
        private final int[][] rows;
        private final int threshold;
        private final int strokeContrast;
        private Bitmap bitmap;
        private int first, last, line, pageY, head;

        public RowHalftone(int width, int threshold) {
            this(width, threshold, 28);
        }

        public RowHalftone(int width, int threshold, int strokeContrast) {
            pixels = new int[width];
            rows = new int[2 * OVERLAP + 1][width];
            this.threshold = threshold;
            this.strokeContrast = strokeContrast;
        }

        public void start(Bitmap source, int bandLine, int pageY, int pageHeight) {
            bitmap = source;
            this.pageY = pageY;
            line = bandLine;
            first = Math.max(0, bandLine - pageY);
            last = Math.min(bitmap.getHeight() - 1, bandLine + pageHeight - pageY - 1);
            head = 0;
            for (int i = 0; i < rows.length; i++) read(line + i - OVERLAP, rows[i]);
        }

        public boolean pack(byte[] target, int offset, int density) {
            int bits = density == 1 ? 1 : 2;
            int perByte = 8 / bits;
            Arrays.fill(target, offset, offset + (pixels.length + perByte - 1) / perByte, (byte)0);
            int[] above = rows[head], previous = rows[(head + 1) % 5], current = rows[(head + 2) % 5];
            int[] next = rows[(head + 3) % 5], below = rows[(head + 4) % 5];
            boolean marked = false;
            for (int x = 0; x < pixels.length; x++) {
                int gray = current[x];
                int screen = HALFTONE[pageY & 3][x & 3] + threshold - 128;
                if (gray == 0 || (gray < 255 && (gray < screen
                        || preserveStroke(x, gray, current, above, below, previous, next, strokeContrast)))) {
                    target[offset + x / perByte] |= density << (8 - bits * (1 + x % perByte));
                    marked = true;
                }
            }
            read(line + OVERLAP + 1, above);
            head = (head + 1) % rows.length;
            line++;
            pageY++;
            return marked;
        }

        private void read(int y, int[] row) {
            readGrayRow(bitmap, Math.min(last, Math.max(first, y)), pixels, row);
        }
    }

    private static void readGrayRow(Bitmap bitmap, int y, int[] pixels, int[] gray) {
        int width = pixels.length;
        bitmap.getPixels(pixels, 0, width, 0, y, width, 1);
        for (int x = 0; x < width; x++) {
            int color = pixels[x];
            gray[x] = (77 * Color.red(color) + 150 * Color.green(color) + 29 * Color.blue(color)) >> 8;
        }
    }

    private static boolean preserveStroke(int x, int gray, int[] row, int[] above, int[] below,
                                          int[] previous, int[] next, int contrast) {
        if (gray + contrast > 253 || x < 2 || x >= row.length - 2) return false;
        // A narrow dark stroke has lighter pixels on both sides of its cross section.
        int light = gray + contrast;
        if ((row[x - 2] >= light && row[x + 2] >= light)
                || (above[x] >= light && below[x] >= light)
                || (above[x - 2] >= light && below[x + 2] >= light)
                || (above[x + 2] >= light && below[x - 2] >= light)) return true;

        // Keep the stronger antialiasing pixels along boundaries of small dark glyphs.
        return gray <= 180 && (darkBoundary(row[x - 1], row[x + 1])
                || darkBoundary(previous[x], next[x]));
    }

    private static boolean darkBoundary(int a, int b) {
        return (a < 112 && b >= 238) || (b < 112 && a >= 238);
    }

    private static void ascii(OutputStream out, String command) throws IOException {
        out.write(command.getBytes(StandardCharsets.US_ASCII));
    }
}
