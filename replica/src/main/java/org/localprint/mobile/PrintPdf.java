package org.localprint.mobile;

import android.graphics.PointF;
import android.os.Build;

import com.tom_roush.pdfbox.cos.COSArray;
import com.tom_roush.pdfbox.cos.COSBase;
import com.tom_roush.pdfbox.cos.COSDictionary;
import com.tom_roush.pdfbox.cos.COSName;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream;
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream.AppendMode;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotation;
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream;
import com.tom_roush.pdfbox.util.Matrix;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Prepare a private rendering copy. Native PDF queues always receive the original. */
final class PrintPdf {
    final File file;
    final boolean pdfX;

    private PrintPdf(File file, boolean pdfX) {
        this.file = file;
        this.pdfX = pdfX;
    }

    // A generic ICC profile or PDF/A output intent alone does not indicate PDF/X.
    private static boolean declaresPdfX(PDDocument document) {
        String version = document.getDocumentInformation().getCustomMetadataValue("GTS_PDFXVersion");
        if (version != null && version.trim().startsWith("PDF/X-")) return true;
        COSDictionary catalog = document.getDocumentCatalog().getCOSObject();
        COSBase intents = catalog.getDictionaryObject(COSName.getPDFName("OutputIntents"));
        if (intents instanceof COSArray) {
            COSArray array = (COSArray) intents;
            for (int i = 0; i < array.size(); i++) {
                COSBase entry = array.getObject(i);
                if (entry instanceof COSDictionary &&
                        "GTS_PDFX".equals(((COSDictionary) entry).getNameAsString(COSName.S))) return true;
            }
        }
        return false;
    }

    static PrintPdf prepare(File source) throws IOException {
        File output = null;
        MemoryUsageSetting memory = MemoryUsageSetting.setupMixed(8L << 20).setTempDir(source.getParentFile());
        try (PDDocument document = PDDocument.load(source, memory)) {
            boolean pdfX = declaresPdfX(document);
            boolean changed = pdfX && new InkForms().apply(document);
            for (PDPage page : document.getPages()) {
                changed |= flatten(document, page);
                // Android 6 and 7 lose the page display matrix with an explicit band transform.
                if (Build.VERSION.SDK_INT < 26) changed |= normalize(document, page);
            }
            if (!changed) return new PrintPdf(source, pdfX);
            if (document.isEncrypted()) throw new IOException("请先导出未加密的 PDF");
            output = File.createTempFile("document-print-", ".pdf", source.getParentFile());
            document.save(output);
            return new PrintPdf(output, pdfX);
        } catch (IOException | RuntimeException error) {
            if (output != null) output.delete();
            throw error;
        }
    }

    private static boolean flatten(PDDocument document, PDPage page) throws IOException {
        List<PDAnnotation> marks = new ArrayList<>();
        for (PDAnnotation mark : page.getAnnotations()) {
            if (!mark.isPrinted() || mark.isHidden() || mark.isInvisible()) continue;
            String type = mark.getSubtype();
            if ("Popup".equals(type) || "Link".equals(type) && mark.getNormalAppearanceStream() == null) continue;
            marks.add(mark);
        }
        if (marks.isEmpty()) return false;
        try (PDPageContentStream out = new PDPageContentStream(document, page, AppendMode.APPEND, true, true)) {
            for (PDAnnotation mark : marks) {
                out.saveGraphicsState();
                draw(document, out, mark);
                out.restoreGraphicsState();
            }
        }
        page.setAnnotations(Collections.emptyList());
        return true;
    }

    private static void draw(PDDocument doc, PDPageContentStream out, PDAnnotation mark) throws IOException {
        PDRectangle rect = mark.getRectangle();
        if (rect == null) throw new IOException("批注缺少位置");
        PDAppearanceStream appearance = mark.getNormalAppearanceStream();
        if ("Text".equals(mark.getSubtype()) &&
                (appearance == null || rect.getWidth() == 0 || rect.getHeight() == 0)) {
            // Sticky notes may be a single anchor point with no appearance in the PDF.
            note(out, rect.getLowerLeftX(), rect.getUpperRightY());
            return;
        }
        if (rect.getWidth() <= 0 || rect.getHeight() <= 0) return;
        if (appearance == null) {
            mark.constructAppearances(doc);
            appearance = mark.getNormalAppearanceStream();
        }
        if (appearance == null || appearance.getBBox() == null)
            throw new IOException("批注缺少可打印外观");
        PDRectangle box = appearance.getBBox();
        Matrix transform = appearance.getMatrix();
        float left = Float.POSITIVE_INFINITY, bottom = Float.POSITIVE_INFINITY;
        float right = Float.NEGATIVE_INFINITY, top = Float.NEGATIVE_INFINITY;
        for (float x : new float[]{box.getLowerLeftX(), box.getUpperRightX()}) {
            for (float y : new float[]{box.getLowerLeftY(), box.getUpperRightY()}) {
                PointF p = transform.transformPoint(x, y);
                left = Math.min(left, p.x);
                right = Math.max(right, p.x);
                bottom = Math.min(bottom, p.y);
                top = Math.max(top, p.y);
            }
        }
        if (!(right > left && top > bottom)) throw new IOException("批注外观尺寸无效");
        float sx = rect.getWidth() / (right - left);
        float sy = rect.getHeight() / (top - bottom);
        out.transform(new Matrix(sx, 0, 0, sy, rect.getLowerLeftX() - sx * left, rect.getLowerLeftY() - sy * bottom));
        out.drawForm(appearance);
    }

    private static void note(PDPageContentStream out, float x, float y) throws IOException {
        out.setLineWidth(1);
        out.setNonStrokingColor(255, 230, 90);
        out.addRect(x, y - 16, 16, 16);
        out.fillAndStroke();
        for (int line = 4; line <= 12; line += 4) {
            out.moveTo(x + 3, y - line);
            out.lineTo(x + 13, y - line);
        }
        out.stroke();
    }

    private static boolean normalize(PDDocument doc, PDPage page) throws IOException {
        PDRectangle crop = page.getCropBox();
        int rotation = page.getRotation();
        float x = crop.getLowerLeftX(), y = crop.getLowerLeftY();
        if (rotation == 0 && x == 0 && y == 0) return false;
        float w = crop.getWidth(), h = crop.getHeight();
        Matrix placement;
        switch (rotation) {
            case 90: placement = new Matrix(0, -1, 1, 0, -y, x + w); break;
            case 180: placement = new Matrix(-1, 0, 0, -1, x + w, y + h); break;
            case 270: placement = new Matrix(0, 1, -1, 0, y + h, -x); break;
            default: placement = Matrix.getTranslateInstance(-x, -y);
        }
        try (PDPageContentStream out = new PDPageContentStream(doc, page, AppendMode.PREPEND, true)) {
            out.transform(placement);
        }
        PDRectangle paper = rotation % 180 == 0 ? new PDRectangle(w, h) : new PDRectangle(h, w);
        page.setRotation(0);
        page.setMediaBox(paper);
        page.setCropBox(paper);
        return true;
    }
}
