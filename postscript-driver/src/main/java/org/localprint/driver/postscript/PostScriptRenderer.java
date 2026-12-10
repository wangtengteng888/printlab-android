package org.localprint.driver.postscript;

import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import java.io.*;
import java.nio.charset.StandardCharsets;

final class PostScriptRenderer {
    private static final byte[] HEX = "0123456789abcdef".getBytes(StandardCharsets.US_ASCII);
    private static void line(OutputStream out, String s) throws IOException {
        out.write(s.getBytes(StandardCharsets.US_ASCII)); out.write(10);
    }

    static int write(ParcelFileDescriptor input, ParcelFileDescriptor result) throws IOException {
        try (PdfRenderer pdf = new PdfRenderer(input);
             OutputStream out = new BufferedOutputStream(new ParcelFileDescriptor.AutoCloseOutputStream(result))) {
            int count = pdf.getPageCount();
            line(out, "%!PS-Adobe-3.0"); line(out, "%%LanguageLevel: 2");
            line(out, "%%Pages: " + count); line(out, "%%EndComments");
            for (int i = 0; i < count; i++) {
                try (PdfRenderer.Page page = pdf.openPage(i)) {
                    line(out, "%%Page: " + (i+1) + " " + (i+1));
                    raster(page, out);
                    line(out, "grestore showpage");
                }
            }
            line(out, "%%EOF");
            return count;
        }
    }

    private static void raster(PdfRenderer.Page p, OutputStream out) throws IOException {
        int w = p.getWidth(), h = p.getHeight();
        int nx = Math.round(w*150f/72), ny = Math.round(h*150f/72);
        if (nx < 1 || ny < 1 || nx > 16000 || ny > 16000) throw new IOException("页面超出 150 dpi 驱动范围");
        int stride = (nx + 7) / 8;
        line(out, "<< /PageSize ["+w+" "+h+"] >> setpagedevice");
        line(out, "gsave "+w+" "+h+" scale /row "+stride+" string def");
        line(out, nx+" "+ny+" 1 ["+nx+" 0 0 -"+ny+" 0 "+ny+"] {currentfile row readhexstring pop} image");
        int[] row = new int[nx]; byte[] ascii = new byte[2*stride+1]; ascii[2*stride]=10;
        for (int y = 0; y < ny; y += 64) {
            int rows = Math.min(64, ny-y);
            Bitmap band = Bitmap.createBitmap(nx, rows, Bitmap.Config.ARGB_8888);
            try {
                band.eraseColor(Color.WHITE);
                Matrix m = new Matrix(); m.setScale((float) nx/w, (float) ny/h); m.postTranslate(0,-y);
                p.render(band,null,m,PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
                for (int r=0; r<rows; r++) {
                    band.getPixels(row,0,nx,0,r,nx,1);
                    encodeRow(row,ascii,stride); out.write(ascii);
                }
            } finally { band.recycle(); }
        }
    }

    private static void encodeRow(int[] row, byte[] ascii, int stride) {
        for (int col=0; col<stride; col++) {
            int bits=0xff;
            for (int bit=0; bit<8 && 8*col+bit<row.length; bit++) {
                int v=row[8*col+bit];
                if (299*Color.red(v)+587*Color.green(v)+114*Color.blue(v)<128000) bits &= ~(128>>bit);
            }
            ascii[2*col]=HEX[bits>>4]; ascii[2*col+1]=HEX[bits&15];
        }
    }
}
