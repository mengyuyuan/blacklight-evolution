package com.codex.blacklight.mixin;

import com.codex.blacklight.combat.HeavySlowMotion;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = MinecraftServer.class, priority = 900)
public abstract class HeavySlowMotionServerMixin {
    // Keep the tick deadline, overload correction and delayed-task budget in the same units
    // without blocking other mods (e.g. Citadel) that also scale MinecraftServer#runServer.
    @ModifyExpressionValue(method = "runServer", at = @At(value = "CONSTANT", args = "longValue=50"), require = 0)
    private long blacklight$heavyTickInterval(long original) {
        return HeavySlowMotion.serverMillis((MinecraftServer) (Object) this, original);
    }
}
