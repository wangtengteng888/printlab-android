package org.localprint.mobile;

import com.tom_roush.pdfbox.contentstream.operator.Operator;
import com.tom_roush.pdfbox.cos.COSNumber;
import java.util.*;
import static org.localprint.mobile.InkPair.*;

/** Partition simple polygons before rasterization so the antialiaser does not
 * repeatedly expose lower layers through the same partially covered pixel. */
final class InkRing {
    private static double side(float[] a,float[] b,float[] c) {
        return ((double)b[0]-a[0])*(c[1]-a[1])-((double)b[1]-a[1])*(c[0]-a[0]);
    }
    static boolean valid(Shape shape,float[] group) {
        if(!shape.stroke.isEmpty()) return false;
        List<Object> path=shape.path;
        int n=path.size()/3;
        if(n<3 || n>64 || path.size()!=3*n+1 || !(path.get(3*n) instanceof Operator)
                || !"h".equals(((Operator)path.get(3*n)).getName())) return false;
        float[][] v=new float[n][2];
        for(int i=0;i<n;i++) {
            Object op=path.get(3*i+2);
            if(!(op instanceof Operator) || !(i==0?"m":"l").equals(((Operator)op).getName())) return false;
            for(int j=0;j<2;j++) {
                float x=((COSNumber)path.get(3*i+j)).floatValue();
                // The enclosing group already clips outside its own box.
                if(!(x>=shape.box[j] || group[j]>=shape.box[j]) ||
                        !(x<=shape.box[j+2] || group[j+2]<=shape.box[j+2])) return false;
                v[i][j]=x;
            }
        }
        // Only simple rings have equivalent non-zero and even-odd interiors.
        for(int i=0;i<n;i++) {
            float[] a=v[i],b=v[(i+1)%n];
            if(side(a,b,v[(i+2)%n])==0) return false;
            for(int j=i+2;j<n;j++) {
                if(i==0 && j==n-1) continue;
                float[] c=v[j],d=v[(j+1)%n];
                if(side(a,b,c)*side(a,b,d)<=0 && side(c,d,a)*side(c,d,b)<=0) return false;
            }
        }
        return true;
    }
    static boolean partition(List<Object> out,float[] box,Shape a,Shape b,float[] mix,boolean solid) {
        if(!valid(a,box) || !valid(b,box)) return false;
        if(solid && new InkBands().emit(out,a,b,mix)) return true;
        add(out,"q");out.addAll(a.path);add(out,"W");add(out,"n");
        add(out,"k",mix);out.addAll(b.path);add(out,"f");add(out,"Q");
        // A XOR B covers only the unblended areas of the two shapes.
        for(Shape layer:new Shape[]{a,b}) {
            add(out,"q");out.addAll(layer.path);add(out,"W");add(out,"n");
            add(out,"k",layer.color);out.addAll(a.path);out.addAll(b.path);
            add(out,"f*");add(out,"Q");
        }
        return true;
    }
}
