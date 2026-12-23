package com.codex.blacklight.mixin.client;

import com.codex.blacklight.client.ShieldAtlasSources;
import net.minecraft.client.renderer.texture.atlas.SpriteSource;
import net.minecraft.client.renderer.texture.atlas.SpriteResourceLoader;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/** Run after all pack contributions, before any sprite decoding. */
@Mixin(SpriteResourceLoader.class)
abstract class ShieldAtlasMixin {
    @Shadow @Final private List<SpriteSource> sources;

    @Inject(method = "load", at = @At("RETURN"))
    private static void blacklight$shieldAtlas(ResourceManager manager, ResourceLocation id,
                                               CallbackInfoReturnable<SpriteResourceLoader> result) {
        if (!ShieldAtlasSources.isShieldAtlas(id)) return;
        var atlas = (ShieldAtlasMixin) (Object) result.getReturnValue();
        ShieldAtlasSources.restrict(atlas.sources);
    }
}
