package org.localprint.mobile;

/** Blend opaque process inks. Complement the components before applying additive blend functions. */
final class ProcessBlend {
    private static double hard(double b,double s) {
        return s<=.5 ? 2*b*s : 1-2*(1-b)*(1-s);
    }
    private static double separated(String mode,double b,double s) {
        switch(mode) {
            case "Normal":return s;
            case "Multiply":return b*s;
            case "Screen":return b+s-b*s;
            case "Overlay":return hard(s,b);
            case "Darken":return Math.min(b,s);
            case "Lighten":return Math.max(b,s);
            case "ColorDodge":return b==0?0:s==1?1:Math.min(1,b/(1-s));
            case "ColorBurn":return b==1?1:s==0?0:1-Math.min(1,(1-b)/s);
            case "HardLight":return hard(b,s);
            case "SoftLight":
                if(s<=.5) return b-(1-2*s)*b*(1-b);
                double d=b<=.25?((16*b-12)*b+4)*b:Math.sqrt(b);
                return b+(2*s-1)*(d-b);
            case "Difference":return Math.abs(b-s);
            case "Exclusion":return b+s-2*b*s;
            default:throw new IllegalArgumentException("Unknown blend mode");
        }
    }
    private static double low(double[] v) {return Math.min(v[0],Math.min(v[1],v[2]));}
    private static double high(double[] v) {return Math.max(v[0],Math.max(v[1],v[2]));}
    private static double lum(double[] v) {return .3*v[0]+.59*v[1]+.11*v[2];}
    private static double sat(double[] v) {return high(v)-low(v);}
    private static void saturation(double[] v,double target) {
        double diff=sat(v),min=low(v);
        for(int i=0;i<3;i++) v[i]=diff==0?0:(v[i]-min)*target/diff;
    }
    private static void light(double[] v,double target) {
        double offset=target-lum(v);
        for(int i=0;i<3;i++) v[i]+=offset;
        double min=low(v),max=high(v);
        for(int i=0;i<3;i++) {
            if(min<0) v[i]=target+(v[i]-target)*target/(target-min);
            if(max>1) v[i]=target+(v[i]-target)*(1-target)/(max-target);
        }
    }
    static float[] apply(String mode,float[] back,float[] ink) {
        double[] b=new double[4],s=new double[4];
        for(int j=0;j<4;j++) {
            b[j]=1.0-back[j];s[j]=1.0-ink[j];
            if(!(b[j]>=0 && b[j]<=1 && s[j]>=0 && s[j]<=1)) throw new IllegalArgumentException();
        }
        double[] value;
        switch(mode) {
            case "Hue":value=s.clone();saturation(value,sat(b));light(value,lum(b));value[3]=b[3];break;
            case "Saturation":value=b.clone();saturation(value,sat(s));light(value,lum(b));break;
            case "Color":value=s.clone();light(value,lum(b));value[3]=b[3];break;
            case "Luminosity":value=b.clone();light(value,lum(s));value[3]=s[3];break;
            default:
                value=new double[4];
                for(int j=0;j<4;j++) value[j]=separated(mode,b[j],s[j]);
        }
        float[] result=new float[4];
        for(int j=0;j<4;j++) result[j]=(float)Math.min(1,Math.max(0,1-value[j]));
        return result;
    }
}
