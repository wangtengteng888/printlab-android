package org.localprint.mobile;

import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/** Fits each PDF page to the verified XQX ordinary-paper raster and encodes it in bands. */
final class XqxDocument {
    private static final int BAND_HEIGHT = 128;

    static int write(File source, File target) throws IOException {
        try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer pdf = new PdfRenderer(fd);
             DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(target)))) {
            int pages = pdf.getPageCount();
            if (pages == 0) throw new IOException("PDF 没有可打印的页面");
            XqxJob job = new XqxJob(out);
            for (int i = 0; i < pages; i++) {
                try (PdfRenderer.Page page = pdf.openPage(i)) { writePage(job, page); }
            }
            job.endDocument();
            return pages;
        }
    }

    private static void writePage(XqxJob job, PdfRenderer.Page page) throws IOException {
        boolean letter = Pcl3GuiDocument.isLetter(page);
        int width = letter ? 4924 : 4784;
        int height = letter ? 6432 : 6848;
        int paddedWidth = (width + 127) & ~127;
        XqxJob.Plane plane = job.beginPage(letter ? 1 : 9, width, height, paddedWidth);
        JbigBilevel image = new JbigBilevel(plane, paddedWidth, height);
        PrintMonochromeRaster.write(page, width, height, paddedWidth / 8, BAND_HEIGHT, 1, image::writeRow);
        plane.endPage();
    }
}
