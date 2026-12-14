package org.localprint.mobile;

import com.tom_roush.pdfbox.cos.*;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import java.util.*;
import static org.localprint.mobile.InkForms.*;

/** A binary DeviceGray image in a CMYK output job uses only the black plate.
 * Re-express samples as an indexed K ramp for RGB renderers. Preserve the image
 * data, its Decode direction and interpolation flags. Exclude mask resources.
 */
final class BlackPlate {
    private boolean enabled;
    private final Set<COSBase> blocked=Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<COSStream> candidates=Collections.newSetFromMap(new IdentityHashMap<>());

    void prepare(PDDocument doc, InkProfiles profiles) {
        COSBase intents=doc.getDocumentCatalog().getCOSObject().getDictionaryObject(key("OutputIntents"));
        if (!(intents instanceof COSArray) || ((COSArray)intents).size()!=1) return;
        COSBase intent=((COSArray)intents).getObject(0);
        if (!(intent instanceof COSDictionary)) return;
        COSDictionary dest=(COSDictionary)intent;
        COSDictionary profile=dict(dest,"DestOutputProfile");
        if (!"GTS_PDFX".equals(dest.getNameAsString("S")) || !(profile instanceof COSStream)
                || profile.getInt("N")!=4) return;
        for(COSObject obj:doc.getDocument().getObjects()) {
            if (!(obj.getObject() instanceof COSDictionary)) continue;
            COSDictionary item=(COSDictionary)obj.getObject();
            for (String k:new String[]{"Mask","SMask"}) {
                COSBase mask=item.getDictionaryObject(key(k));
                if (mask instanceof COSStream) blocked.add(mask);
                if (mask instanceof COSDictionary && !(mask instanceof COSStream))
                    exclude(dict((COSDictionary)mask,"G"));
            }
        }
        enabled=true;
        profiles.setTarget((COSStream)profile);
    }
    boolean allows(COSStream image) {return enabled && !blocked.contains(image);}
    private void exclude(COSDictionary group) {
        Deque<COSDictionary> queue=new ArrayDeque<>();
        if (group!=null && blocked.add(group)) queue.add(group);
        while (!queue.isEmpty()) {
            COSDictionary objects=dict(dict(queue.remove(),"Resources"),"XObject");
            if (objects==null) continue;
            for (COSName name:objects.keySet()) {
                COSDictionary obj=objects.getCOSDictionary(name);
                if (obj!=null && blocked.add(obj)) queue.add(obj);
            }
        }
    }
    void consider(COSStream image,COSDictionary resources) {
        if (!enabled || image.getInt("BitsPerComponent")!=1 ||
                !"DeviceGray".equals(image.getNameAsString("ColorSpace")) ||
                image.getBoolean("ImageMask",false) || image.getBoolean("Interpolate",false) ||
                image.containsKey(key("Mask")) || image.containsKey(key("SMask")) ||
                image.containsKey(key("SMaskInData")) || image.containsKey(key("Alternates"))) return;
        COSDictionary colors=dict(resources,"ColorSpace");
        if (colors!=null && (colors.containsKey(key("DefaultGray")) || colors.containsKey(key("DefaultCMYK")))) {
            blocked.add(image);
            return;
        }
        COSBase decode=image.getDictionaryObject(key("Decode"));
        if (decode!=null) {
            if (!(decode instanceof COSArray) || ((COSArray)decode).size()!=2) return;
            COSArray pair=(COSArray)decode;
            if (!(pair.getObject(0) instanceof COSNumber) || !(pair.getObject(1) instanceof COSNumber)) return;
            float[] v=pair.toFloatArray();
            if (!(v[0]==0 && v[1]==1 || v[0]==1 && v[1]==0)) return;
        }
        if (candidates.size()<1024) candidates.add(image);
    }
    int apply() {
        int count=0;
        for (COSStream image:candidates) {
            if (blocked.contains(image)) continue;
            COSArray space=new COSArray();
            space.add(key("Indexed")); space.add(key("DeviceCMYK")); space.add(COSInteger.ONE);
            space.add(new COSString(new byte[]{0,0,0,-1, 0,0,0,0}));
            image.setItem(COSName.COLORSPACE,space);
            count++;
        }
        return count;
    }
}
