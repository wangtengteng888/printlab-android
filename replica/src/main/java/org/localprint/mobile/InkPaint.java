package org.localprint.mobile;

import com.tom_roush.pdfbox.contentstream.operator.Operator;
import com.tom_roush.pdfbox.cos.*;
import com.tom_roush.pdfbox.pdmodel.graphics.blend.BlendMode;
import java.util.*;
import java.io.IOException;
import static org.localprint.mobile.InkForms.*;

/** Match repeated geometry exactly. Unsupported paint operators break the chain. */
final class InkPaint {
    static final class State implements Cloneable {
        boolean over, mode, opaque=true;
        boolean translatedOnly=true,alphaIsShape;
        float dx,dy,miter=10;
        String blend="Normal", transform="";
        float[] color,clip;
        float[] outerBound;
        COSName space;
        float[] channels;
        String intent="RelativeColorimetric";
        String setChannels;
        boolean textFill=true;
        COSName font;
        float size;
        float width=-1;
        Object clipId;
        State copy() {
            try { return (State)clone(); } catch (CloneNotSupportedException e) { throw new AssertionError(e); }
        }
        void load(COSDictionary local,COSName name) {
            COSDictionary gs=dict(local,"ExtGState").getCOSDictionary(name);
            if (gs.containsKey(key("LW"))) width=gs.getFloat("LW");
            if (gs.containsKey(key("ML"))) miter=gs.getFloat("ML");
            alphaIsShape=gs.getBoolean("AIS",alphaIsShape);
            if (gs.containsKey(key("RI"))) intent=gs.getNameAsString("RI");
            over=gs.getBoolean("op",gs.getBoolean("OP",over));
            mode=gs.getInt("OPM",mode?1:0)==1;
            if (gs.containsKey(key("BM"))) blend=gs.getNameAsString("BM");
            if (gs.getFloat("ca",1)!=1 || gs.containsKey(key("SMask")) &&
                    !"None".equals(gs.getNameAsString("SMask")) || gs.containsKey(key("TR"))
                    || gs.containsKey(key("TR2"))) opaque=false;
        }
        boolean normal() {return opaque && "Normal".equals(blend);}
    }
    final COSDictionary local;
    final boolean isolated;
    final InkForms engine;
    final List<Object> result=new ArrayList<>();
    final Map<String,float[]> prior=new LinkedHashMap<>();
    State state=new State();
    Object clipId;
    float[] lastRect,lastColor,previousTop;
    int inks,blends,mapped;
    int spots;
    int pairs;
    private final InkBackdrop backdrop=new InkBackdrop();
    private final InkOverlap overlap=new InkOverlap();
    private COSName multiply,restore;
    // A preview approximation for an extra ink applied over process color.
    // Preserve process white, knockout text, non-fill text and special plate names.
    private final SpotArea spotArea=new SpotArea();
    private boolean spotColor() {
        if (state.space==null
                || state.channels==null || state.channels.length!=1) return false;
        COSDictionary colors=dict(local,"ColorSpace");
        COSBase value=colors==null?null:colors.getDictionaryObject(state.space);
        if (!(value instanceof COSArray)) return false;
        COSArray cs=(COSArray)value;
        if (cs.size()!=4 || !key("Separation").equals(cs.getObject(0))
                || !(cs.getObject(1) instanceof COSName) || !key("DeviceCMYK").equals(cs.getObject(2))
                || !(cs.getObject(3) instanceof COSDictionary)) return false;
        String name=((COSName)cs.getObject(1)).getName();
        if (Arrays.asList("Cyan","Magenta","Yellow","Black","All","None").contains(name)) return false;
        COSDictionary fn=(COSDictionary)cs.getObject(3);
        return fn.getInt("FunctionType")==2 && fn.getFloat("N")==1 &&
                InkProfiles.matches(fn,"C0",0,0,0,0) && InkProfiles.matches(fn,"Domain",0,1);
    }
    InkPaint(COSDictionary local,boolean isolated,InkForms engine) {
        this.local=local; this.isolated=isolated; this.engine=engine;
    }
    static float[] nums(List<Object> args,int size) {
        if (args.size()!=size) throw new IllegalArgumentException();
        float[] v=new float[size];
        for(int i=0;i<size;i++) v[i]=((COSNumber)args.get(i)).floatValue();
        return v;
    }
    private void emit(float[] v,String op) {
        for(float x:v) result.add(new COSFloat(x));
        result.add(Operator.getOperator(op));
    }
    private void clear() {prior.clear(); lastRect=null; lastColor=null; previousTop=null;}
    private void fill(String path,float[] rect,Operator op) {
        if (clipId!=state.clipId) clear();
        clipId=state.clipId;
        String id=state.transform+"|"+path+"|"+op.getName();
        float[] back=prior.get(id),ink=state.color;
        if (state.space!=null && state.channels!=null && state.normal() && !state.over) {
            COSDictionary spaces=dict(local,"ColorSpace");
            if (spaces!=null) ink=engine.profiles.convert(spaces.getDictionaryObject(state.space),
                    state.channels,state.intent);
            if (ink!=null) {
                emit(ink,"k");
                result.add(op);
                result.add(state.space);
                result.add(Operator.getOperator("cs"));
                emit(state.channels,state.setChannels);
                mapped++;
                clear();
                lastColor=ink;
                lastRect=state.transform.isEmpty() && state.clipId==null ? rect : null;
                return;
            }
        }
        if (previousTop!=null && !Arrays.equals(previousTop,ink)) back=null;
        if (state.over && state.mode && ink!=null && state.normal() && back!=null) {
            float[] mix=ink.clone();
            for(int i=0;i<4;i++) if (mix[i]==0) mix[i]=back[i];
            if (!Arrays.equals(mix,ink)) {
                emit(mix,"k");
                result.add(op);
                emit(ink,"k");
                inks++;
                // Subsequent coincident paints must see the same retained channels.
                previousTop=ink;
                lastRect=null;
                return;
            }
        }
        result.add(op);
        if (ink==null || !state.normal() || state.mode && state.over) {clear();return;}
        if (previousTop!=null || !Arrays.equals(lastColor,ink) || prior.size()>=24) clear();
        prior.put(id,ink);
        lastColor=ink;
        lastRect=state.transform.isEmpty() && state.clipId==null ? rect : null;
    }
    private boolean compose(COSName name) throws IOException {
        if (!isolated || lastRect==null || !state.transform.isEmpty() || !state.opaque || state.over
                || !Arrays.equals(lastRect,state.clip)) return false;
        boolean hard="HardLight".equals(state.blend);
        if (!hard && !"ColorBurn".equals(state.blend)) return false;
        float[] ink=engine.solid(local,name,lastRect);
        if (ink==null) return false;
        float[] value=new float[4];
        for (int i=0;i<4;i++) {
            float b=lastColor[i],s=ink[i];
            if (!(b>=0 && b<=1 && s>=0 && s<=1)) return false;
            // Subtractive components are complements of the PDF blend function inputs.
            value[i]=hard ? (s<=.5f ? 2*b*s : 1-2*(1-b)*(1-s))
                    : b==0 ? 0 : s==1 ? 1 : Math.min(1,b/(1-s));
        }
        result.add(Operator.getOperator("q"));
        result.add(InkForms.normal(local)); result.add(Operator.getOperator("gs"));
        emit(value,"k"); emit(lastRect,"re");
        result.add(Operator.getOperator("f")); result.add(Operator.getOperator("Q"));
        blends++;
        return true;
    }

