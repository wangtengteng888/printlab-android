package org.localprint.mobile;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Two-bit black raster in a model's plain A4 or Letter mode. */
final class Escp2PlainDocument {
    private static final int ESC = 27, MARGIN = 9;
    private static final float HORIZONTAL_DOTS_PER_POINT = 5f;
    private static final byte[] RESET = {ESC, '@'};
    private static final byte[] PACKET_EXIT = "\0\0\0\u001b\u0001@EJL 1284.4\n@EJL     \n"
            .getBytes(StandardCharsets.US_ASCII);
    private static final byte[] REMOTE_END = {ESC, 0, 0, 0};
    private static final int[] PX_RASTER_TAGS = {128, 0, 192, 64};
    private static final Paper A4 = new Paper(595, 842);
    private static final Paper LETTER = new Paper(612, 792);

    static int write(File input, File output, Escp2PlainProfile profile) throws IOException {
        try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(input, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer pdf = new PdfRenderer(fd);
             OutputStream job = new BufferedOutputStream(new FileOutputStream(output))) {
            int pages = pdf.getPageCount();
            if (pages < 1) throw new IOException("PDF 没有可打印的页面");
            Paper paper;
            try (PdfRenderer.Page first = pdf.openPage(0)) {
                int shortSide = Math.min(first.getWidth(), first.getHeight());
                int longSide = Math.max(first.getWidth(), first.getHeight());
                paper = Math.abs(shortSide - 612) <= 2 && Math.abs(longSide - 792) <= 2 ? LETTER : A4;
            }
            start(job, paper, profile);
            for (int i = 0; i < pages; i++) {
                try (PdfRenderer.Page page = pdf.openPage(i)) {
                    if (!writePage(job, paper, page, profile)) job.write('\n');
                }
                job.write('\f');
            }
            job.write(RESET);
            remote(job);
            if (profile == Escp2PlainProfile.PHOTO_900) remoteCommand(job, "IR", 0, 0);
            remoteCommand(job, "LD");
            remoteCommand(job, "JE", 0);
            job.write(REMOTE_END);
            return pages;
        }
    }

    private static void start(OutputStream job, Paper paper, Escp2PlainProfile profile) throws IOException {
        if (profile.packetPaddingFrames > 0) {
            startLegacyEpson(job, paper, profile);
            return;
        }
        job.write(PACKET_EXIT);
        job.write(RESET);
        job.write(RESET);
        remote(job);
        boolean stylusS21 = profile == Escp2PlainProfile.STYLUS_S21;
        boolean ep302 = profile == Escp2PlainProfile.EP_302;
        boolean shiftedSheet = profile.topTicks != 0;
        boolean usesMediaCommand =
                profile == Escp2PlainProfile.OFFICE || profile == Escp2PlainProfile.COMPACT || stylusS21 || shiftedSheet;
        if (profile == Escp2PlainProfile.COMPACT || stylusS21 || ep302) {
            remoteCommand(job, "JS", 0, 'L', 'O', 'C', 'A', 'L', 'P', 'R', 'I', 'N', 'T', 0);
        }
        if (usesMediaCommand) {
            if (stylusS21) remoteCommand(job, "PM", 0, 0);
            else remoteCommand(job, "SN", 0);
            if (profile == Escp2PlainProfile.ARTISAN_50) remoteCommand(job, "PP", 0, 1, 0);
            else if (ep302 || profile == Escp2PlainProfile.PX_1200) remoteCommand(job, "PP", 0, 1, 1);
            remoteCommand(job, "MI", 0, 1, 0, paper == LETTER ? 1 : 0);
        } else {
            remoteCommand(job, "PM", 0, 0);
            if (profile == Escp2PlainProfile.PHOTO_900) {
                remoteCommand(job, "IR", 0, 1);
                remoteCommand(job, "EX", 0, 0, 0, 0, 5, 0);
                remoteCommand(job, "PP", 0, 1, 255);
            }
            remoteCommand(job, "SN", 0, 0, 1);
        }
        job.write(REMOTE_END);
        setting(job, 'G', 1);
        int position = profile.unitBase / profile.positionDpi;
        setting(job, 'U', position, position, profile.unitBase / 360, profile.unitBase & 255, profile.unitBase >>> 8);
        setting(job, 'K', 0, 1);
        setting(job, 'i', 0);
        job.write(new byte[]{ESC, 'U', 0});
        setting(job, 'e', 0, profile.dotSize);
        setting(job, 'D', 0x40, 0x38, 14400 / profile.verticalDpi, 40);
        boolean cx5400 = profile == Escp2PlainProfile.CX5400;
        int formLength = (paper.heightPoints + (shiftedSheet || cx5400 ? 0 : 24)) * profile.positionDpi / 72;
        extended(job, 'C', 4);
        little(job, formLength, 4);
        extended(job, 'c', 8);
        little(job, profile.topTicks, 4);
        int bottom = cx5400 ? formLength + 2 : (paper.heightPoints - 8) * profile.positionDpi / 72 - profile.topTicks;
        little(job, bottom, 4);
        extended(job, 'S', 8);
        little(job, paper.widthPoints * profile.positionDpi / 72, 4);
        little(job, formLength, 4);
        if (usesMediaCommand) setting(job, 'm', profile == Escp2PlainProfile.OFFICE || shiftedSheet ? 0x10 : 0);
    }

