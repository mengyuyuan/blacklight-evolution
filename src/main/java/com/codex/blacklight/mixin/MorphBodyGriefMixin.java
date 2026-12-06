package com.codex.blacklight.mixin;

import com.codex.blacklight.disguise.MorphBodyManager;
import net.minecraft.world.entity.animal.SnowGolem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SnowGolem.class)
public abstract class MorphBodyGriefMixin {
    @Inject(method = "aiStep()V", at = @At("HEAD"), cancellable = true)
    private void blacklight$stopMorphSpeciesAiStep(CallbackInfo ci) {
        SnowGolem self = (SnowGolem) (Object) this;
        if (!self.level().isClientSide && MorphBodyManager.isAnyMorphProxy(self)) {
            ci.cancel();
        }
    }
}
