package org.localprint.mobile;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.pdf.PdfRenderer;
import java.io.IOException;
import org.localprint.driver.pcl.PclRenderer.RowHalftone;

final class PrintMonochromeRaster {
    interface Scanline { void write(byte[] row) throws IOException; }

    static void write(PdfRenderer.Page page, int width, int height, int stride,
                      int bandHeight, int horizontalSamples, Scanline output) throws IOException {
        Bitmap band = Bitmap.createBitmap(width, bandHeight + 2 * RowHalftone.OVERLAP, Bitmap.Config.ARGB_8888);
        Matrix placement = new Matrix();
        float scale = Math.min((float) width / (page.getWidth() * horizontalSamples), (float) height / page.getHeight());
        float scaleX = scale * horizontalSamples;
        float left = (width - page.getWidth() * scaleX) / 2;
        float top = (height - page.getHeight() * scale) / 2;
        RowHalftone halftone = new RowHalftone(width, 128);
        byte[] row = new byte[stride];
        try {
            for (int y = 0; y < height; y += bandHeight) {
                band.eraseColor(Color.WHITE);
                placement.setScale(scaleX, scale);
                placement.postTranslate(left, top - y + RowHalftone.OVERLAP);
                page.render(band, null, placement, PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
                halftone.start(band, RowHalftone.OVERLAP, y, height);
                for (int line = 0; line < Math.min(bandHeight, height - y); line++) {
                    halftone.pack(row, 0, 1);
                    output.write(row);
                }
            }
        } finally { band.recycle(); }
    }
}
