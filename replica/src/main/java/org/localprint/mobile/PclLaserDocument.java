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

/** 600 dpi monochrome PCL Mode 2 for the verified LaserJet office-paper profile. */
final class PclLaserDocument {
    private static final String ESC = "\u001b";
    private static final String RESET = ESC + "E" + ESC + "%-12345X";
    private static final int BAND_HEIGHT = 128;

    static int write(File source, File job) throws IOException {
        try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer document = new PdfRenderer(fd);
             OutputStream out = new BufferedOutputStream(new FileOutputStream(job))) {
            int pages = document.getPageCount();
            if (pages == 0) throw new IOException("PDF 没有可打印的页面");
            ascii(out, RESET + "@PJL SET RESOLUTION=600\n@PJL SET DUPLEX=OFF\n@PJL ENTER LANGUAGE=PCL\n");
            for (int i = 0; i < pages; i++) {
                try (PdfRenderer.Page page = document.openPage(i)) { writePage(out, page); }
            }
            ascii(out, RESET);
            return pages;
        }
    }

    private static void writePage(OutputStream out, PdfRenderer.Page page) throws IOException {
        boolean letter = Pcl3GuiDocument.isLetter(page);
        int width = letter ? 4800 : 4662;
        int height = letter ? 6367 : 6781;
        ascii(out, ESC + "&l7h0m" + (letter ? 2 : 26) + "a0s8c0o0E" + ESC + "*o0M"
                + ESC + "&u600D" + ESC + "*t600R" + ESC + "*p0x116Y" + ESC + "*r" + width + "S"
                + ESC + "*r1A" + ESC + "*b2M" + ESC + "*b0S");
        writeRows(out, page, width, height);
        ascii(out, ESC + "*rC\f");
    }

    private static void writeRows(OutputStream out, PdfRenderer.Page page, int width, int height) throws IOException {
        Bitmap band = Bitmap.createBitmap(width, BAND_HEIGHT + 2 * RowHalftone.OVERLAP, Bitmap.Config.ARGB_8888);
        Matrix placement = new Matrix();
        float scale = Math.min((float) width / page.getWidth(), (float) height / page.getHeight());
        float left = (width - page.getWidth() * scale) / 2;
        float top = (height - page.getHeight() * scale) / 2;
        RowHalftone halftone = new RowHalftone(width, 128);
        byte[] row = new byte[(width + 7) / 8];
        ByteArrayOutputStream packed = new ByteArrayOutputStream(row.length + 8);
        int blanks = 0;
        try {
            for (int y = 0; y < height; y += BAND_HEIGHT) {
                band.eraseColor(Color.WHITE);
                placement.setScale(scale, scale);
                placement.postTranslate(left, top - y + RowHalftone.OVERLAP);
                page.render(band, null, placement, PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
                halftone.start(band, RowHalftone.OVERLAP, y, height);
                for (int line = 0; line < Math.min(BAND_HEIGHT, height - y); line++) {
                    if (!halftone.pack(row, 0, 1)) {
                        blanks++;
                        continue;
                    }
                    if (blanks != 0) ascii(out, ESC + "*b" + blanks + "Y");
                    blanks = 0;
                    Pcl3GuiDocument.writeMode2Row(out, row, packed);
                }
            }
            if (blanks == height) Pcl3GuiDocument.writeMode2Row(out, row, packed);
        } finally {
            band.recycle();
        }
    }

    private static void ascii(OutputStream out, String value) throws IOException {
        out.write(value.getBytes(StandardCharsets.US_ASCII));
    }
}
