package com.codex.blacklight.client.animation;

import com.codex.blacklight.combat.HitReaction;
import com.codex.blacklight.combat.ImpactProfile;
import com.codex.blacklight.registry.ModAttachments;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.entity.LivingEntity;
import com.mojang.math.Axis;

/** Non-human rigs retain their own proportions; the body's support point stays above the floor. */
public final class HitBodyPose {
    private HitBodyPose(){}
    public static void apply(LivingEntity e,PoseStack stack,float partial){
        if(com.codex.blacklight.client.renderer.AdaptiveRagdoll.active(e))return;
        var hit=com.codex.blacklight.registry.ModAttachments.getData(e, ModAttachments.HIT_REACTION);float weight=hit.weight(e.level().getGameTime(),partial);if(weight<=0)return;
        float age=e.level().getGameTime()-hit.started()+partial;
        float progress=hit.progress(e.level().getGameTime(),partial),prone;
        if(hit.kind()==HitReaction.DOWN)prone=1;
        else if(hit.kind()==HitReaction.GETUP)prone=1-progress*progress*(3-2*progress);
        else if(hit.kind()==HitReaction.DEATH)prone=net.minecraft.util.Mth.clamp(progress*3,0,1);
        else prone=(hit.kind()==HitReaction.LAUNCH||hit.kind()==HitReaction.SLAM||hit.motion()==ImpactProfile.FALL?net.minecraft.util.Mth.clamp(progress*3,0,.8F):0);
        float height=e.getBbHeight(),width=e.getBbWidth();
        float radians=(float)Math.toRadians(hit.yaw());
        // A quadruped tips sideways; a biped falls on its back.
        boolean broad=e instanceof net.minecraft.world.entity.animal.Animal||width>height*.65;
        float angle=prone*(float)Math.PI*.5F;
        float center=height*.5F;
        float support=(float)(Math.abs(Math.cos(angle))*height*.5+Math.abs(Math.sin(angle))*width*.5);
        float pulse=age>=0&&age<3.5F?(float)Math.sin(Math.min(1F,age/3.5F)*Math.PI):0F;
        float sxz=1F,sy=1F;
        stack.translate(0,support,0);stack.mulPose(Axis.YP.rotation(-radians));
        if(broad)stack.mulPose(Axis.ZP.rotation(angle));else stack.mulPose(Axis.XP.rotation(angle));
        boolean sustainedGround=hit.kind()==HitReaction.DOWN||hit.kind()==HitReaction.GETUP||hit.kind()==HitReaction.DEATH;
        float upright=Math.max(0F,1F-prone);
        float tiltWeight=weight*upright;
        if(!sustainedGround){
            int motion=hit.motion();
            if(motion==ImpactProfile.LEFT){
                if(tiltWeight>.001F){stack.mulPose(Axis.ZP.rotation(.22F*tiltWeight));stack.mulPose(Axis.YP.rotation(-.16F*tiltWeight));}
                sy=1F-.05F*pulse;sxz=1F+.04F*pulse;
            }else if(motion==ImpactProfile.RIGHT){
                if(tiltWeight>.001F){stack.mulPose(Axis.ZP.rotation(-.22F*tiltWeight));stack.mulPose(Axis.YP.rotation(.16F*tiltWeight));}
                sy=1F-.05F*pulse;sxz=1F+.04F*pulse;
            }else if(motion==ImpactProfile.BACKHAND||motion==ImpactProfile.CLAW_RIP){
                if(tiltWeight>.001F){
                    stack.mulPose(Axis.ZP.rotation(-.26F*tiltWeight));
                    stack.mulPose(Axis.YP.rotation(.24F*tiltWeight));
                    stack.mulPose(Axis.XP.rotation(-.12F*tiltWeight));
                }
                sy=1F-.06F*pulse;sxz=1F+.05F*pulse;
            }else if(motion==ImpactProfile.HAMMER_BUCKLE||motion==ImpactProfile.DOWN||hit.kind()==HitReaction.SLAM){
                if(tiltWeight>.001F)stack.mulPose(Axis.XP.rotation(.24F*tiltWeight));
                sy=1F-.17F*pulse;sxz=1F+.13F*pulse;
            }else if(motion==ImpactProfile.UP||hit.kind()==HitReaction.LAUNCH){
                if(tiltWeight>.001F)stack.mulPose(Axis.XP.rotation(-.24F*tiltWeight));
                sy=1F+.09F*pulse;sxz=1F-.05F*pulse;
            }else{
                if(tiltWeight>.001F)stack.mulPose(Axis.XP.rotation(-.18F*tiltWeight));
                sy=1F-.07F*pulse;sxz=1F+.05F*pulse;
            }
        }
        if(sxz!=1F||sy!=1F)stack.scale(sxz,sy,sxz);
        stack.mulPose(Axis.YP.rotation(radians));stack.translate(0,-center,0);
    }
}
