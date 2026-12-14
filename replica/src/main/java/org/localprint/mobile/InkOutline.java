package org.localprint.mobile;

import com.tom_roush.pdfbox.cos.*;
import com.tom_roush.pdfbox.contentstream.operator.Operator;
import java.util.*;
import static org.localprint.mobile.InkPair.*;

/** Recover the outer boundary of a solid closed miter stroke with the same
 * ink as its interior. Fall back for dashes, bevels, or collapsing edges. */
final class InkOutline {
    private static boolean op(Object v,String name) {
        return v instanceof Operator && name.equals(((Operator)v).getName());
    }
    private static float num(List<Object> p,int i) {
        return ((COSNumber)p.get(i)).floatValue();
    }
    private static Shape outline(Shape src) {
        List<Object> pen=src.stroke;
        if(pen.isEmpty() || !Arrays.equals(src.color,src.penColor)) return null;
        Shape plain=new Shape();
        plain.path=src.path;plain.box=src.box;
        if(!InkRing.valid(plain,plain.box)) return null;
        int start=0;
        double width=0,limit=0;
        boolean miter=false,solid=false;
        for(int i=0;i<pen.size();i++) {
            Object item=pen.get(i);
            if(!(item instanceof Operator)) continue;
            if(op(item,"m")) break;
            if(op(item,"d")) {
                if(i-start!=2 || !(pen.get(start) instanceof COSArray) ||
                        ((COSArray)pen.get(start)).size()!=0 || num(pen,start+1)!=0) return null;
                solid=true;
            } else {
                if(i-start!=1) return null;
                float v=num(pen,start);
                if(op(item,"w")) width=v;
                else if(op(item,"M")) limit=v;
                else if(op(item,"j")) miter=v==0;
                else if(!op(item,"J")) return null;
            }
            start=i+1;
        }
        if(!miter || !solid || !(width>0 && limit>=1)) return null;
        int n=plain.path.size()/3;
        int last=start+3*n;
        if(last>pen.size() || !plain.path.subList(0,n*3).equals(pen.subList(start,last))) return null;
        if(pen.size()==last+5 && op(pen.get(last+2),"l") && num(pen,last)==num(pen,start)
                && num(pen,last+1)==num(pen,start+1)) last+=3;
        if(last+2!=pen.size() || !op(pen.get(last),"h") || !op(pen.get(last+1),"S")) return null;
        double[] x=new double[n],y=new double[n],nx=new double[n],ny=new double[n];
        double area=0;
        for(int i=0;i<n;i++) {
            x[i]=num(plain.path,3*i);y[i]=num(plain.path,3*i+1);
        }
        for(int i=0;i<n;i++) {
            int j=(i+1)%n;
            double dx=x[j]-x[i],dy=y[j]-y[i],len=Math.hypot(dx,dy);
            if(!(len>width)) return null;
            nx[i]=dy/len;ny[i]=-dx/len;
            area+=x[i]*y[j]-x[j]*y[i];
        }
        if(area==0) return null;
        Shape expanded=new Shape();
        expanded.box=src.box;
        for(int i=0;i<n;i++) {
            int j=(i+n-1)%n;
            double scale=1+nx[i]*nx[j]+ny[i]*ny[j];
            if(!(scale>0 && 2/scale<=limit*limit)) return null;
            double r=Math.copySign(.5*width/scale,area);
            float u=(float)(x[i]+r*(nx[i]+nx[j])),v=(float)(y[i]+r*(ny[i]+ny[j]));
            add(expanded.path,i==0?"m":"l",u,v);
        }
        add(expanded.path,"h");
        if(!InkRing.valid(expanded,expanded.box)) return null;
        for(int i=0;i<n;i++) {
            int j=(i+1)%n;
            double dx=num(expanded.path,3*j)-num(expanded.path,3*i);
            double dy=num(expanded.path,3*j+1)-num(expanded.path,3*i+1);
            if(!(dx*(x[j]-x[i])+dy*(y[j]-y[i])>0)) return null;
        }
        return expanded;
    }
    static boolean underneath(List<Object> out,Shape a,Shape b) {
        Shape base=outline(a);
        if(base==null) return false;
        Shape cover=outline(b);
        if(cover==null) return false;
        List<Object> visible=new InkBands().visible(base,cover,b.box);
        if(visible==null) return false;
        if(!visible.isEmpty()) {
            base.path=visible;
            draw(out,base,a.color,null);
        }
        return true;
    }
}
