package org.localprint.mobile;

import java.awt.geom.*;
import java.util.*;
import com.tom_roush.pdfbox.contentstream.operator.Operator;
import com.tom_roush.pdfbox.cos.COSNumber;

public class BandTest {
    static Random random=new Random(340714L);
    static InkPair.Shape ring(int n,double rotate,double dx,double dy) {
        InkPair.Shape p=new InkPair.Shape();
        p.box=new float[]{-500,-500,500,500};
        for(int i=0;i<n;i++) {
            double angle=rotate+i*2*Math.PI/n;
            double radius=12+random.nextInt(87);
            InkPair.add(p.path,i==0?"m":"l",(float)(dx+radius*Math.cos(angle)),(float)(dy+radius*Math.sin(angle)));
        }
        InkPair.add(p.path,"h");
        if(!InkRing.valid(p,p.box)) throw new AssertionError("invalid");
        return p;
    }
    static Area path(List<Object> p) { return new Area(original(p)); }
    static Path2D.Double original(List<Object> p) {
        Path2D.Double result=new Path2D.Double();
        for(int i=0;i<p.size();i++) {
            Object t=p.get(i);
            if(!(t instanceof Operator)) continue;
            String op=((Operator)t).getName();
            if(op.equals("h")) {result.closePath();continue;}
            double x=((COSNumber)p.get(i-2)).floatValue();
            double y=((COSNumber)p.get(i-1)).floatValue();
            if(op.equals("m")) result.moveTo(x,y);
            else if(op.equals("l")) result.lineTo(x,y);
            else throw new AssertionError(op);
        }
        return result;
    }
    public static void main(String[] args) {
        int cases=0,points=0,bounded=0;
        for(int i=0;i<1200;i++){
            InkPair.Shape a=ring(3+random.nextInt(12),random.nextDouble(),0,0);
            InkPair.Shape b=i%5==0?a:ring(3+random.nextInt(12),random.nextDouble(),random.nextInt(100)-50,random.nextInt(100)-50);
            float[] clip=i%3==0?new float[]{-150,-150,150,150}:new float[]{-72,-60,random.nextInt(86),random.nextInt(96)};
            List<Object> visible=new InkBands().visible(a,b,clip);
            if(visible==null) {bounded++;continue;}
            Area mask=path(b.path);
            mask.intersect(new Area(new Rectangle2D.Double(clip[0],clip[1],clip[2]-clip[0],clip[3]-clip[1])));
            Area reference=path(a.path);
            reference.subtract(mask);
            Area actual=path(visible);
            for(int j=0;j<500;j++) {
                double x=random.nextDouble()*200-100,y=random.nextDouble()*200-100;
                boolean expected=reference.contains(x,y);
                if(expected!=actual.contains(x,y))
                    throw new AssertionError("case "+i+" point "+x+" "+y+" expected "+expected);
                points++;
            }
            cases++;
        }
        System.out.printf(Locale.ROOT,"{\"checked\":%d,\"points\":%d,\"bounded\":%d,\"mismatch\":0}%n",cases,points,bounded);
        if(cases<1100) throw new AssertionError("coverage");
    }
}
