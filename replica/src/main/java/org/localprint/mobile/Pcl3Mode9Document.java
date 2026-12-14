package org.localprint.mobile;

import android.graphics.Bitmap;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import org.localprint.driver.pcl.PclRenderer.RowHalftone;
import java.nio.charset.StandardCharsets;

/** Classic HP PCL 3, Format 2 and Mode 9, for the verified 300 dpi monochrome modes. */
final class Pcl3Mode9Document {
    private static final String ESC = "\u001b";
    private static final String RESET = ESC + "E" + ESC + "%-12345X";

    static int write(File source, File job, int a4Width) throws IOException {
        try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer document = new PdfRenderer(fd);
             OutputStream out = new BufferedOutputStream(new FileOutputStream(job))) {
            int count = document.getPageCount();
            if (count == 0) throw new IOException("PDF 没有可打印的页面");
            ascii(out, RESET);
            for (int i = 0; i < count; i++) {
                try (PdfRenderer.Page page = document.openPage(i)) {
                    writePage(out, page, a4Width);
                }
            }
            ascii(out, RESET);
            return count;
        }
    }

    private static void writePage(OutputStream out, PdfRenderer.Page page, int a4Width) throws IOException {
        boolean letter = Pcl3GuiDocument.isLetter(page);
        boolean wideA4 = a4Width == 2400;
        int width = letter ? 2400 : a4Width;
        int height = letter ? (wideA4 ? 3113 : 3063) : (wideA4 ? 3320 : 3270);
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        try {
            Pcl3GuiDocument.render(page, bitmap);
            ascii(out, ESC + "&l7H" + ESC + "&l0M" + ESC + "&l" + (letter ? 2 : 26) + "A" + ESC + "*o-1M"
                    + ESC + "*o5W");
            out.write(new byte[]{13, 3, 0, 0, 0});
            ascii(out, ESC + "*g8W");
            out.write(new byte[]{2, 1, 1, 44, 1, 44, 0, 2});
            ascii(out, ESC + "&u300D" + ESC + "*t300R" + ESC + "*r" + width + "S" + ESC + "*o5W");
            out.write(new byte[]{4, 12, 0, 0, 0});
            ascii(out, ESC + "&l0L" + ESC + "&l48D" + ESC + "&l4E"
                    + ESC + "*r1A" + ESC + "*b9M" + ESC + "*b0S" + ESC + "*p0Y" + ESC + "&l-2H");
            writeRows(out, bitmap);
            ascii(out, ESC + "*rC\f");
        } finally {
            bitmap.recycle();
        }
    }

    private static void writeRows(OutputStream out, Bitmap bitmap) throws IOException {
        int width = bitmap.getWidth();
        byte[] row = new byte[(width + 7) / 8];
        RowHalftone halftone = new RowHalftone(width, 128);
        halftone.start(bitmap, 0, 0, bitmap.getHeight());
        int blanks = 0;
        for (int y = 0; y < bitmap.getHeight(); y++) {
            if (!halftone.pack(row, 0, 1)) {
                blanks++;
                continue;
            }
            if (blanks > 0) ascii(out, ESC + "*b" + blanks + "Y");
            blanks = 0;
            writeLiteralRow(out, row, 'W');
        }
    }

    static void writeLiteralRow(OutputStream out, byte[] row, char plane) throws IOException {
        // One Mode 9 literal command replaces the complete seed row at offset zero.
        int remaining = row.length - 8;
        int commandBytes = 2 + remaining / 255;
        ascii(out, ESC + "*b" + (commandBytes + row.length) + plane);
        out.write(7);
        writeExtendedCount(out, remaining);
        out.write(row);
    }

    static void writeExtendedCount(OutputStream out, int remaining) throws IOException {
        while (remaining >= 255) {
            out.write(255);
            remaining -= 255;
        }
        out.write(remaining);
    }

    private static void ascii(OutputStream out, String value) throws IOException {
        out.write(value.getBytes(StandardCharsets.US_ASCII));
    }
}
