package com.codex.blacklight.mixin;

import com.codex.blacklight.disguise.MorphBodyManager;
import net.minecraft.world.entity.monster.EnderMan;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EnderMan.class)
public abstract class MorphBodyEndermanMixin {
    @Inject(method = "teleport()Z", at = @At("HEAD"), cancellable = true)
    private void blacklight$preventMorphEndermanTeleport(CallbackInfoReturnable<Boolean> cir) {
        if (MorphBodyManager.isAnyMorphProxy((EnderMan) (Object) this)) {
            cir.setReturnValue(false);
        }
    }
}
