package org.localprint.mobile;

import android.content.Context;
import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.*;
import java.util.*;

final class Pages {
    final int count;
    final File pdf;
    final List<Uri> images;
    final Context context;

    Pages(Context c,List<Uri> photos,File pdfFile) throws IOException {
        context=c.getApplicationContext(); pdf=pdfFile; images=photos;
        if (pdf!=null) {
            try (PdfRenderer renderer=openPdf()) { count=renderer.getPageCount(); }
        } else count=images.size();
        if (count==0) throw new IOException("文件没有可打印页。");
    }

    private PdfRenderer openPdf() throws IOException {
        ParcelFileDescriptor file=ParcelFileDescriptor.open(pdf,ParcelFileDescriptor.MODE_READ_ONLY);
        try { return new PdfRenderer(file); }
        catch (IOException | RuntimeException e) { file.close(); throw e; }
    }

    Bitmap render(int page,int limit,boolean print) throws IOException {
        if (pdf!=null) {
            try (PdfRenderer r=openPdf(); PdfRenderer.Page p=r.openPage(page)) {
                float scale=limit/(float)Math.max(p.getWidth(),p.getHeight());
                Bitmap result=Bitmap.createBitmap(Math.max(1,Math.round(p.getWidth()*scale)),
                    Math.max(1,Math.round(p.getHeight()*scale)), Bitmap.Config.ARGB_8888);
                result.eraseColor(Color.WHITE);
                Matrix m=new Matrix(); m.setScale(scale,scale);
                p.render(result,null,m,print?PdfRenderer.Page.RENDER_MODE_FOR_PRINT:PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                return result;
            }
        }
        Uri uri=images.get(page);
        BitmapFactory.Options o=new BitmapFactory.Options();
        o.inJustDecodeBounds=true;
        try (InputStream in=context.getContentResolver().openInputStream(uri)) { BitmapFactory.decodeStream(in,null,o); }
        if (o.outWidth<=0 || o.outHeight<=0) throw new IOException("设备无法解码此图片。");
        o.inJustDecodeBounds=false; o.inSampleSize=1;
        while (Math.max(o.outWidth,o.outHeight)/(long)o.inSampleSize>limit*1.5) o.inSampleSize*=2;
        Bitmap result;
        try (InputStream in=context.getContentResolver().openInputStream(uri)) { result=BitmapFactory.decodeStream(in,null,o); }
        if (result==null) throw new IOException("图片解码失败。");
        if (android.os.Build.VERSION.SDK_INT>=24) {
            try (InputStream in=context.getContentResolver().openInputStream(uri)) {
                int exif=new android.media.ExifInterface(in).getAttributeInt("Orientation",1);
                Matrix transform=new Matrix();
                switch(exif) {
                    case 2: transform.setScale(-1,1); break;
                    case 3: transform.setRotate(180); break;
                    case 4: transform.setScale(1,-1); break;
                    case 5: transform.setRotate(90); transform.postScale(-1,1); break;
                    case 6: transform.setRotate(90); break;
                    case 7: transform.setRotate(270); transform.postScale(-1,1); break;
                    case 8: transform.setRotate(270); break;
                    default: return result;
                }
                Bitmap adjusted=Bitmap.createBitmap(result,0,0,result.getWidth(),result.getHeight(),transform,true);
                if (adjusted!=result) result.recycle();
                result=adjusted;
            } catch (IOException ignored) { /* Pixels remain usable without EXIF metadata. */ }
        }
        return result;
    }
}