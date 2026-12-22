package com.codex.wardrobe.mixin;

import java.util.Map;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * The six map reads in Forge 1.40 use the raw profile metadata, whereas the
 * vanilla dispatcher uses "default" if no renderer matches. Only change the
 * lookup key inside Blacklight. The player's model and texture stay untouched.
 */
@Mixin(value = com.codex.blacklight.client.renderer.StandalonePlayerRendering.class, remap = false)
abstract class ModelLookupMixin {
    @Shadow @Final private static Map<String, ?> RENDERERS;
    @Unique private static boolean blacklightWardrobe$reported;

    @ModifyArg(method = {"hand", "rendererFor", "player"}, at = @At(
            value = "INVOKE", target = "Ljava/util/Map;get(Ljava/lang/Object;)Ljava/lang/Object;"),
            index = 0, remap = false, require = 6, allow = 6)
    private static Object blacklightWardrobe$modelKey(Object key) {
        if (RENDERERS.containsKey(key) || !RENDERERS.containsKey("default")) return key;
        if (!blacklightWardrobe$reported) {
            blacklightWardrobe$reported = true;
            org.slf4j.LoggerFactory.getLogger("BlacklightWardrobe").info(
                    "Using the default renderer for an unregistered skin model.");
        }
        return "default";
    }
}
