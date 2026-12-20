package com.codex.blacklight.mixin;

import com.codex.blacklight.compat.ParasiteSupremacy;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Ensures active Prototype players apply 6x damage before foreign Entity.hurt overrides clamp incoming damage. */
// One Punch Crafts replaces Player.attack at priority 1000. Mixin only lets
// a higher-priority injector wrap calls in a method merged by another mixin.
@Mixin(value = Player.class, priority = 1001)
public abstract class ApexPlayerAttackMixin {
    @WrapOperation(method = "attack", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z"), require = 0)
    private boolean blacklight$apexPlayerPrimaryAttack(Entity target, DamageSource source, float amount, Operation<Boolean> original) {
        return ParasiteSupremacy.dispatchApexHurt(target, source, amount, (s, a) -> original.call(target, s, a));
    }

    @WrapOperation(method = "attack", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z"), require = 0)
    private boolean blacklight$apexPlayerSweepAttack(LivingEntity target, DamageSource source, float amount, Operation<Boolean> original) {
        return ParasiteSupremacy.dispatchApexHurt(target, source, amount, (s, a) -> original.call(target, s, a));
    }
}
