package com.codex.blacklight.client.animation;

import com.codex.blacklight.power.GuardReactionClock;

import com.codex.blacklight.animation.BlacklightPose;
import com.codex.blacklight.power.*;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** Damped directional recoil on top of the committed pose; never advances/restarts an action. */
public final class DefenseImpactPose {
    private DefenseImpactPose() {}
    private static DefenseImpact impact(Player p){return ModAttachments.getData(p,ModAttachments.DEFENSE_IMPACT);}
    private static double when(Player p,DefenseImpact hit,float partial) {
        return hit.shield() ? hit.at() + (double)GuardReactionClock.age(p,hit.at(),partial)
                : p.level().getGameTime() + (double)partial;
    }
    private static float[] local(Player p,float partial){
        var s=impact(p);float w=s.spring(when(p,s,partial));
        Vec3 forward=Vec3.directionFromRotation(0,BlacklightRenderPose.facing(p,partial));
        Vec3 right=new Vec3(forward.z,0,-forward.x),v=new Vec3(s.x(),s.y(),s.z());
        return new float[]{(float)v.dot(forward)*w,(float)v.dot(right)*w,w,(float)v.dot(right)};
    }
    public static BlacklightPose apply(LivingEntity e,BlacklightPose original,float partial){
        if(!(e instanceof Player p)||!p.isAlive()||BiomassSystem.active(p))return original;
        var s=impact(p);if(Math.abs(s.spring(when(p,s,partial)))+s.followThrough(when(p,s,partial))<.0001)return original;
        if(!UtilityPowerSystem.active(p,s.shield()?PowerForm.SHIELD:PowerForm.ARMOR))return original;
        // The bilateral pose already catches this impact. Applying the old left-arm spring
        // again would twist the elbow away from the side/rear guard.
        if (s.shield() && !UtilityPowerSystem.shieldReady(p)) {
            var broken = original.copy();
            float age = GuardReactionClock.age(p,s.at(),partial);
            OpenMotion.layer(broken, OpenMotion.Clip.STUMBLE, age / 11F, .44F, .64F, .22F);
            var v = local(p,partial);
            broken.orElseEmpty("Chest").rotation().rotateX(.17F*v[0]).rotateZ(-.21F*v[1]);
            return broken;
        }
        if(s.shield()&&(ParryPulse.owns(p,s.at()) || NativeUtilityPose.posedGuard(p,partial)
                ||s.braced()&&DualShieldPose.directional(p,partial)))return original;
        var pose=original.copy();var v=local(p,partial);
        OpenMotion.hit(pose,(float)(when(p,s,partial)-s.at()),s.shield(),s.strength());
        if(!s.braced()){
            // The projectile loses: the stance, head and leg cycle stay untouched.
            pose.orElseEmpty("Chest").rotation().rotateX(v[0]*.025F).rotateZ(-v[1]*.025F);
            if(s.shield()){
                pose.orElseEmpty("Shoulder_L").rotation().rotateX(v[2]*.055F);
                StrikeResponse.flex(pose,true,v[2]*.045F);
            }else{
                pose.orElseEmpty(v[3]>0?"Shoulder_R":"Shoulder_L").rotation().rotateZ(-v[1]*.10F).rotateX(v[0]*.10F);
            }
            return pose;
        }
        float stroke=s.followThrough(when(p,s,partial));
        float moving=(float)Math.min(1,p.getDeltaMovement().horizontalDistance()/.22);
        float body=1-.55F*moving;
        float side=s.shield()?-1:v[3]>0?1:-1;
        pose.orElseEmpty("Torso").rotation().rotateX(v[0]*.12F*body).rotateZ(-v[1]*.14F*body);
        pose.orElseEmpty("Chest").rotation().rotateX(v[0]*.20F*body)
            .rotateY((v[1]*.22F-side*stroke*.18F)*body);
        pose.orElseEmpty("Head").rotation().rotateX(-v[0]*.06F*body);
        String arm=s.shield()?"L":side>0?"R":"L";
        pose.orElseEmpty("Shoulder_"+arm).rotation().rotateX(v[2]*.40F-stroke*.18F)
            .rotateY(side*(v[2]*.20F-stroke*.42F));
        StrikeResponse.flex(pose,arm.equals("L"),v[2]*.21F-stroke*.075F);
        pose.orElseEmpty("Hand_"+arm).rotation().rotateZ(side*stroke*.12F);
        return pose;
    }
    public static org.joml.Matrix4f shield(Player p,float partial){
        var s=impact(p);var m=new org.joml.Matrix4f();if(!s.shield()||ParryPulse.owns(p,s.at()))return m;
        var v=local(p,partial);
        if(!s.braced())return m.translate(0,0,v[2]*.055F).rotateX(v[0]*.12F).rotateY(v[1]*.14F);
        float stroke=s.followThrough(when(p,s,partial));
        return m.translate(0,0,v[2]*.16F-stroke*.06F).rotateX(v[0]*.30F).rotateY(v[1]*.32F-stroke*.24F);
    }
}
