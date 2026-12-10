package org.localprint.mobile;

import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

final class LidilDocument {
    static int write(File source, File target) throws IOException {
        try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer pdf = new PdfRenderer(fd);
             DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(target)))) {
            int pages = pdf.getPageCount();
            if (pages == 0) throw new IOException("PDF 没有可打印的页面");
            LidilJob job = new LidilJob(out);
            for (int i = 0; i < pages; i++) {
                try (PdfRenderer.Page page = pdf.openPage(i)) {
                    LidilJob.Page targetPage = job.beginPage(Pcl3GuiDocument.isLetter(page));
                    PrintMonochromeRaster.write(page, LidilJob.WIDTH, targetPage.height, LidilJob.STRIDE,
                            LidilJob.MAX_ROWS, 1, targetPage::writeRow);
                    targetPage.endPage();
                }
            }
            job.endDocument();
            return pages;
        }
    }
}

