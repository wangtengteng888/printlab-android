package org.localprint.mobile;

import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

final class UsbRasterDocument {
    static void convert(File input, File output, UsbIppFormat f) throws IOException {
        try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(input, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer pdf = new PdfRenderer(fd);
             DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(output)))) {
            int count = pdf.getPageCount();
            if (count < 1) throw new IOException("PDF 中没有页面");
            if (f.mime.equals(UsbIppFormat.JPEG)) {
                if (count != 1) throw new IOException("此设备所选 JPEG 格式仅支持单页作业");
                try (PdfRenderer.Page p = pdf.openPage(0)) { jpeg(p,out); }
                return;
            }
            boolean apple = f.mime.equals(UsbIppFormat.URF);
            if (apple) { out.writeBytes("UNIRAST"); out.write(0); out.writeInt(count); }
            else out.writeBytes("RaS2");
            for (int i = 0; i < count; i++) {
                out.write(header(f, count, apple));
                try (PdfRenderer.Page p = pdf.openPage(i)) { pixels(p,f,out); }
            }
        }
    }

    private static void jpeg(PdfRenderer.Page p, OutputStream out) throws IOException {
        float scale = Math.min(150f/72, 3200f / Math.max(p.getWidth(),p.getHeight()));
        Bitmap image = Bitmap.createBitmap(Math.max(1,Math.round(p.getWidth()*scale)),
                Math.max(1,Math.round(p.getHeight()*scale)), Bitmap.Config.ARGB_8888);
        try {
            image.eraseColor(Color.WHITE);
            Matrix matrix = new Matrix(); matrix.setScale(scale,scale);
            p.render(image,null,matrix,PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
            if (!image.compress(Bitmap.CompressFormat.JPEG,92,out)) throw new IOException("JPEG 编码失败");
        } finally { image.recycle(); }
    }

    private static byte[] header(UsbIppFormat f, int pages, boolean apple) {
        ByteBuffer h = ByteBuffer.allocate(apple ? 32 : 1796);
        if (apple) {
            h.put((byte)(f.rgb ? 24 : 8)).put((byte)(f.rgb ? 1 : 0)).put((byte)1).put((byte)4);
            h.position(12); h.putInt(f.width).putInt(f.height).putInt(f.dpi);
        } else {
            h.put("PwgRaster".getBytes(StandardCharsets.US_ASCII));
            int ptW = Math.round(f.width*72f/f.dpi), ptH = Math.round(f.height*72f/f.dpi);
            h.putInt(276,f.dpi).putInt(280,f.dpi);
            h.putInt(292,ptW).putInt(296,ptH);
            h.putInt(340,1).putInt(352,ptW).putInt(356,ptH);
            h.putInt(372,f.width).putInt(376,f.height);
            h.putInt(384,8).putInt(388,8).putInt(392,f.width);
            h.putInt(400,18).putInt(420,1); // CUPS_CSPACE_SW, one component
            h.putInt(452,pages).putInt(456,1).putInt(460,1);
            h.putInt(472,f.width).putInt(476,f.height).putInt(480,0xffffff);
            byte[] name = f.media.getBytes(StandardCharsets.US_ASCII);
            h.position(1732); h.put(name,0,Math.min(63,name.length));
        }
        return h.array();
    }

    private static void pixels(PdfRenderer.Page page, UsbIppFormat f, DataOutputStream out) throws IOException {
        int w = f.width, h = f.height, bandHeight = Math.min(64,h);
        float scale = Math.min((float)w/page.getWidth(), (float)h/page.getHeight());
        float left = (w-page.getWidth()*scale)/2, top = (h-page.getHeight()*scale)/2;
        int stride = f.rgb ? 3 : 1;
        int[] colors = new int[w];
        byte[] row = new byte[w * stride], previous = new byte[row.length];
        int repeats = 0;
        Bitmap band = Bitmap.createBitmap(w,bandHeight,Bitmap.Config.ARGB_8888);
        try {
            for (int y = 0; y < h; y += bandHeight) {
                band.eraseColor(Color.WHITE);
                Matrix m = new Matrix(); m.setScale(scale,scale); m.postTranslate(left,top-y);
                page.render(band,null,m,PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
                for (int j = 0; j < Math.min(bandHeight,h-y); j++) {
                    band.getPixels(colors,0,w,0,j,w,1);
                    for (int x = 0; x < w; x++) {
                        int c = colors[x];
                        if (f.rgb) {
                            row[3*x] = (byte)Color.red(c);
                            row[3*x+1] = (byte)Color.green(c);
                            row[3*x+2] = (byte)Color.blue(c);
                        } else row[x] = (byte)((299*Color.red(c)+587*Color.green(c)+114*Color.blue(c)+500)/1000);
                    }
                    if (repeats != 0 && (repeats == 256 || !Arrays.equals(previous,row))) {
                        line(out,previous,repeats,stride); repeats = 0;
                    }
                    if (repeats++ == 0) System.arraycopy(row,0,previous,0,row.length);
                }
            }
            if (repeats > 0) line(out,previous,repeats,stride);
        } finally { band.recycle(); }
    }

    private static boolean samePixel(byte[] row, int a, int b, int stride) {
        for (int i=0; i<stride; i++) if (row[a+i] != row[b+i]) return false;
        return true;
    }
    private static void line(DataOutputStream out, byte[] row, int repeats, int stride) throws IOException {
        out.write(repeats-1);
        for (int pos = 0; pos < row.length;) {
            int end = pos+stride;
            int limit = Math.min(row.length,pos+128*stride);
            while (end < limit && samePixel(row,pos,end,stride)) end += stride;
            if (end-pos > stride) {
                out.write((end-pos)/stride-1); out.write(row,pos,stride);
            } else {
                while (end < limit && (end+stride == row.length || !samePixel(row,end,end+stride,stride))) end += stride;
                int n = (end-pos)/stride;
                out.write(n == 1 ? 0 : 257-n); out.write(row,pos,end-pos);
            }
            pos = end;
        }
    }
}
