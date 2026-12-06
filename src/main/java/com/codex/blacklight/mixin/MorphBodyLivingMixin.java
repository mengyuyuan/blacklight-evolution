package com.codex.blacklight.mixin;

import com.codex.blacklight.disguise.MorphBodyManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
public abstract class MorphBodyLivingMixin {
    @Inject(method = "isPushable()Z", at = @At("HEAD"), cancellable = true)
    private void blacklight$morphProxyNotPushable(CallbackInfoReturnable<Boolean> cir) {
        if (MorphBodyManager.isAnyMorphProxy((LivingEntity) (Object) this)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "isPickable()Z", at = @At("HEAD"), cancellable = true)
    private void blacklight$morphBodyNotPickable(CallbackInfoReturnable<Boolean> cir) {
        if (MorphBodyManager.isAnyMorphProxy((LivingEntity) (Object) this)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "lerpTo(DDDFFIZ)V", at = @At("HEAD"), cancellable = true)
    private void blacklight$cancelClientMorphLerp(double x, double y, double z, float yRot, float xRot, int steps, boolean teleport, CallbackInfo ci) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (self.level() != null && self.level().isClientSide && MorphBodyManager.isAnyMorphProxy(self)) {
            ci.cancel();
        }
    }

    @Inject(method = "randomTeleport(DDDZ)Z", at = @At("HEAD"), cancellable = true)
    private void blacklight$cancelMorphRandomTeleport(double x, double y, double z, boolean broadcast, CallbackInfoReturnable<Boolean> cir) {
        if (MorphBodyManager.isAnyMorphProxy((LivingEntity) (Object) this)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "doPush(Lnet/minecraft/world/entity/Entity;)V", at = @At("HEAD"), cancellable = true)
    private void blacklight$morphProxyNoDoPush(Entity entity, CallbackInfo ci) {
        if (MorphBodyManager.isAnyMorphProxy((LivingEntity) (Object) this) || MorphBodyManager.isAnyMorphProxy(entity)) {
            ci.cancel();
        }
    }

    @Inject(method = "pushEntities()V", at = @At("HEAD"), cancellable = true)
    private void blacklight$morphProxyNoPushEntities(CallbackInfo ci) {
        if (MorphBodyManager.isAnyMorphProxy((LivingEntity) (Object) this)) {
            ci.cancel();
        }
    }
}
