package org.localprint.mobile;

import android.content.Context;
import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.*;
import java.nio.charset.StandardCharsets;

/** Monochrome stripes keep memory bounded on long receipt pages. */
final class ThermalRaster {
    static InputStream open(Context app, Uri file, int mode, int width) throws IOException {
        if (mode == 0) return app.getContentResolver().openInputStream(file);
        File pdf = File.createTempFile("ticket-source-", ".pdf", app.getCacheDir());
        File job = null;
        try {
            try (InputStream in = app.getContentResolver().openInputStream(file);
                 OutputStream copy = new BufferedOutputStream(new FileOutputStream(pdf))) {
                if (in == null) throw new IOException("打不开源 PDF");
                byte[] buffer = new byte[32768];
                int count;
                while ((count = in.read(buffer)) != -1) copy.write(buffer, 0, count);
            }
            job = File.createTempFile("ticket-stream-", ".bin", app.getCacheDir());
            encode(pdf, job, mode, width);
            final File temp = job;
            return new FileInputStream(temp) {
                public void close() throws IOException { try { super.close(); } finally { temp.delete(); } }
            };
        } catch (Exception error) {
            if (job != null) job.delete();
            throw new IOException("无法将 PDF 转成所选打印语言。 " + error.getMessage(), error);
        } finally { pdf.delete(); }
    }

    static void encode(File pdf, File job, int mode, int width) throws IOException {
        if (width < 8 || width > 2048 || width % 8 != 0 || (mode != 1 && mode != 2))
            throw new IOException("纸宽或打印语言无效");
        try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer renderer = new PdfRenderer(fd);
             OutputStream out = new BufferedOutputStream(new FileOutputStream(job))) {
            if (mode == 1) out.write(new byte[]{27,64});
            for (int i = 0; i < renderer.getPageCount(); i++) {
                try (PdfRenderer.Page page = renderer.openPage(i)) { page(out, page, width, mode); }
            }
        }
    }

    private static void ascii(OutputStream out, String command) throws IOException {
        out.write(command.getBytes(StandardCharsets.US_ASCII));
    }

    private static void page(OutputStream out, PdfRenderer.Page page, int width, int mode) throws IOException {
        float scale = (float) width / page.getWidth();
        int height = Math.max(1, Math.round(page.getHeight() * scale));
        if (height > 32000) throw new IOException("页面纵横比超出可用范围");
        if (mode == 2) ascii(out, "^XA^PW" + width + "^LL" + height);
        for (int y = 0; y < height; y += 128) {
            int rows = Math.min(128, height - y);
            Bitmap stripe = Bitmap.createBitmap(width, rows, Bitmap.Config.ARGB_8888);
            byte[] bits;
            try {
                Matrix m = new Matrix(); m.setScale(scale, scale); m.postTranslate(0, -y);
                stripe.eraseColor(Color.WHITE);
                page.render(stripe, null, m, PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
                bits = pack(stripe, width, rows);
            } finally { stripe.recycle(); }
            if (mode == 1) {
                int stride = width / 8;
                out.write(new byte[]{29,118,48,0,(byte)stride,(byte)(stride >> 8),(byte)rows,0});
                out.write(bits);
            } else {
                ascii(out, "^FO0," + y + "^GFA," + bits.length + "," + bits.length + "," + width / 8 + ",");
                byte[] hex = "0123456789ABCDEF".getBytes(StandardCharsets.US_ASCII);
                for (byte b : bits) { out.write(hex[(b & 255) >> 4]); out.write(hex[b & 15]); }
                ascii(out, "^FS");
            }
        }
        if (mode == 2) ascii(out, "^XZ\n");
        else out.write(10);
    }

    private static byte[] pack(Bitmap image, int width, int rows) {
        int[] row = new int[width];
        byte[] result = new byte[rows * width / 8];
        for (int y = 0; y < rows; y++) {
            image.getPixels(row, 0, width, 0, y, width, 1);
            for (int x = 0; x < width; x++) {
                int value = row[x];
                if (299 * Color.red(value) + 587 * Color.green(value) + 114 * Color.blue(value) < 128000)
                    result[(y * width + x) >> 3] |= 0x80 >> (x % 8);
            }
        }
        return result;
    }
}
