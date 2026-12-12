package com.codex.blacklight.mixin.client;

import com.codex.blacklight.client.renderer.DisguiseRenderer;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.resources.PlayerSkin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Overrides skin with the consumed player's PlayerSkin while a player disguise is active. */
@Mixin(AbstractClientPlayer.class)
public abstract class PlayerDisguiseSkinMixin {
    @Inject(method = "getSkin", at = @At("HEAD"), cancellable = true)
    private void blacklight$disguisedPlayerSkin(CallbackInfoReturnable<PlayerSkin> cir) {
        PlayerSkin skin = DisguiseRenderer.disguisedSkin((AbstractClientPlayer) (Object) this);
        if (skin != null) cir.setReturnValue(skin);
    }
}
