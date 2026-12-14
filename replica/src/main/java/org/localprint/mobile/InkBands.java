package org.localprint.mobile;

import com.tom_roush.pdfbox.cos.COSNumber;
import java.util.*;
import static org.localprint.mobile.InkPair.*;

/** Plane sweep of two validated simple polygons. Rasterize the symmetric
 * difference as actual geometry instead of clipping two antialiased paths. */
final class InkBands {
    private static final class Edge {
        final double x,y,end,slope;
        final int side;
        Edge(double a,double b,double c,double d,int owner) {
            x=a;y=b;end=d;slope=(c-a)/(d-b);side=owner;
        }
        double at(double h) {return x+(h-y)*slope;}
    }
    private final List<Edge> edges=new ArrayList<>();
    private final TreeSet<Double> heights=new TreeSet<>();
    private final List<Object> left=new ArrayList<>(),right=new ArrayList<>();
    private boolean subtract;
    private static double coord(List<Object> p,int i) {return ((COSNumber)p.get(i)).floatValue();}
    private void collect(Shape s,int owner) {
        List<Object> p=s.path;
        int end=p.size()-1;
        for(int i=0;i<end;i+=3) {
            int j=(i+3)%end;
            double x=coord(p,i),y=coord(p,i+1),u=coord(p,j),v=coord(p,j+1);
            heights.add(y);
            if(y==v) continue;
            Edge current=y<v?new Edge(x,y,u,v,owner):new Edge(u,v,x,y,owner);
            for(Edge e:edges) {
                if(e.side==owner || e.slope==current.slope) continue;
                double lo=Math.max(e.y,current.y),hi=Math.min(e.end,current.end);
                if(lo>=hi) continue;
                double h=lo+(e.at(lo)-current.at(lo))/(current.slope-e.slope);
                if(h>lo && h<hi) heights.add(h);
            }
            edges.add(current);
        }
    }
    private boolean slice(double low,double high) {
        if((float)low==(float)high) return true;
        double mid=(low+high)/2;
        List<Edge> active=new ArrayList<>();
        for(Edge e:edges) if(e.y<=mid && mid<e.end) active.add(e);
        Collections.sort(active,(a,b)->Double.compare(a.at(mid),b.at(mid)));
        int inside=0;
        Edge previous=null;
        for(Edge e:active) {
            // Bit 4 is the effective clip of the occluding object.
            boolean keep=subtract ? (inside&1)!=0 && inside!=7 : inside==1 || inside==2;
            if(keep && previous.at(mid)<e.at(mid)) {
                List<Object> path=inside==2?right:left;
                float a=(float)previous.at(low),b=(float)e.at(low);
                float c=(float)e.at(high),d=(float)previous.at(high);
                if(a!=b || c!=d) {
                    add(path,"m",a,(float)low);add(path,"l",b,(float)low);
                    add(path,"l",c,(float)high);add(path,"l",d,(float)high);add(path,"h");
                }
            }
            inside^=e.side;
            previous=e;
        }
        return inside==0 && left.size()+right.size()<=2048;
    }
    List<Object> visible(Shape a,Shape b,float[] bounds) {
        if(!(bounds[2]>bounds[0] && bounds[3]>bounds[1])) return null;
        Shape window=new Shape();
        add(window.path,"m",bounds[0],bounds[1]);add(window.path,"l",bounds[2],bounds[1]);
        add(window.path,"l",bounds[2],bounds[3]);add(window.path,"l",bounds[0],bounds[3]);
        add(window.path,"h");
        subtract=true;
        collect(window,4);
        return split(a,b)?left:null;
    }
    private boolean split(Shape a,Shape b) {
        collect(a,1);collect(b,2);
        if(heights.size()>128) return false;
        Double last=null;
        for(double h:heights) {
            if(last!=null && !slice(last,h)) return false;
            last=h;
        }
        return true;
    }
    boolean emit(List<Object> out,Shape a,Shape b,float[] mix) {
        if(!split(a,b)) return false;
        add(out,"q");out.addAll(a.path);add(out,"W");add(out,"n");
        add(out,"k",mix);out.addAll(b.path);add(out,"f");add(out,"Q");
        if(!left.isEmpty()) {add(out,"k",a.color);out.addAll(left);add(out,"f");}
        if(!right.isEmpty()) {add(out,"k",b.color);out.addAll(right);add(out,"f");}
        return true;
    }
}
