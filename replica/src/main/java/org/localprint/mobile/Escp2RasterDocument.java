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
import org.localprint.driver.pcl.PclRenderer.RowHalftone;

/** A4, 360 dpi, black-ink ESC/P2 raster for the Epson XP-200/205/410 family. */
final class Escp2RasterDocument {
    private static final int ESC = 27, FORM_FEED = 12, CARRIAGE_RETURN = 13;
    private static final int WIDTH = 2800, HEIGHT = 3964, LEFT = 88, TOP = 122, BAND = 32;
    private static final byte[] INITIALIZE = {ESC, '@'};
    private static final byte[] RASTER_SETUP = {
            ESC, '(', 'G', 1, 0, 1,                              // Enter graphics mode.
            ESC, '(', 'K', 2, 0, 0, 1,                           // Monochrome.
            ESC, '(', 'U', 1, 0, 10,                             // Position unit is 1/360 inch.
            ESC, '(', 'D', 4, 0, (byte)160, 5, 4, 4              // 360 dpi on both axes.
    };

    static int write(File input, File output) throws IOException {
        try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(input, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer pdf = new PdfRenderer(fd);
             OutputStream job = new BufferedOutputStream(new FileOutputStream(output))) {
            job.write(INITIALIZE);
            job.write(RASTER_SETUP);
            int pages = pdf.getPageCount();
            for (int i = 0; i < pages; i++) {
                try (PdfRenderer.Page page = pdf.openPage(i)) { writePage(page, job); }
                job.write(FORM_FEED);
            }
            job.write(INITIALIZE);
            return pages;
        }
    }

    private static void writePage(PdfRenderer.Page page, OutputStream job) throws IOException {
        Bitmap bitmap = Bitmap.createBitmap(WIDTH, BAND + 2 * RowHalftone.OVERLAP, Bitmap.Config.ARGB_8888);
        RowHalftone halftone = new RowHalftone(WIDTH, 128);
        byte[] row = new byte[WIDTH / 8];
        float scale = Math.min((float)WIDTH / page.getWidth(), (float)HEIGHT / page.getHeight());
        float x = (WIDTH - page.getWidth() * scale) / 2;
        float y = (HEIGHT - page.getHeight() * scale) / 2;
        Matrix placement = new Matrix();
        try {
            for (int band = 0; band < HEIGHT; band += BAND) {
                bitmap.eraseColor(Color.WHITE);
                placement.setScale(scale, scale);
                placement.postTranslate(x, y - band + RowHalftone.OVERLAP);
                page.render(bitmap, null, placement, PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
                halftone.start(bitmap, RowHalftone.OVERLAP, band, HEIGHT);
                int count = Math.min(BAND, HEIGHT - band);
                for (int line = 0; line < count; line++) {
                    if (halftone.pack(row, 0, 1)) writeRow(job, TOP + band + line, row);
                }
            }
        } finally { bitmap.recycle(); }
    }

    private static void writeRow(OutputStream job, int y, byte[] row) throws IOException {
        job.write(new byte[]{ESC, '(', 'V', 2, 0});
        word(job, y);
        job.write(new byte[]{ESC, '$'});
        word(job, LEFT);
        job.write(new byte[]{ESC, 'i', 0, 0, 1});                 // Black, uncompressed, 1 bit per dot.
        word(job, row.length);
        word(job, 1);
        job.write(row);
        job.write(CARRIAGE_RETURN);
    }

    private static void word(OutputStream job, int value) throws IOException {
        job.write(value & 255);
        job.write(value >>> 8);
    }
}
