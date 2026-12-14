package org.localprint.mobile;

import java.awt.BasicStroke;
import java.awt.geom.*;
import java.util.*;
import com.tom_roush.pdfbox.contentstream.operator.Operator;
import com.tom_roush.pdfbox.cos.*;

public class StrokeTest {
    static Area pen(InkPair.Shape p,float width,boolean dashed) {
        p.color=p.penColor=new float[]{1,0,0,0};
        InkPair.add(p.stroke,"w",width);
        InkPair.add(p.stroke,"M",4);
        InkPair.add(p.stroke,"j",0);
        InkPair.add(p.stroke,"J",0);
        COSArray dash=new COSArray();
        if(dashed) dash.add(new COSFloat(2));
        p.stroke.add(dash);InkPair.add(p.stroke,"d",0);
        p.stroke.addAll(p.path);
        InkPair.add(p.stroke,"S");
        Area area=BandTest.path(p.path);
        BasicStroke stroke=new BasicStroke(width,BasicStroke.CAP_BUTT,BasicStroke.JOIN_MITER,4);
        area.add(new Area(stroke.createStrokedShape(BandTest.original(p.path))));
        return area;
    }
    static Area fromDraw(List<Object> out) {
        if(out.isEmpty()) return new Area();
        int start=-1;
        for(int i=0;i<out.size();i++) if(out.get(i) instanceof Operator) {
            String op=((Operator)out.get(i)).getName();
            if(op.equals("k")) start=i+1;
            if(op.equals("f") && start>0) return BandTest.path(out.subList(start,i));
        }
        throw new AssertionError("bad output");
    }
    static void corner(InkPair.Shape a,Area expected,Area actual,Area cover) {
        double x=-55.25142553200129,y=63.81253175857114;
        double[] px=new double[3],py=new double[3];
        for(int i=0;i<3;i++){
            px[i]=((COSNumber)a.path.get(6+3*i)).floatValue();
            py[i]=((COSNumber)a.path.get(7+3*i)).floatValue();
        }
        double w=((COSNumber)a.stroke.get(0)).floatValue(),dx=x-px[1],dy=y-py[1];
        double u=px[1]-px[0],v=py[1]-py[0],s=px[2]-px[1],t=py[2]-py[1];
        double n=Math.hypot(u,v),m=Math.hypot(s,t);
        double miter=Math.sqrt(2/(1+(u*s+v*t)/n/m));
        double d1=(u*dy-v*dx)/n,d2=(s*dy-t*dx)/m;
        // Convex left turn. The probe is beyond the ends of both center
        // segments but inside both outward offset half-planes and miter limit.
        if(!(u*t-v*s>0 && dx*u+dy*v>0 && dx*s+dy*t<0 && miter<4 &&
            d1>-w/2 && d2>-w/2 && !cover.contains(x,y)))throw new AssertionError("corner geometry");
        Area fill=BandTest.path(a.path);
        boolean fromFill=new BasicStroke((float)w,BasicStroke.CAP_BUTT,BasicStroke.JOIN_MITER,4)
                .createStrokedShape(fill).contains(x,y);
        System.err.println("corner "+miter+" "+d1+" "+d2+" fill-first: "+fromFill+
            " direct: "+expected.contains(x,y)+" actual: "+actual.contains(x,y));
        if(!expected.contains(x,y)||!actual.contains(x,y)) throw new AssertionError("miter probe");
    }
    public static void main(String[] args) {
        Random rand=new Random(5217);
        int count=0,refused=0,guarded=0,points=0;
        for(int i=0;i<1000;i++) {
            InkPair.Shape a=BandTest.ring(3+rand.nextInt(8),rand.nextDouble(),0,0);
            InkPair.Shape b=BandTest.ring(3+rand.nextInt(8),rand.nextDouble(),rand.nextInt(60)-30,rand.nextInt(60)-30);
            Area correct=pen(a,.25f+rand.nextFloat()*5,i%10==0);
            Area cover=pen(b,.25f+rand.nextFloat()*5,false);
            if(i%10==1)b.penColor=new float[]{0,0,0,1};
            List<Object> out=new ArrayList<>();
            boolean applied=InkOutline.underneath(out,a,b);
            if(i%10<=1) {
                if(applied || !out.isEmpty()) throw new AssertionError("dash/pen guard");
                guarded++; continue;
            }
            if(!applied) {refused++; continue;}
            correct.subtract(cover);
            Area actual=fromDraw(out); if(i==103) corner(a,correct,actual,cover);
            for(int j=0;j<500;j++) {
                double x=rand.nextDouble()*210-105,y=rand.nextDouble()*210-105;
                if(correct.contains(x,y)!=actual.contains(x,y)) {
                    System.err.println("case "+i+" at "+x+" "+y+" expected "+correct.contains(x,y));
                    System.err.println(a.stroke);
                    System.err.println(b.stroke);
                    System.err.println("near .0001 "+(correct.intersects(x-.0001,y-.0001,.0002,.0002) && !correct.contains(x-.0001,y-.0001,.0002,.0002)));
                    throw new AssertionError("geometry");
                }
                points++;
            }
            count++;
        }
        if(count<300 || guarded!=200)throw new AssertionError("too few "+count);
        System.out.printf(Locale.ROOT,"{\"checked\":%d,\"points\":%d,\"guarded\":%d,\"fallback\":%d,\"mismatch\":0}%n",
            count,points,guarded,refused);
    }
}
