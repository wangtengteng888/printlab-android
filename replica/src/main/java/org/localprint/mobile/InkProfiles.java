package org.localprint.mobile;

import com.tom_roush.pdfbox.cos.*;
import java.io.*;
import java.util.IdentityHashMap;
import java.util.Map;
import static org.localprint.mobile.InkForms.*;

/** Convert PDF/X solid fills and explicit-intent indexed palettes, never full image rasters. */
final class InkProfiles {
    private final Map<COSStream,IccLut> loaded=new IdentityHashMap<>();
    private int bytesLeft=12<<20, colorsLeft=4096;
    private COSStream target;
    private int images;
    void setTarget(COSStream profile) {target=profile;}
    int images() {return images;}
    private byte[] read(COSStream input,int limit) throws IOException {
        COSBase filter=input.getDictionaryObject(COSName.FILTER);
        if (input.containsKey(key("F")) || input.containsKey(COSName.DECODE_PARMS)
                || (filter!=null && !COSName.FLATE_DECODE.equals(filter)) || bytesLeft<=0) return null;
        try (InputStream in=input.createInputStream()) {
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            byte[] b=new byte[Math.min(8192,limit+1)];
            for(int n;(n=in.read(b))!=-1;) {
                bytesLeft-=n;
                if (bytesLeft<0 || bytes.size()+n>limit) return null;
                bytes.write(b,0,n);
            }
            return bytes.toByteArray();
        }
    }
    private IccLut load(COSStream s) throws IOException {
        if (loaded.containsKey(s)) return loaded.get(s);
        if (loaded.size()>=24) return null;
        loaded.put(s,null);
        byte[] raw=read(s,4<<20);
        if(raw==null) return null;
        IccLut lut=new IccLut(raw);
        if (s.getInt("N")!=(lut.rgb?3:4)) return null;
        loaded.put(s,lut);
        return lut;
    }
    static boolean matches(COSDictionary d,String key,float... expected) {
        COSBase value=d.getDictionaryObject(key(key));
        if (!(value instanceof COSArray)) return false;
        COSArray a=(COSArray)value;
        if (a.size()!=expected.length) return false;
        for (int i=0;i<a.size();i++) {
            if (!(a.getObject(i) instanceof COSNumber)
                    || Math.abs(((COSNumber)a.getObject(i)).floatValue()-expected[i])>.0001f) return false;
        }
        return true;
    }
    private static int intent(String mode) {
        if ("Perceptual".equals(mode)) return 0;
        if ("RelativeColorimetric".equals(mode)) return 1;
        if ("Saturation".equals(mode)) return 2;
        return -1;
    }
    float[] convert(COSBase space, float[] input, String mode) {
        int index=intent(mode);
        if (target==null || index<0 || !(space instanceof COSArray) || input==null || colorsLeft<=0) return null;
        COSArray cs=(COSArray)space;
        if (cs.size()!=2 || !(cs.getObject(1) instanceof COSDictionary)) return null;
        COSDictionary src=(COSDictionary)cs.getObject(1);
        try {
            double[] pcs;
            if (key("Lab").equals(cs.getObject(0)) && input.length==3) {
                if (!matches(src,"WhitePoint",.9642f,1,.8249f)
                        || src.containsKey(key("BlackPoint")) && !matches(src,"BlackPoint",0,0,0)) return null;
                if (input[0]<0 || input[0]>100 || input[1]<-128 || input[1]>127 || input[2]<-128 || input[2]>127)
                    return null;
                if (src.containsKey(key("Range"))) {
                    COSBase r=src.getDictionaryObject(key("Range"));
                    if (!(r instanceof COSArray) || ((COSArray)r).size()!=4) return null;
                    float[] v=((COSArray)r).toFloatArray();
                    if (input[1]<v[0] || input[1]>v[1] || input[2]<v[2] || input[2]>v[3]) return null;
                } else if (Math.abs(input[1])>100 || Math.abs(input[2])>100) return null;
                pcs=IccLut.lab(input[0],input[1],input[2]);
            } else if (key("ICCBased").equals(cs.getObject(0)) && src instanceof COSStream) {
                if (src==target || input.length!=src.getInt("N")) return null;
                if (src.containsKey(key("Range")) && !(input.length==3?matches(src,"Range",0,1,0,1,0,1):
                        matches(src,"Range",0,1,0,1,0,1,0,1))) return null;
                IccLut source=load((COSStream)src);
                if (source==null) return null;
                pcs=source.toLab(input,index);
            } else return null;
            colorsLeft--;
            IccLut output=load(target);
            return output==null ? null : output.fromLab(pcs,index);
        } catch (IOException | IllegalArgumentException unsupported) {return null;}
    }
    void palette(COSStream image) {
        if (target==null || image.getInt("BitsPerComponent")!=8 || image.containsKey(key("Mask"))
                || image.containsKey(key("SMask")) || image.getBoolean("ImageMask",false)
                || image.containsKey(key("SMaskInData")) || image.getBoolean("Interpolate",false)) return;
        String mode=image.getNameAsString("Intent");
        COSBase space=image.getDictionaryObject(COSName.COLORSPACE);
        if (intent(mode)<0 || !(space instanceof COSArray)) return;
        COSArray a=(COSArray)space;
        if (a.size()!=4 || !key("Indexed").equals(a.getObject(0)) || !(a.getObject(1) instanceof COSArray)
                || !(a.getObject(2) instanceof COSInteger)) return;
        COSArray cs=(COSArray)a.getObject(1);
        if (cs.size()!=2 || !key("ICCBased").equals(cs.getObject(0)) || !(cs.getObject(1) instanceof COSStream)) return;
        int n=((COSStream)cs.getObject(1)).getInt("N"), count=a.getInt(2)+1;
        if ((n!=3 && n!=4) || count<1 || count>256 || count>colorsLeft) return;
        COSBase lookup=a.getObject(3);
        try {
            byte[] data=lookup instanceof COSStream?read((COSStream)lookup,n*count):
                    lookup instanceof COSString?((COSString)lookup).getBytes():null;
            if (data==null || data.length!=n*count) return;
            byte[] result=new byte[count*4];
            for(int i=0;i<count;i++) {
                float[] input=new float[n];
                for(int j=0;j<n;j++) input[j]=(data[n*i+j]&255)/255f;
                float[] color=convert(cs,input,mode);
                if (color==null) return;
                for(int j=0;j<4;j++) result[4*i+j]=(byte)Math.round(color[j]*255);
            }
            COSArray replacement=new COSArray();
            replacement.add(key("Indexed")); replacement.add(key("DeviceCMYK"));
            replacement.add(a.getObject(2)); replacement.add(new COSString(result));
            image.setItem(COSName.COLORSPACE,replacement);
            images++;
        } catch(IOException | IllegalArgumentException unsupported) { /* Preserve the original image. */ }
    }
}
