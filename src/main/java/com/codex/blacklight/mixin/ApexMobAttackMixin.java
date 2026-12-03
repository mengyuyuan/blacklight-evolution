package com.codex.blacklight.mixin;

import com.codex.blacklight.compat.ParasiteSupremacy;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Ensures Apex Blacklight Bosses apply 6x damage before foreign Entity.hurt overrides clamp incoming damage. */
@Mixin(Mob.class)
public abstract class ApexMobAttackMixin {
    @WrapOperation(method = "doHurtTarget", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z"))
    private boolean blacklight$apexMobAttack(Entity target, DamageSource source, float amount, Operation<Boolean> original) {
        return ParasiteSupremacy.dispatchApexHurt(target, source, amount, (s, a) -> original.call(target, s, a));
    }
}
