package org.localprint.mobile;

import android.graphics.*;
import android.graphics.pdf.*;
import android.os.ParcelFileDescriptor;
import java.io.*;
import java.util.List;

final class SheetRenderer {
    static void export(File source, File target, int width, int height, int n, boolean reverse,
                       String range) throws IOException {
        PdfDocument output = new PdfDocument();
        try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer input = new PdfRenderer(fd)) {
            List<List<Integer>> sheets = PagePlan.sheets(input.getPageCount(), range, n, reverse);
            int columns = n == 9 ? 3 : (n == 4 || n == 6 ? 2 : 1);
            int rows = n / columns;
            boolean firstIsLandscape;
            try (PdfRenderer.Page first = input.openPage(sheets.get(0).get(0) - 1)) {
                firstIsLandscape = first.getWidth() > first.getHeight();
            }
            for (int i = 0; i < sheets.size(); i++) {
                List<Integer> group = sheets.get(i);
                int sheetWidth = width, sheetHeight = height;
                if (n == 1) {
                    try (PdfRenderer.Page src = input.openPage(group.get(0) - 1)) {
                        boolean landscape = src.getWidth() > src.getHeight();
                        sheetWidth = landscape ? Math.max(width, height) : Math.min(width, height);
                        sheetHeight = landscape ? Math.min(width, height) : Math.max(width, height);
                    }
                }
                PdfDocument.Page page = output.startPage(new PdfDocument.PageInfo.Builder(sheetWidth, sheetHeight, i + 1).create());
                try {
                    Canvas canvas = page.getCanvas();
                    canvas.drawColor(Color.WHITE);
                    float w = (float) sheetWidth / columns, h = (float) sheetHeight / rows;
                    boolean columnOrder = (rows > columns && !firstIsLandscape) ^ (width > height);
                    for (int j = 0; j < group.size(); j++) {
                        int col = columnOrder ? j / rows : j % columns;
                        int row = columnOrder ? rows - 1 - j % rows : j / columns;
                        try (PdfRenderer.Page sourcePage = input.openPage(group.get(j) - 1)) {
                            draw(canvas, sourcePage, col * w, row * h, w, h, width, height);
                        }
                    }
                } finally { output.finishPage(page); }
            }
            try (OutputStream file = new BufferedOutputStream(new FileOutputStream(target))) { output.writeTo(file); }
        } finally { output.close(); }
    }

    private static void draw(Canvas canvas, PdfRenderer.Page page, float x, float y, float w, float h,
                             int width, int height) {
        boolean landscape = page.getWidth() > page.getHeight();
        float frameW = landscape ? Math.max(width, height) : Math.min(width, height);
        float frameH = landscape ? Math.min(width, height) : Math.max(width, height);
        boolean rotate = (w > h) != landscape;
        float fit = Math.min((rotate ? h : w) / frameW, (rotate ? w : h) / frameH);
        frameW *= fit;
        frameH *= fit;
        float scale = Math.min(frameW / page.getWidth(), frameH / page.getHeight());
        float dw = page.getWidth() * scale, dh = page.getHeight() * scale;
        int pixelsW = Math.max(1, Math.round(dw * 200 / 72));
        int pixelsH = Math.max(1, Math.round(dh * 200 / 72));
        Bitmap raster = Bitmap.createBitmap(pixelsW, pixelsH, Bitmap.Config.ARGB_8888);
        try {
            raster.eraseColor(Color.WHITE);
            page.render(raster, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
            canvas.save();
            canvas.translate(x + w / 2, y + h / 2);
            if (rotate) canvas.rotate(-90);
            canvas.translate(-frameW / 2, -frameH / 2);
            canvas.drawBitmap(raster, null, new RectF(0, 0, dw, dh),
                    new Paint(Paint.FILTER_BITMAP_FLAG));
            canvas.restore();
        } finally { raster.recycle(); }
    }
}
