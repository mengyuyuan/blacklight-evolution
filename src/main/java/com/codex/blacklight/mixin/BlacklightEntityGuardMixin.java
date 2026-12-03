package com.codex.blacklight.mixin;

import com.codex.blacklight.compat.ParasiteSupremacy;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Prevents external parasite/conversion mods from discarding live Blacklight units or Prototype players. */
@Mixin(Entity.class)
public abstract class BlacklightEntityGuardMixin {
    @Inject(method = "remove", at = @At("HEAD"), cancellable = true)
    private void blacklight$guardExternalDiscard(Entity.RemovalReason reason, CallbackInfo ci) {
        if (ParasiteSupremacy.blockExternalDiscard((Entity)(Object)this, reason)) {
            ci.cancel();
        }
    }
}
