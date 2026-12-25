package com.codex.blacklight.mixin.client;

import com.codex.blacklight.client.MorphKeyRouter;
import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Disables third-party and non-morph Blacklight KeyMappings while morphed, preserving vanilla movement & X. */
@Mixin(KeyMapping.class)
public abstract class MorphKeyMappingMixin {
    @Shadow
    private int clickCount;

    @Inject(method = "consumeClick", at = @At("HEAD"), cancellable = true)
    private void blacklight$suppressModConsumeClick(CallbackInfoReturnable<Boolean> cir) {
        if (MorphKeyRouter.shouldSuppressMapping((KeyMapping) (Object) this)) {
            this.clickCount = 0;
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "isDown", at = @At("HEAD"), cancellable = true)
    private void blacklight$suppressModIsDown(CallbackInfoReturnable<Boolean> cir) {
        if (MorphKeyRouter.shouldSuppressMapping((KeyMapping) (Object) this)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "click", at = @At("TAIL"))
    private static void blacklight$dropSuppressedClick(com.mojang.blaze3d.platform.InputConstants.Key key,
                                                       org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        MorphKeyRouter.clearSuppressedClick(key);
        com.codex.blacklight.client.ApexDomainInput.routeSharedK(key);
    }
}
