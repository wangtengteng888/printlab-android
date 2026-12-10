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

/** Brother continuous-label raster over the traditional USB printer interface. */
final class PtouchDocument {
    static int write(File source, File job, PtouchProfile profile) throws IOException {
        try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer pdf = new PdfRenderer(fd);
             OutputStream out = new BufferedOutputStream(new FileOutputStream(job))) {
            int pages = pdf.getPageCount();
            if (profile.transfer == PtouchProfile.Transfer.BIT_IMAGE && pages != 1)
                throw new IOException("Brother PT-PC 的位图模式仅支持单页 PDF");
            begin(out, profile);
            for (int i = 0; i < pages; i++) {
                if (profile.transfer == PtouchProfile.Transfer.RAW) {
                    command(out, 27, 'i', 'z', 0x46, 0x0a, profile.tapeMm, 0);
                    little16(out, profile.rows());
                    command(out, 0, 0, i == 0 ? 0 : 1, 0);
                }
                try (PdfRenderer.Page page = pdf.openPage(i)) { raster(out, page, profile); }
                out.write(i + 1 == pages ? 0x1a : 0x0c);
            }
            return pages;
        }
    }

    private static void begin(OutputStream out, PtouchProfile profile) throws IOException {
        out.write(new byte[350]);
        command(out, 27, '@');
        boolean ql = profile.transfer == PtouchProfile.Transfer.RAW;
        command(out, 27, 'i', ql ? 'a' : 'R', 1);
        if (profile.dpi == 360) command(out, 27, 'i', 'c', 0x84, 0, profile.tapeMm, 0, 0);
        command(out, 27, 'i', 'M', profile.autoCut || profile.cutMark ? 0x40 : 0);
        command(out, 27, 'i', 'K', 0);
        if (ql && profile.autoCut) command(out, 27, 'i', 'A', 0);
        command(out, 27, 'i', 'd');
        little16(out, profile.feedDots());
        if (profile.transfer == PtouchProfile.Transfer.RLE) command(out, 'M', 2);
        if (profile.transfer == PtouchProfile.Transfer.BIT_IMAGE) {
            command(out, 27, '*', 0x27);
            little16(out, profile.rows());
        }
    }

    private static void raster(OutputStream out, PdfRenderer.Page page, PtouchProfile profile) throws IOException {
        int width = profile.rowBytes * 8, height = profile.rows();
        int contentWidth = Math.min(width, profile.dots(profile.tapeMm - 6));
        int verticalPadding = profile.feedDots() == 0 ? profile.dots(2) : 0;
        float scale = Math.min((float) contentWidth / page.getWidth(),
                (float) (height - 2 * verticalPadding) / page.getHeight());
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        try {
            bitmap.eraseColor(Color.WHITE);
            Matrix transform = new Matrix();
            transform.setScale(scale, scale);
            transform.postTranslate((width - scale * page.getWidth()) / 2,
                    (height - scale * page.getHeight()) / 2);
            page.render(bitmap, null, transform, PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
            int[] pixels = new int[width];
            byte[] row = new byte[profile.rowBytes];
            byte[] reversed = new byte[row.length];
            ByteArrayOutputStream compressed = new ByteArrayOutputStream(row.length + 1);
            for (int y = 0; y < height; y++) {
                boolean ink = Pcl3GuiDocument.packMonochromeRow(bitmap, y, pixels, row);
                for (int i = 0; i < row.length; i++)
                    reversed[row.length - 1 - i] = (byte) (Integer.reverse(row[i] & 255) >>> 24);
                writeRow(out, profile.transfer, reversed, ink, compressed);
            }
        } finally { bitmap.recycle(); }
    }

    private static void writeRow(OutputStream out, PtouchProfile.Transfer mode, byte[] row,
                                 boolean ink, ByteArrayOutputStream compressed) throws IOException {
        if (mode == PtouchProfile.Transfer.RLE) {
            if (!ink) {
                out.write('Z');
                return;
            }
            compressed.reset();
            Escp2PackBits.write(compressed, row);
            out.write('G');
            little16(out, compressed.size());
            compressed.writeTo(out);
        } else {
            if (mode == PtouchProfile.Transfer.RAW) command(out, 'g', 0, row.length);
            out.write(row);
        }
    }

    private static void command(OutputStream out, int... bytes) throws IOException {
        for (int b : bytes) out.write(b);
    }

    private static void little16(OutputStream out, int value) throws IOException {
        command(out, value, value >>> 8);
    }
}
