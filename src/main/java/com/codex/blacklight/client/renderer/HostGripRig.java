package com.codex.blacklight.client.renderer;

import com.codex.blacklight.combat.ConsumeGrip;
import com.codex.blacklight.combat.ConsumeVisual;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.infection.TissueFootfall;
import com.codex.blacklight.infection.TissueSkeleton;

/** Pose the reconstructed host before segmentation, keeping skin cells and their organs together. */
final class HostGripRig implements TissueSkeleton.Rig {
    private final TissueSkeleton.Rig delegate;
    private final int grip;
    private final float fore,hind,wing;
    private HostGripRig(TissueSkeleton.Rig out,int grip,float t){
        delegate=out;this.grip=grip;
        fore=ConsumeGrip.fold(grip,t,true);hind=ConsumeGrip.fold(grip,t,false);wing=ConsumeGrip.wing(t);
    }
    static TissueSkeleton.Rig wrap(TissueSkeleton.Rig out,BlacklightInfectedHost h,ConsumeVisual v,float partial){
        if(!v.consuming()||v.grip()==0||"minecraft:wolf".equals(h.speciesId()))return out;
        return new HostGripRig(out,v.grip(),v.progress(h.level().getGameTime(),partial));
    }
    public TissueFootfall.Axis strideAxis(){return delegate.strideAxis();}
    public void head(float x,float y,float z,float pitch,float yaw,float roll,float size,float open){
        float bow=ConsumeGrip.heavy(grip)?.26F:ConsumeGrip.kind(grip)==ConsumeGrip.SMALL?.17F:.13F;
        delegate.head(x,y*(1-bow*fore),z-.48F*fore,pitch+bow*fore,yaw+.13F*ConsumeGrip.lead(grip)*fore,roll,size,open);
    }
    public void box(float x,float y,float z,float dx,float dy,float dz,float pitch,float yaw,float roll,int rgb){
        float shoulder=ConsumeGrip.ease((z+3.5F)/7);
        float high=ConsumeGrip.ease(y/5);
        float side=Math.signum(x);
        if(ConsumeGrip.kind(grip)==ConsumeGrip.SMALL){
            float edge=ConsumeGrip.ease((Math.abs(x)-1.8F)/2.8F)*high;
            float open=edge*(.45F*wing-.29F*hind);
            x*=1+open;roll+=side*open*.82F;
            y=y*(1-.17F*fore)+open*1.52F;
            z+=hind*(1-high)*1.26F;
            pitch+=hind*(1-high)*.51F;
        }else{
            float collapse=.13F*hind+(.25F*fore-.13F*hind)*shoulder;
            float bend=(1-high)*collapse*(shoulder*2-1);
            x+=ConsumeGrip.lead(grip)*high*fore*.39F;
            y*=1-collapse;dy*=1-collapse*(1-high);
            z+=bend*1.93F;pitch+=bend*.93F;
            yaw+=ConsumeGrip.lead(grip)*fore*high*.09F;
        }
        delegate.box(x,y,z,dx,dy,dz,pitch,yaw,roll,rgb);
    }
}
