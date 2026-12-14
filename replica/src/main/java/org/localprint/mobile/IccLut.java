package org.localprint.mobile;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Bounded ICC v2 transforms for a PDF's embedded profiles. PCS uses legacy Lab16 scaling. */
final class IccLut {
    private final byte[] data;
    private final Map<String,Integer> tags = new HashMap<>();
    private final Map<Integer,Integer> sizes = new HashMap<>();
    final boolean rgb;
    private static void require(boolean ok) { if(!ok) throw new IllegalArgumentException("Unsupported ICC"); }
    private int u8(int i) {return data[i]&255;}
    private int u16(int i) {return u8(i)*256+u8(i+1);}
    private int i32(int i) {return (u16(i)<<16)|u16(i+2);}
    private String str(int i) {return new String(data,i,4,StandardCharsets.US_ASCII);}
    private static double unit(double x) {return Math.max(0,Math.min(1,x));}

    IccLut(byte[] bytes) {
        data=bytes;
        require(data.length>=132 && data.length<=4194304 && i32(0)==data.length
                && u8(8)==2 && str(36).equals("acsp"));
        rgb=str(16).equals("RGB ");
        require(rgb ? str(20).equals("XYZ ") && str(12).equals("mntr") :
                str(16).equals("CMYK") && str(20).equals("Lab ") && str(12).equals("prtr"));
        int n=i32(128);
        require(n>0 && n<=512 && 132+12*n<=data.length);
        for(int j=0;j<n;j++) {
            int t=132+12*j, p=i32(t+4), len=i32(t+8);
            require(p>=132+12*n && len>=8 && p<=data.length-len);
            require(tags.put(str(t),p)==null);
            Integer old=sizes.put(p,len);
            require(old==null || old==len);
        }
    }
    private int tag(String name,String type,int minimum) {
        Integer p=tags.get(name);
        require(p!=null && sizes.get(p)>=minimum && str(p).equals(type));
        return p;
    }
    static double[] lab(double l,double a,double b) {
        return new double[]{unit(l/100)*65280/65535,unit((a+128)/255)*65280/65535,
                            unit((b+128)/255)*65280/65535};
    }
    private static double f(double t) {
        return t>216.0/24389 ? Math.cbrt(t) : (24389.0/27*t+16)/116;
    }
    double[] toLab(float[] input,int intent) {
        require(input.length==(rgb?3:4));
        for(float v:input) require(v>=0 && v<=1);
        if(!rgb) return table("A2B",intent,new double[]{input[0],input[1],input[2],input[3]},3);
        require(!tags.containsKey("A2B0") && !tags.containsKey("A2B1") && !tags.containsKey("A2B2"));
        double[] xyz=new double[3];
        for(int i=0;i<3;i++) {
            char c="rgb".charAt(i);
            int m=tag(c+"XYZ","XYZ ",20), t=tag(c+"TRC","curv",12);
            int n=i32(t+8);
            require(n>=0 && n<=65536 && 12+2*n<=sizes.get(t));
            double y=n==0?input[i]:n==1?Math.pow(input[i],u16(t+12)/256.0):curve(t+12,n,input[i]);
            for(int j=0;j<3;j++) xyz[j]+=i32(m+8+4*j)/65536.0*y;
        }
        double x=f(xyz[0]/0.9642),y=f(xyz[1]),z=f(xyz[2]/0.8249);
        return lab(116*y-16,500*(x-y),200*(y-z));
    }
    float[] fromLab(double[] pcs,int intent) {
        require(!rgb && pcs.length==3);
        double[] r=table("B2A",intent,pcs,4);
        return new float[]{(float)r[0],(float)r[1],(float)r[2],(float)r[3]};
    }
    private double curve(int p,int n,double x) {
        double s=unit(x)*(n-1);
        int j=Math.min(n-2,(int)s);
        double frac=s-j;
        return ((1-frac)*u16(p+2*j)+frac*u16(p+2*j+2))/65535;
    }
    private double[] table(String dir,int intent,double[] in,int out) {
        require(intent>=0 && intent<=2);
        int p=tag(dir+intent,"mft2",52), n=in.length,g=u8(p+10);
        int a=u16(p+48),b=u16(p+50);
        require(u8(p+8)==n && u8(p+9)==out && g>=2 && g<=65 && a>=2 && b>=2);
        for(int k=0;k<9;k++) require(i32(p+12+4*k)==(k%4==0?65536:0));
        int nodes=g*g*g*(n==4?g:1);
        require(52+2*(n*a+nodes*out+b*out)<=sizes.get(p));
        int clut=p+52+2*n*a,curves=clut+2*out*nodes;
        int[] stride=new int[n];
        double[] frac=new double[n];
        int base=clut,step=2*out;
        for(int j=n-1;j>=0;j--) {
            double s=curve(p+52+2*a*j,a,in[j])*(g-1);
            int cell=Math.min(g-2,(int)s);
            base+=cell*step;
            frac[j]=s-cell;
            stride[j]=step;
            step*=g;
        }
        double[] result=new double[out];
        // Lab input uses trilinear interpolation. CMYK blends two tetrahedral slices.
        if (n==3) {
            for(int corner=0;corner<8;corner++) {
                int pos=base;
                double w=1;
                for(int axis=0;axis<3;axis++) {
                    boolean high=(corner & (1<<axis))!=0;
                    if (high) pos+=stride[axis];
                    w*=high?frac[axis]:1-frac[axis];
                }
                for(int k=0;k<out;k++) result[k]+=w*u16(pos+2*k)/65535.0;
            }
        } else tetra(base, stride, frac, result);
        for(int k=0;k<out;k++) result[k]=curve(curves+2*b*k,b,result[k]);
        return result;
    }
    private void tetra(int base, int[] stride, double[] frac, double[] result) {
        int[] order={1,2,3};
        for(int j=0;j<2;j++) for(int k=j+1;k<3;k++) if(frac[order[k]]>frac[order[j]]) {
            int tmp=order[j];order[j]=order[k];order[k]=tmp;
        }
        for(int slice=0;slice<2;slice++) {
            int pos=base+slice*stride[0];
            double factor=slice==0?1-frac[0]:frac[0];
            double prev=1;
            for(int j=0;j<=3;j++) {
                double next=j==3?0:frac[order[j]];
                for(int k=0;k<result.length;k++) result[k]+=factor*(prev-next)*u16(pos+2*k)/65535.0;
                if(j<3) pos+=stride[order[j]];
                prev=next;
            }
        }
    }
}
