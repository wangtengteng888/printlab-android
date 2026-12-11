package org.localprint.driver.postscript;

import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import java.io.*;
import java.nio.charset.StandardCharsets;

final class PostScriptRenderer {
    private static final byte[] HEX = "0123456789abcdef".getBytes(StandardCharsets.US_ASCII);
    private static final int DPI = 300;
    private static void line(OutputStream out, String s) throws IOException {
        out.write(s.getBytes(StandardCharsets.US_ASCII)); out.write(10);
    }

    static int write(ParcelFileDescriptor input, ParcelFileDescriptor result) throws IOException {
        return write(input, result, false);
    }

    static int write(ParcelFileDescriptor input, ParcelFileDescriptor result, boolean color) throws IOException {
        try (PdfRenderer pdf = new PdfRenderer(input);
             OutputStream out = new BufferedOutputStream(new ParcelFileDescriptor.AutoCloseOutputStream(result))) {
            int count = pdf.getPageCount();
            line(out, "%!PS-Adobe-3.0"); line(out, "%%LanguageLevel: 2");
            line(out, "%%Pages: " + count); line(out, "%%EndComments");
            for (int i = 0; i < count; i++) {
                try (PdfRenderer.Page page = pdf.openPage(i)) {
                    line(out, "%%Page: " + (i+1) + " " + (i+1));
                    raster(page, out, color);
                    line(out, "grestore showpage");
                }
            }
            line(out, "%%EOF");
            return count;
        }
    }

    private static void raster(PdfRenderer.Page p, OutputStream out, boolean color) throws IOException {
        int w = p.getWidth(), h = p.getHeight();
        int nx = Math.round(w*DPI/72f), ny = Math.round(h*DPI/72f);
        if (nx < 1 || ny < 1 || nx > 32000 || ny > 32000) throw new IOException("页面超出 300 dpi 驱动范围");
        line(out, "<< /PageSize ["+w+" "+h+"] >> setpagedevice");
        line(out, "gsave "+w+" "+h+" scale "+(color ? "/DeviceRGB" : "/DeviceGray")+" setcolorspace");
        line(out, "<< /ImageType 1 /Width "+nx+" /Height "+ny+" /BitsPerComponent 8");
        line(out, "/ImageMatrix ["+nx+" 0 0 -"+ny+" 0 "+ny+"] /Decode "+(color ? "[0 1 0 1 0 1]" : "[0 1]"));
        line(out, "/DataSource currentfile /ASCIIHexDecode filter /RunLengthDecode filter >> image");
        int[] row = new int[nx];
        byte[] samples = new byte[nx*(color ? 3 : 1)];
        byte[] packets = new byte[2*samples.length];
        byte[] ascii = new byte[2*packets.length + (packets.length+63)/64];
        for (int y = 0; y < ny; y += 64) {
            int rows = Math.min(64, ny-y);
            Bitmap band = Bitmap.createBitmap(nx, rows, Bitmap.Config.ARGB_8888);
            try {
                band.eraseColor(Color.WHITE);
                Matrix m = new Matrix(); m.setScale((float) nx/w, (float) ny/h); m.postTranslate(0,-y);
                p.render(band,null,m,PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
                for (int r=0; r<rows; r++) {
                    band.getPixels(row,0,nx,0,r,nx,1);
                    sampleRow(row,samples,color);
                    writePackets(out,packets,packRow(samples,packets),ascii);
                }
            } finally { band.recycle(); }
        }
        line(out, "80>");
    }

    private static void sampleRow(int[] row, byte[] samples, boolean color) {
        int index = 0;
        for (int pixel : row) {
            int r = Color.red(pixel), g = Color.green(pixel), b = Color.blue(pixel);
            if (color) {
                samples[index++] = (byte) r;
                samples[index++] = (byte) g;
                samples[index++] = (byte) b;
            } else samples[index++] = (byte) ((299*r+587*g+114*b+500)/1000);
        }
    }

    private static int packRow(byte[] src, byte[] packets) {
        int written = 0;
        for (int start = 0; start < src.length;) {
            int limit = Math.min(start + 128, src.length);
            int end = start + 1;
            while (end < limit && src[end] == src[start]) end++;
            if (end - start > 1) {
                packets[written++] = (byte) (257 - (end - start));
                packets[written++] = src[start];
            } else {
                while (end < limit && (end + 1 == src.length || src[end] != src[end+1])) end++;
                int length = end - start;
                packets[written++] = (byte) (length - 1);
                System.arraycopy(src,start,packets,written,length);
                written += length;
            }
            start = end;
        }
        return written;
    }

    private static void writePackets(OutputStream out, byte[] packets, int length, byte[] ascii) throws IOException {
        int written = 0;
        for (int i = 0; i < length; i++) {
            int value = packets[i] & 255;
            ascii[written++] = HEX[value>>4];
            ascii[written++] = HEX[value&15];
            if (i % 64 == 63 || i + 1 == length) ascii[written++] = 10;
        }
        out.write(ascii,0,written);
    }
}
