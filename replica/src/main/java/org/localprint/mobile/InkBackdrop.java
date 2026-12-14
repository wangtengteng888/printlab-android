package org.localprint.mobile;

import com.tom_roush.pdfbox.cos.*;
import java.util.*;

/** Record untouched interiors of opaque, axis-aligned process fills. */
final class InkBackdrop {
    private static final class Entry {
        float[] area,color;
        String ctm;
    }
    private final List<Entry> tiles=new ArrayList<>();
    private void forget(float[] box,String ctm) {
        if(box==null) {tiles.clear();return;}
        for(Iterator<Entry> it=tiles.iterator();it.hasNext();) {
            Entry e=it.next();
            float[] b=e.area;
            if(!ctm.equals(e.ctm) || !(b[0]>=box[2] || b[1]>=box[3] || b[2]<=box[0] || b[3]<=box[1])) it.remove();
        }
    }
    void paint(InkPaint.State st,float[] rect,boolean outlined) {
        if (st.color==null || rect==null || !st.normal() || st.over || st.clipId!=null
                || outlined && !(st.width>0)) {tiles.clear();return;}
        float[] b=SpotArea.bounds(rect);
        float margin=outlined?st.width:0;
        forget(new float[]{b[0]-margin,b[1]-margin,b[2]+margin,b[3]+margin},st.transform);
        if(tiles.size()>=48) tiles.clear();
        Entry tile=new Entry();
        tile.area=new float[]{b[0]+margin,b[1]+margin,b[2]-margin,b[3]-margin};
        tile.color=st.color;tile.ctm=st.transform;
        tiles.add(tile);
    }
    void clear(){tiles.clear();}
    float[] take(InkPaint.State st,COSStream form) {
        float[] box=form==null?null:InkPair.box(form),color=null;
        if(box!=null) for(Entry e:tiles) {
            float[] b=e.area;
            if(e.ctm.equals(st.transform) && box[0]>=b[0] && box[1]>=b[1]
                    && box[2]<=b[2] && box[3]<=b[3]) color=e.color;
        }
        forget(box,st.transform);
        return color;
    }
}
