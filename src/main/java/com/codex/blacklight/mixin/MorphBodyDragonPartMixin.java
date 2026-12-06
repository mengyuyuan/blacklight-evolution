package com.codex.blacklight.mixin;

import com.codex.blacklight.disguise.MorphBodyManager;
import net.minecraft.world.entity.boss.EnderDragonPart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EnderDragonPart.class)
public abstract class MorphBodyDragonPartMixin {
    @Inject(method = "isPickable", at = @At("HEAD"), cancellable = true)
    private void blacklight$disableMorphPartPick(CallbackInfoReturnable<Boolean> cir) {
        EnderDragonPart self = (EnderDragonPart) (Object) this;
        if (MorphBodyManager.isAnyMorphProxy(self.parentMob)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z", at = @At("HEAD"), cancellable = true)
    private void blacklight$disableMorphPartHurt(net.minecraft.world.damagesource.DamageSource source, float amount,
                                                 CallbackInfoReturnable<Boolean> cir) {
        EnderDragonPart self = (EnderDragonPart) (Object) this;
        if (MorphBodyManager.isAnyMorphProxy(self.parentMob)) {
            cir.setReturnValue(false);
        }
    }
}