    private static void startLegacyEpson(OutputStream job, Paper paper, Escp2PlainProfile profile) throws IOException {
        job.write(PACKET_EXIT);
        job.write(RESET);
        job.write(RESET);
        remote(job);
        remoteCommand(job, "TI", 0, 7, 208, 1, 1, 0, 0, 0);
        remoteCommand(job, "JS", 0, 0, 0, 0);
        remoteCommand(job, "JH", 0, 0, 0, 0, 0, 0, '1');
        remoteCommand(job, "HD", 0, 3, 4);
        job.write(REMOTE_END);
        byte[] padding = new byte[32767];
        for (int frame = 0; frame < profile.packetPaddingFrames; frame++) {
            extended(job, 'd', padding.length);
            job.write(padding);
        }
        job.write(PACKET_EXIT);
        job.write(RESET);
        job.write(RESET);
        remote(job);
        remoteCommand(job, "TI", 0, 7, 208, 1, 1, 0, 0, 0);
        remoteCommand(job, "PM", 0, 0);
        remoteCommand(job, "DP", 0, 0);
        remoteCommand(job, "SN", 0);
        remoteCommand(job, "MI", 0, 1, 0, paper == LETTER ? 1 : 0);
        for (int setting : new int[]{0, 1, 2, 5}) remoteCommand(job, "US", 0, setting, setting == 0 ? 1 : 0);
        boolean pxBlack = profile == Escp2PlainProfile.PX_K701_751F;
        if (pxBlack) remoteCommand(job, "DR", 0, 0x42, 0, 0);
        else remoteCommand(job, "FP", 0, 0, 0);
        remoteCommand(job, "PP", 0, 1, 255);
        job.write(REMOTE_END);
        setting(job, 'A', 0, 0, 0, 0, 0, 0, 0, 0, 0);
        setting(job, 'G', 1);
        int unit = profile.unitBase / profile.positionDpi;
        setting(job, 'U', unit, unit, unit, profile.unitBase & 255, profile.unitBase >>> 8);
        job.write(new byte[]{ESC, 'U', 0});
        setting(job, 'i', 0);
        int length = pxBlack ? (paper == LETTER ? 6600 : 7016) : (paper == LETTER ? 3960 : 4209);
        int width = pxBlack ? (paper == LETTER ? 5100 : 4960) : (paper == LETTER ? 3060 : 2976);
        extended(job, 'C', 4);
        little(job, length, 4);
        extended(job, 'c', 8);
        little(job, profile.topTicks, 4);
        little(job, length + profile.sheetBottomExtension, 4);
        extended(job, 'S', 8);
        little(job, width, 4);
        little(job, length, 4);
        setting(job, 'K', 0, 1);
        if (profile.secondaryInk >= 0) setting(job, 'K', 1, profile.secondaryInk);
        setting(job, 'D', 0x40, 0x38, 14400 / profile.verticalDpi, pxBlack ? 24 : 40);
        setting(job, 'm', profile.mediaMode);
        setting(job, 'e', 0, profile.dotSize);
    }

