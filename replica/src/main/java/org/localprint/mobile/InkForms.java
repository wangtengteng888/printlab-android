package org.localprint.mobile;

import android.util.Log;
import com.tom_roush.pdfbox.contentstream.operator.Operator;
import com.tom_roush.pdfbox.cos.*;
import com.tom_roush.pdfbox.pdfparser.PDFStreamParser;
import com.tom_roush.pdfbox.pdfwriter.ContentStreamWriter;
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.graphics.blend.BlendMode;
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState;
import java.io.*;
import java.util.*;

/** Optional PDF/X pass on a private copy. Never decode image resources. */
final class InkForms {
    private final BlackPlate black=new BlackPlate();
    final InkProfiles profiles=new InkProfiles();
    private int mapped;
    private int spots;
    private int pairs;
    private final Set<COSStream> seen = Collections.newSetFromMap(new IdentityHashMap<>());
    private int remaining = 4 << 20, visited, modified, ink, blends;
    static COSName key(String s) { return COSName.getPDFName(s); }
    static COSDictionary dict(COSDictionary d, String k) {
        return d == null ? null : d.getCOSDictionary(key(k));
    }
    static boolean cmyk(COSDictionary group) {
        return group != null && "Transparency".equals(group.getNameAsString("S"))
                && "DeviceCMYK".equals(group.getNameAsString("CS")) && !group.getBoolean("K",false);
    }
    boolean apply(PDDocument doc) throws IOException {
        black.prepare(doc,profiles);
        for (PDPage page : doc.getPages()) {
            PDResources res = page.getResources();
            if (res != null) visit(res.getCOSObject(),0);
            if (res != null) pageGroups(doc,page,res.getCOSObject());
        }
        int images=black.apply();
        Log.i("PrintLabInk","visited="+visited+" modified="+modified+" overprint="+ink+" blends="+blends
                +" black="+images+" mapped="+mapped+" palettes="+profiles.images()+" spotText="+spots+" pairs="+pairs);
        return modified > 0 || images>0 || profiles.images()>0 || pairs>0;
    }

    private void pageGroups(PDDocument doc,PDPage page,COSDictionary local) throws IOException {
        COSDictionary group=dict(page.getCOSObject(),"Group");
        COSBase content=page.getCOSObject().getDictionaryObject(COSName.CONTENTS);
        if (!(content instanceof COSStream) || !cmyk(group) || !group.getBoolean("I",false)
                || hasDefaultCMYK(local) || dict(local,"XObject")==null) return;
        byte[] data;
        InkPaint paint=new InkPaint(local,true,this);
        try {
            List<Object> tokens=read((COSStream)content);
            if (tokens==null) return;
            List<Object> result=paint.convert(tokens);
            if(result==null || paint.pairs==0) return;
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            new ContentStreamWriter(bytes).writeTokens(result);
            data=bytes.toByteArray();
        } catch(IOException | RuntimeException unsupported) {return;}
        com.tom_roush.pdfbox.pdmodel.common.PDStream stream=new com.tom_roush.pdfbox.pdmodel.common.PDStream(doc);
        try(OutputStream out=stream.createOutputStream(COSName.FLATE_DECODE)) {out.write(data);}
        page.setContents(stream);
        pairs+=paint.pairs;
    }

    private void visit(COSDictionary res, int depth) throws IOException {
        COSDictionary objects = dict(res,"XObject");
        if (objects == null || depth > 16) return;
        for (COSName name : objects.keySet()) {
            if (visited >= 1024 || remaining <= 0) return;
            COSBase item = objects.getDictionaryObject(name);
            if (!(item instanceof COSStream)) continue;
            COSStream form = (COSStream)item;
            if ("Image".equals(form.getNameAsString("Subtype"))) {
                black.consider(form,res);
                if (!hasDefaultCMYK(res) && black.allows(form)) profiles.palette(form);
                continue;
            }
            if (!"Form".equals(form.getNameAsString("Subtype")) || !seen.add(form)) continue;
            visited++;
            COSDictionary local = dict(form,"Resources");
            if (local == null) continue;
            visit(local,depth+1);
            if (dict(local,"ExtGState")==null && dict(local,"ColorSpace")==null || form.containsKey(key("OC"))
                    || hasDefaultCMYK(local)) continue;
            COSDictionary group = dict(form,"Group");
            if (group!=null && !cmyk(group)) continue;
            byte[] data;
            InkPaint paint;
            try {
                List<Object> tokens = read(form);
                if (tokens == null) continue;
                paint = new InkPaint(local, group!=null && group.getBoolean("I",false),this);
                List<Object> result = paint.convert(tokens);
                if (result==null) continue;
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                new ContentStreamWriter(bytes).writeTokens(result);
                data = bytes.toByteArray();
            } catch (IOException | RuntimeException unsupported) {
                continue;
            }
            form.removeItem(COSName.DECODE_PARMS);
            try (OutputStream out=form.createOutputStream(COSName.FLATE_DECODE)) {
                out.write(data);
            }
            modified++;
            ink+=paint.inks;
            mapped+=paint.mapped;
            spots+=paint.spots;
            pairs+=paint.pairs;
            blends+=paint.blends;
        }
    }

