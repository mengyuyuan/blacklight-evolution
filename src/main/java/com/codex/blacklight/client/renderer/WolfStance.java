package com.codex.blacklight.client.renderer;

import com.codex.blacklight.combat.ConsumeGrip;
import com.codex.blacklight.combat.ConsumeVisual;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.infection.*;

/** Deform the authored limb chain before it emits cells. Sole y=0 stays on its support plane. */
final class WolfStance implements TissueSkeleton.Rig {
    private final TissueSkeleton.Rig out;
    private final float front,rear,twist,nose,reach;
    private WolfStance(TissueSkeleton.Rig out,float front,float rear,float twist,float nose,float reach){
        this.out=out;this.front=front;this.rear=rear;this.twist=twist;this.nose=nose;this.reach=reach;
    }
    static TissueSkeleton.Rig wrap(TissueSkeleton.Rig rig,BlacklightInfectedHost host,ConsumeVisual scene,float partial){
        if(!"minecraft:wolf".equals(host.speciesId()))return rig;
        if(scene.consuming() && scene.grip()!=0){
            float t=scene.progress(host.level().getGameTime(),partial);
            float fore=ConsumeGrip.fold(scene.grip(),t,true),hind=ConsumeGrip.fold(scene.grip(),t,false);
            return new WolfStance(rig,.38F*fore,.22F*hind,.19F*ConsumeGrip.side(scene.grip())*fore,.22F*fore,-.75F*fore);
        }
        var pose=host.morphPosture();
        boolean cast=pose!=null && pose.action()!=null;
        var core=cast?pose.action():host.nativeTissueCore();
        float t=cast?pose.actionTime(partial):-1;
        if(core==TissueCore.OLFACTORY_TURBINATE){
            float track=cast?ConsumeGrip.ease(t/4)*ConsumeGrip.ease((28-t)/6):0;
            float sniff=(float)Math.sin((host.tickCount+partial)*.42)*(.017F+.04F*track);
            return new WolfStance(rig,.09F+track*.12F,.01F,0,.14F+sniff+.15F*track,.24F+.48F*track);
        }
        if(core!=TissueCore.TENDON)return rig;
        float spring=cast?ConsumeGrip.ease(t/3)*ConsumeGrip.ease((5-t)/2):0;
        float launch=cast?ConsumeGrip.ease((t-3)/2)*ConsumeGrip.ease((12-t)/4):0;
        float stride=host.walkAnimation.speed(partial);
        return new WolfStance(rig,.04F+.11F*spring-.07F*launch,.085F+.28F*spring-.09F*launch,
                0,.07F*spring-.14F*launch,.42F*stride+launch*.91F);
    }
    @Override public TissueFootfall.Axis strideAxis(){return out.strideAxis();}
    @Override public void head(float x,float y,float z,float pitch,float yaw,float roll,float size,float open){
        out.head(x+twist*z,y*(1-front),z+reach,pitch+nose,yaw+twist,roll+twist*.5F,size,open);
    }
    @Override public void box(float x,float y,float z,float dx,float dy,float dz,float pitch,float yaw,float roll,int rgb){
        float fore=ConsumeGrip.ease((z+3.4F)/6.8F);
        float compression=rear+(front-rear)*fore;
        float high=ConsumeGrip.ease(y/6);
        float flex=(1-high)*compression*(fore*2-1);
        out.box(x+twist*z*high,y*(1-compression),z+reach*fore*high+flex*1.8F,dx,
                dy*(1-compression*(1-high)),dz,pitch+flex*.88F,yaw+twist*high,roll+twist*.4F*high,rgb);
    }
}
