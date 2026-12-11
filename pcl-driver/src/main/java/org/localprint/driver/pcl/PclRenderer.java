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
            int[] pixels = new int[width];
            byte[] row = new byte[width / 8];
            byte[] header = (ESC + "*b" + row.length + "W").getBytes(StandardCharsets.US_ASCII);
            for (int y = 0; y < height; y++) {
                bitmap.getPixels(pixels, 0, width, 0, y, width, 1);
                Arrays.fill(row, (byte) 0);
                for (int x = 0; x < width; x++) {
                    int color = pixels[x];
                    int gray = 77 * Color.red(color) + 150 * Color.green(color) + 29 * Color.blue(color);
                    if (gray < threshold * 256) row[x / 8] |= 128 >> (x % 8);
                }
                out.write(header);
                out.write(row);
            }
            ascii(out, ESC + "*rC\f");
        } finally { bitmap.recycle(); }
    }

    private static void ascii(OutputStream out, String command) throws IOException {
        out.write(command.getBytes(StandardCharsets.US_ASCII));
    }
}
