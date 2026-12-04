package com.codex.blacklight.mixin;

import com.codex.blacklight.disguise.MorphBodyManager;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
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
    private void blacklight$localMorphBodyNotPickable(CallbackInfoReturnable<Boolean> cir) {
        if (MorphBodyManager.isLocalClientMorphBody((LivingEntity) (Object) this)) {
            cir.setReturnValue(false);
        }
    }
}
