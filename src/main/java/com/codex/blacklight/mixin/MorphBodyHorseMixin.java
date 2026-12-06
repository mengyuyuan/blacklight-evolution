package com.codex.blacklight.mixin;

import com.codex.blacklight.disguise.MorphBodyManager;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Ensures equine morph bodies (Horse/Donkey/Mule/Camel/Llama) override AbstractHorse#isPushable safely. */
@Mixin(AbstractHorse.class)
public abstract class MorphBodyHorseMixin {
    @Inject(method = "isPushable()Z", at = @At("HEAD"), cancellable = true)
    private void blacklight$morphHorseNotPushable(CallbackInfoReturnable<Boolean> cir) {
        if (MorphBodyManager.isAnyMorphProxy((AbstractHorse) (Object) this)) {
            cir.setReturnValue(false);
        }
    }
}
