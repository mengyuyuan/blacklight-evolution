package com.codex.blacklight.mixin;

import com.codex.blacklight.firearms.VehicleOrdnanceProjectile;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.function.Predicate;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Narrow Blacklight shots before the normal impact hook. Other projectiles retain the original query. */
@Mixin(ThrowableProjectile.class)
public abstract class VehicleProjectileCollisionMixin {
    @WrapOperation(method="tick",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/projectile/ProjectileUtil;getHitResultOnMoveVector(Lnet/minecraft/world/entity/Entity;Ljava/util/function/Predicate;)Lnet/minecraft/world/phys/HitResult;"))
    private HitResult blacklight$actualVehicleHull(Entity projectile,Predicate<Entity> filter,Operation<HitResult> original){
        if (projectile instanceof com.codex.blacklight.firearms.OrdnanceProjectile round
                && round.getOwner() instanceof net.minecraft.server.level.ServerPlayer player) {
            Predicate<Entity> bodies = e -> !com.codex.blacklight.combat.ExternalHull.matches(e)
                    && !com.codex.blacklight.combat.ExternalOrdnance.passenger(e) && filter.test(e);
            return com.codex.blacklight.combat.ExternalOrdnance.launcher(player, round, filter,
                    original.call(projectile, bodies));
        }
        HitResult ordinary=original.call(projectile,filter);
        return projectile instanceof VehicleOrdnanceProjectile vehicle?vehicle.resolveActualHullImpact(ordinary):ordinary;
    }
}
