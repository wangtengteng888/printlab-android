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
import org.localprint.driver.pcl.PclRenderer.RowHalftone;
import java.nio.charset.StandardCharsets;

/** Monochrome printing through the two raster planes of HP PCL3GUI Format 6. */
final class Pcl3Gui6Document {
    private static final String ESC = "\u001b";
    private static final String RESET = ESC + "E" + ESC + "%-12345X";
    private static final int BAND_HEIGHT = 128;

    static int write(File source, File job, Pcl3Gui6Profile profile) throws IOException {
        try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer document = new PdfRenderer(fd);
             OutputStream out = new BufferedOutputStream(new FileOutputStream(job))) {
            int pages = document.getPageCount();
            if (pages == 0) throw new IOException("PDF 没有可打印的页面");
            ascii(out, RESET + "@PJL ENTER LANGUAGE=PCL3GUI\n");
            for (int i = 0; i < pages; i++) {
                try (PdfRenderer.Page page = document.openPage(i)) {
                    writePage(out, page, profile);
                }
            }
            ascii(out, RESET);
            return pages;
        }
    }

    private static void writePage(OutputStream out, PdfRenderer.Page page, Pcl3Gui6Profile profile) throws IOException {
        boolean letter = Pcl3GuiDocument.isLetter(page);
        int width = letter ? profile.letterWidth : profile.a4Width;
        int height = letter ? profile.letterHeight : profile.a4Height;
        int paper = profile.photo ? 74 : (letter ? 2 : 26);
        int position = profile.photo ? 0 : 33;
        ascii(out, ESC + "&l7H" + ESC + "&l-1M" + ESC + "&l" + paper + "A"
                + ESC + "*o" + (profile.photo ? -3 : 0) + "M" + ESC + "*o5W");
        out.write(new byte[]{13, 3, 0, 0, 0});
        ascii(out, ESC + "*g20W");
        // At 600 dpi, a one-bit Mode 9 K plane precedes the 24-bit Mode 10 RGB plane.
        out.write(new byte[]{6, 31, 0, 2, 2, 88, 2, 88, 9, 0, 1, 1, 2, 88, 2, 88, 10, 1, 32, 1});
        ascii(out, ESC + "&u600D" + ESC + "*t600R" + ESC + "*r" + width + "S");
        if (profile.photo) {
            ascii(out, ESC + "*o5W");
            out.write(new byte[]{14, 2, 0, 0, 18});
            ascii(out, ESC + "*o5W");
            out.write(new byte[]{14, 1, 0, 0, 36});
        }
        ascii(out, ESC + "&l-2H" + ESC + "*r1A" + ESC + "*p" + position + "Y");
        writeRows(out, page, width, height, profile.rgb);
        ascii(out, ESC + "*rC\f");
    }

    private static void writeRows(OutputStream out, PdfRenderer.Page page, int width, int height, boolean rgb)
            throws IOException {
        Bitmap band = Bitmap.createBitmap(width, BAND_HEIGHT + 2 * RowHalftone.OVERLAP, Bitmap.Config.ARGB_8888);
        Matrix placement = new Matrix();
        float scale = Math.min((float) width / page.getWidth(), (float) height / page.getHeight());
        float left = (width - page.getWidth() * scale) / 2;
        float top = (height - page.getHeight() * scale) / 2;
        RowHalftone halftone = new RowHalftone(width, 128);
        byte[] row = new byte[(width + 7) / 8];
        ByteArrayOutputStream color = new ByteArrayOutputStream(width);
        int blankRows = 0;
        try {
            for (int y = 0; y < height; y += BAND_HEIGHT) {
                band.eraseColor(Color.WHITE);
                placement.setScale(scale, scale);
                placement.postTranslate(left, top - y + RowHalftone.OVERLAP);
                page.render(band, null, placement, PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
                halftone.start(band, RowHalftone.OVERLAP, y, height);
                for (int line = 0; line < Math.min(BAND_HEIGHT, height - y); line++) {
                    if (!halftone.pack(row, 0, 1)) {
                        blankRows++;
                        continue;
                    }
                    if (blankRows > 0) ascii(out, ESC + "*b" + blankRows + "Y");
                    blankRows = 0;
                    if (rgb) {
                        color.reset();
                        writeRgbRow(color, row, width);
                        ascii(out, ESC + "*b0V" + ESC + "*b" + color.size() + "W");
                        color.writeTo(out);
                    } else {
                        Pcl3Mode9Document.writeLiteralRow(out, row, 'V');
                        ascii(out, ESC + "*b0W");
                    }
                }
            }
        } finally {
            band.recycle();
        }
    }

    private static void writeRgbRow(OutputStream out, byte[] row, int width) throws IOException {
        int start = 0;
        while (start < width) {
            boolean black = ink(row, start);
            int end = start + 1;
            while (end < width && ink(row, end) == black) end++;
            int count = end - start;
            // Absolute pixels make each run independent of the previous row's RGB seed.
            out.write(count == 1 ? 0 : 128 | Math.min(7, count - 2));
            out.write(black ? 0 : 127);
            out.write(black ? 0 : 255);
            out.write(black ? 0 : 255);
            if (count >= 9) Pcl3Mode9Document.writeExtendedCount(out, count - 9);
            start = end;
        }
    }

    private static boolean ink(byte[] row, int x) {
        return (row[x / 8] & (128 >> (x % 8))) != 0;
    }

    private static void ascii(OutputStream out, String value) throws IOException {
        out.write(value.getBytes(StandardCharsets.US_ASCII));
    }
}
