package org.localprint.mobile;

import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

final class QpdlDocument {
    static int write(File source, File target, QpdlProfile profile) throws IOException {
        try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer pdf = new PdfRenderer(fd);
             DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(target)))) {
            int pages = pdf.getPageCount();
            if (pages == 0) throw new IOException("PDF 没有可打印的页面");
            if (profile.gdiVersion != 0) {
                writeGdi(pdf, out, profile);
                return pages;
            }
            QpdlJob job = new QpdlJob(out, profile);
            for (int i = 0; i < pages; i++) {
                try (PdfRenderer.Page page = pdf.openPage(i)) {
                    QpdlJob.Page raster = job.beginPage(Pcl3GuiDocument.isLetter(page));
                    PrintMonochromeRaster.write(page, raster.width, raster.height, raster.stride,
                            QpdlJob.BAND_HEIGHT, 1, raster::writeRow);
                    raster.endPage();
                }
            }
            job.endDocument();
            return pages;
        }
    }

    private static void writeGdi(PdfRenderer pdf, DataOutputStream out, QpdlProfile profile) throws IOException {
        QpdlGdiJob job = new QpdlGdiJob(out, profile);
        for (int i = 0; i < pdf.getPageCount(); i++) {
            try (PdfRenderer.Page page = pdf.openPage(i)) {
                QpdlGdiJob.Page raster = job.beginPage(Pcl3GuiDocument.isLetter(page));
                PrintMonochromeRaster.write(page, raster.width, raster.height, raster.stride,
                        QpdlJob.BAND_HEIGHT, 1, raster::writeRow);
                raster.endPage();
            }
        }
        job.endDocument();
    }
}
