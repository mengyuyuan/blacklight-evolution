package com.codex.blacklight.infection;

import java.util.Arrays;
import static com.codex.blacklight.infection.TissueMorphogenesis.*;

/** Coordinated attachment, organ volume and tip development. Original mature
 * keys and topology stay immutable; all changes live in the real bone frame. */
public final class TissueHypertrophy {
    private record Growth(float root,float core,float tip,float vigor) {}
    private TissueHypertrophy() {}
    public static Mesh extend(Bone bone,Mesh mesh) { return extend(bone,mesh,0); }
    public static Mesh extend(Bone bone,Mesh mesh,long seed) {
        float[][] keys=Arrays.copyOf(mesh.stages(),5);
        // The bind frame, support plane and ring centres do not depend on growth stage.
        boolean support=planted(bone);
        float floor=support?bone.box().centre().dot(bone.up())-span(bone.box(),bone.up())*.5F:0F;
        float[] mature=mesh.stages()[2];
        boolean skin=mesh.skin()||bone.role()==1;
        boolean followsSurface=!skin&&(mesh.name().equals("tendril_gland")
                ||mesh.name().startsWith("scapular_plate")||mesh.name().startsWith("costal_arch"));
        // Skin follows the native surface directly. Only new organs need
        // the cross-section centres and axes used for radial expansion.
        V[] centres=skin?null:new V[mature.length/24];
        float length=0;
        if(!skin)for(int ring=0;ring<centres.length;ring++){
            centres[ring]=centre(mature,ring);
            if(ring>0)length+=centres[ring].sub(centres[ring-1]).length();
        }
        V across=skin?null:ringAxis(mature,0),depth=skin?null:ringAxis(mature,1);
        for(int stage=1;stage<=2;stage++) {
            Growth growth=growth(stage==1?.5F:1,seed,bone.role(),mesh.phase());
            float[] grown=new float[mature.length];
            V developed=null;
            // The organ socket is a property of the growth stage, not of the ring.
            V socket=skin||followsSurface||centres.length==0?null:surface(bone,centres[0],growth,seed);
            float width=0,thickness=0;
            for(int i=0;i<grown.length;i+=3) {
                V p=point(mature,i);
                if(skin)p=surface(bone,p,growth,seed);
                else {
                    int ring=i/24;
                    V section=centres[ring];
                    // All eight vertices of a ring share its animated cross-section.
                    if(i%24==0){
                        float t=ring/(float)(centres.length-1);
                        developed=followsSurface?surface(bone,section,growth,seed)
                                :organCentre(bone,mesh,centres[0],section,t,length,growth,socket,support);
                        float belly=(float)Math.sin(Math.PI*t);
                        width=1+(.24F*growth.root+.16F*growth.core*belly)*growth.vigor;
                        thickness=1+(.23F*growth.root+.17F*growth.core*belly)*growth.vigor;
                    }
                    p=offset(developed,across,distance(p,section,across)*width,
                            depth,distance(p,section,depth)*thickness);
                }
                if(support)p=offset(p,bone.up(),Math.max(0,floor-p.dot(bone.up())));
                put(grown,i,p);
            }
            keys[stage+2]=grown;
        }
        float[][] pivots=extendPoints(mesh.pivots(),bone,seed,mesh.phase());
        return new Mesh(mesh.name(),mesh.skin(),mesh.phase(),mesh.motion(),mesh.axis(),pivots,keys,mesh.faces());
    }
    public static float[][] extendPoints(float[][] original,Bone bone) { return extendPoints(original,bone,0); }
    public static float[][] extendPoints(float[][] original,Bone bone,long seed) { return extendPoints(original,bone,seed,0); }
    private static float[][] extendPoints(float[][] original,Bone bone,long seed,int phase) {
        if(original==null)return null;
        float[][] points=Arrays.copyOf(original,5);
        V p=new V(original[2][0],original[2][1],original[2][2]);
        for(int stage=1;stage<=2;stage++) {
            V result=surface(bone,p,growth(stage==1?.5F:1,seed,bone.role(),phase),seed);
            points[stage+2]=new float[]{bounded(result.x()),bounded(result.y()),bounded(result.z())};
        }
        return points;
    }
    /** The attachment develops before the organ belly, and reach follows mass.
     * A saved genotype sets only small coherent variations, never frame noise. */
    private static Growth growth(float amount,long seed,int role,int phase) {
        float a=com.codex.blacklight.forge.WingMath.clamp(amount,0,1);
        float vigor=(.94F+.12F*TissueGrowth.sample(seed,701+role))*(phase==1?1.06F:phase==2?.94F:1);
        return new Growth(TissueAnatomy.smooth(a/.72F),TissueAnatomy.smooth((a-.08F)/.92F),
                TissueAnatomy.smooth((a-.22F)/.78F),vigor);
    }
    // Keep the original order of single-precision operations. A large rig
    // projects thousands of points, with no need for intermediate vectors.
    private static float distance(V p,V origin,V axis) {
        return (p.x()-origin.x())*axis.x()+(p.y()-origin.y())*axis.y()+(p.z()-origin.z())*axis.z();
    }
    private static V offset(V p,V a,float da) {
        return new V(p.x()+a.x()*da,p.y()+a.y()*da,p.z()+a.z()*da);
    }
    private static V offset(V p,V a,float da,V b,float db) {
        return new V(p.x()+a.x()*da+b.x()*db,p.y()+a.y()*da+b.y()*db,p.z()+a.z()*da+b.z()*db);
    }
    private static V offset(V p,V a,float da,V b,float db,V c,float dc) {
        return new V(p.x()+a.x()*da+b.x()*db+c.x()*dc,p.y()+a.y()*da+b.y()*db+c.y()*dc,
                p.z()+a.z()*da+b.z()*db+c.z()*dc);
    }
    private static V surface(Bone bone,V p,Growth g,long seed) {
        if(bone.role()==0)return body(bone,p,g,seed);
        if(bone.role()==1)return head(bone,p,g);
        if(bone.role()>=2&&bone.role()<=5)return limb(bone,p,g);
        return p;
    }
    private static V body(Bone bone,V p,Growth g,long seed) {
        Box box=bone.box();V along=longAxis(box),centre=box.centre();
        boolean upright=Math.abs(along.dot(bone.up()))>.65F;
        // Flat plateau, not a tent profile along the trunk: a position-dependent
        // scale arched the authored cuboids. Each axis scales on its own.
        float shoulder=1;
        V dorsal=upright?bone.forward().mul(-1):bone.up();
        float side=distance(p,centre,bone.right()),rise=distance(p,centre,dorsal);
        float preferred=TissueOrgans.dominantArm(seed)==3?1:-1;
        float asym=side*preferred>=0?1.07F:.94F;
        float mass=(.45F*g.root+.55F*g.core)*g.vigor;
        // Shoulder, chest and waist change as connected volumes. The neck/hip
        // sockets stay put while intermediate sections can shift in depth too.
        return offset(p,bone.right(),side*.14F*mass*asym*shoulder,
                dorsal,rise*(rise>0?.14F:.09F)*mass*shoulder,
                dorsal,span(box,dorsal)*.02F*g.root*shoulder);
    }
    private static V head(Bone bone,V p,Growth g) {
        Box box=bone.box();V centre=box.centre(),forward=bone.forward(),right=bone.right();
        float depth=span(box,forward)*.5F;
        V hinge=new V(centre.x()-forward.x()*(depth*.8F),centre.y()-forward.y()*(depth*.8F),centre.z()-forward.z()*(depth*.8F));
        float front=Math.max(0,distance(p,hinge,forward));
        // Skull, palate, jaw and tooth roots share this field and their actual
        // hinges. Constant cross-section scale keeps the skull a box.
        return offset(p,forward,front*(.08F*g.tip+.025F*g.core)*g.vigor,
                right,distance(p,centre,right)*(.08F*g.root+.07F*g.core)*g.vigor,
                bone.up(),Math.max(0,p.dot(bone.up())-(centre.dot(bone.up())-span(box,bone.up())*.5F))*(.07F*g.root+.08F*g.core)*g.vigor);
    }
    private static V limb(Bone bone,V p,Growth g) {
        Box box=bone.box();V along=longAxis(box),centre=box.centre();
        V section=offset(centre,along,distance(p,centre,along));
        V first=axis((principal(along)+1)%3),second=axis((principal(along)+2)%3);
        // Constant cross-section: blocks thicken as blocks, never bow.
        float width=1+(.11F*g.core+.07F*g.root)*g.vigor;
        float depth=1+(.11F*g.core+.06F*g.root)*g.vigor;
        return TissueSilhouette.fit(bone,offset(section,first,distance(p,section,first)*width,second,distance(p,section,second)*depth));
    }
    private static V organCentre(Bone bone,Mesh mesh,V root,V section,float t,float length,Growth g,V socket,boolean support) {
        V d=section.sub(root);
        float rootWidth=1+.24F*g.root*g.vigor,rootDepth=1+.23F*g.root*g.vigor;
        // Reach is constrained by the supporting root's cross-section. Its
        // later curve develops with the tip instead of making a thin spear.
        float supported=Math.min(.28F,(float)Math.sqrt(rootWidth*rootDepth)-1);
        float reach=1+.85F*supported*g.tip;
        V result;
        if(mesh.motion().equals("toe")||support) {
            V vertical=bone.up().mul(d.dot(bone.up()));
            result=socket.add(vertical).add(d.sub(vertical).mul(reach));
            float side=Math.signum(root.sub(bone.box().centre()).dot(bone.right()));
            result=result.add(bone.up().mul(length*.025F*g.tip*t*t))
                    .add(bone.right().mul(side*length*.022F*g.tip*t*t));
        } else {
            result=socket.add(d.mul(reach));
            float direction=Math.signum(d.dot(bone.forward()));
            result=result.add(bone.forward().mul(direction*length*.032F*g.core*(float)Math.sin(Math.PI*t)));
            if(mesh.name().startsWith("shoulder_crest")) {
                float side=Math.signum(root.sub(bone.box().centre()).dot(bone.right()));
                result=result.add(bone.right().mul(side*length*.025F*g.tip*t*t))
                        .add(bone.forward().mul(-length*.025F*g.tip*t*t));
            }
        }
        return result;
    }
    private static boolean planted(Bone bone) {
        if(!(bone.role()==4||bone.role()==5||TissueMorphogenesis.legBone(bone.path())))return false;
        V direction=longAxis(bone.box());
        if(Math.abs(bone.box().low().dot(direction))>Math.abs(bone.box().high().dot(direction)))direction=direction.mul(-1);
        return direction.dot(bone.up())<-.65F;
    }
    private static V ringAxis(float[] points,int axis) {
        float x=0,y=0,z=0;
        for(int s=0;s<8;s++) {
            boolean positive=axis==0?s>=2&&s<=5:s>=4;
            float sign=positive?1:-1;
            x+=points[s*3]*sign;y+=points[s*3+1]*sign;z+=points[s*3+2]*sign;
        }
        return new V(x,y,z).unit();
    }
    private static V longAxis(Box b) { return axis(b.span(0)>b.span(1)&&b.span(0)>b.span(2)?0:b.span(1)>b.span(2)?1:2); }
    private static int principal(V v) { return Math.abs(v.x())>.65F?0:Math.abs(v.y())>.65F?1:2; }
    private static final V[] AXES={new V(1,0,0),new V(0,1,0),new V(0,0,1)};
    private static V axis(int a) { return AXES[a]; }
    private static float span(Box b,V direction) {
        return Math.abs(direction.x())*b.span(0)+Math.abs(direction.y())*b.span(1)+Math.abs(direction.z())*b.span(2);
    }
    private static V centre(float[] points,int ring) {
        float x=0,y=0,z=0;
        for(int i=ring*24;i<ring*24+24;i+=3){x+=points[i];y+=points[i+1];z+=points[i+2];}
        return new V(x*.125F,y*.125F,z*.125F);
    }
    private static V point(float[] points,int i) { return new V(points[i],points[i+1],points[i+2]); }
    private static void put(float[] points,int i,V p) { points[i]=bounded(p.x());points[i+1]=bounded(p.y());points[i+2]=bounded(p.z()); }
    private static float bounded(float x) { return com.codex.blacklight.forge.WingMath.clamp(x,-79.99F,79.99F); }
}