    List<Object> convert(List<Object> ts) throws IOException {
        Deque<State> stack=new ArrayDeque<>();
        int start=0;
        StringBuilder path=new StringBuilder();
        float[] rect=null;
        for(int i=0;i<ts.size();i++) {
            if (!(ts.get(i) instanceof Operator)) continue;
            Operator o=(Operator)ts.get(i);
            String op=o.getName();
            List<Object> a=ts.subList(start,i);
            start=i+1;
            spotArea.before(op,a,state);
            if(isolated) overlap.before(op,a,state);
            if (path.length()>4096 || stack.size()>64 || state.transform.length()>1024) return null;
            switch(op) {
                case "q":if (path.length()!=0) return null;stack.push(state.copy());break;
                case "Q":if (path.length()!=0) return null;state=stack.pop();break;
                case "cm":
                    if(path.length()!=0) return null;
                    state.transform+=Arrays.toString(nums(a,6));break;
                case "gs":state.load(local,(COSName)a.get(0));break;
                case "ri":state.intent=((COSName)a.get(0)).getName();break;
                case "k":case "g":case "rg":
                    state.color="k".equals(op)?nums(a,4):null;
                    state.space=null;state.channels=null;break;
                case "cs":state.color=null;state.space=(COSName)a.get(0);state.channels=null;break;
                case "sc":case "scn":
                    state.color=null;state.setChannels=op;
                    state.channels=state.space!=null && (a.size()==1 || a.size()==3 || a.size()==4)
                            && a.get(a.size()-1) instanceof COSNumber ? nums(a,a.size()):null;
                    break;
                case "m":case "l":case "c":case "y":case "v":case "h":case "re":
                    rect="re".equals(op) && path.length()==0 ? nums(a,4) : null;
                    path.append(op).append(a);break;
                case "W":case "W*":
                    // A nested clip cannot extend beyond any one of its enclosing rectangles.
                    if (rect!=null && state.transform.isEmpty()) state.outerBound=SpotArea.bounds(rect);
                    state.clip=state.clipId==null && state.transform.isEmpty() ? rect : null;
                    state.clipId=new Object();break;
                case "f":case "f*":case "F":
                    if (!a.isEmpty() || path.length()==0) return null;
                    spotArea.set(state,rect,rect!=null && spotColor());
                    backdrop.paint(state,rect,false);
                    int offset=result.size();
                    fill(path.toString(),rect,o);
                    if(isolated) overlap.paint(state,lastColor,op,result,offset);
                    path.setLength(0);rect=null;continue;
                case "Do":
                    COSStream nested=InkPair.form(local,(COSName)a.get(0),isolated);
                    float[] back=backdrop.take(state,nested);
                    if(isolated && overlap.compose(this,nested,back,(COSName)a.get(0),path.length()==0)) {
                        blends++;clear();continue;
                    }
                    if (isolated && nested!=null && path.length()==0 && state.normal() && !state.over && !state.alphaIsShape &&
                            InkPair.emit(engine,nested,back,result,state.intent,overlap)) {
                        pairs++;clear();continue;
                    }
                    boolean done=path.length()==0 && compose((COSName)a.get(0));
                    clear();
                    if(done) continue;
                    break;
                case "S":case "s":case "B":case "B*":case "b":case "b*":
                    if (op.startsWith("B")) backdrop.paint(state,rect,true); else backdrop.clear();
                    clear();path.setLength(0);rect=null;break;
                case "n":path.setLength(0);rect=null;break;
                case "w":state.width=nums(a,1)[0];break;
                case "i":case "M":case "K":case "SCN":case "CS":
                case "TL":case "Tf":break;
                case "Tj":case "TJ":
                    backdrop.clear();
                    clear();
                    if (!spotArea.processText(local,state,op,a) &&
                            !(state.normal() && state.over && state.textFill && spotColor())) break;
                    if (multiply==null) {
                        multiply=InkForms.blend(local,BlendMode.MULTIPLY);
                        restore=InkForms.normal(local);
                    }
                    result.add(multiply);result.add(Operator.getOperator("gs"));
                    result.addAll(a);result.add(o);
                    result.add(restore);result.add(Operator.getOperator("gs"));
                    spots++;
                    continue;
                case "Tr": if(nums(a,1)[0]>=4) return null;
                    state.textFill=nums(a,1)[0]==0;clear();break;
                case "BDC":case "BMC":
                    if (a.isEmpty() || key("OC").equals(a.get(0))) return null;
                    clear();break;
                default: backdrop.clear();clear();
            }
            result.addAll(a);result.add(o);
        }
        return stack.isEmpty() && start==ts.size() && inks+blends+mapped+spots+pairs>0 ? result : null;
    }
}
