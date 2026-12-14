package org.localprint.mobile;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.localprint.driver.pcl.PclRenderer.RowHalftone;

/** PCL3GUI draft monochrome raster for the verified 300 dpi office modes. */
final class Pcl3GuiDocument {
    private static final String ESC = "\u001b";
    private static final String UEL = ESC + "%-12345X";
    private static final int WIDTH = 2400;

    static int write(File source, File job, int origin) throws IOException {
        try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer document = new PdfRenderer(fd);
             OutputStream out = new BufferedOutputStream(new FileOutputStream(job))) {
            int count = document.getPageCount();
            if (count == 0) throw new IOException("PDF 没有可打印的页面");
            ascii(out, ESC + "E" + UEL + "@PJL ENTER LANGUAGE=PCL3GUI\n");
            for (int i = 0; i < count; i++) {
                try (PdfRenderer.Page page = document.openPage(i)) { writePage(out, page, origin); }
            }
            ascii(out, ESC + "E" + UEL);
            return count;
        }
    }

    static boolean isLetter(PdfRenderer.Page page) {
        int shorter = Math.min(page.getWidth(), page.getHeight());
        int longer = Math.max(page.getWidth(), page.getHeight());
        return Math.abs(shorter - 612) <= 3 && Math.abs(longer - 792) <= 3;
    }

    static void render(PdfRenderer.Page page, Bitmap bitmap) {
        int width = bitmap.getWidth();
        int height = bitmap.getHeight();
        float scale = Math.min((float) width / page.getWidth(), (float) height / page.getHeight());
        Matrix placement = new Matrix();
        placement.setScale(scale, scale);
        placement.postTranslate((width - page.getWidth() * scale) / 2, (height - page.getHeight() * scale) / 2);
        bitmap.eraseColor(Color.WHITE);
        page.render(bitmap, null, placement, PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
    }

    private static void writePage(OutputStream out, PdfRenderer.Page page, int origin) throws IOException {
        boolean letter = isLetter(page);
        int height = letter ? 3113 : 3320;
        Bitmap bitmap = Bitmap.createBitmap(WIDTH, height, Bitmap.Config.ARGB_8888);
        try {
            render(page, bitmap);

            ascii(out, ESC + "&l7H" + ESC + "&l0M" + ESC + "&l" + (letter ? 2 : 26) + "A" + ESC + "*o-1M"
                    + ESC + "*o5W");
            out.write(new byte[]{13, 3, 0, 0, 0});              // Plain media subtype.
            ascii(out, ESC + "*g8W");
            out.write(new byte[]{2, 1, 1, 44, 1, 44, 0, 2});    // Format 2, one 300 dpi, two-level plane.
            ascii(out, ESC + "*o5W");
            out.write(new byte[]{11, 1, 0, 0, 2});              // Black-only grayscale.
            ascii(out, ESC + "&u300D" + ESC + "*t300R" + ESC + "*r2400S" + ESC + "*r1A" + ESC + "*b2M"
                    + ESC + "*b0S" + ESC + "*p" + origin + "Y" + ESC + "&l-2H");
            writeRows(out, bitmap, height);
            ascii(out, ESC + "*rC\f");
        } finally { bitmap.recycle(); }
    }

    private static void writeRows(OutputStream out, Bitmap bitmap, int height) throws IOException {
        RowHalftone halftone = new RowHalftone(WIDTH, 128);
        halftone.start(bitmap, 0, 0, height);
        byte[] row = new byte[WIDTH / 8];
        ByteArrayOutputStream packed = new ByteArrayOutputStream(row.length + 8);
        int blanks = 0;
        for (int y = 0; y < height; y++) {
            if (!halftone.pack(row, 0, 1)) {
                blanks++;
                continue;
            }
            if (blanks > 0) ascii(out, ESC + "*b" + blanks + "Y");
            blanks = 0;
            writeMode2Row(out, row, packed);
        }
    }

    static void writeMode2Row(OutputStream out, byte[] row, ByteArrayOutputStream packed) throws IOException {
        packed.reset();
        Escp2PackBits.write(packed, row);
        ascii(out, ESC + "*b" + packed.size() + "W");
        packed.writeTo(out);
    }

    static boolean packMonochromeRow(Bitmap bitmap, int y, int[] pixels, byte[] row) {
        bitmap.getPixels(pixels, 0, pixels.length, 0, y, pixels.length, 1);
        Arrays.fill(row, (byte) 0);
        boolean marked = false;
        for (int x = 0; x < pixels.length; x++) {
            int color = pixels[x];
            int gray = 77 * Color.red(color) + 150 * Color.green(color) + 29 * Color.blue(color);
            if (gray < 128 * 256) {
                row[x / 8] |= 128 >> (x % 8);
                marked = true;
            }
        }
        return marked;
    }

    private static void ascii(OutputStream out, String commands) throws IOException {
        out.write(commands.getBytes(StandardCharsets.US_ASCII));
    }
}
