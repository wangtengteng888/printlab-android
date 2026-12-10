package org.localprint.mobile;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** ESC/P-R RGB rows with the model's validated media settings. */
final class EscprRasterDocument {
    private static final int ESC = 27;
    private static final int BAND = 32;
    private static final byte[] REMOTE = {ESC, '@', ESC, '(', 'R', 8, 0, 0, 'R', 'E', 'M', 'O', 'T', 'E', '1'};
    private static final byte[] LEAVE_REMOTE = {ESC, 0, 0, 0};

    static int write(File input, File output) throws IOException {
        return write(input, output, EscprModelProfile.LETTER_COLOR);
    }

    static int write(File input, File output, EscprModelProfile profile) throws IOException {
        try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(input, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer pdf = new PdfRenderer(fd);
             DataOutputStream job = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(output)))) {
            int count = pdf.getPageCount();
            if (count < 1 || count > 254) throw new IOException("ESC/P-R 作业须包含 1 至 254 页");
            Geometry paper;
            try (PdfRenderer.Page first = pdf.openPage(0)) { paper = new Geometry(profile, first); }
            startJob(job, profile, paper);
            for (int index = 0; index < count; index++) {
                frame(job, 'p', "sttp", 0);
                frame(job, 'p', "setn", 1);
                job.writeByte(count == 1 ? 0 : count - index);
                try (PdfRenderer.Page page = pdf.openPage(index)) { writePage(page, job, paper, profile.monochrome); }
                frame(job, 'p', "endp", 1);
                job.writeByte(0);
            }
            frame(job, 'j', "endj", 0);
            job.write(REMOTE);
            job.write(new byte[]{'J', 'E', 1, 0, 0});
            job.write(LEAVE_REMOTE);
            return count;
        }
    }

    private static void startJob(DataOutputStream job, EscprModelProfile profile, Geometry paper) throws IOException {
        job.write(new byte[]{0, 0, 0, ESC, 1});
        job.write("@EJL 1284.4\n@EJL     \n".getBytes(StandardCharsets.US_ASCII));
        job.write(REMOTE);
        job.write(new byte[]{'T', 'I', 8, 0, 0, 7, 'l', 1, 1, 1, 1, 1});
        job.write(new byte[]{'J', 'S', 4, 0, 0, 0, 0, 0});
        job.write(new byte[]{'J', 'H', 14, 0, 0, 0, 0, 0, 0, 0});
        job.write("ESCPRLib".getBytes(StandardCharsets.US_ASCII));
        job.write(new byte[]{'H', 'D', 3, 0, 0, 3, 4, 'P', 'P', 3, 0, 0, 1, (byte)profile.tray});
        job.write(LEAVE_REMOTE);
        job.write(new byte[]{ESC, '(', 'R', 6, 0, 0, 'E', 'S', 'C', 'P', 'R'});
        frame(job, 'q', "setq", 9);
        job.write(new byte[]{(byte)profile.medium, 1, (byte)(profile.monochrome ? 1 : 0), 0, 0, 0, 0, 0, 0});
        frame(job, 'j', "setj", 22);
        job.writeInt(paper.sheetWidth);
        job.writeInt(paper.sheetHeight);
        job.writeShort(paper.top);
        job.writeShort(paper.left);
        job.writeInt(paper.width);
        job.writeInt(paper.height);
        job.writeByte(profile.dpi == 300 ? 2 : 0);
        job.writeByte(0);
    }

    private static void frame(DataOutputStream job, char command, String name, int length) throws IOException {
        job.writeByte(ESC);
        job.writeByte(command);
        job.writeInt(Integer.reverseBytes(length));
        job.writeBytes(name);
    }

    private static final class Geometry {
        final int sheetWidth, sheetHeight, top, left, width, height;

        Geometry(EscprModelProfile profile, PdfRenderer.Page first) {
            if (profile.photo != null) {
                EscprPhotoPaper photo = profile.photo;
                sheetWidth = photo.sheetWidth;
                sheetHeight = photo.sheetHeight;
                top = photo.top;
                left = photo.left;
                width = photo.width;
                height = photo.height;
                return;
            }
            int shortSide = Math.min(first.getWidth(), first.getHeight());
            int longSide = Math.max(first.getWidth(), first.getHeight());
            boolean letterPdf = Math.abs(shortSide - 612) <= 2 && Math.abs(longSide - 792) <= 2;
            boolean letter = profile.letter && (!profile.a4 || letterPdf);
            if (profile.dpi == 300) {
                sheetWidth = letter ? 2550 : 2480;
                sheetHeight = letter ? 3300 : 3507;
                top = left = 35;
            } else {
                sheetWidth = letter ? 3060 : 2976;
                sheetHeight = letter ? 3960 : 4209;
                top = left = 42;
            }
            width = sheetWidth - 2 * left;
            height = sheetHeight - 2 * top;
        }
    }

    private static void writePage(PdfRenderer.Page page, DataOutputStream job, Geometry paper, boolean mono) throws IOException {
        int width = paper.width, height = paper.height;
        Bitmap bitmap = Bitmap.createBitmap(width, BAND, Bitmap.Config.ARGB_8888);
        int[] pixels = new int[width];
        byte[] raw = new byte[width * 3];
        byte[] packed = new byte[width * 4];
        float scale = Math.min((float)width / page.getWidth(), (float)height / page.getHeight());
        float x = (width - page.getWidth() * scale) / 2;
        float y = (height - page.getHeight() * scale) / 2;
        Matrix placement = new Matrix();
        try {
            for (int band = 0; band < height; band += BAND) {
                bitmap.eraseColor(Color.WHITE);
                placement.setScale(scale, scale);
                placement.postTranslate(x, y - band);
                page.render(bitmap, null, placement, PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
                for (int line = 0; line < Math.min(BAND, height - band); line++) {
                    bitmap.getPixels(pixels, 0, width, 0, line, width, 1);
                    int first = 0;
                    while (first < width && pixels[first] == Color.WHITE) first++;
                    if (first == width) continue;
                    if (mono) grayscale(pixels, first);
                    // The reference driver sends a complete row, including leading and trailing white.
                    writeRow(job, band + line, pixels, raw, packed);
                }
            }
        } finally { bitmap.recycle(); }
    }

    private static void grayscale(int[] pixels, int first) {
        for (int i = first; i < pixels.length; i++) {
            int color = pixels[i];
            int gray = (77 * Color.red(color) + 150 * Color.green(color) + 29 * Color.blue(color) + 128) >> 8;
            pixels[i] = Color.rgb(gray, gray, gray);
        }
    }

    private static void writeRow(DataOutputStream job, int y, int[] pixels, byte[] raw, byte[] packed) throws IOException {
        int size = pack(pixels, packed);
        boolean compressed = size <= raw.length;
        if (!compressed) {
            for (int i = 0; i < pixels.length; i++) rgb(raw, i * 3, pixels[i]);
            size = raw.length;
        }
        frame(job, 'd', "dsnd", 7 + size);
        job.writeShort(0);
        job.writeShort(y);
        job.writeByte(compressed ? 1 : 0);
        job.writeShort(size);
        job.write(compressed ? packed : raw, 0, size);
    }

    private static int pack(int[] pixels, byte[] compressed) {
        int input = 0, output = 0;
        while (input < pixels.length) {
            int start = input++;
            if (input < pixels.length && pixels[input] == pixels[start]) {
                while (input < pixels.length && input - start < 129 && pixels[input] == pixels[start]) input++;
                compressed[output++] = (byte)(257 - (input - start));
                rgb(compressed, output, pixels[start]);
                output += 3;
            } else {
                while (input < pixels.length && input - start < 128
                        && (input + 1 == pixels.length || pixels[input] != pixels[input + 1])) input++;
                compressed[output++] = (byte)(input - start - 1);
                for (int i = start; i < input; i++, output += 3) rgb(compressed, output, pixels[i]);
            }
        }
        return output;
    }

    private static void rgb(byte[] row, int start, int color) {
        row[start] = (byte)Color.red(color);
        row[start + 1] = (byte)Color.green(color);
        row[start + 2] = (byte)Color.blue(color);
    }
}
