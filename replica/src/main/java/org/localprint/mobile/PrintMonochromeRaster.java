package org.localprint.mobile;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.pdf.PdfRenderer;
import java.io.IOException;

final class PrintMonochromeRaster {
    interface Scanline { void write(byte[] row) throws IOException; }

    static void write(PdfRenderer.Page page, int width, int height, int stride,
                      int bandHeight, int horizontalSamples, Scanline output) throws IOException {
        Bitmap band = Bitmap.createBitmap(width, bandHeight, Bitmap.Config.ARGB_8888);
        Matrix placement = new Matrix();
        float scale = Math.min((float) width / (page.getWidth() * horizontalSamples), (float) height / page.getHeight());
        float scaleX = scale * horizontalSamples;
        float left = (width - page.getWidth() * scaleX) / 2;
        float top = (height - page.getHeight() * scale) / 2;
        int[] pixels = new int[width];
        byte[] row = new byte[stride];
        try {
            for (int y = 0; y < height; y += bandHeight) {
                band.eraseColor(Color.WHITE);
                placement.setScale(scaleX, scale);
                placement.postTranslate(left, top - y);
                page.render(band, null, placement, PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
                for (int line = 0; line < Math.min(bandHeight, height - y); line++) {
                    Pcl3GuiDocument.packMonochromeRow(band, line, pixels, row);
                    output.write(row);
                }
            }
        } finally { band.recycle(); }
    }
}
