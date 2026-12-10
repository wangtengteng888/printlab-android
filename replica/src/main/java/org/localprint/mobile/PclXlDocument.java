package org.localprint.mobile;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** A 300 dpi, one-bit, simplex PCL XL raster job. */
final class PclXlDocument {
    private static final String UEL = "\u001b%-12345X";
    private static final int DPI = 300, MARGIN = 96, BAND_ROWS = 64;

    static int write(File source, File output) throws IOException {
        try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer document = new PdfRenderer(fd);
             OutputStream bytes = new BufferedOutputStream(new FileOutputStream(output))) {
            int pages = document.getPageCount();
            if (pages == 0) throw new IOException("PDF 没有可打印的页面");
            bytes.write((UEL + "@PJL ENTER LANGUAGE=PCLXL\r\n) HP-PCL XL;2;0\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
            pair(bytes, 137, DPI, DPI); // UnitsPerMeasure
            value(bytes, 134, 0);      // Measure: inch
            value(bytes, 143, 0);      // ErrorReport: none
            bytes.write(0x41);         // BeginSession
            value(bytes, 136, 0);      // SourceType: default
            value(bytes, 130, 1);      // DataOrg: low byte first
            bytes.write(0x48);         // OpenDataSource
            for (int i = 0; i < pages; i++) {
                try (PdfRenderer.Page page = document.openPage(i)) { writePage(bytes, page); }
            }
            bytes.write(0x49);         // CloseDataSource
            bytes.write(0x42);         // EndSession
            bytes.write(UEL.getBytes(StandardCharsets.US_ASCII));
            return pages;
        }
    }

    private static void writePage(OutputStream bytes, PdfRenderer.Page page) throws IOException {
        int shortSide = Math.min(page.getWidth(), page.getHeight());
        int longSide = Math.max(page.getWidth(), page.getHeight());
        boolean letter = Math.abs(shortSide - 612) <= 3 && Math.abs(longSide - 792) <= 3;
        int paperWidth = letter ? 2550 : 2480, paperHeight = letter ? 3300 : 3507;
        // PCL XL pads each scanline to a multiple of four bytes.
        int width = (paperWidth - 2 * MARGIN) & ~31;
        int height = paperHeight - 2 * MARGIN;
        value(bytes, 37, letter ? 0 : 2); // MediaSize
        value(bytes, 40, 0);             // Orientation: portrait
        value(bytes, 52, 0);             // SimplexPageMode: front
        bytes.write(0x43);                // BeginPage
        value(bytes, 3, 1);              // ColorSpace: gray
        bytes.write(0x6a);                // SetColorSpace
        pair(bytes, 76, (paperWidth - width) / 2, MARGIN);
        bytes.write(0x6b);                // SetCursor
        value(bytes, 100, 0);            // ColorMapping: direct
        value(bytes, 98, 0);             // ColorDepth: one bit
        word(bytes, 108, width);        // SourceWidth
        word(bytes, 107, height);       // SourceHeight
        pair(bytes, 103, width, height); // DestinationSize
        bytes.write(0xb0);                // BeginImage
        writeBands(bytes, page, width, height);
        bytes.write(0xb2);                // EndImage
        bytes.write(0x44);                // EndPage
    }

    private static void writeBands(OutputStream bytes, PdfRenderer.Page page, int width, int height)
            throws IOException {
        float scale = Math.min((float) width / page.getWidth(), (float) height / page.getHeight());
        float left = (width - page.getWidth() * scale) / 2;
        float top = (height - page.getHeight() * scale) / 2;
        int stride = width / 8;
        int[] pixels = new int[width];
        byte[] raster = new byte[stride * BAND_ROWS];
        Matrix transform = new Matrix();
        Bitmap band = Bitmap.createBitmap(width, BAND_ROWS, Bitmap.Config.ARGB_8888);
        try {
            for (int row = 0; row < height; row += BAND_ROWS) {
                int rows = Math.min(BAND_ROWS, height - row);
                int length = rows * stride;
                band.eraseColor(Color.WHITE);
                transform.setScale(scale, scale);
                transform.postTranslate(left, top - row);
                page.render(band, null, transform, PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
                Arrays.fill(raster, 0, length, (byte) 0xff);
                for (int y = 0; y < rows; y++) {
                    band.getPixels(pixels, 0, width, 0, y, width, 1);
                    for (int x = 0; x < width; x++) {
                        int color = pixels[x];
                        int gray = 77 * Color.red(color) + 150 * Color.green(color) + 29 * Color.blue(color);
                        if (gray < 128 * 256) raster[y * stride + x / 8] &= ~(0x80 >>> (x % 8));
                    }
                }
                word(bytes, 109, row);       // StartLine
                word(bytes, 99, rows);       // BlockHeight
                value(bytes, 101, 0);       // CompressMode: none
                bytes.write(0xb1);          // ReadImage
                bytes.write(0xfa);          // Embedded data with a 32-bit length
                little(bytes, length, 4);
                bytes.write(raster, 0, length);
            }
        } finally { band.recycle(); }
    }

    private static void value(OutputStream out, int attr, int value) throws IOException {
        out.write(0xc0);
        out.write(value);
        attribute(out, attr);
    }

    private static void word(OutputStream out, int attr, int value) throws IOException {
        out.write(0xc1);
        little(out, value, 2);
        attribute(out, attr);
    }

    private static void pair(OutputStream out, int attr, int x, int y) throws IOException {
        out.write(0xd1);
        little(out, x, 2);
        little(out, y, 2);
        attribute(out, attr);
    }

    private static void attribute(OutputStream out, int id) throws IOException {
        out.write(0xf8);
        out.write(id);
    }

    private static void little(OutputStream out, int value, int count) throws IOException {
        for (int i = 0; i < count; i++) out.write(value >>> (8 * i));
    }
}
