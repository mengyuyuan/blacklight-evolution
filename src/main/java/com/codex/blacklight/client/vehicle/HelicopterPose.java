package com.codex.blacklight.client.vehicle;

import com.codex.blacklight.entity.BlackwatchHelicopter;
import net.minecraft.client.model.*;
import net.minecraft.world.entity.LivingEntity;

/** Shared pilot seat and exterior boarding paths, without a parallel animation clock. */
public final class HelicopterPose {
    private HelicopterPose(){}
    public static void apply(HumanoidModel<?> model,BlackwatchHelicopter craft,LivingEntity actor,float partial){
        var b=BoardingPose.action(actor);
        if(b!=null){
            BoardingPose.apply(model,BoardingPose.sample(b,b.time(craft.level().getGameTime(),partial),b.actor(actor.getUUID())));
            return;
        }
        VehicleSeatPose.apply(model,craft.pilot().slot(actor.getUUID())<2,
                net.minecraft.util.Mth.wrapDegrees(actor.getViewYRot(partial)+craft.getYRot()),actor.getViewXRot(partial));
    }
    public static com.codex.blacklight.animation.BlacklightPose skeleton(BlackwatchHelicopter craft,LivingEntity actor,float partial){
        var b=BoardingPose.action(actor);
        if(b!=null)return BoardingPose.skeleton(b,b.time(craft.level().getGameTime(),partial));
        return VehicleSeatPose.skeleton(craft.pilot().slot(actor.getUUID())<2,
                net.minecraft.util.Mth.wrapDegrees(actor.getViewYRot(partial)+craft.getYRot()),actor.getViewXRot(partial));
    }
}
