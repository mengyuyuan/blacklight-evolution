package com.codex.blacklight.mixin.client;

import com.codex.blacklight.client.camera.PrototypeChaseCamera;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import org.spongepowered.asm.mixin.Mixin;

/** Apply the independent follow camera after vanilla has established its view. */
@Mixin(Camera.class)
public abstract class PrototypeChaseCameraMixin {
    @WrapMethod(method="setup")
    private void blacklight$finishCamera(BlockGetter level,Entity entity,boolean detached,
            boolean reverse,float partial,Operation<Void> original) {
        boolean cinematic=com.codex.blacklight.client.camera.HydraCinematicCamera.update();
        boolean opening=com.codex.blacklight.client.camera.OpeningAwakeningCamera.update();
        boolean executing=com.codex.blacklight.client.camera.GoddessExecutionCamera.update(entity);
        boolean preserveUserOrbit=executing && com.codex.blacklight.client.camera.GoddessExecutionCamera.finalHead();
        boolean boarding=com.codex.blacklight.client.vehicle.BoardingView.prepare((Camera)(Object)this,entity,partial,
                opening||cinematic||executing);
        boolean hideHost = opening && !com.codex.blacklight.client.camera.OpeningAwakeningCamera.detachPlayer();
        original.call(level,entity,!hideHost && (opening||cinematic||executing||boarding||detached),
                opening||cinematic||boarding||executing&&!preserveUserOrbit?false:reverse,partial);
        if(executing){com.codex.blacklight.client.camera.GoddessExecutionCamera.apply((Camera)(Object)this,partial);return;}
        if(opening){com.codex.blacklight.client.camera.OpeningAwakeningCamera.apply((Camera)(Object)this,partial);return;}
        if(cinematic){com.codex.blacklight.client.camera.HydraCinematicCamera.apply((Camera)(Object)this);return;}
        if (com.codex.blacklight.client.vehicle.VehicleCamera.apply((Camera)(Object)this, partial)) {
            // The early return bypasses the normal on-foot reset. Never reuse the previous
            // shoulder angle when dismounting beside another vehicle.
            PrototypeChaseCamera.vehicleView();
            return;
        }
        PrototypeChaseCamera.apply((Camera)(Object)this,partial);
        if (!opening && !cinematic && !executing && detached && (reverse || !PrototypeChaseCamera.applied())
                && !com.codex.blacklight.client.camera.CameraCompatibility.externalOwnsView()
                && entity instanceof net.minecraft.world.entity.player.Player mp
                && com.codex.blacklight.disguise.DisguiseSystem.active(mp)) {
            var identity = com.codex.blacklight.registry.ModAttachments.peekData(mp, com.codex.blacklight.registry.ModAttachments.DISGUISE_IDENTITY, com.codex.blacklight.disguise.DisguiseIdentity.EMPTY);
            double yBoost = com.codex.blacklight.disguise.MorphBodyManager.morphCameraVerticalOffset(identity);
            double extraDist = com.codex.blacklight.disguise.MorphBodyManager.morphCameraExtraDistance(identity);
            if (yBoost > 0.0D || extraDist > 0.0D) {
                var cam = (Camera) (Object) this;
                var access = (PrototypeCameraAccess) cam;
                net.minecraft.world.phys.Vec3 eyePos = mp.getEyePosition(partial);
                double allowedY = 0.0D;
                if (yBoost > 0.0D && level != null) {
                    var upHit = level.clip(new net.minecraft.world.level.ClipContext(
                            eyePos, eyePos.add(0.0D, yBoost, 0.0D),
                            net.minecraft.world.level.ClipContext.Block.VISUAL,
                            net.minecraft.world.level.ClipContext.Fluid.NONE, mp));
                    allowedY = upHit.getType() == net.minecraft.world.phys.HitResult.Type.MISS
                            ? yBoost
                            : Math.max(0.0D, upHit.getLocation().y - eyePos.y - 0.1D);
                }
                access.blacklight$setPosition(eyePos.add(0.0D, allowedY, 0.0D));
                double totalZoom = access.blacklight$getMaxZoom((float) (4.0D * mp.getScale() + extraDist));
                access.blacklight$move((float) -totalZoom, 0.0F, 0.0F);
            }
        }
        com.codex.blacklight.client.ClientBiomass.camera((Camera)(Object)this,partial);
        com.codex.blacklight.client.BlockThrowCamera.apply((Camera)(Object)this,partial);
        com.codex.blacklight.client.animation.GoddessPressurePose.eyes((Camera)(Object)this,partial);
    }
}
