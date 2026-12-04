package com.codex.blacklight.mixin;

import com.codex.blacklight.disguise.MorphBodyManager;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Ensures live morphed symbiont bodies and aim anchors never persist to chunk NBT across crashes or unloads.
 */
@Mixin(Entity.class)
public abstract class MorphBodyNoSaveMixin {
    @Inject(method = "shouldBeSaved()Z", at = @At("HEAD"), cancellable = true)
    private void blacklight$neverSerializeMorphProxy(CallbackInfoReturnable<Boolean> cir) {
        Entity self = (Entity) (Object) this;
        var data = self.getPersistentData();
        if (data.getBoolean("BlacklightMorphBody") || data.getBoolean("BlacklightMorphAimTarget")) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "push(Lnet/minecraft/world/entity/Entity;)V", at = @At("HEAD"), cancellable = true)
    private void blacklight$neverPushMorphProxy(Entity other, CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        if (MorphBodyManager.isAnyMorphProxy(self) || MorphBodyManager.isAnyMorphProxy(other)) {
            ci.cancel();
        }
    }
}
