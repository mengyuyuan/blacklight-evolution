package com.codex.blacklight.mixin;

import com.codex.blacklight.power.DeathProtection;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.mega.revelationfix.util.entity.EntityActuallyHurt", remap = false)
public abstract class OptionalRevelationDeathMixin {
    @Inject(method = "die(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/damagesource/DamageSource;Z)V",
            at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void blacklight$finishPlayerDeathOnce(LivingEntity victim, DamageSource source,
                                                  boolean special, CallbackInfo callback) {
        if (!(victim instanceof ServerPlayer player) || !player.isDeadOrDying()
                || !DeathProtection.handles(player)) return;
        // Revelation's mob fallback checks LivingEntity.dead, which ServerPlayer.die
        // does not set. It would post a second death, force zero HP and drop loot
        // even after a successful rescue. Keep the original hit, totem and source.
        player.die(source);
        callback.cancel();
    }
}
