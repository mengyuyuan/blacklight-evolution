package com.codex.blacklight.infection;

import java.util.*;
import java.util.regex.Pattern;

/** Species-independent organ growth from native bone surfaces. No animal assets,
 * entity registry names, game/client classes or bounding-box pillars are inputs. */
public final class TissueMorphogenesis {
    public static final int MAX_BONES=16,MAX_FACES=1600;

    /** Resolve package-private body components when preparing the client mesh library. */
    public static void prepareRenderTypes(){
        TissueSystems.class.getNestMembers();
        TissueGirdle.class.getNestMembers();
        TissueExomorph.class.getNestMembers();
        TissueLateBody.class.getNestMembers();
    }
    public record V(float x,float y,float z) {
        public V add(V v){return new V(x+v.x,y+v.y,z+v.z);}
        public V sub(V v){return new V(x-v.x,y-v.y,z-v.z);}
        public V mul(float s){return new V(x*s,y*s,z*s);}
        public float dot(V v){return x*v.x+y*v.y+z*v.z;}
        public V cross(V v){return new V(y*v.z-z*v.y,z*v.x-x*v.z,x*v.y-y*v.x);}
        public float get(int a){return a==0?x:a==1?y:z;}
        public float length(){return (float)Math.sqrt(dot(this));}
        public V unit(){return length()<1e-6F?new V(1,0,0):mul(1/length());}
        public float[] array(){return new float[]{x,y,z};}
    }
    public record Box(V low,V high) {
        public float span(int a){return high.get(a)-low.get(a);}
        public V centre(){return low.add(high).mul(.5F);}
        public float volume(){return span(0)*span(1)*span(2);}
        public boolean usable(){
            for(int a=0;a<3;a++)if(!Float.isFinite(low.get(a))||!Float.isFinite(high.get(a))
                    ||span(a)<.25F||span(a)>64||Math.abs(low.get(a))>52||Math.abs(high.get(a))>52)return false;
            return true;
        }
    }
    /** up/forward/right are model directions expressed in this bone's local bind frame. */
    public record Clearance(V direction,float distance) {}
    public record Bone(String path,int role,Box box,V up,V forward,V right,V modelCentre,List<Clearance> clearances) {
        public Bone(String path,int role,Box box,V up,V forward,V right,V modelCentre){this(path,role,box,up,forward,right,modelCentre,List.of());}
    }
    public record Mesh(String name,boolean skin,int phase,String motion,float[] axis,float[][] pivots,
                       float[][] stages,float[][] faces) {}
    public record Region(String name,String part,int anatomy,float[] reference,List<Mesh> meshes,float[][] outlet,Bone frame,boolean groundSupport) {}
    public record Plan(List<Region> regions,int faces,int organs) {}
    private record Section(V centre,float width,float depth) {}
    private enum BodyPlan { UPRIGHT, QUADRUPED, RADIAL }
    private static final V X=new V(1,0,0),Y=new V(0,1,0),Z=new V(0,0,1);
    /** Rounded mature section: pulled-in corners, slightly flattened sides. */
    private static final float[][] ROUND={{-1,-.56F},{-.56F,-1},{.56F,-1},{1,-.56F},{1,.56F},{.56F,1},{-.56F,1},{-1,.56F}};
    private static final float[][] RING={{-1,-.82F},{-.82F,-1},{.82F,-1},{1,-.82F},{1,.82F},{.82F,1},{-.82F,1},{-1,.82F}};
    private TissueMorphogenesis(){}

    private static final Pattern CAMEL=Pattern.compile("([a-z])([A-Z])");
    private static final Pattern NUMBER=Pattern.compile("([a-zA-Z])([0-9])");
    private static final Pattern LETTER=Pattern.compile("([0-9])([a-zA-Z])");
    private static final Pattern BREAKS=Pattern.compile("[^a-z0-9]+");
    private static final Set<String> HEAD_WORDS=Set.of("head","skull","cranium");
    private static final Set<String> TAIL_WORDS=Set.of("tail","caudal");
    private static final Set<String> TRUNK_WORDS=Set.of("body","torso","chest","ribcage","spine","pelvis","hips","thorax","abdomen","waist","trunk");
    private static final Set<String> ARM_WORDS=Set.of("arm","forearm","bicep","hand","claw","pincer","paw","elbow","shoulder","wing","foreleg","flipper","fl","fr");
    private static final Set<String> LEG_WORDS=Set.of("leg","thigh","femur","shin","calf","knee","foot","ankle","hindleg","bl","br","rl","rr");
    private static final Set<String> SUPPORT_WORDS=Set.of("leg","foreleg","hindleg","foot","ankle","shin","knee","thigh");

    /** Whole semantic words, including camelCase; "heart" is not an ear/head. */
    public static int semanticRole(String name) {
        String normalized=CAMEL.matcher(name).replaceAll("$1_$2");
        normalized=NUMBER.matcher(normalized).replaceAll("$1_$2");
        normalized=LETTER.matcher(normalized).replaceAll("$1_$2").toLowerCase(Locale.ROOT);
        Set<String> words=new HashSet<>(Arrays.asList(BREAKS.split(normalized)));
        if(!Collections.disjoint(words,HEAD_WORDS))return 1;
        if(!Collections.disjoint(words,TAIL_WORDS))return 6;
        if(!Collections.disjoint(words,TRUNK_WORDS))return 0;
        boolean left=words.contains("left")||words.contains("l")||words.contains("fl")||words.contains("bl")||words.contains("rl");
        boolean right=words.contains("right")||words.contains("r")||words.contains("fr")||words.contains("br")||words.contains("rr");
        if(!left&&!right)return -1;
        if(!Collections.disjoint(words,ARM_WORDS)
                ||words.contains("front")&&words.contains("leg"))return left?3:2;
        if(!Collections.disjoint(words,LEG_WORDS))return left?5:4;
        return -1;
    }

    /** Geometry fallback for custom models whose bones do not use familiar names. */
    public static List<Bone> inferRoles(List<Bone> input) {
        var usable=input.stream().filter(b->b.box.usable()).sorted(Comparator.comparing(Bone::path)).toList();if(usable.isEmpty())return List.of();
        V average=new V(0,0,0);for(var b:usable)average=average.add(b.modelCentre);average=average.mul(1F/usable.size());
        V centre=average;float scale=usable.stream().map(b->Math.max(b.box.span(0),Math.max(b.box.span(1),b.box.span(2)))).max(Float::compare).orElse(1F);
        Bone trunk=usable.stream().filter(b->b.role==0).max(Comparator.comparingDouble(b->b.box.volume())).orElseGet(()->usable.stream()
                .max(Comparator.comparingDouble(b->b.box.volume()/(1+b.modelCentre.sub(centre).length()/scale))).orElseThrow());
        Bone head=usable.stream().filter(b->b.role==1).findFirst().orElse(null);
        if(head==null)head=usable.stream().filter(b->b!=trunk&&b.role<0)
                .filter(b->Math.max(b.box.span(0),Math.max(b.box.span(1),b.box.span(2)))/Math.min(b.box.span(0),Math.min(b.box.span(1),b.box.span(2)))<2.25F)
                .filter(b->trunk.modelCentre.y-b.modelCentre.y+trunk.modelCentre.z-b.modelCentre.z>scale*.25F)
                .max(Comparator.comparingDouble(b->trunk.modelCentre.y-b.modelCentre.y+trunk.modelCentre.z-b.modelCentre.z)).orElse(null);
        var result=new ArrayList<Bone>();
        for(var b:usable) {
            int role=b.role;
            if(role<0) {
                if(b==trunk)role=0;else if(b==head)role=1;
                else {
                    float ratio=b.box.span(longest(b.box))/Math.min(b.box.span(0),Math.min(b.box.span(1),b.box.span(2)));
                    boolean left=b.modelCentre.x>trunk.modelCentre.x;
                    boolean upright=Math.abs(trunk.up.dot(axis(longest(trunk.box))))>.65F;
                    boolean hind=upright?b.modelCentre.y>trunk.modelCentre.y+scale*.25F:b.modelCentre.z>trunk.modelCentre.z;
                    role=ratio>1.8F?(hind?(left?5:4):(left?3:2)):0;
                }
            }
            result.add(new Bone(b.path,role,b.box,b.up,b.forward,b.right,b.modelCentre));
        }
        return List.copyOf(result);
    }

    public static Plan generate(long seed,List<Bone> input,boolean organs) {
        return generate(seed,input,organs,-1);
    }
    public static Plan generate(long seed,List<Bone> input,boolean organs,int donorPlan) {
        return generatePrepared(seed,prepareRig(input),organs,donorPlan);
    }

    /** Immutable rest-frame measurements shared by all organ variants of this model.
     * Never holds a live entity, pose, or a mesh returned by generatePrepared. */
    public static final class PreparedRig {
        private final List<Bone> bones;
        private final Bone trunk;
        private final boolean upright;
        private final BodyPlan shape;
        private final Set<String> proximalLimbs;

        private PreparedRig(List<Bone> bones,Bone trunk,boolean upright,BodyPlan shape,Set<String> proximalLimbs) {
            this.bones=bones;
            this.trunk=trunk;
            this.upright=upright;
            this.shape=shape;
            this.proximalLimbs=proximalLimbs;
        }
    }

    public static PreparedRig prepareRig(List<Bone> input) {
        // Volume, semantic role and the full bone path make selection independent
        // of map iteration order. Tiny details/invalid planes never become trunks.
        var bones=TissueSilhouette.bind(inferRoles(input).stream().sorted(Comparator
                .comparingInt((Bone b)->b.role==0?0:b.role==1?1:2)
                .thenComparing(Comparator.comparingDouble((Bone b)->b.box.volume()).reversed())
                .thenComparing(Bone::path)).limit(MAX_BONES).toList());
        Bone trunk=bones.stream().filter(b->b.role==0).findFirst().orElse(null);
        boolean upright=trunk!=null&&Math.abs(trunk.up.dot(axis(longest(trunk.box))))>.65F;
        BodyPlan shape=bones.stream().filter(b->b.role>=2&&b.role<=5).count()>=6?BodyPlan.RADIAL
                :upright?BodyPlan.UPRIGHT:BodyPlan.QUADRUPED;
        var proximalLimbs=new HashSet<String>();
        for(var b:bones)if(b.role>=2&&b.role<=5)
            for(var other:bones)if(other!=b&&other.role==b.role&&other.path.startsWith(b.path+"/")){proximalLimbs.add(b.path);break;}
        return new PreparedRig(bones,trunk,upright,shape,Set.copyOf(proximalLimbs));
    }

