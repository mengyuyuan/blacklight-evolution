package com.codex.blacklight.client.animation;

import com.codex.blacklight.animation.BlacklightPose;
import com.codex.blacklight.combat.HitReaction;
import com.codex.blacklight.combat.PlayerContact;

/** Layer a directional compression over the current stride. No root motion or input lock. */
final class ContactPose {
    private ContactPose(){}
    static boolean apply(BlacklightPose pose,HitReaction hit,float facing,long now,float partial,boolean grounded){
        float weight=hit.weight(now,partial);
        if(weight<=0||!Float.isFinite(hit.yaw()+facing))return false;
        float age=now-hit.started()+partial;
        float t=hit.progress(now,partial);
        boolean wall=PlayerContact.wall(hit),land=PlayerContact.landing(hit);
        boolean strong=hit.kind()!=HitReaction.STAGGER;
        double angle=Math.toRadians(hit.yaw()-facing);
        float side=(float)Math.sin(angle),forward=(float)Math.cos(angle);
        float pulse=weight*(1-.64F*BiomassSurface.smooth((t-.17F)/.68F));
        float give=(wall?-.36F:land?.12F:strong?.32F:.14F)*pulse;
        float lean=give*forward;
        float bank=give*side;
        float dip=(land?.30F:wall?.15F:hit.kind()==HitReaction.SLAM?.26F:.04F)*pulse;
        float lag=weight*BiomassSurface.smooth(age/2F)*(1-BiomassSurface.smooth((t-.47F)/.52F));
        pose.orElseEmpty("Chest").rotation().rotateX(lean+dip).rotateZ(-bank).rotateY(bank*.72F);
        pose.orElseEmpty("Head").rotation().rotateX(-lean*.46F-dip*.66F).rotateZ(bank*.39F);
        if(strong)pose.orElseEmpty("Torso").rotation().rotateX(.54F*lean+.54F*dip).rotateZ(-.53F*bank);
        for(int i=0;i<2;i++){
            float sign=i==0?-1:1;
            String suffix=i==0?"_R":"_L";
            float shoulder=.60F-.38F*sign*side;
            pose.orElseEmpty("Arm"+suffix).rotation().rotateX((-lean-dip)*shoulder)
                    .rotateZ(sign*(Math.abs(give)+dip)*shoulder);
            pose.orElseEmpty("Hand"+suffix).rotation().rotateX((strong?.25F:.12F)*lag*shoulder);
            if(!strong)continue;
            // Load one leg, delay the opposite step, then unwind into the running gait.
            float lead=.5F+sign*(Math.abs(side)>.12F?side*.5F:forward*.5F);
            float plant=grounded?(land?.40F:.26F):.16F;
            float knee=plant*(.3F+.7F*lead)*lag+dip*.55F;
            pose.orElseEmpty("Thigh"+suffix).rotation().rotateX(knee*.74F+sign*lean*.53F)
                    .rotateZ(-bank*lead*.61F);
            pose.orElseEmpty("Leg"+suffix).rotation().rotateX(-knee);
        }
        return true;
    }
}
