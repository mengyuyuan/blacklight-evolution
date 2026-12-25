package com.codex.blacklight.mixin;

import com.codex.blacklight.power.DeathProtection;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerPlayer.class)
public abstract class PlayerDeathGuardMixin implements DeathProtection.SavedPlayer {
    @Unique private int blacklight$preventedDeathTick = Integer.MIN_VALUE;

    @Override
    public void blacklight$markDeathPrevented() {
        blacklight$preventedDeathTick = ((ServerPlayer)(Object)this).server.getTickCount();
    }

    @Inject(method = "die", at = @At("HEAD"), cancellable = true)
    private void blacklight$ignoreStaleDeath(DamageSource source, CallbackInfo callback) {
        ServerPlayer player = (ServerPlayer)(Object)this;
        // Vanilla refuses the respawn request if HP is positive. Do not send that
        // death screen or drop the inventory for a hit Blacklight already stopped.
        // A second, genuinely lethal hit in this tick still runs the normal path.
        if (blacklight$preventedDeathTick == player.server.getTickCount()
                && DeathProtection.recovered(player)) callback.cancel();
    }
}
