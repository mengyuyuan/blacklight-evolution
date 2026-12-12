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
    // Move the center with the deformed bounds. Keeping the unscaled center
    // raises the feet on compression and sinks them into the floor on stretch.
    static float support(float height, float width, float angle, float sy, float sxz) {
        return (float)(Math.abs(Math.cos(angle))*height*sy*.5 + Math.abs(Math.sin(angle))*width*sxz*.5);
    }
    static float verticalScale(int kind, int motion, float age, float weight, float upright) {
        if (FleshRecoil.fullBody(kind) || age <= 0 || age >= 3.5F) return 1;
        float pulse = (float)Math.sin(age / 3.5F * Math.PI);
        float amount;
        if (kind == HitReaction.SLAM || motion == ImpactProfile.HAMMER_BUCKLE || motion == ImpactProfile.DOWN) amount = -.085F;
        else if (kind == HitReaction.LAUNCH || motion == ImpactProfile.UP) amount = .048F;
        else if (kind == HitReaction.STAGGER) amount = -.021F;
        else amount = -.042F;
        return 1 + amount * pulse * weight * upright;
    }
    public static void apply(LivingEntity e,PoseStack stack,float partial){
        if(com.codex.blacklight.client.renderer.AdaptiveRagdoll.active(e))return;
        var hit=ModAttachments.peekData(e,ModAttachments.HIT_REACTION,HitReaction.EMPTY);float weight=hit.weight(e.level().getGameTime(),partial);if(weight<=0)return;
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
        if(hit.kind()==HitReaction.DOWN)angle+=com.codex.blacklight.combat.GroundReaction.fallbackAngle(hit.motion(),age);
        float center=height*.5F;
        float upright=Math.max(0F,1F-prone);
        float sy=verticalScale(hit.kind(),hit.motion(),age,weight,upright);
        float sxz=1F/(float)Math.sqrt(sy);
        float support=support(height,width,angle,sy,sxz);
        stack.translate(0,support,0);stack.mulPose(Axis.YP.rotation(-radians));
        if(broad)stack.mulPose(Axis.ZP.rotation(angle));else stack.mulPose(Axis.XP.rotation(angle));
        float tiltWeight=weight*upright*(hit.kind()==HitReaction.STAGGER?.72F:1F);
        if(!FleshRecoil.fullBody(hit.kind())){
            int motion=hit.motion();
            if(motion==ImpactProfile.LEFT){
                if(tiltWeight>.001F){stack.mulPose(Axis.ZP.rotation(.22F*tiltWeight));stack.mulPose(Axis.YP.rotation(-.16F*tiltWeight));}
            }else if(motion==ImpactProfile.RIGHT){
                if(tiltWeight>.001F){stack.mulPose(Axis.ZP.rotation(-.22F*tiltWeight));stack.mulPose(Axis.YP.rotation(.16F*tiltWeight));}
            }else if(motion==ImpactProfile.BACKHAND||motion==ImpactProfile.CLAW_RIP){
                if(tiltWeight>.001F){
                    stack.mulPose(Axis.ZP.rotation(-.26F*tiltWeight));
                    stack.mulPose(Axis.YP.rotation(.24F*tiltWeight));
                    stack.mulPose(Axis.XP.rotation(-.12F*tiltWeight));
                }
            }else if(motion==ImpactProfile.HAMMER_BUCKLE||motion==ImpactProfile.DOWN||hit.kind()==HitReaction.SLAM){
                if(tiltWeight>.001F)stack.mulPose(Axis.XP.rotation(.24F*tiltWeight));
            }else if(motion==ImpactProfile.UP||hit.kind()==HitReaction.LAUNCH){
                if(tiltWeight>.001F)stack.mulPose(Axis.XP.rotation(-.24F*tiltWeight));
            }else{
                if(tiltWeight>.001F)stack.mulPose(Axis.XP.rotation(-.18F*tiltWeight));
            }
        }
        if(sxz!=1F||sy!=1F)stack.scale(sxz,sy,sxz);
        stack.mulPose(Axis.YP.rotation(radians));stack.translate(0,-center,0);
    }
}
