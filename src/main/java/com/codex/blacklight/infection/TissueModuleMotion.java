package com.codex.blacklight.infection;

import static com.codex.blacklight.infection.TissueMorphogenesis.*;

/** Local animation of the temporary block vertices shared by native and inherited organs.
 * Each block has two 8-vertex rings. A joint moves the end of one block and the buried
 * start of the next together. The very first ring is always left on the receiving skin. */
final class TissueModuleMotion {
    private static final int RING=24;
    private TissueModuleMotion(){}

    private static V centre(float[] v,int start) {
        float x=0,y=0,z=0;
        for(int i=start;i<start+RING;i+=3){x+=v[i];y+=v[i+1];z+=v[i+2];}
        return new V(x*.125F,y*.125F,z*.125F);
    }

    /** Use one affine transform around the shared socket, including its overlap.
     * No vertex from the next joint is read after it has moved. */
    private static void joint(float[] v,int section,V shift,V right,V front,float widen,float deepen) {
        int start=(2*section-1)*RING;
        int end=Math.min(start+2*RING,v.length);
        var pivot=centre(v,end-RING);
        for(int i=start;i<end;i+=3) {
            float x=v[i]-pivot.x(), y=v[i+1]-pivot.y(), z=v[i+2]-pivot.z();
            float a=(right.x()*x+right.y()*y+right.z()*z)*widen;
            float b=(front.x()*x+front.y()*y+front.z()*z)*deepen;
            v[i]+=shift.x()+right.x()*a+front.x()*b;
            v[i+1]+=shift.y()+right.y()*a+front.y()*b;
            v[i+2]+=shift.z()+right.z()*a+front.z()*b;
        }
    }

    /** Bow under load, straighten at takeoff, then absorb the return. The tendon
     * joins two ends of a limb, so the insertion as well as the origin stays fixed. */
    static void tendon(float[] v,Bone bone,float tick) {
        var cycle=TissueOrganCycle.cycle(TissueCore.TENDON);
        if(!Float.isFinite(tick)||tick<=0||tick>=cycle.end()||v.length%(2*RING)!=0)return;
        int parts=v.length/(2*RING);
        if(parts<2)return;
        var up=bone.up().unit();var right=bone.right().unit();var front=bone.forward().unit();
        float length=centre(v,v.length-RING).sub(centre(v,0)).length();
        float depth=span(bone.box(),front);
        float bow=Math.min(length*.10F,depth*.115F);
        float load=TissueOrganCycle.smooth(tick/cycle.windup());
        float release=TissueOrganCycle.smooth((tick-cycle.windup())/(.38F*(cycle.contact()-cycle.windup())));
        float land=TissueOrganCycle.smooth((tick-cycle.contact())/(cycle.retract()-cycle.contact()));
        float relax=TissueOrganCycle.smooth((tick-cycle.retract())/(cycle.end()-cycle.retract()));
        float strain=load*(1-release)-.46F*release*(1-land)+.28F*land*(1-relax);
        for(int s=1;s<parts;s++) {
            float u=s/(float)parts, belly=4*u*(1-u)*strain;
            var shift=front.mul(-bow*belly).add(up.mul((u-.5F)*length*.12F*belly));
            joint(v,s,shift,right,front,.22F*belly,.13F*belly);
        }
    }

    /** Gill covers open on water exchange. Rakers sweep inward only during a
     * filter meal. Use the actual side of the grown organ, including donor limbs. */
    static void gill(float[] v,Bone bone,float phase,boolean open,boolean raker,float effort) {
        if(!Float.isFinite(phase)||v.length<2*RING||v.length%(2*RING)!=0)return;
        int parts=v.length/(2*RING);
        var right=bone.right().unit();var front=bone.forward().unit();
        var root=centre(v,0);
        float spread=centre(v,parts*RING).sub(root).dot(right);
        float reach=Math.copySign(Math.min(Math.abs(spread),.20F*span(bone.box(),right)),spread);
        for(int s=1;s<=parts;s++) {
            float u=s/(float)parts;
            float sweep=.5F+.5F*(float)Math.sin(phase-u*.85F);
            float angle=open?(raker?.66F-.87F*sweep:.14F+.53F*sweep)*effort:-.31F;
            float outward=reach*angle*u*u;
            var shift=right.mul(outward).add(front.mul(outward*Math.signum(reach)*(raker?-.33F:.29F)));
            joint(v,s,shift,right,front,0,.10F*u*angle);
        }
    }

    /** A gizzard squeezes across the body. A fermenting chamber has a travelling
     * contraction with a small bulge ahead of the constriction. */
    static void digest(float[] v,Bone bone,float phase,boolean active,float fill,boolean grind) {
        if(!Float.isFinite(phase)||v.length<2*RING||v.length%(2*RING)!=0)return;
        int parts=v.length/(2*RING);
        var right=bone.right().unit();var front=bone.forward().unit();var up=bone.up().unit();
        var root=centre(v,0);
        float length=centre(v,v.length-RING).sub(root).length();
        for(int s=1;s<=parts;s++) {
            float u=s/(float)parts;
            float wave=grind?phase*2F-u*.6F:phase-u*4.5F;
            float pressure=active?(.5F+.5F*(float)Math.sin(wave))*(.66F+.34F*fill)*u:0;
            float lift=active?(float)Math.cos(wave)*u:0;
            var relative=centre(v,Math.min(s*2*RING,v.length-RING)).sub(root);
            float reserve=-.12F*(1-fill)*u;
            var shift=relative.mul(reserve).add(up.mul(length*(.092F*pressure+.031F*lift)));
            float squeeze=grind?-.21F*pressure:-.135F*pressure+.045F*lift;
            float depth=grind?.115F*pressure:-.084F*pressure+.061F*lift;
            joint(v,s,shift,right,front,reserve+squeeze,reserve+depth);
        }
    }
    private static float span(Box box,V axis) {
        return Math.abs(axis.x())*box.span(0)+Math.abs(axis.y())*box.span(1)+Math.abs(axis.z())*box.span(2);
    }
}
