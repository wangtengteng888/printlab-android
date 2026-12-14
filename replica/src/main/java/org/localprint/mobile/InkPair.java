package org.localprint.mobile;

import com.tom_roush.pdfbox.contentstream.operator.Operator;
import com.tom_roush.pdfbox.cos.*;
import java.io.IOException;
import java.util.*;
import static org.localprint.mobile.InkForms.*;
import static org.localprint.mobile.InkPaint.nums;

/** Restricted decomposition of two opaque vector objects in a CMYK transparency group. */
final class InkPair {
    static final class Shape {
        float[] color,box,penColor;
        List<Object> path=new ArrayList<>(), stroke=new ArrayList<>();
    }
    static COSStream form(COSDictionary local,COSName name) {
        return form(local,name,false);
    }
    static COSStream form(COSDictionary local,COSName name,boolean parentCMYK) {
        COSDictionary xs=dict(local,"XObject");
        COSBase item=xs==null?null:xs.getDictionaryObject(name);
        if (!(item instanceof COSStream)) return null;
        COSStream s=(COSStream)item;
        if (!"Form".equals(s.getNameAsString("Subtype")) || s.containsKey(key("OC"))
                || s.containsKey(key("Ref"))) return null;
        COSDictionary grp=dict(s,"Group");
        if (grp==null || !"Transparency".equals(grp.getNameAsString("S"))
                || !"DeviceCMYK".equals(grp.getNameAsString("CS")) &&
                !(parentCMYK && !grp.containsKey(key("CS")) && !grp.getBoolean("I",false)
                        && !grp.getBoolean("K",false))) return null;
        COSDictionary colors=dict(dict(s,"Resources"),"ColorSpace");
        if (colors!=null && colors.containsKey(key("DefaultCMYK"))) return null;
        COSBase m=s.getDictionaryObject(COSName.MATRIX);
        if (m!=null && (!(m instanceof COSArray)
                || !Arrays.equals(((COSArray)m).toFloatArray(),new float[]{1,0,0,1,0,0}))) return null;
        return s;
    }
    static float[] box(COSStream s) {
        COSBase b=s.getDictionaryObject(COSName.BBOX);
        if (!(b instanceof COSArray) || ((COSArray)b).size()!=4) return null;
        float[] v=((COSArray)b).toFloatArray();
        return new float[]{Math.min(v[0],v[2]),Math.min(v[1],v[3]),Math.max(v[0],v[2]),Math.max(v[1],v[3])};
    }
    static void add(List<Object> out,String op,float... nums) {
        for(float f:nums) out.add(new COSFloat(f));
        out.add(Operator.getOperator(op));
    }
    private static void clip(List<Object> out,float[] b) {
        add(out,"re",b[0],b[1],b[2]-b[0],b[3]-b[1]);add(out,"W");add(out,"n");
    }
    private static boolean safe(COSDictionary gs) {
        return safe(gs,1);
    }
    private static boolean safe(COSDictionary gs,int alpha) {
        return gs!=null && (!gs.containsKey(key("BM")) || gs.getDictionaryObject(key("BM")) instanceof COSName)
                && gs.getFloat("ca",1)==alpha && gs.getFloat("CA",1)==alpha &&
                !gs.getBoolean("op",false) && !gs.getBoolean("OP",false) &&
                (!gs.containsKey(key("SMask")) || "None".equals(gs.getNameAsString("SMask"))) &&
                !gs.containsKey(key("TR")) && !gs.containsKey(key("TR2"));
    }
    static Shape shape(InkForms engine,COSStream s,String intent) throws IOException {
        if (s==null || dict(s,"Group").getBoolean("K",false)) return null;
        List<Object> ts=engine.read(s);
        if(ts==null || ts.size()>512) return null;
        Shape leaf=new Shape(); leaf.box=box(s);
        if(leaf.box==null) return null;
        COSDictionary res=dict(s,"Resources");
        COSBase space=null;
        float[] channels=null;
        int start=0,depth=0,colorDepth=-1,translated=-1;
        float dx=0,dy=0;
        boolean fill=false,stroke=false,pen=false,width=false;
        int zeroDepth=-1;
        List<Object> path=leaf.path;
        for(int i=0;i<ts.size();i++) {
            if(!(ts.get(i) instanceof Operator)) continue;
            String op=((Operator)ts.get(i)).getName();
            List<Object> a=ts.subList(start,i);start=i+1;
            switch(op) {
                case "Tc":case "Tw":case "Tr":case "Tf":
                    if(!fill) return null;
                    break;
                case "TL":break;
                case "q":if(zeroDepth>=0) return null;depth++;break;
                case "Q":
                    if(depth==zeroDepth) zeroDepth=-1;
                    if (!fill && (depth==colorDepth || space!=null)) return null;
                    if(depth==translated) {dx=dy=0;translated=-1;}
                    if(--depth<0) return null;
                    break;
                case "gs":
                    COSDictionary gs=dict(res,"ExtGState").getCOSDictionary((COSName)a.get(0));
                    if(zeroDepth>=0) return null;
                    if(fill && !pen && depth>0 && safe(gs,0) && !gs.getBoolean("AIS",false)
                            && "Normal".equals(gs.getNameAsString("BM","Normal"))) {
                        zeroDepth=depth;break;
                    }
                    if(!safe(gs) || !"Normal".equals(gs.getNameAsString("BM","Normal"))) return null;
                    intent=gs.getNameAsString("RI",intent);
                    break;
                case "Do":
                    if(zeroDepth!=depth || a.size()!=1 || form(res,(COSName)a.get(0))==null) return null;
                    break;
                case "cm":
                    if(zeroDepth>=0) return null;
                    float[] m=nums(a,6);
                    if(translated>=0 || m[0]!=1 || m[1]!=0 || m[2]!=0 || m[3]!=1) return null;
                    dx=m[4];dy=m[5];translated=depth;break;
                case "ri":intent=((COSName)a.get(0)).getName();break;
                case "cs":
                    if(fill) break;
                    if(leaf.color!=null || dict(res,"ColorSpace")==null) return null;
                    space=dict(res,"ColorSpace").getDictionaryObject((COSName)a.get(0));
                    channels=null;break;
                case "sc":case "scn":
                    if(fill) break;
                    if(space==null || leaf.color!=null || a.size()>4 || a.isEmpty()
                            || !(a.get(a.size()-1) instanceof COSNumber)) return null;
                    channels=nums(a,a.size());break;
                case "k":
                    if(leaf.color!=null) return null;
                    leaf.color=nums(a,4);colorDepth=depth;
                    for(float f:leaf.color) if(!(f>=0 && f<=1)) return null;
                    break;
                case "K":
                    if(!fill || pen || zeroDepth>=0) return null;
                    leaf.penColor=nums(a,4);
                    for(float f:leaf.penColor) if(!(f>=0 && f<=1)) return null;
                    pen=true;break;
                case "w":case "M":case "j":case "J":case "d":
                    if(!fill || stroke) return null;
                    if("w".equals(op)) width=true;
                    path.addAll(a);path.add(ts.get(i));break;
                case "re":case "m":case "l":
                    if(stroke) return null;
                    float[] v=nums(a,"re".equals(op)?4:2);
                    v[0]+=dx;v[1]+=dy;add(path,op,v);break;
                case "h":if(stroke) return null;add(path,op);break;
                case "f":
                    if(leaf.color==null && channels!=null)
                        leaf.color=engine.profiles.convert(space,channels,intent);
                    if(fill || leaf.color==null || depth<colorDepth || path.isEmpty()) return null;
                    fill=true;path=leaf.stroke;break;
                case "S":
                    if(!fill || !pen || !width || stroke) return null;
                    stroke=true;add(path,"S");break;
                default:return null;
            }
        }
        return depth==0 && fill && (stroke || leaf.stroke.isEmpty()) && start==ts.size()?leaf:null;
    }
    static void draw(List<Object> out,Shape leaf,float[] color,float[] pen) {
        add(out,"q");clip(out,leaf.box);
        add(out,"k",color);out.addAll(leaf.path);add(out,"f");
        if(!leaf.stroke.isEmpty()) {add(out,"K",pen);out.addAll(leaf.stroke);}
        add(out,"Q");
    }
    static boolean emit(InkForms engine,COSStream group,float[] background,List<Object> out,String intent,
                        InkOverlap overlap) throws IOException {
        COSDictionary g=dict(group,"Group"),res=dict(group,"Resources");
        boolean isolated=g.getBoolean("I",false), knock=g.getBoolean("K",false);
        if (isolated==knock || knock && background==null || box(group)==null) return false;
        List<Object> ts=engine.read(group);
        if(ts==null || ts.size()>128) return false;
        Shape[] layers=new Shape[2];
        int count=0,start=0;
        boolean erase=false;
        String mode="Normal",top=null;
        Deque<String> stack=new ArrayDeque<>();
        for(int i=0;i<ts.size();i++) {
            if(!(ts.get(i) instanceof Operator)) continue;
            String op=((Operator)ts.get(i)).getName();
            List<Object> a=ts.subList(start,i);start=i+1;
            switch(op) {
                case "TL":case "Tc":case "Tw":case "Tr":case "Tf":break;
                case "q":stack.push(mode);break;
                case "Q":if(erase && count<2) return false;mode=stack.pop();break;
                case "gs":
                    COSDictionary gs=dict(res,"ExtGState").getCOSDictionary((COSName)a.get(0));
                    if(erase || gs==null || gs.getBoolean("AIS",false) || gs.containsKey(key("RI"))) return false;
                    if(!safe(gs)) {
                        if(!knock || count!=1 || !safe(gs,0)) return false;
                        erase=true;
                    }
                    mode=gs.getNameAsString("BM",mode);break;
                case "Do":
                    if(count>=2 || count==0 && knock && !"Normal".equals(mode)) return false;
                    if(count==1) top=mode;
                    layers[count]=shape(engine,form(res,(COSName)a.get(0)),intent);
                    if(layers[count++]==null) return false;
                    break;
                default:return false;
            }
        }
        if(count!=2 || !stack.isEmpty() || start!=ts.size()) return false;
        Shape a=layers[0],b=layers[1];
        if("Normal".equals(top)!=erase || isolated && !a.stroke.isEmpty()) return false;
        float[] base=knock?background:a.color;
        float[] mixed=erase?base:ProcessBlend.apply(top,base,b.color);
        float[] pen=erase?base:b.penColor==null?null:ProcessBlend.apply(top,base,b.penColor);
        boolean trimmed=isolated && b.stroke.isEmpty() && overlap.trim(out,a,box(group));
        add(out,"q");clip(out,box(group));
        if(isolated && InkRing.partition(out,box(group),a,b,mixed,background!=null || trimmed)) {
            add(out,"Q");return true;
        }
        if(!knock || !InkOutline.underneath(out,a,b)) draw(out,a,a.color,a.penColor);
        if(isolated) {
            draw(out,b,b.color,b.penColor);
            clip(out,a.box);out.addAll(a.path);add(out,"W");add(out,"n");
        }
        draw(out,b,mixed,pen);add(out,"Q");
        return true;
    }
}
