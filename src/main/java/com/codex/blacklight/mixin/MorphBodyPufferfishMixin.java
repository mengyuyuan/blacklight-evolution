package com.codex.blacklight.mixin;

import com.codex.blacklight.disguise.MorphBodyManager;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.Pufferfish;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Pufferfish.class)
public abstract class MorphBodyPufferfishMixin {
    @Inject(method = "touch(Lnet/minecraft/world/entity/Mob;)V", at = @At("HEAD"), cancellable = true)
    private void blacklight$stopMorphPufferfishSting(Mob target, CallbackInfo ci) {
        if (MorphBodyManager.isAnyMorphProxy((Pufferfish) (Object) this)) {
            ci.cancel();
        }
    }
}