    private static final BodyPlan[] PLANS=BodyPlan.values();
    public static Plan generatePrepared(long seed,PreparedRig rig,boolean organs,int donorPlan) {
        var bones=rig.bones;
        var trunk=rig.trunk;
        boolean upright=rig.upright;
        var proximalLimbs=rig.proximalLimbs;
        BodyPlan organShape=donorPlan>=0&&donorPlan<PLANS.length?PLANS[donorPlan]:rig.shape;
        TissueCore core=TissueCore.forSeed(seed);
        int dominant=TissueOrgans.dominantArm(seed);
        var result=new ArrayList<Region>();int budget=0,organCount=0;
        for(var b:bones) {
            long key=TissueGrowth.mix(seed^b.path.hashCode());var meshes=new ArrayList<Mesh>();
            int phase=b.role==0||b.role==1?0:b.role==dominant?1:2;
            if(b.role==1)head(meshes,b,key,organs,organShape,core);else envelope(meshes,b,key,phase,upright);
            float[][] outlet=null;
            if(organs&&b==trunk){outlet=gland(meshes,b,seed);carapace(meshes,b,key,upright,core);ribCage(meshes,b,key,upright,core);}
            if(organs&&b.role>=2&&b.role<=5&&!proximalLimbs.contains(b.path)&&!wingBone(b.path)&&(b.role==dominant||TissueGrowth.sample(key,3)>.3F)) {
                extremity(meshes,b,key,phase,upright,donorPlan);
            }
            for(int i=0;i<meshes.size();i++)meshes.set(i,TissueSilhouette.fit(b,TissueHypertrophy.extend(b,meshes.get(i),seed)));
            outlet=TissueHypertrophy.extendPoints(outlet,b,seed);
            int faces=0,parts=0;
            for(var mesh:meshes){
                faces+=mesh.faces.length;
                if(!mesh.skin)parts++;
            }
            if(budget+faces>MAX_FACES)continue;
            organCount+=parts;
            budget+=faces;Box box=b.box;
            boolean support=b.role>=2&&b.role<=5&&(!upright||b.role>=4||legBone(b.path));
            result.add(new Region(b.path,b.path,b.role,new float[]{box.low.x,box.low.y,box.low.z,box.high.x,box.high.y,box.high.z},List.copyOf(meshes),outlet,b,support));
        }
        return new Plan(List.copyOf(result),budget,organCount);
    }
    /** First-batch functional structures, rooted to the actual native joint frame. */
    public static boolean tailBone(String path){return semanticRole(path.substring(path.lastIndexOf('/')+1))==6;}
    private static boolean wingBone(String path){return path.toLowerCase(Locale.ROOT).contains("wing");}
    /** World-up is not a spider leg's length axis. Preserve the rod's true minor cross-section. */
    public static Bone functionalFrame(Bone b){
        if(b==null||b.role<2||b.role>5&&!(b.role==6&&tailBone(b.path)))return b;
        int major=longest(b.box);V axis=axis(major);
        float distal=Math.abs(b.box.low.get(major))>Math.abs(b.box.high.get(major))?-1:1;
        V up=axis.mul(-distal),right=b.right.sub(axis.mul(b.right.dot(axis)));
        if(right.length()<.01F)right=axis((major+1)%3);right=right.unit();
        V forward=up.cross(right).unit();if(forward.dot(b.forward)<0)forward=forward.mul(-1);
        return new Bone(b.path,b.role,b.box,up,forward,right,b.modelCentre,b.clearances);
    }
    // Keep two coincident square rings at each joint. Physiological motion
    // moves them as one. Only the drawing buffer is converted to rigid steps.
    private static void shell(List<Mesh> out,TissueCore core,String part,int phase,V across,V normal,Section... nodes){
        int spans=nodes.length-1;
        float[][] stages=new float[3][spans*48];
        V root=nodes[0].centre;
        for(int ring=0;ring<spans*2;ring++){
            var node=nodes[(ring+1)/2];
            for(int j=0;j<8;j++){
                V p=node.centre.add(across.mul(SQUARE[j][0]*snap(node.width)))
                        .add(normal.mul(SQUARE[j][1]*snap(node.depth)));
                for(int stage=0;stage<3;stage++){
                    V q=root.add(p.sub(root).mul(stage==2?1:stage==1?.36F:.006F));
                    int offset=24*ring+j*3;
                    stages[stage][offset]=q.x;stages[stage][offset+1]=q.y;stages[stage][offset+2]=q.z;
                }
            }
        }
        // Each span becomes one cuboid in model space. Even numbered corners
        // are the visible vertices. Six closed faces also cover flexing joints.
        var faces=new ArrayList<float[]>();
        for(int i=0;i<spans;i++){
            int a=16*i;
            boolean soft=core==TissueCore.TENDON||core==TissueCore.VASCULAR||
                    core==TissueCore.HEART||core==TissueCore.FERMENT||core==TissueCore.GILL_RAKER;
            int side=soft?(i==1?1:2):(i==1?7:3);
            for(int j=0;j<8;j+=2){
                int k=(j+2)&7;
                int material=j==4?(soft?2:7):j==0?6:side;
                faces.add(new float[]{a+j,a+k,a+k+8,a+j+8,material,.17F,.55F});
            }
            faces.add(new float[]{a,a+6,a+4,a+2,6,.17F,.55F});
            faces.add(new float[]{a+8,a+10,a+12,a+14,soft?2:3,.17F,.55F});
        }
        out.add(new Mesh(core.id+"_"+part,false,phase,"",across.array(),null,stages,faces.toArray(float[][]::new)));
    }
    public static boolean blockContour(TissueCore core){
        return switch(core){
            case OSTEODERM,NACRE,TENDON,VASCULAR,HEART,GIZZARD,FERMENT,GILL_LAMELLA,GILL_RAKER->true;
            default->false;
        };
    }
    /** Reconstruct a separate closed box around each deformed joint pair. The
     * boxes follow the native bone grid even if the host itself turns or bends. */
    public static void blockSteps(float[] v){
        for(int i=0;i+47<v.length;i+=48){
            float x=0,y=0,z=0,u=0,w=0,d=0;
            for(int j=i;j<i+24;j+=3){
                x+=v[j];y+=v[j+1];z+=v[j+2];u+=v[j+24];w+=v[j+25];d+=v[j+26];
            }
            x*=.125F;y*=.125F;z*=.125F;u*=.125F;w*=.125F;d*=.125F;
            float rx=0,ry=0,rz=0;
            for(int j=i;j<i+24;j+=3){
                rx=Math.max(rx,(Math.abs(v[j]-x)+Math.abs(v[j+24]-u))*.5F);
                ry=Math.max(ry,(Math.abs(v[j+1]-y)+Math.abs(v[j+25]-w))*.5F);
                rz=Math.max(rz,(Math.abs(v[j+2]-z)+Math.abs(v[j+26]-d))*.5F);
            }
            // Axial overlap is proportional to growth so an emerging bud
            // cannot pop straight out of the receiving surface at full size.
            float size=Math.max(rx,Math.max(ry,rz));
            float pad=Math.min(.18F,.24F*size);
            float hx=.5F*Math.abs(u-x)+Math.max(.79F*rx,pad);
            float hy=.5F*Math.abs(w-y)+Math.max(.79F*ry,pad);
            float hz=.5F*Math.abs(d-z)+Math.max(.79F*rz,pad);
            x=(x+u)*.5F;y=(y+w)*.5F;z=(z+d)*.5F;
            for(int j=0;j<16;j++){
                int k=i+j*3;
                v[k]=x+SQUARE[j&7][0]*hx;
                v[k+1]=y+SQUARE[j&7][1]*hy;
                v[k+2]=z+(j<8?-hz:hz);
            }
        }
    }
    private static Section section(V c,V x,V y,V z,float side,float rise,float reach,float r,float t){
        return new Section(c.add(x.mul(side)).add(y.mul(rise)).add(z.mul(reach)),r,t);
    }
    public static List<Mesh> functional(TissueCore core,Bone b,int plan,long seed){
        var out=new ArrayList<Mesh>();if(b==null||!b.box.usable()||core.legacy())return List.of();
        var f=functionalFrame(b);var box=b.box;V c=box.centre(),up=f.up.unit(),front=f.forward.unit(),right=f.right.unit();
        float w=box.span(principal(right)),h=box.span(principal(up)),d=box.span(principal(front));
        boolean limb=b.role>=2&&b.role<=5,fore=b.role==2||b.role==3;
        float side=b.modelCentre.x<0?-1:1;V outer=right.mul(side);
        V sx=right.mul(w),sy=up.mul(h),sz=front.mul(d);
        if(core.specialized()){
            // The second end tapers into a real joint rather than floating beside the body.
            if(core.socketRole()!=b.role&&!(core==TissueCore.SETAL_PAD&&limb))return List.of();
            float r=Math.min(w,Math.min(d,h));
            int phase=core.ordinal()%3;
            if(core==TissueCore.PATAGIAL_WING){
                for(int sign:new int[]{-1,1}){
                    V shoulder=c.add(sx.mul(sign*.38F)).add(sy.mul(.21F));
                    shell(out,core,"fold_"+sign,phase,front,up,
                        new Section(shoulder,d*.28F,r*.10F),
                        new Section(shoulder.add(sx.mul(.37F*sign)).sub(sz.mul(.08F)),d*.22F,r*.075F),
                        new Section(shoulder.add(sx.mul(.52F*sign)).sub(sz.mul(.48F)),d*.10F,r*.05F));
                }
            }else if(core==TissueCore.CAUDAL_PROPULSOR||core==TissueCore.AUTOTOMY_RING||core==TissueCore.SPINNERET){
                float tail=core==TissueCore.CAUDAL_PROPULSOR?.71F:core==TissueCore.SPINNERET?.23F:.37F;
                V base=c.sub(sz.mul(.39F));
                shell(out,core,"keel",phase,right,up,new Section(base,w*.24F,h*.2F),
                    new Section(base.sub(sz.mul(tail*.65F)),w*.12F,h*.14F),
                    new Section(base.sub(sz.mul(tail)),w*.07F,h*(tail>.5F?.32F:.1F)));
            }else if(core==TissueCore.SETAL_PAD){
                V end=c.sub(sy.mul(.41F));
                shell(out,core,"sole",phase,right,front,new Section(end,w*.44F,d*.46F),
                    new Section(end.sub(sy.mul(.11F)).add(sz.mul(.09F)),w*.56F,d*.57F));
            }else if(b.role==1){
                boolean eye=core.structuralBias()==TissueCore.CREST;
                for(int sign:new int[]{-1,1}){
                    V socket=c.add(sx.mul(sign*.29F)).add(sy.mul(eye?.17F:-.25F)).add(sz.mul(.39F));
                    float length=switch(core){case ECHOLOCATION->.32F;case VENOM_GLAND,CORROSIVE_GLAND->.24F;default->.16F;};
                    shell(out,core,"canal_"+sign,phase,right,up,new Section(socket,r*.11F,r*.14F),
                        new Section(socket.add(sz.mul(length)).add(sy.mul(eye?.06F:-.08F)),r*.07F,r*.06F));
                }
            }else if(core==TissueCore.QUILL_FIELD||core==TissueCore.ROLLING_SHIELD||core==TissueCore.ECDYSIAL_COMPLEX){
                boolean quill=core==TissueCore.QUILL_FIELD;
                for(int i=-1;i<=1;i++){
                    V seam=c.add(sz.mul(i*.24F)).add(sy.mul(.4F));
                    shell(out,core,"seam_"+i,phase,right,front,new Section(seam,w*(quill?.08F:.46F),d*.14F),
                        new Section(seam.add(sy.mul(quill?.34F:.17F)).sub(sz.mul(.09F)),w*(quill?.025F:.39F),d*(quill?.03F:.12F)));
                }
            }else{
                // A shallow lateral channel, ventral reservoir or subcutaneous flow line.
                boolean ventral=core==TissueCore.BUDDING_DISC||core==TissueCore.BROOD_POUCH||core==TissueCore.SILK_GLAND;
                float span=core==TissueCore.LATERAL_LINE?.86F:.38F+.06F*phase;
                for(int sign:new int[]{-1,1}){
                    V root=c.add(sx.mul(sign*(ventral?.19F:.454F))).sub(sy.mul(ventral?.455F:.08F*phase));
                    shell(out,core,"channel_"+sign,phase,right,up,new Section(root.add(sz.mul(span*.5F)),r*.05F,r*.06F),
                        new Section(root,r*(ventral?.15F:.09F),r*(ventral?.125F:.10F)),
                        new Section(root.sub(sz.mul(span*.5F)),r*.045F,r*.045F));
                }
            }
            return List.copyOf(out);
        }
        if(core==TissueCore.OSTEODERM&&b.role==0){
            V outward=plan==0?front.mul(-1):up;
            V surface=plan==0?sz.mul(-1):sy,spine=plan==0?sy:sz;
            float thick=plan==0?d:h;
            // Paired, swept shoulder shields and a second shorter overlapping scute.
            for(int sign:new int[]{-1,1}){
                V sideAxis=sx.mul(sign);
                V ridge=outward.add(right.mul(sign*.40F)).unit();
                V width=right.mul(sign).sub(outward.mul(.40F)).unit();
                for(int layer=0;layer<2;layer++){
                    float offset=.39F-.34F*layer;
                    float lift=layer==0?.95F:.82F;
                    shell(out,core,"dermal_plate_"+sign+"_"+layer,1,width,ridge,
                        section(c,sideAxis,surface,spine,.22F,.35F,offset,w*.22F,thick*.115F),
                        section(c,sideAxis,surface,spine,.34F,.58F,offset-.09F,w*.35F,thick*.185F),
                        section(c,sideAxis,surface,spine,.41F,lift-.18F,offset-.24F,w*.38F,thick*.155F),
                        section(c,sideAxis,surface,spine,.43F,lift-.11F,offset-.37F,w*.19F,thick*.09F),
                        section(c,sideAxis,surface,spine,.50F,lift,offset-.49F,w*.018F,thick*.018F));
                }
            }
        }else if(core==TissueCore.NACRE&&b.role==0){
            for(int sign:new int[]{-1,1}){
                V sideAxis=sx.mul(sign);
                V ridge=right.mul(sign).add(front.mul(.45F)).unit();
                V width=front.sub(right.mul(sign*.45F)).unit();
                shell(out,core,"lamella_"+sign,2,width,ridge,
                    section(c,sideAxis,sy,sz,.33F,.35F,.27F,d*.14F,w*.085F),
                    section(c,sideAxis,sy,sz,.65F,.23F,.34F,d*.23F,w*.145F),
                    section(c,sideAxis,sy,sz,.74F,-.04F,.32F,d*.21F,w*.14F),
                    section(c,sideAxis,sy,sz,.73F,-.26F,.23F,d*.13F,w*.07F),
                    section(c,sideAxis,sy,sz,.69F,-.43F,.09F,d*.02F,w*.014F));
            }
            shell(out,core,"lamella_throat",2,right,front,
                section(c,sx,sy,sz,0,.18F,.38F,w*.32F,d*.09F),
                section(c,sx,sy,sz,0,-.16F,.58F,w*.51F,d*.12F),
                section(c,sx,sy,sz,0,-.41F,.62F,w*.34F,d*.08F),
                section(c,sx,sy,sz,0,-.54F,.54F,w*.08F,d*.018F));
        }else if(core==TissueCore.VASCULAR&&b.role==0){
            for(int sign:new int[]{-1,1}){
                V sideAxis=sx.mul(sign);
                shell(out,core,"sinus_"+sign,1,front,right.mul(sign),
                    section(c,sideAxis,sy,sz,.33F,.35F,-.25F,d*.06F,w*.06F),
                    section(c,sideAxis,sy,sz,.53F,.22F,-.13F,d*.07F,w*.058F),
                    section(c,sideAxis,sy,sz,.57F,-.04F,.025F,d*.085F,w*.065F),
                    section(c,sideAxis,sy,sz,.53F,-.35F,.095F,d*.06F,w*.044F),
                    section(c,sideAxis,sy,sz,.28F,-.68F,.08F,d*.045F,w*.03F));
            }
        }else if(core==TissueCore.GILL_LAMELLA&&b.role==1){
            for(int sign:new int[]{-1,1}){
                V sideAxis=sx.mul(sign);
                shell(out,core,"operculum_"+sign,0,up,right.mul(sign),
                    section(c,sideAxis,sy,sz,.35F,-.13F,.19F,h*.13F,w*.10F),
                    section(c,sideAxis,sy,sz,.54F,-.10F,.02F,h*.245F,w*.14F),
                    section(c,sideAxis,sy,sz,.80F,.035F,-.22F,h*.30F,w*.12F),
                    section(c,sideAxis,sy,sz,.96F,.19F,-.49F,h*.20F,w*.073F),
                    section(c,sideAxis,sy,sz,1.11F,.43F,-1.06F,h*.016F,w*.013F));
            }
        }else if(core==TissueCore.HEART&&b.role==0){
            V outward=plan==0?front:up;
            V surface=plan==0?sz:sy,spine=plan==0?sy:sz;
            float thick=plan==0?d:h;
            shell(out,core,"reservoir",1,right,outward,
                section(c,sx,surface,spine,0,.36F,.24F,w*.14F,thick*.11F),
                section(c,sx,surface,spine,0,.48F,.08F,w*.24F,thick*.13F),
                section(c,sx,surface,spine,0,.51F,-.07F,w*.20F,thick*.14F),
                section(c,sx,surface,spine,0,.46F,-.22F,w*.14F,thick*.10F),
                section(c,sx,surface,spine,0,.38F,-.35F,w*.056F,thick*.05F));
        }else if(core.vital()&&core!=TissueCore.GILL_LAMELLA&&b.role==0){
            if(core==TissueCore.LUNG||core==TissueCore.AIRFLOW){
                for(int sign:new int[]{-1,1}){V root=c.add(up.mul(h*.25F)).add(right.mul(sign*w*.16F));
                    organ(out,core.id+"_lobe_"+sign,1,"",right,null,List.of(new Section(root,w*.10F,d*.13F),
                            new Section(root.sub(up.mul(h*.18F)),w*.20F,d*.23F),new Section(root.sub(up.mul(h*(core==TissueCore.AIRFLOW?.48F:.35F))),w*.12F,d*.17F)),right,front,b,seed);
                }
            }else if(core==TissueCore.BOOK_LUNG||core==TissueCore.TRACHEA){
                for(int sign:new int[]{-1,1}){V root=c.add(right.mul(sign*w*.34F)).sub(up.mul(h*.18F));
                    organ(out,core.id+"_vent_"+sign,2,"",right,null,List.of(new Section(root,w*.05F,d*.12F),
                            new Section(root.add(front.mul(d*.18F)).sub(up.mul(h*.08F)),w*.09F,d*.20F),
                            new Section(root.sub(front.mul(d*.18F)).sub(up.mul(h*(core==TissueCore.TRACHEA?.32F:.16F))),w*.045F,d*.16F)),right,front,b,seed);
                }
            }else if(core==TissueCore.BRANCHIAL_HEART){
                for(int sign:new int[]{-1,1}){V root=c.add(up.mul(h*.24F)).add(right.mul(sign*w*.22F));
                    organ(out,core.id+"_pump_"+sign,0,"",right,null,List.of(new Section(root,w*.07F,d*.09F),new Section(root.sub(up.mul(h*.13F)),w*.12F,d*.15F),new Section(root.sub(up.mul(h*.21F)),w*.07F,d*.08F)),right,front,b,seed);
                }
            }else{
                V root=c.add(up.mul(-h*.08F)).add(right.mul(core==TissueCore.SPLEEN?-w*.24F:0)).add(front.mul(d*.12F));
                organ(out,core.id+"_reservoir",1,"",right,null,List.of(new Section(root,w*.08F,d*.10F),new Section(root.sub(up.mul(h*.14F)),w*.17F,d*.18F),new Section(root.sub(up.mul(h*.25F)),w*.07F,d*.08F)),right,front,b,seed);
            }
        }else if(core==TissueCore.GILL_RAKER&&b.role==1){
            for(int sign:new int[]{-1,1}){
                V sideAxis=sx.mul(sign);
                float level=-.32F;
                shell(out,core,"sieve_"+sign+"_lower",0,up,right.mul(sign),
                    section(c,sideAxis,sy,sz,.39F,level,.27F,h*.075F,w*.054F),
                    section(c,sideAxis,sy,sz,.65F,level,.025F,h*.14F,w*.094F),
                    section(c,sideAxis,sy,sz,.85F,level+.05F,-.25F,h*.108F,w*.062F),
                    section(c,sideAxis,sy,sz,.99F,level+.035F,-.88F,h*.015F,w*.01F));
            }
        }else if(core==TissueCore.EXTRAORAL&&b.role==1){
            for(int sign:new int[]{-1,1}){
                V root=c.add(front.mul(d*.32F)).add(up.mul(sign*h*.13F));
                organ(out,core.id+"_contact_"+sign,0,"",right,null,List.of(new Section(root,w*.18F,h*.06F),
                        new Section(root.add(front.mul(d*.25F)),w*.32F,h*.10F),
                        new Section(root.add(front.mul(d*.48F)),w*.38F,h*.04F)),right,up,b,seed);
            }
        }else if(core.digestive()&&core!=TissueCore.GILL_RAKER&&b.role==(core==TissueCore.CROP?1:0)){
            if(core==TissueCore.CROP){
                V root=c.sub(up.mul(h*.30F)).add(front.mul(d*.10F));
                organ(out,core.id+"_pouch",0,"",right,null,List.of(new Section(root,w*.20F,d*.18F),
                        new Section(root.sub(up.mul(h*.16F)).add(front.mul(d*.14F)),w*.30F,d*.29F),
                        new Section(root.sub(up.mul(h*.27F)),w*.19F,d*.18F)),right,front,b,seed);
            }else if(core==TissueCore.GIZZARD||core==TissueCore.FERMENT){
                boolean crop=core==TissueCore.GIZZARD;
                for(int sign:new int[]{-1,1}){
                    V sideAxis=sx.mul(sign);
                    float along=crop?.11F:-.12F;
                    float r=crop?.16F:.125F;
                    V face=right.mul(sign).sub(up.mul(.4F)).unit();
                    shell(out,core,(crop?"ventral_":"chamber_")+sign,crop?2:1,front,face,
                        section(c,sideAxis,sy,sz,.34F,.10F,along,d*.10F,w*.07F),
                        section(c,sideAxis,sy,sz,.69F,-.13F,along+.05F,d*r,w*.127F),
                        section(c,sideAxis,sy,sz,.755F,-.41F,along+.02F,d*r,w*.155F),
                        section(c,sideAxis,sy,sz,.53F,-.72F,along-.06F,d*.146F,w*.14F),
                        section(c,sideAxis,sy,sz,.05F,-.88F,along-.14F,d*.096F,w*.076F));
                }
            }else if(core==TissueCore.ABSORPTIVE){
                V root=c.sub(up.mul(h*.26F)).add(right.mul(w*.13F));
                organ(out,core.id+"_fold",1,"",right,null,List.of(new Section(root,w*.14F,d*.14F),
                        new Section(root.sub(up.mul(h*.15F)).add(front.mul(d*.16F)),w*.21F,d*.20F),
                        new Section(root.sub(up.mul(h*.20F)).sub(front.mul(d*.17F)),w*.17F,d*.16F)),right,front,b,seed);
            }else if(core==TissueCore.PANCREAS){
                V root=c.sub(up.mul(h*.24F)).sub(right.mul(w*.16F));
                organ(out,core.id+"_lobe",1,"",right,null,List.of(new Section(root,w*.15F,d*.14F),
                        new Section(root.sub(up.mul(h*.13F)).add(front.mul(d*.15F)),w*.19F,d*.18F),
                        new Section(root.sub(up.mul(h*.19F)).add(front.mul(d*.24F)),w*.10F,d*.10F)),right,front,b,seed);
            }else{
                V root=c.sub(up.mul(h*.23F));
                organ(out,core.id+"_pad",2,"",right,null,List.of(new Section(root,w*.30F,d*.28F),
                        new Section(root.sub(up.mul(h*.20F)),w*.44F,d*.41F),
                        new Section(root.sub(up.mul(h*.28F)),w*.35F,d*.30F)),right,front,b,seed);
            }
        }else if(core==TissueCore.TENDON&&limb){
            V sideAxis=sx.mul(side);
            V face=outer.sub(front.mul(.54F)).unit();
            V width=front.add(outer.mul(.54F)).unit();
            // A developed hock sweeping backwards, tapering to a fixed insertion.
            shell(out,core,"cable",2,width,face,
                section(c,sideAxis,sy,sz,.30F,.42F,-.22F,d*.29F,w*.18F),
                section(c,sideAxis,sy,sz,.80F,.24F,-.67F,d*.64F,w*.39F),
                section(c,sideAxis,sy,sz,.96F,.035F,-1.25F,d*.48F,w*.28F),
                section(c,sideAxis,sy,sz,.76F,-.155F,-.93F,d*.24F,w*.17F),
                section(c,sideAxis,sy,sz,.33F,-.38F,-.31F,d*.15F,w*.13F));
        }else if(core==TissueCore.HYDRAULIC&&limb){
            V root=c.add(up.mul(h*.22F));
            organ(out,core.id+"_pressure",2,"",right,null,List.of(new Section(root,w*.44F,d*.44F),
                    new Section(c.add(up.mul(h*.10F)),w*.55F,d*.54F),new Section(c.sub(up.mul(h*.07F)),w*.43F,d*.42F)),right,front,b,seed);
        }else if(core==TissueCore.HYDROSTAT&&(fore&&plan==0||b.role==6&&tailBone(b.path))){
            // A coiled muscular wrist belongs to the receiving limb. It uncoils during its own grab.
            var sections=new ArrayList<Section>();for(int i=0;i<6;i++){
                float t=i/5F,angle=-.35F+(float)Math.PI*1.35F*t,r=Math.min(w,d)*(.17F-.055F*t);
                V point=c.sub(up.mul(h*(.03F+.31F*t))).add(outer.mul(w*.40F*(float)Math.cos(angle))).add(front.mul(d*.40F*(float)Math.sin(angle)));
                sections.add(new Section(point,r,r));
            }organ(out,core.id+"_arm",1,"",right,null,sections,outer,up,b,seed);
        }else if(core==TissueCore.HYDROSTAT&&fore){
            // Quadruped forelimbs mount a compact upper-shoulder muscle ridge instead of wrapping the ankle.
            V root=c.add(outer.mul(w*.34F)).add(up.mul(h*.26F));
            organ(out,core.id+"_arm",1,"",right,null,List.of(new Section(root,w*.18F,d*.18F),
                    new Section(root.sub(up.mul(h*.16F)).add(outer.mul(w*.12F)),w*.20F,d*.20F),
                    new Section(root.sub(up.mul(h*.28F)),w*.10F,d*.10F)),outer,up,b,seed);
        }else if(core==TissueCore.BLADE&&fore){
            float bw=Math.min(w,4.5F),bd=Math.min(d,4.5F),bh=Math.min(h,12F);
            float armY=plan==0?-.32F:.04F;
            V root=c.add(outer.mul(w*.34F)).add(up.mul(bh*.24F));
            organ(out,core.id+"_edge",1,"",right,null,List.of(
                    new Section(root,bw*.20F,bd*.15F),
                    new Section(root.add(up.mul(bh*armY*.55F)).add(outer.mul(bw*.26F)).add(front.mul(bd*.16F)),bw*.24F,bd*.10F),
                    new Section(root.add(up.mul(bh*armY)).add(outer.mul(bw*.12F)).add(front.mul(bd*.28F)),.025F,.035F)),outer,front,b,seed);
        }else if(core==TissueCore.CHELA&&fore){
            V root=c.add(outer.mul(w*.12F)).sub(up.mul(h*.28F));float length=Math.max(w*.85F,Math.min(h*.24F,w*1.35F));
            for(int jaw:new int[]{-1,1}){
                V hinge=root.add(outer.mul(jaw*w*.20F));
                organ(out,core.id+(jaw<0?"_inner":"_outer"),1,"",up,null,List.of(new Section(hinge,w*.14F,d*.15F),
                        new Section(hinge.add(front.mul(length*.50F)).add(outer.mul(jaw*w*.18F)),w*.16F,d*.18F),
                        new Section(hinge.add(front.mul(length*.85F)).add(outer.mul(jaw*w*.08F)),w*.11F,d*.14F),
                        new Section(hinge.add(front.mul(length)).sub(outer.mul(jaw*w*.06F)),w*.08F,d*.09F)),outer,up,b,seed);
            }
        }else if(core==TissueCore.HORN&&b.role==1){
            float hw=Math.min(w*.13F,1.05F),hh=Math.min(h*.11F,.90F);
            V root=c.add(front.mul(d*.20F)).add(up.mul(h*.28F));
            organ(out,core.id+"_crown",0,"",right,null,List.of(
                    new Section(root,hw,hh),
                    new Section(root.add(front.mul(d*.22F)).add(up.mul(h*.08F)),hw*.72F,hh*.70F),
                    new Section(root.add(front.mul(d*.48F)).add(up.mul(h*.12F)),.03F,.03F)),right,up,b,seed);
        }else if(core==TissueCore.PHARYNX&&b.role==1){
            for(int jaw:new int[]{-1,1}){
                V root=c.add(front.mul(d*.24F)).add(up.mul(jaw*h*.12F));
                organ(out,core.id+"_"+jaw,0,"",right,null,List.of(new Section(root,w*.27F,h*.1F),
                        new Section(root.add(front.mul(d*.42F)),w*.22F,h*.09F),
                        new Section(root.add(front.mul(d*.62F)).sub(up.mul(jaw*h*.18F)),w*.08F,h*.06F)),right,up,b,seed);
            }
        }else if(core==TissueCore.SADDLE&&fore){
            V root=c.add(up.mul(h*.35F)).sub(front.mul(d*.25F));
            organ(out,core.id+"_spring",2,"",right,null,List.of(new Section(root,w*.26F,d*.16F),
                    new Section(c.add(up.mul(h*.10F)).sub(front.mul(d*.65F)),w*.48F,d*.22F),
                    new Section(c.sub(up.mul(h*.24F)).sub(front.mul(d*.20F)),w*.28F,d*.18F)),right,front,b,seed);
        }else if(core==TissueCore.CLUB&&fore){
            V root=c.sub(up.mul(h*.12F));
            organ(out,core.id+"_head",1,"",right,null,List.of(new Section(root,w*.27F,d*.26F),
                    new Section(c.sub(up.mul(h*.34F)),w*.38F,d*.34F),
                    new Section(c.sub(up.mul(h*.53F)).add(front.mul(d*.14F)),w*.70F,d*.56F),
                    new Section(c.sub(up.mul(h*.70F)).add(front.mul(d*.12F)),w*.57F,d*.44F)),right,front,b,seed);
        }else if(core==TissueCore.TONGUE&&b.role==1){
            V root=c.add(front.mul(d*.30F)).sub(up.mul(h*.12F));
            organ(out,core.id+"_tether",0,"",right,null,List.of(new Section(root,w*.14F,h*.08F),
                    new Section(root.add(front.mul(d*.85F)),w*.12F,h*.07F),
                    new Section(root.add(front.mul(d*1.65F)),w*.09F,h*.06F),
                    new Section(root.add(front.mul(d*2.4F)),w*.19F,h*.10F)),right,up,b,seed);
        }else if(core==TissueCore.CNIDOCYTE&&fore){
            V root=c.add(up.mul(h*.24F)).add(outer.mul(w*.38F));
            organ(out,core.id+"_battery",1,"",right,null,List.of(new Section(root,w*.20F,d*.21F),
                    new Section(c.add(outer.mul(w*.52F)),w*.28F,d*.30F),
                    new Section(c.sub(up.mul(h*.35F)).add(outer.mul(w*.42F)),w*.20F,d*.20F),
                    new Section(c.sub(up.mul(h*.49F)).add(outer.mul(w*.45F)).add(front.mul(d*.24F)),w*.07F,d*.07F)),right,front,b,seed);
        }
        return out.stream().map(m->TissueSilhouette.fit(b,m)).toList();
    }
    /** Limbless/custom bodies grow a rooted functional socket instead of silently losing the organ. */
    public static List<Mesh> functionalFallback(TissueCore core,Bone body,int plan,long seed){
        if(core.legacy()||body==null||!body.box.usable())return List.of();
        return functional(core,functionalMount(core,body,seed),plan,seed);
    }
    public static Bone functionalMount(TissueCore core,Bone body,long seed){
        boolean sided=core==TissueCore.BLADE||core==TissueCore.CHELA||core==TissueCore.HYDROSTAT||core==TissueCore.CLUB||core==TissueCore.SADDLE||core==TissueCore.CNIDOCYTE;
        int role=core.specialized()?core.socketRole():(core.defensive()||core.colonial()||core.digestive()&&core!=TissueCore.CROP&&core!=TissueCore.GILL_RAKER||core.vital()&&core!=TissueCore.GILL_LAMELLA)?0:switch(core){case HORN,PHARYNX,TONGUE,CROP,EXTRAORAL,GILL_RAKER,GILL_LAMELLA->1;case TENDON,HYDRAULIC->4;default->2;};
        int side=!sided?0:core==TissueCore.BLADE||core==TissueCore.CLUB?TissueOrganLayout.bladeSide(seed):-TissueOrganLayout.bladeSide(seed);
        V c=body.box.centre(),half=body.box.high.sub(body.box.low).mul(sided?.24F:.32F);
        V centre=c.add(body.right.mul(side*span(body.box,body.right)*.38F));
        return new Bone(body.path+"/grown_"+side,role,new Box(centre.sub(half),centre.add(half)),body.up,body.forward,body.right,
                new V(side==0?body.modelCentre.x:side*8,body.modelCentre.y,body.modelCentre.z));
    }
    private static float span(Box box,V direction){return Math.abs(direction.x)*box.span(0)+Math.abs(direction.y)*box.span(1)+Math.abs(direction.z)*box.span(2);}
    private static int longest(Box b){return b.span(0)>b.span(1)&&b.span(0)>b.span(2)?0:b.span(1)>b.span(2)?1:2;}
    private static int principal(V v){return Math.abs(v.x)>Math.abs(v.y)&&Math.abs(v.x)>Math.abs(v.z)?0:Math.abs(v.y)>Math.abs(v.z)?1:2;}
    private static V axis(int a){return a==0?X:a==1?Y:Z;}
    private static float sample(long seed,int index,float lo,float hi){return lo+(hi-lo)*TissueGrowth.sample(seed,index);}
    static boolean legBone(String path) {
        String leaf=CAMEL.matcher(path.substring(path.lastIndexOf('/')+1)).replaceAll("$1_$2").toLowerCase(Locale.ROOT);
        Set<String> words=new HashSet<>(Arrays.asList(BREAKS.split(leaf)));
        return !Collections.disjoint(words,SUPPORT_WORDS);
    }
    private static void envelope(List<Mesh> out,Bone b,long key,int phase,boolean upright) {
        Box box=b.box;int along=longest(box),a=(along+1)%3,c=(along+2)%3;
        V direction=axis(along),across=axis(a),depth=axis(c),centre=box.centre();
        var keys=new ArrayList<List<Section>>();boolean body=b.role==0,tail=b.role==6;
        boolean dominant=phase==1&&b.role>=2&&b.role<=5;
        float lesion=TissueGrowth.sample(key,12)>.5F?1:-1;
        float distal=Math.abs(box.low.get(along))>Math.abs(box.high.get(along))?-1:1;
        for(int stage=0;stage<3;stage++) {
            float g=stage==2?1:stage*.32F;var rings=new ArrayList<Section>();
            for(int ring=0;ring<4;ring++) {
                float t=ring/3F,belly=(float)Math.sin(Math.PI*t);
                V point=centre.add(direction.mul((t-.5F)*box.span(along)));
                float w=box.span(a)*.5F,d=box.span(c)*.5F;
                if(body) {
                    // A high shoulder and narrow waist, rather than an inflated barrel.
                    float front=direction.dot(b.forward)>0?t:1-t;
                    // +Y usually descends from an upright shoulder. Four-footed
                    // trunks instead use the actual local forward direction.
                    int frontRing=direction.dot(b.forward)>0?3-ring:ring;
                    float shoulder=upright?new float[]{.75F,1,.25F,0}[ring]:new float[]{.25F,1,.2F,0}[frontRing];
                    float profile=upright?new float[]{1.12F,1.22F,.80F,.94F}[ring]
                            :new float[]{1.02F,1.22F,.84F,.86F}[frontRing];
                    float thickness=1+.12F*shoulder;
                    w*=1+((Math.abs(across.dot(b.right))>.65F?profile:thickness)-1)*g;
                    d*=1+((Math.abs(depth.dot(b.right))>.65F?profile:thickness)-1)*g;
                    if(!upright)point=point.add(b.up.mul(box.span(principal(b.up))*.10F*shoulder*g));
                } else if(!tail) {
                    int r=distal>0?ring:3-ring;
                    float[] profile=dominant?new float[]{1.08F,1.32F,.74F,1.02F}:new float[]{1,.98F,.65F,.86F};
                    w*=1+(profile[r]-1)*g;d*=1+(profile[r]-1)*.62F*g;
                    // Preserve sockets and contact points; a real elbow/ankle remains thin.
                    point=point.add(across.mul(lesion*box.span(a)*(dominant?.085F:.035F)*g*belly));
                    point=point.add(b.forward.mul(box.span(along)*(r==1?-.09F:r==2?.035F:0)*g));
                } else {w*=1-.25F*g*t;d*=1-.25F*g*t;}
                rings.add(new Section(point,w,d));
            }keys.add(rings);
        }
        out.add(loft("tissue_"+b.path,true,phase,"",X,null,keys,across,depth,b.up,b.forward,key));
    }
    private static void head(List<Mesh> out,Bone b,long key,boolean organs,BodyPlan shape,TissueCore core) {
        Box box=b.box;V centre=box.centre();int along=principal(b.forward),vertical=principal(b.up);
        if(along==vertical){envelope(out,b,key,0,false);return;}
        int across=3-along-vertical;V forward=axis(along).mul(Math.signum(b.forward.get(along)));
        V down=axis(vertical).mul(-Math.signum(b.up.get(vertical))),right=axis(across);
        float width=box.span(across)*.5F,depth=box.span(along)*.5F,height=box.span(vertical)*.5F;
        boolean radial=shape==BodyPlan.RADIAL,biped=shape==BodyPlan.UPRIGHT;
        V hinge=centre.sub(forward.mul(depth*.8F)).add(down.mul(height*.32F));
        if(biped) {
            // A continuous cervical sleeve joins the actual neck plane to the
            // split cranium. Jaw opening cannot expose an empty gap underneath it.
            V lower=centre.add(down.mul(height*.99F)).sub(forward.mul(depth*.15F));
            V upper=centre.add(down.mul(height*.05F)).sub(forward.mul(depth*.25F));
            var neck=List.of(new Section(lower,width*.34F,depth*.30F),new Section(upper,width*.40F,depth*.35F));
            out.add(loft("tissue_neck",true,0,"",X,null,List.of(neck,neck,neck),right,forward,b.up,b.forward,key));
        }
        if(biped)splitSkull(out,b,key,centre,right,down,forward,width,height,depth);
        for(boolean jaw:new boolean[]{false,true}) {
            if(biped&&!jaw)continue;
            var keys=new ArrayList<List<Section>>();
            for(int stage=0;stage<3;stage++) {
                float g=stage==2?1:stage*.32F;var rings=new ArrayList<Section>();
                for(int ring=0;ring<3;ring++) {
                    float t=ring/2F;
                    float stretch=(radial?-.08F:biped?.18F:sample(key,21,.30F,.48F))*g*t;
                    float h=height*(jaw?.30F:.70F)*(1-(jaw?.28F:radial?.46F:.35F)*g*t);
                    V p=centre.add(forward.mul((t*2-1)*depth+depth*stretch));
                    p=p.add(down.mul(height*(jaw?.70F:-.30F)+(jaw?.22F:-.10F)*height*g*t));
                    float taper=radial?.57F:biped?.38F:.42F;
                    rings.add(new Section(p,width*(1+g*(.16F-taper*t)),h));
                }keys.add(rings);
            }
            float[][] pivots={hinge.array(),hinge.array(),hinge.array()};
            out.add(loft(jaw?"mandible":"skull",true,0,jaw?"jaw":"",forward.cross(down).unit(),pivots,keys,right,down,b.up,b.forward,key));
        }
        if(!organs)return;
        // The visible mouth is a recessed volume. Teeth grow from its palate,
        // not as a pair of barely visible needles under an opaque head cube.
        organ(out,"palate",0,"",X,null,List.of(
                new Section(centre.sub(forward.mul(depth*.7F)).add(down.mul(height*.38F)),width*.72F,height*.10F),
                new Section(centre.add(forward.mul(depth*1.25F)).add(down.mul(height*.30F)),width*.72F,height*.10F)),right,down,b,key);
        for(int side:new int[]{-1,1})for(int tooth=0;tooth<(radial?1:2);tooth++) {
            var keys=new ArrayList<List<Section>>();
            for(int stage=0;stage<3;stage++) {
                float g=stage*.5F;
                V root=centre.add(forward.mul(depth*(.58F+tooth*.48F)*g)).add(right.mul(side*width*.68F)).add(down.mul(height*.04F));
                keys.add(List.of(new Section(root,Math.max(.03F,width*.15F*g),Math.max(.03F,depth*.18F*g)),
                        new Section(root.add(down.mul(height*(tooth==0?.62F:.48F)*g)).add(forward.mul(depth*.09F*g)),.025F,.025F)));
            }
            V socket=centre.sub(forward.mul(depth*.8F)).add(right.mul(side*width*.5F));
            float[][] sockets={socket.array(),socket.array(),socket.array()};
            out.add(loft("fang_"+side+"_"+tooth,false,0,biped?"split":"",biped?down.mul(-side):X,biped?sockets:null,keys,right,forward,b.up,b.forward,key));
        }
        // A pair of swept cheek blades is rooted inside the skull and frames
        // the jaw. The centre of the face stays readable between them.
        float cheek=core==TissueCore.JAW?1:.48F;
        for(int side:new int[]{-1,1}) {
            V socket=centre.sub(forward.mul(depth*.8F)).add(right.mul(side*width*.5F));
            float[][] sockets={socket.array(),socket.array(),socket.array()};
            organ(out,"cheek_blade_"+side,0,biped?"split":"",biped?down.mul(-side):X,biped?sockets:null,List.of(
                new Section(centre.add(right.mul(side*width*.7F)).sub(forward.mul(depth*.35F)),width*.34F*cheek,height*.55F*cheek),
                new Section(centre.add(right.mul(side*width*(.7F+((radial?1.40F:1.05F)-.7F)*cheek))).add(forward.mul(depth*(radial?.85F:.48F)*cheek)).sub(down.mul(height*.12F)),width*.24F*cheek,height*.40F*cheek),
                new Section(centre.add(right.mul(side*width*(radial?.60F:biped?.92F:.72F))).add(forward.mul(depth*(.35F+((radial?1.95F:biped?1.15F:1.46F)-.35F)*cheek))).add(down.mul(height*(biped?.95F:.5F)*cheek)),.025F,.025F)),right,down,b,key);
        }
    }
    private static void splitSkull(List<Mesh> out,Bone b,long key,V centre,V right,V down,V forward,float width,float height,float depth) {
        for(int side:new int[]{-1,1}) {
            var keys=new ArrayList<List<Section>>();
            for(int stage=0;stage<3;stage++) {
                float g=stage==2?1:stage*.32F;var rings=new ArrayList<Section>();
                for(int r=0;r<3;r++) {
                    float t=r*.5F;
                    V p=centre.add(forward.mul((t*2-1)*depth+depth*.18F*g*t))
                            .add(right.mul(side*width*(.5F+.20F*g*t)))
                            .add(down.mul(height*(-.30F-.10F*g*t)));
                    rings.add(new Section(p,width*.5F*(1-.30F*g*t),height*.70F*(1-.35F*g*t)));
                }
                keys.add(rings);
            }
            V pivot=centre.sub(forward.mul(depth*.8F)).add(right.mul(side*width*.5F));
            float[][] pivots={pivot.array(),pivot.array(),pivot.array()};
            out.add(loft(side<0?"skull":"skull_lobe",true,0,"split",down.mul(-side),pivots,keys,right,down,b.up,b.forward,key));
        }
    }
    private static float[][] gland(List<Mesh> out,Bone b,long seed) {
        Box box=b.box;V centre=box.centre(),normal=b.right.unit().mul(TissueOrgans.dominantArm(seed)==3?1:-1);
        float radius=Math.min(box.span(principal(b.up)),box.span(principal(b.forward)))*.17F;
        radius=com.codex.blacklight.forge.WingMath.clamp(radius,.3F,1.25F);
        float extent=box.span(principal(normal))*.5F;var keys=new ArrayList<List<Section>>();float[][] outlet=new float[3][];
        V across=b.forward.unit(),depth=normal.cross(across).unit();
        for(int stage=0;stage<3;stage++) {
            float g=stage*.5F;
            V root=centre.add(normal.mul(extent*(.82F+.16F*g))).add(b.up.mul(box.span(principal(b.up))*.1F));
            V lip=root.add(normal.mul(radius*.30F*g));outlet[stage]=lip.array();
            keys.add(List.of(new Section(root.sub(normal.mul(radius*.8F*g)),Math.max(.04F,radius*g),Math.max(.04F,radius*g)),
                    new Section(lip,Math.max(.03F,radius*.65F*g),Math.max(.03F,radius*.55F*g))));
        }
        out.add(loft("tendril_gland",false,0,"",X,null,keys,across,depth,b.up,b.forward,seed));return outlet;
    }
    private static void carapace(List<Mesh> out,Bone b,long key,boolean upright,TissueCore core) {
        Box box=b.box;V along=(upright?b.up:b.forward).unit(),normal=(upright?b.forward.mul(-1):b.up).unit(),across=b.right.unit();
        float extent=box.span(principal(normal))*.5F,width=box.span(principal(across))*.5F,length=box.span(principal(along));
        float plate=core==TissueCore.CARAPACE?1:.50F,crest=core==TissueCore.CREST?1:.22F;
        // Two large overlapping scapular plates grow out of a buried, broad
        // base. Their wedge profile carries the silhouette; no floating lid.
            for(int side:new int[]{-1,1}) {
            float asym=side==(TissueGrowth.sample(key,29)>.5F?1:-1)?1.05F:.93F;
            V c=box.centre().add(across.mul(side*width*(upright?.35F:.30F))).add(normal.mul(extent*.15F));
            float plateW=upright?Math.min(width*.36F,2.5F):Math.min(width*.22F,1.35F);
            float plateW2=upright?Math.min(width*.40F,2.8F):Math.min(width*.26F,1.55F);
            float plateW3=upright?Math.min(width*.24F,1.8F):Math.min(width*.15F,0.95F);
            float plateD=Math.min(upright?1.15F:.85F,extent*.12F*plate),plateD3=Math.min(upright?1.0F:.70F,extent*.10F*plate),plateLen=Math.min(length,16F);
            organ(out,"scapular_plate_"+side,0,"",X,null,List.of(
                    new Section(c.sub(along.mul(plateLen*.26F)).add(normal.mul(extent*(upright?.58F:.48F))),plateW,plateD),
                    new Section(c.add(along.mul(plateLen*.08F)).add(normal.mul(extent*((upright?.70F:.56F)+.07F*asym*plate))),plateW2,plateD),
                    new Section(c.add(along.mul(plateLen*.28F)).add(normal.mul(extent*(upright?.64F:.50F))),plateW3,plateD3)),across,normal,b,key);
            // Only two load-bearing crests, swept rearward from the shoulder.
            V root=c.add(along.mul(plateLen*.06F)).add(normal.mul(extent*.88F));
            float crestW=Math.min(width*.22F,1.4F),crestD=Math.min(extent*.24F,1.4F);
            float crestRise1=Math.min(extent*.30F*asym*crest,1.8F),crestRise2=Math.min(extent*.52F*asym*crest,2.8F);
            float crestLen=Math.min(length,14F);
            organ(out,"shoulder_crest_"+side,1,"",X,null,List.of(
                    new Section(root,crestW*(.55F+.45F*crest),crestD*(.55F+.45F*crest)),
                    new Section(root.sub(along.mul(crestLen*.08F*crest)).add(normal.mul(crestRise1)),Math.min(width*.18F,1.2F)*(.55F+.45F*crest),Math.min(extent*.17F,1.1F)),
                    new Section(root.sub(along.mul(crestLen*.20F*crest)).add(normal.mul(crestRise2)),Math.min(width*.07F,.55F),Math.min(extent*.07F,.55F))),across,normal,b,key);
        }
    }
    private static void ribCage(List<Mesh> out,Bone b,long key,boolean upright,TissueCore core) {
        Box box=b.box;V along=(upright?b.up:b.forward).unit(),normal=(upright?b.forward.mul(-1):b.up).unit(),right=b.right.unit();
        float width=box.span(principal(right))*.5F,height=box.span(principal(normal))*.5F,length=box.span(principal(along));
        // Secondary ribs leave the flanks and limb gaps readable. Only the
        // armour lineage develops a second pair; every host is not every kit.
        int pairs=core==TissueCore.CARAPACE?2:1;
        for(int side:new int[]{-1,1})for(int rib=0;rib<pairs;rib++) {
            V c=box.centre().add(along.mul((rib-(pairs-1)*.5F)*length*.32F));
            float ribDepth=Math.min(1.55F,height*.13F);
            float w=width*(rib==0?.88F:.95F),thickness=com.codex.blacklight.forge.WingMath.clamp(length*.034F,.20F,.52F);
            organ(out,"costal_arch_"+side+"_"+rib,1,"",X,null,List.of(
                    new Section(c.add(right.mul(side*w*.62F)).add(normal.mul(height*.76F)),thickness,ribDepth),
                    new Section(c.add(right.mul(side*w*.94F)).add(normal.mul(height*.20F)),thickness,ribDepth*.85F),
                    new Section(c.add(right.mul(side*w*.84F)).sub(normal.mul(height*.22F)).add(along.mul(length*.06F)),thickness*.65F,ribDepth*.55F)),along,right,b,key);
        }
    }
    private static void extremity(List<Mesh> out,Bone b,long key,int phase,boolean upright,int donorPlan) {
        Box box=b.box;int a=longest(box);V direction=axis(a),centre=box.centre();
        // Choose the end farthest from the real joint (local origin), including
        // horizontal spider legs and rotated limbs rather than assuming +Y.
        float sign=Math.abs(box.low.get(a))>Math.abs(box.high.get(a))?-1:1;
        direction=direction.mul(sign);int u=(a+1)%3,v=(a+2)%3;
        V across=axis(u),depth=axis(v);float width=box.span(u)*.5F,length=box.span(a);
        boolean dominant=phase==1;
        boolean claw=donorPlan==2||dominant||TissueGrowth.sample(key,43)>.65F;int digits=donorPlan==2?2:claw?3:1;
        boolean planted=(!upright&&b.role>=2&&b.role<=5&&!wingBone(b.path))||(direction.dot(b.up)<-.28F&&(b.role>=4||legBone(b.path)));
        if(planted){across=b.right.unit();depth=b.up.unit().mul(-1);}
        for(int digit=0;digit<digits;digit++) {
            var keys=new ArrayList<List<Section>>();float spread=(digit-(digits-1)*.5F)*width*(planted?.62F:.42F);
            for(int stage=0;stage<3;stage++) {
                float g=stage==2?1:stage*.32F;
                V root=centre.add(direction.mul(length*.31F)).add(across.mul(spread*g));
                float radius=Math.max(.025F,width*(claw?.32F:.62F)*g);
                if(planted) {
                    // Toes sweep along the ground from a real distal joint. No
                    // growth may extend below the original support plane.
                    float toeRadius=Math.max(.025F,width*(claw?.24F:.44F)*g);
                    keys.add(List.of(new Section(root,toeRadius,Math.max(.025F,width*.22F*g)),
                            new Section(root.add(b.forward.mul((width*1.05F+length*.16F)*(dominant?1.2F:1)*g)).add(direction.mul(length*.06F*g)),toeRadius*.85F,Math.max(.025F,width*.17F*g)),
                            new Section(root.add(b.forward.mul((width*1.5F+length*.25F)*(dominant?1.2F:1)*g)).add(direction.mul(length*.12F*g)),Math.max(.025F,toeRadius*.40F),Math.max(.025F,width*.08F*g))));
                } else keys.add(List.of(new Section(root,radius,Math.max(.025F,box.span(v)*.25F*g)),
                        new Section(root.add(direction.mul(length*.20F*g)).sub(depth.mul(width*.75F*g)),radius*.88F,Math.max(.025F,radius*.70F)),
                        new Section(root.add(direction.mul(length*(dominant?.40F:.30F)*g)).sub(depth.mul(width*.45F*g)),Math.max(.025F,radius*.38F),Math.max(.025F,radius*.30F))));
            }
            float[][] pivots=new float[3][];
            for(int k=0;k<3;k++)pivots[k]=keys.get(k).get(0).centre.array();
            V hinge=planted?b.forward.cross(b.up).unit():across;
            out.add(loft((claw?"claw_":"blade_")+digit,false,phase,planted?"toe":"hook",hinge,pivots,keys,across,depth,b.up,b.forward,key));
        }
        if(dominant) {
            V side=b.right.unit().mul(b.role==3?1:-1),back=b.forward.unit().mul(-1);
            V root=centre.sub(direction.mul(length*.20F)).add(side.mul(box.span(principal(side))*.38F));
            organ(out,"ulnar_blade",phase,"",X,null,List.of(
                    new Section(root,width*.55F,width*.55F),
                    new Section(root.add(direction.mul(length*.18F)).add(back.mul(width*.95F)),width*.42F,width*.62F),
                    new Section(root.add(direction.mul(length*.40F)).add(back.mul(width*1.35F)),width*.10F,width*.12F)),side,back,b,key);
        }
    }
    /** A small authored vocabulary of organs, fitted procedurally to native
     * bones. These are coherent surfaces, not random boxes on a host AABB. */
    private static void organ(List<Mesh> out,String name,int phase,String motion,V hinge,float[][] pivots,
            List<Section> mature,V across,V depth,Bone b,long seed) {
        var keys=new ArrayList<List<Section>>();V root=mature.get(0).centre;
        for(int stage=0;stage<3;stage++) {
            float g=stage==2?1:stage*.32F;var rings=new ArrayList<Section>();
            for(var s:mature)rings.add(new Section(root.add(s.centre.sub(root).mul(g)),Math.max(.015F,s.width*g),Math.max(.015F,s.depth*g)));
            keys.add(rings);
        }
        out.add(loft(name,false,phase,motion,hinge,pivots,keys,across,depth,b.up,b.forward,seed));
    }
    private static Mesh loft(String name,boolean skin,int phase,String motion,V hinge,float[][] pivots,
            List<List<Section>> keys,V a,V b,V up,V forward,long seed) {
        if(!skin&&keys.get(0).size()==3)keys=smooth(keys);
        if(!skin)return blocks(name,phase,motion,hinge,pivots,keys,a,b,up,forward,seed);
        int sections=keys.get(0).size();float[][] stages=new float[3][sections*8*3];
        for(int k=0;k<3;k++)for(int r=0;r<sections;r++) {
            // Cuboid skin sections have one swell per ring and square corners.
            var section=keys.get(k).get(r);
            float grow=k==2?1:.45F;
            float swell=k==0?1:1+(.07F+TissueGrowth.sample(seed,r*8+400)*.07F)*grow*(r==0||r==sections-1?.4F:1);
            for(int s=0;s<8;s++){
                float x=Math.copySign(1,RING[s][0]),y=Math.copySign(1,RING[s][1]);
                writePoint(stages[k],(r*8+s)*3,section.centre,a,x*section.width*swell,b,y*section.depth*swell);
            }
        }
        var faces=new ArrayList<float[]>((sections-1)*8+6);
        for(int r=0;r<sections-1;r++)for(int s=0;s<8;s++) {
            int index=r*8+s,next=r*8+(s+1)%8;
            V outward=a.mul((RING[s][0]+RING[(s+1)%8][0])*.5F).add(b.mul((RING[s][1]+RING[(s+1)%8][1])*.5F));
            int material=material(name,skin,r,s,sections,outward,up,forward);
            float start=.08F+.34F*TissueGrowth.sample(seed,s/2+r*13);
            addFace(faces,stages[2],index,index+8,next+8,next,outward,material,start,Math.min(.94F,start+.38F));
        }
        for(int side=0;side<2;side++){
            int end=side==0?0:sections-1,base=end*8;
            V direction=keys.get(2).get(end).centre.sub(keys.get(2).get(end==0?1:sections-2).centre);
            int mat=name.contains("gland")||name.equals("palate")?6:name.startsWith("fang")?4
                    :name.equals("mandible")?2:name.startsWith("skull")&&end==0?0:3;
            for(int[] cap:CAPS)
                addFace(faces,stages[2],base+cap[0],base+cap[1],base+cap[2],base+cap[3],direction,mat,.15F,.58F);
        }
        return new Mesh(name,skin,phase,motion,hinge.array(),pivots,stages,faces.toArray(float[][]::new));
    }
    /** Minecraft-style organ: every span between two sections is one oriented
     * cuboid, pixel snapped and stepping down toward the tip, like the rotated
     * cubes of a Blockbench horn. The shared layout of eight-vertex rings along
     * the centre line is kept (two rings per block), so growth, hypertrophy,
     * bending and tongue fitting keep reading root and tip from the same slots. */
    private static Mesh blocks(String name,int phase,String motion,V hinge,float[][] pivots,
            List<List<Section>> keys,V a,V b,V up,V forward,long seed) {
        int sections=keys.get(0).size(),spans=Math.max(1,sections-1);
        boolean pointed=pointed(name);
        var mature=keys.get(2);
        float[] matureW=new float[spans],matureD=new float[spans];
        for(int s=0;s<spans;s++){
            var low=mature.get(s);var high=mature.get(Math.min(sections-1,s+1));
            // A chunky block reads better than a needle at native pixel density.
            matureW[s]=snap((low.width*.62F+high.width*.38F)*1.18F);
            matureD[s]=snap((low.depth*.62F+high.depth*.38F)*1.18F);
            if(s>0){matureW[s]=Math.min(matureW[s],Math.max(matureW[s-1],snap(low.width*1.18F)));matureD[s]=Math.min(matureD[s],Math.max(matureD[s-1],snap(low.depth*1.18F)));}
        }
        float[][] stages=new float[3][spans*2*8*3];
        V[] centres=new V[spans];V[] axes=new V[spans];
        for(int k=0;k<3;k++){
            var stage=keys.get(k);
            for(int s=0;s<spans;s++){
                V p0=stage.get(s).centre,p1=stage.get(Math.min(sections-1,s+1)).centre;
                V delta=p1.sub(p0);float extent=delta.length();
                V axis;
                if(extent>.02F)axis=delta.mul(1/extent);
                else{
                    V matureAxis=mature.get(Math.min(sections-1,s+1)).centre.sub(mature.get(s).centre);
                    axis=matureAxis.length()>.02F?matureAxis.unit():a.cross(b).unit();
                }
                V u=a.sub(axis.mul(a.dot(axis)));if(u.length()<.05F)u=b.cross(axis);u=u.unit();
                V v=axis.cross(u).unit();if(v.dot(b)<0)v=v.mul(-1);
                float ratio=matureW[s]<=0?0:Math.max(0,Math.min(1.2F,stage.get(s).width/Math.max(.015F,mature.get(s).width)));
                float ratioD=matureD[s]<=0?0:Math.max(0,Math.min(1.2F,stage.get(s).depth/Math.max(.015F,mature.get(s).depth)));
                float hw=matureW[s]*ratio,hd=matureD[s]*ratioD;
                // Neighbouring blocks overlap a little at the joint, so a bent
                // horn shows a stepped elbow instead of a wedge-shaped gap.
                float overlap=s<spans-1?Math.min(Math.max(hw,hd)*.55F,extent*.35F):0;
                V start=p0,end=p1.add(axis.mul(overlap));
                if(k==2){centres[s]=start.add(end).mul(.5F);axes[s]=axis;}
                for(int ring=0;ring<2;ring++){
                    V c=ring==0?start:end;
                    float ringTaper=pointed&&!name.contains("chela")&&s==spans-1&&ring==1?.28F:1F;
                    for(int i=0;i<8;i++){
                        float x=SQUARE[i][0],y=SQUARE[i][1];
                        int index=((s*2+ring)*8+i)*3;
                        writePoint(stages[k],index,c,u,x*hw*ringTaper,v,y*hd*ringTaper);
                    }
                }
            }
        }
        if(motion.equals("toe"))for(int k=0;k<3;k++){
            // Planted toes keep the sole of the smooth form: no block may sink below the native foot contact plane.
            float limit=-Float.MAX_VALUE;for(var s:keys.get(k))limit=Math.max(limit,s.centre.y+Math.abs(a.y)*s.width+Math.abs(b.y)*s.depth);
            for(int i=1;i<stages[k].length;i+=3)stages[k][i]=Math.min(stages[k][i],limit);
        }
        var faces=new ArrayList<float[]>(spans*10);
        for(int s=0;s<spans;s++){
            int r0=s*2*8,r1=r0+8;boolean tip=s==spans-1&&spans>1;
            for(int i=0;i<8;i++){
                int a0=r0+i,a1=r1+i,b1=r1+(i+1)%8,b0=r0+(i+1)%8;
                V outward=faceOffset(stages[2],a0*3,a1*3,b1*3,b0*3,centres[s]);
                addFace(faces,stages[2],a0,a1,b1,b0,outward,blockMaterial(name,pointed,tip,s,i/2),.22F,.60F);
            }
            addFace(faces,stages[2],r0,r0+2,r0+4,r0+6,axes[s].mul(-1),pointed&&!tip?3:blockMaterial(name,pointed,false,s,4),.15F,.58F);
            addFace(faces,stages[2],r1,r1+2,r1+4,r1+6,axes[s],blockMaterial(name,pointed,tip,s,5),.15F,.58F);
        }
        return new Mesh(name,false,phase,motion,hinge.array(),pivots,stages,faces.toArray(float[][]::new));
    }
    /** Corner/edge ring of a square block: corners at even slots, edge midpoints at odd slots. */
    private static final float[][] SQUARE={{-1,-1},{0,-1},{1,-1},{1,0},{1,1},{0,1},{-1,1},{-1,0}};
    /** Half extents snap to the quarter/half pixel grid of native mob cubes. */
    private static float snap(float half){
        float step=half<.6F?.25F:.5F;
        return Math.max(.25F,Math.round(half/step)*step);
    }
    private static boolean pointed(String name){
        for(String word:new String[]{"blade","claw","fang","horn","crest","quill","chela","spike","spine","barb","hook","talon","edge","crown"})
            if(name.contains(word))return true;
        return false;
    }
    /** face 0..3 are the four sides (-depth, +across, +depth, -across), 4 root cap, 5 tip cap.
     * Atlas: 1 red flesh, 2 dark flesh, 3 charcoal plate, 4 bone, 5 pale flesh, 6 near black, 7 grey. */
    private static int blockMaterial(String name,boolean pointed,boolean tip,int span,int face){
        if(name.equals("palate"))return 6;
        if(name.startsWith("osteoderm_dermal_plate_"))return face==5?4:face==2?7:face==0?6:3;
        if(name.startsWith("gill_lamella_operculum_"))return face==5?1:face==2?3:face==0?2:span%2==0?2:1;
        if(name.startsWith("fang"))return 4;
        if(name.contains("gland"))return 2;
        if(name.startsWith("costal"))return face==1?6:face==3?6:3;
        if((name.contains("cutting_blade")||name.contains("ramming_horn"))&&pointed&&tip)return face==1?2:face==3?6:3;
        // Bleached horn/claw tips over a charcoal shaft, like vanilla goat horns.
        if(pointed&&tip)return face==4?3:4;
        if(face>=4)return 3;
        // One wet blood seam along the inner edge; the rest alternates plate bands.
        if(face==1)return (pointed&&span==1)?6:2;
        return span%2==0?3:face==3?6:3;
    }
    /** Three authored sections become five on the quadratic through them: horns,
     * claws and plates read as curved, tapering forms instead of faceted wedges. */
    private static List<List<Section>> smooth(List<List<Section>> keys) {
        var result=new ArrayList<List<Section>>();
        for(var stage:keys) {
            Section p0=stage.get(0),p1=stage.get(1),p2=stage.get(2);var rings=new ArrayList<Section>();
            for(float t:new float[]{0,.25F,.5F,.75F,1}) {
                // Lagrange basis on t=0,.5,1 passes exactly through the authored keys.
                float l0=2*(t-.5F)*(t-1),l1=-4*t*(t-1),l2=2*t*(t-.5F);
                V c=p0.centre.mul(l0).add(p1.centre.mul(l1)).add(p2.centre.mul(l2));
                float lo=Math.min(p0.width,Math.min(p1.width,p2.width)),hi=Math.max(p0.width,Math.max(p1.width,p2.width));
                float w=Math.max(lo,Math.min(hi,p0.width*l0+p1.width*l1+p2.width*l2));
                lo=Math.min(p0.depth,Math.min(p1.depth,p2.depth));hi=Math.max(p0.depth,Math.max(p1.depth,p2.depth));
                float d=Math.max(lo,Math.min(hi,p0.depth*l0+p1.depth*l1+p2.depth*l2));
                rings.add(new Section(c,w,d));
            }
            result.add(rings);
        }
        return result;
    }
    private static int material(String name,boolean skin,int ring,int side,int sections,V outward,V up,V forward) {
        if(!skin) {
            if(name.equals("palate"))return 6;
            if(name.startsWith("fang"))return 4;
            if(name.contains("gland"))return 2;
            if(name.startsWith("costal"))return side==2||side==6?2:7;
            // A narrow blood groove distinguishes the cutting edge from the
            // broad charcoal face; no uniformly ivory claws or red boxing gloves.
            return side==1||side==5?2:side==3?2:3;
        }
        if(name.startsWith("skull"))return ring==0&&side==7?0:outward.dot(up)<-.4F?6:side==3||side==7?2:3;
        if(name.equals("mandible"))return outward.dot(up)>.4F?6:side==1||side==5?2:3;
        // Keep torn islands of original hide, especially around joint sockets.
        // Most mature coverage is dark structural tissue, with flesh confined
        // to the exposed channels between those structures.
        if(ring==0&&side==7)return 0;
        if(outward.dot(up)>.45F||outward.dot(forward)<-.55F)return 3;
        return side==1||side==5?2:side==2||side==6?2:3;
    }
    private static final int[][] CAPS={{0,1,2,3},{0,3,4,7},{7,4,5,6}};
    private static void writePoint(float[] vertices,int i,V centre,V a,float x,V b,float y){
        vertices[i]=centre.x+a.x*x+b.x*y;
        vertices[i+1]=centre.y+a.y*x+b.y*y;
        vertices[i+2]=centre.z+a.z*x+b.z*y;
    }
    private static V faceOffset(float[] v,int a,int b,int c,int d,V centre){
        return new V((v[a]+v[b]+v[c]+v[d])*.25F-centre.x,
                (v[a+1]+v[b+1]+v[c+1]+v[d+1])*.25F-centre.y,
                (v[a+2]+v[b+2]+v[c+2]+v[d+2])*.25F-centre.z);
    }
    /** Winding is fixed by the mature pose. Avoid building a temporary polygon
     * and seven short-lived vectors for every face in every growth layout. */
    private static void addFace(List<float[]> faces,float[] v,int a,int b,int c,int d,V outward,int material,float start,float end) {
        int i=a*3,j=b*3,k=c*3;
        float ux=v[j]-v[i],uy=v[j+1]-v[i+1],uz=v[j+2]-v[i+2];
        float vx=v[k]-v[i],vy=v[k+1]-v[i+1],vz=v[k+2]-v[i+2];
        float dot=(uy*vz-uz*vy)*outward.x+(uz*vx-ux*vz)*outward.y+(ux*vy-uy*vx)*outward.z;
        if(dot<0){int tmp=b;b=d;d=tmp;}
        faces.add(new float[]{a,b,c,d,material,start,end});
    }
}