    private static boolean hasDefaultCMYK(COSDictionary local) {
        COSDictionary colors=dict(local,"ColorSpace");
        return colors!=null && colors.containsKey(key("DefaultCMYK"));
    }
    List<Object> read(COSStream stream) throws IOException {
        if (stream.getLength()>65536 || remaining<=0 || stream.containsKey(key("F"))) return null;
        COSBase filter=stream.getDictionaryObject(COSName.FILTER);
        if (filter!=null && !COSName.FLATE_DECODE.equals(filter)) return null;
        ByteArrayOutputStream body=new ByteArrayOutputStream();
        try (InputStream in=stream.createInputStream()) {
            byte[] buf=new byte[4096];
            for (int n;(n=in.read(buf))!=-1;) {
                remaining-=n;
                if (remaining<0 || body.size()+n>65536) return null;
                body.write(buf,0,n);
            }
        }
        PDFStreamParser parser=new PDFStreamParser(body.toByteArray());
        List<Object> tokens=new ArrayList<>();
        for (Object o;(o=parser.parseNextToken())!=null;) {
            if (tokens.size()>=12000 || o instanceof Operator && "BI".equals(((Operator)o).getName())) return null;
            tokens.add(o);
        }
        return tokens;
    }

    // A single, fully opaque CMYK rectangle covering the entire parent clip.
    float[] solid(COSDictionary local,COSName name,float[] area) throws IOException {
        COSDictionary obj=dict(local,"XObject");
        if (obj==null || !(obj.getDictionaryObject(name) instanceof COSStream)) return null;
        COSStream child=(COSStream)obj.getDictionaryObject(name);
        if (!"Form".equals(child.getNameAsString("Subtype")) || child.containsKey(key("OC"))
                || hasDefaultCMYK(dict(child,"Resources"))
                || !cmyk(dict(child,"Group"))) return null;
        COSBase matrix=child.getDictionaryObject(COSName.MATRIX);
        if (matrix!=null && (!(matrix instanceof COSArray)
                || !Arrays.equals(((COSArray)matrix).toFloatArray(), new float[]{1,0,0,1,0,0}))) return null;
        float[] b=((COSArray)child.getDictionaryObject(COSName.BBOX)).toFloatArray();
        if (b.length!=4 || !covers(new float[]{b[0],b[1],b[2]-b[0],b[3]-b[1]},area)) return null;
        List<Object> tokens=read(child);
        if (tokens==null) return null;
        InkPaint.State state=new InkPaint.State();
        int start=0,depth=0;
        float[] rectangle=null, ink=null;
        for (int i=0;i<tokens.size();i++) {
            if (!(tokens.get(i) instanceof Operator)) continue;
            String op=((Operator)tokens.get(i)).getName();
            List<Object> args=tokens.subList(start,i);
            start=i+1;
            switch(op) {
                case "q": if (++depth!=1 || ink!=null) return null; break;
                case "Q": if (--depth!=0 || ink==null) return null; break;
                case "TL": case "ri": break;
                case "gs": state.load(dict(child,"Resources"),(COSName)args.get(0)); break;
                case "k": state.color=InkPaint.nums(args,4);break;
                case "re": if (rectangle!=null) return null; rectangle=InkPaint.nums(args,4); break;
                case "f": case "f*":
                    if (ink!=null || rectangle==null || !covers(rectangle,area)
                            || state.over || !state.normal() || state.color==null) return null;
                    ink=state.color; break;
                default:return null;
            }
        }
        return depth==0 ? ink : null;
    }
    private static boolean covers(float[] a,float[] b) {
        for(int i=0;i<2;i++) {
            if (b[i+2]<=0 || Math.min(a[i],a[i]+a[i+2])>b[i]
                    || Math.max(a[i],a[i]+a[i+2])<b[i]+b[i+2]) return false;
        }
        return true;
    }
    static COSName normal(COSDictionary local) {
        return blend(local, BlendMode.NORMAL);
    }
    static COSName blend(COSDictionary local, BlendMode mode) {
        PDExtendedGraphicsState normal=new PDExtendedGraphicsState();
        normal.setBlendMode(mode);
        return new PDResources(local).add(normal);
    }
}
