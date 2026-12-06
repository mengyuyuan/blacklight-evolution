package com.codex.blacklight.mixin;

import com.codex.blacklight.disguise.MorphBodyManager;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(WitherBoss.class)
public abstract class MorphBodyWitherMixin {
    @Inject(method = "startSeenByPlayer(Lnet/minecraft/server/level/ServerPlayer;)V", at = @At("HEAD"), cancellable = true)
    private void blacklight$suppressMorphWitherBossBar(ServerPlayer player, CallbackInfo ci) {
        if (MorphBodyManager.isAnyMorphProxy((WitherBoss) (Object) this)) {
            ci.cancel();
        }
    }
}
