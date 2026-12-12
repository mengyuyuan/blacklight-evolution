package com.codex.blacklight.mixin.client;

import com.codex.blacklight.client.renderer.DisguiseRenderer;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Overrides skin texture and model with the consumed player's skin while a player disguise is active. */
@Mixin(AbstractClientPlayer.class)
public abstract class PlayerDisguiseSkinMixin {
    @Inject(method = "getSkinTextureLocation", at = @At("HEAD"), cancellable = true)
    private void blacklight$disguisedSkinTexture(CallbackInfoReturnable<ResourceLocation> cir) {
        ResourceLocation tex = DisguiseRenderer.disguisedSkinTexture((AbstractClientPlayer) (Object) this);
        if (tex != null) cir.setReturnValue(tex);
    }

    @Inject(method = "getModelName", at = @At("HEAD"), cancellable = true)
    private void blacklight$disguisedSkinModel(CallbackInfoReturnable<String> cir) {
        String model = DisguiseRenderer.disguisedSkinModel((AbstractClientPlayer) (Object) this);
        if (model != null) cir.setReturnValue(model);
    }
}
