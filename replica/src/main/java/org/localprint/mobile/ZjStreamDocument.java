package org.localprint.mobile;

import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

final class ZjStreamDocument {
    static int write(File source, File target, ZjStreamProfile profile) throws IOException {
        try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer pdf = new PdfRenderer(fd);
             DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(target)))) {
            int pages = pdf.getPageCount();
            if (pages == 0) throw new IOException("PDF 没有可打印的页面");
            ZjStreamJob job = new ZjStreamJob(out, profile);
            for (int i = 0; i < pages; i++) {
                try (PdfRenderer.Page page = pdf.openPage(i)) {
                    boolean letter = Pcl3GuiDocument.isLetter(page);
                    ZjStreamJob.Page raster = job.beginPage(letter);
                    int band = profile.striped() ? ZjStreamJob.STRIPE_ROWS : 128;
                    PrintMonochromeRaster.write(page, profile.width(letter), profile.height(letter),
                            raster.paddedWidth / 8, band, profile.horizontalSamples, raster::writeRow);
                    raster.endPage();
                }
            }
            job.endDocument();
            return pages;
        }
    }
}