    private static boolean writePage(OutputStream job, Paper paper, PdfRenderer.Page page,
                                     Escp2PlainProfile profile) throws IOException {
        int bandRows = profile.bandRows;
        int bottom = (paper.heightPoints - 8) * profile.verticalDpi / 72;
        float yDotsPerPoint = profile.verticalDpi / 72f;
        boolean pxBlack = profile == Escp2PlainProfile.PX_K701_751F;
        float xDotsPerPoint = pxBlack ? 600f / 72 : HORIZONTAL_DOTS_PER_POINT;
        int width = (int)((paper.widthPoints - 2 * MARGIN) * xDotsPerPoint);
        float areaHeight = (paper.heightPoints - 2 * MARGIN) * yDotsPerPoint;
        float scale = Math.min((paper.widthPoints - 2f * MARGIN) / page.getWidth(),
                (paper.heightPoints - 2f * MARGIN) / page.getHeight());
        float scaleX = scale * xDotsPerPoint;
        float scaleY = scale * yDotsPerPoint;
        float x = (width - page.getWidth() * scaleX) / 2;
        float y = MARGIN * yDotsPerPoint + (areaHeight - page.getHeight() * scaleY) / 2;
        int stride = (width + 3) / 4;
        // These modes address the raster relative to the printer's left margin.
        int previousPosition = profile.topTicks;
        boolean relativeLeft = profile.topTicks != 0 || profile == Escp2PlainProfile.CX5400;
        int left = relativeLeft ? 0 : (int)(MARGIN * HORIZONTAL_DOTS_PER_POINT);
        byte[] dots = new byte[bandRows * stride];
        int[] pixels = new int[width * bandRows];
        Bitmap bitmap = Bitmap.createBitmap(width, bandRows, Bitmap.Config.ARGB_8888);
        Matrix placement = new Matrix();
        boolean ink = false;
        try {
            for (int band = 0; band < bottom; band += bandRows) {
                bitmap.eraseColor(Color.WHITE);
                placement.setScale(scaleX, scaleY);
                placement.postTranslate(x, y - band);
                page.render(bitmap, null, placement, PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
                bitmap.getPixels(pixels, 0, width, 0, 0, width, bandRows);
                Arrays.fill(dots, (byte)0);
                if (!rasterize(pixels, width, stride, Math.min(bandRows, bottom - band), dots, pxBlack ? 2 : 3)) continue;
                int position = band * profile.positionDpi / profile.verticalDpi;
                writeBand(job, position - previousPosition, left, stride, bandRows, dots, pxBlack);
                previousPosition = position;
                ink = true;
            }
        } finally { bitmap.recycle(); }
        return ink;
    }

    private static boolean rasterize(int[] pixels, int width, int stride, int rows, byte[] dots, int density) {
        boolean ink = false;
        for (int y = 0; y < rows; y++) {
            for (int x = 0; x < width; x++) {
                int color = pixels[y * width + x];
                int luminance = 77 * Color.red(color) + 150 * Color.green(color) + 29 * Color.blue(color);
                if (luminance < 128 * 256) {
                    dots[y * stride + x / 4] |= density << (6 - 2 * (x % 4));
                    ink = true;
                }
            }
        }
        return ink;
    }

    private static void writeBand(OutputStream job, int advance, int left, int stride, int rows, byte[] dots,
                                  boolean pxBlack)
            throws IOException {
        extended(job, 'v', 4);
        little(job, advance, 4);
        if (pxBlack) {
            for (int tag : PX_RASTER_TAGS) writeRaster(job, tag, left, stride, rows, dots);
        } else {
            writeRaster(job, 0, left, stride, rows, dots);
        }
    }

    private static void writeRaster(OutputStream job, int tag, int left, int stride, int rows, byte[] dots)
            throws IOException {
        extended(job, '$', 4);
        little(job, left, 4);
        job.write(new byte[]{ESC, 'i', (byte)tag, 1, 2});
        little(job, stride, 2);
        little(job, rows, 2);
        Escp2PackBits.write(job, dots);
        job.write('\r');
    }

    private static void remote(OutputStream job) throws IOException {
        setting(job, 'R', 0, 'R', 'E', 'M', 'O', 'T', 'E', '1');
    }

    private static void remoteCommand(OutputStream job, String code, int... values) throws IOException {
        job.write(code.getBytes(StandardCharsets.US_ASCII));
        little(job, values.length, 2);
        for (int value : values) job.write(value);
    }

    private static void setting(OutputStream job, int code, int... values) throws IOException {
        extended(job, code, values.length);
        for (int value : values) job.write(value);
    }

    private static void extended(OutputStream job, int code, int length) throws IOException {
        job.write(new byte[]{ESC, '(', (byte)code});
        little(job, length, 2);
    }

    private static void little(OutputStream job, int value, int bytes) throws IOException {
        for (int i = 0; i < bytes; i++) job.write(value >>> (8 * i));
    }

    private static final class Paper {
        final int widthPoints, heightPoints;

        Paper(int widthPoints, int heightPoints) {
            this.widthPoints = widthPoints;
            this.heightPoints = heightPoints;
        }
    }
}
