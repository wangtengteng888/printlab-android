package org.localprint.mobile;

import com.tom_roush.pdfbox.cos.*;
import com.tom_roush.pdfbox.contentstream.operator.Operator;
import java.io.IOException;
import java.util.*;
import static org.localprint.mobile.InkPair.*;
import static org.localprint.mobile.InkPaint.nums;

/** Retain a bounded set of untouched solid fills in the parent CMYK space. */
final class InkOverlap {
    private static final class Area {
        float[] box,ink;
        List<Object> path=new ArrayList<>();
        String rule;
        int fill=-1;
        void point(float x,float y) {
            if(box==null) box=new float[]{x,y,x,y};
            box[0]=Math.min(x,box[0]);box[1]=Math.min(y,box[1]);
            box[2]=Math.max(x,box[2]);box[3]=Math.max(y,box[3]);
        }
    }
    private final List<Area> fills=new ArrayList<>();
    private Area current=new Area();
    private Area pending;
    private COSName reset;
    private Area remove(float[] box) {
        if(box==null) {fills.clear();return null;}
        int count=0;
        Area found=null;
        for(Iterator<Area> it=fills.iterator();it.hasNext();) {
            Area entry=it.next();
            float[] b=entry.box;
            if(b[0]>=box[2] || b[1]>=box[3] || b[2]<=box[0] || b[3]<=box[1]) continue;
            it.remove();found=entry;count++;
        }
        return count==1?found:null;
    }
    void before(String op,List<Object> args,InkPaint.State st) {
        switch(op) {
            case "cm":
                float[] m=nums(args,6);
                if(m[0]!=1 || m[1]!=0 || m[2]!=0 || m[3]!=1) st.translatedOnly=false;
                st.dx+=m[4];st.dy+=m[5];break;
            case "M":st.miter=nums(args,1)[0];break;
            case "m":case "l":case "re":
                if(current==null) break;
                if(!st.translatedOnly || current.path.size()>256) {current=null;break;}
                float[] v=nums(args,op.equals("re")?4:2);
                v[0]+=st.dx;v[1]+=st.dy;
                current.point(v[0],v[1]);
                if(v.length==4) current.point(v[0]+v[2],v[1]+v[3]);
                add(current.path,op,v);break;
            case "h":if(current!=null) add(current.path,op);break;
            case "c":case "v":case "y":current=null;break;
            case "S":case "s":case "b":case "B":case "b*":case "B*":
                float[] b=current==null?null:current.box;
                if(b==null || !(st.width>0 && st.miter>=1)) fills.clear();
                else {
                    float pad=st.width*st.miter;
                    remove(new float[]{b[0]-pad,b[1]-pad,b[2]+pad,b[3]+pad});
                }
                current=new Area();break;
            case "n":current=new Area();break;
            case "q":case "Q":case "W":case "W*":case "Do":case "Tf":case "TL":
            case "w":case "gs":case "ri":case "i":case "k":case "K":case "cs":
            case "CS":case "sc":case "scn":case "SCN":case "g":case "rg":
            case "f":case "f*":case "F":break;
            default:fills.clear();
        }
    }
    void paint(InkPaint.State st,float[] resolved,String op,List<Object> out,int offset) {
        Area area=current;
        current=new Area();
        if(area==null || area.box==null) {fills.clear();return;}
        remove(area.box);
        if(resolved==null || !st.normal() || st.over || st.clipId!=null || !st.translatedOnly) return;
        area.ink=resolved;
        for(int i=offset;i<out.size();i++) {
            if(out.get(i) instanceof Operator && op.equals(((Operator)out.get(i)).getName()))
                area.fill=i;
        }
        area.rule=op.equals("f*")?"W*":"W";
        if(fills.size()>=48) fills.clear();
        fills.add(area);
    }
    static boolean contains(float[] b,float[] p) {
        return b!=null && b[0]<=p[0] && b[1]<=p[1] && b[2]>=p[2] && b[3]>=p[3];
    }
    private void cancel(List<Object> out) {
        out.set(pending.fill,Operator.getOperator("n"));
    }
    boolean trim(List<Object> out,Shape upper,float[] group) {
        if(pending==null || pending.path.size()!=upper.path.size()) return false;
        Shape lower=new Shape();
        lower.box=pending.box;lower.path=pending.path;
        if(!InkRing.valid(lower,lower.box) || !InkRing.valid(upper,upper.box)) return false;
        float[] crop=upper.box.clone();
        for(int i=0;i<2;i++) {
            crop[i]=Math.max(crop[i],group[i]);
            crop[i+2]=Math.min(crop[i+2],group[i+2]);
        }
        List<Object> visible=new InkBands().visible(lower,upper,crop);
        if(visible==null) return false;
        cancel(out);
        if(!visible.isEmpty()) {
            add(out,"q");add(out,"k",pending.ink);out.addAll(visible);add(out,"f");add(out,"Q");
        }
        return true;
    }
    boolean compose(InkPaint parent,COSStream form,float[] solid,COSName name,boolean noPath) throws IOException {
        InkPaint.State st=parent.state;
        float[] bbox=form==null || !st.transform.isEmpty()?null:box(form);
        Area lower=remove(bbox);
        pending=null;
        if(lower!=null && lower.fill>=0 && noPath && st.opaque && !st.over && !st.alphaIsShape &&
                (st.clipId==null || contains(SpotArea.bounds(st.clip),lower.box))) pending=lower;
        if(pending!=null && st.normal() && InkForms.dict(form,"Group").getBoolean("I",false)) {
            Shape leaf=shape(parent.engine,form,st.intent);
            if(leaf!=null && leaf.stroke.isEmpty() && trim(parent.result,leaf,bbox)) {
                parent.result.add(name);add(parent.result,"Do");
                return true;
            }
        }
        if(bbox==null || !noPath || !st.opaque || st.over || st.blend==null || st.normal()
                || (lower==null && solid==null)) return false;
        Shape upper=shape(parent.engine,form,st.intent);
        if(upper==null || !upper.stroke.isEmpty()) return false;
        float[] ink=ProcessBlend.apply(st.blend,solid!=null?solid:lower.ink,upper.color);
        List<Object> out=parent.result;
        boolean exact=solid==null && pending!=null && contains(bbox,lower.box) &&
                lower.path.equals(upper.path) && InkRing.valid(upper,bbox);
        if(exact) cancel(out);
        else if(solid==null) {
            // Leave the original composite outside the intersection.
            out.add(name);add(out,"Do");
        }
        add(out,"q");
        if(reset==null) reset=InkForms.normal(parent.local);
        out.add(reset);add(out,"gs");
        if(solid==null && !exact) {out.addAll(lower.path);add(out,lower.rule);add(out,"n");}
        draw(out,upper,ink,null);add(out,"Q");
        return true;
    }
}
