package org.localprint.mobile;

import com.tom_roush.pdfbox.cos.*;
import java.util.List;
import static org.localprint.mobile.InkForms.*;

/** A conservative witness for process text over an opaque spot rectangle in form coordinates. */
final class SpotArea {
    private float[] box, matrix;
    private boolean known=true;
    static float[] bounds(float[] a) {
        if(a==null) return null;
        return new float[]{Math.min(a[0],a[0]+a[2]), Math.min(a[1],a[1]+a[3]),
                Math.max(a[0],a[0]+a[2]),Math.max(a[1],a[1]+a[3])};
    }
    private static boolean contains(float[] b,float[] r) {
        return b!=null && r!=null && r[0]>=b[0] && r[1]>=b[1] && r[2]<=b[2] && r[3]<=b[3]
                && r[2]>r[0] && r[3]>r[1];
    }
    void set(InkPaint.State s,float[] r,boolean spot) {
        box=null;
        if (!spot || !s.transform.isEmpty() || r==null || !s.normal() || s.over) return;
        float[] area=bounds(r);
        if (s.clipId==null || contains(bounds(s.clip),area)) box=area;
    }
    void before(String op,List<Object> args,InkPaint.State s) {
        switch(op) {
            case "BT":case "ET":case "TD":case "Td":case "T*":matrix=null;break;
            case "Tm":matrix=InkPaint.nums(args,6);break;
            case "Tz":case "Ts":case "Tc":case "Tw":known=false;break;
            case "Tf":s.font=(COSName)args.get(0);s.size=((COSNumber)args.get(1)).floatValue();break;
            case "Do":case "sh":
                float[] clip=s.outerBound;
                if (box!=null && clip!=null && (clip[2]<box[0] || clip[3]<box[1]
                        || clip[0]>box[2] || clip[1]>box[3])) break;
                box=null;break;
            case "S":case "s":case "B":case "B*":case "b":case "b*":
            case "'":case "\"":case "BDC":case "BMC":box=null;break;
        }
    }
    boolean processText(COSDictionary local,InkPaint.State s,String op,List<Object> args) {
        float[] area=box,m=matrix;
        box=null;matrix=null;
        if (!known || area==null || m==null || s.font==null || !s.textFill || !s.mode || !s.over
                || !s.normal() || s.color==null || !s.transform.isEmpty() || !op.equals("Tj")
                || m[1]!=0 || m[2]!=0 || m[0]<=0 || m[3]<=0 || s.size<=0 || args.size()!=1
                || !(args.get(0) instanceof COSString) || ((COSString)args.get(0)).getBytes().length!=2) return false;
        COSDictionary fonts=dict(local,"Font");
        COSDictionary font=fonts==null?null:fonts.getCOSDictionary(s.font);
        if (font==null || !"Identity-H".equals(font.getNameAsString("Encoding"))) return false;
        COSBase desc=font.getDictionaryObject(key("DescendantFonts"));
        if (!(desc instanceof COSArray) || ((COSArray)desc).size()!=1) return false;
        COSBase base=((COSArray)desc).getObject(0);
        if (!(base instanceof COSDictionary)) return false;
        COSDictionary fd=dict((COSDictionary)base,"FontDescriptor");
        if (fd==null || (!fd.containsKey(key("FontFile3")) && !fd.containsKey(key("FontFile2")))) return false;
        COSBase bb=fd.getDictionaryObject(key("FontBBox"));
        if (!(bb instanceof COSArray) || ((COSArray)bb).size()!=4) return false;
        float[] r=((COSArray)bb).toFloatArray();
        for(int i=0;i<4;i++) r[i]=m[4+i%2]+r[i]*s.size*m[3*(i%2)]/1000;
        return contains(area,r);
    }
}
