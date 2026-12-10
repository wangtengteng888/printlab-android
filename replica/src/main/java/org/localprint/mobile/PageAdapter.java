package org.localprint.mobile;

import android.content.Context;
import android.graphics.*;
import android.graphics.pdf.PdfDocument;
import android.os.*;
import android.print.*;
import android.print.pdf.PrintedPdfDocument;
import java.io.*;
import java.util.ArrayList;

final class PageAdapter extends PrintDocumentAdapter {
    private final Context context;
    private final Pages pages;
    private final String name;
    private PrintAttributes attributes;

    PageAdapter(Context c,Pages p,String jobName) { context=c; pages=p; name=jobName; }
    @Override public void onLayout(PrintAttributes old,PrintAttributes next,CancellationSignal cancel,
            LayoutResultCallback callback,Bundle extras) {
        if (cancel.isCanceled()) { callback.onLayoutCancelled(); return; }
        attributes=next;
        callback.onLayoutFinished(new PrintDocumentInfo.Builder(name)
            .setContentType(pages.pdf==null?PrintDocumentInfo.CONTENT_TYPE_PHOTO:PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
            .setPageCount(pages.count).build(), !next.equals(old));
    }
    @Override public void onWrite(PageRange[] ranges,ParcelFileDescriptor dest,CancellationSignal cancel,WriteResultCallback callback) {
        PrintAttributes layout=attributes;
        new Thread(() -> {
            ArrayList<PageRange> written=new ArrayList<>();
            PrintedPdfDocument out=new PrintedPdfDocument(context,layout);
            try (OutputStream stream=new ParcelFileDescriptor.AutoCloseOutputStream(dest)) {
                Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
                if (layout.getColorMode()==PrintAttributes.COLOR_MODE_MONOCHROME) {
                    ColorMatrix grayscale=new ColorMatrix(); grayscale.setSaturation(0);
                    paint.setColorFilter(new ColorMatrixColorFilter(grayscale));
                }
                for (int i=0;i<pages.count;i++) {
                    if (cancel.isCanceled()) { callback.onWriteCancelled(); return; }
                    boolean selected=false;
                    for (PageRange range:ranges) if (i>=range.getStart() && i<=range.getEnd()) { selected=true; break; }
                    if (!selected) continue;
                    Bitmap bmp=pages.render(i,2400,true);
                    PdfDocument.Page page=out.startPage(i);
                    try {
                        Rect r=page.getInfo().getContentRect();
                        RectF target=new RectF(0,0,r.width(),r.height());
                        Matrix fit=new Matrix();
                        fit.setRectToRect(new RectF(0,0,bmp.getWidth(),bmp.getHeight()),target,Matrix.ScaleToFit.CENTER);
                        page.getCanvas().drawBitmap(bmp,fit,paint);
                    } finally { out.finishPage(page); bmp.recycle(); }
                    if (!written.isEmpty() && written.get(written.size()-1).getEnd()==i-1) {
                        int start=written.remove(written.size()-1).getStart();
                        written.add(new PageRange(start,i));
                    } else written.add(new PageRange(i,i));
                }
                if (cancel.isCanceled()) { callback.onWriteCancelled(); return; }
                out.writeTo(stream);
                if (cancel.isCanceled()) callback.onWriteCancelled();
                else callback.onWriteFinished(written.toArray(new PageRange[0]));
            } catch (Exception e) { callback.onWriteFailed("输出失败　"+e.getMessage()); }
            finally { out.close(); }
        },"print-document").start();
    }
}
