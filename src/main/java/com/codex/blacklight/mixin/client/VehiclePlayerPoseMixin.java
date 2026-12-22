package com.codex.blacklight.mixin.client;

import com.codex.blacklight.client.vehicle.VehicleSeatPose;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.military.vehicle.VehicleDefinition;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Reapply only to mounted Players after the chosen Humanoid skin renderer's animation. */
@Mixin(LivingEntityRenderer.class)
public abstract class VehiclePlayerPoseMixin {
    @Shadow protected EntityModel<?> model;
    @WrapMethod(method="render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V")
    private void blacklight$restoreSeat(LivingEntity entity,float yaw,float partial,PoseStack stack,MultiBufferSource buffers,int light,Operation<Void> original) {
        boolean mounted=entity.getVehicle() instanceof MilitaryVehicle
                ||entity.getVehicle() instanceof com.codex.blacklight.entity.BlackwatchHelicopter;
        if(mounted)stack.pushPose();
        var boarding=mounted?com.codex.blacklight.client.vehicle.BoardingPose.action(entity):null;
        float old=entity.yBodyRotO,now=entity.yBodyRot;
        try{
            if(boarding!=null)entity.yBodyRotO=entity.yBodyRot=com.codex.blacklight.client.vehicle.BoardingPose.heading(entity,boarding,partial);
            if(entity.getVehicle() instanceof MilitaryVehicle ground)
                com.codex.blacklight.client.vehicle.VehicleRide.passenger(stack,ground,entity,partial);
            else if(entity.getVehicle() instanceof com.codex.blacklight.entity.BlackwatchHelicopter air)
                com.codex.blacklight.client.vehicle.VehicleRide.passenger(stack,air,entity,partial);
            // Scale about the posed collar, after all vehicle-space corrections.
            if(boarding!=null&&boarding.air()&&boarding.driver(entity.getUUID()))
                com.codex.blacklight.client.renderer.BoardingAbsorption.operator(stack,boarding,
                        boarding.time(entity.level().getGameTime(),partial));
            if(entity instanceof Player&&(entity.getVehicle() instanceof MilitaryVehicle||entity.getVehicle() instanceof com.codex.blacklight.entity.BlackwatchHelicopter)&&model instanceof HumanoidModel<?> humanoid) {
                try(var saved=VehicleSeatPose.save(humanoid)){original.call(entity,yaw,partial,stack,buffers,light);}
            }else original.call(entity,yaw,partial,stack,buffers,light);
        }finally{
            if(boarding!=null){entity.yBodyRotO=old;entity.yBodyRot=now;}
            if(mounted)stack.popPose();
        }
    }
    @Inject(method="render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/client/model/EntityModel;setupAnim(Lnet/minecraft/world/entity/Entity;FFFFF)V",shift=At.Shift.AFTER))
    private void blacklight$seat(LivingEntity entity,float yaw,float partial,PoseStack stack,MultiBufferSource buffers,int light,CallbackInfo ci) {
        if(entity instanceof Player player&&entity.getVehicle() instanceof com.codex.blacklight.entity.BlackwatchHelicopter craft&&model instanceof HumanoidModel<?> airModel){
            com.codex.blacklight.client.vehicle.HelicopterPose.apply(airModel,craft,entity,partial);
            VehicleSeatPose.capture(player,airModel);return;
        }
        if(!(entity instanceof Player)||!(entity.getVehicle() instanceof MilitaryVehicle vehicle)||!(model instanceof HumanoidModel<?> humanoid))return;
        if(vehicle.onGrip(entity.getUUID())){
            var b=vehicle.boarding();
            com.codex.blacklight.client.vehicle.BoardingPose.apply(humanoid,com.codex.blacklight.client.vehicle.BoardingPose.sample(
                    b,b.time(entity.level().getGameTime(),partial),true));
            VehicleSeatPose.capture((Player)entity,humanoid);return;
        }
        String seat=vehicle.seatOf(entity.getUUID());
        boolean driver=vehicle.definition().seats().stream().anyMatch(s->s.id().equals(seat)&&s.job()==VehicleDefinition.Job.DRIVER);
        var drive=com.codex.blacklight.military.vehicle.VehicleDrivingAnimation.current(vehicle);
        VehicleSeatPose.apply(humanoid,driver,net.minecraft.util.Mth.wrapDegrees(entity.getViewYRot(partial)+vehicle.getYRot()),entity.getViewXRot(partial),VehicleSeatPose.drop(vehicle.definition()),
                (float)drive.steerRad(),(float)drive.pitchDeg(),(float)drive.rollDeg());
        VehicleSeatPose.capture((Player)entity,humanoid);
    }
}
