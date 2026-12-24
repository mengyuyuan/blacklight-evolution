package com.codex.blacklight.mixin;

import com.codex.blacklight.compat.ParasiteSupremacy;
import net.minecraft.world.entity.Entity;
import com.codex.blacklight.entity.BlacklightHive;
import com.codex.blacklight.infection.HiveSupport;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Prevents external parasite/conversion mods from discarding live Blacklight units or Prototype players. */
@Mixin(Entity.class)
public abstract class BlacklightEntityGuardMixin {
    // Keep Entity.move itself, including fall handling, stepOn and inside-block callbacks.
    // Another movement implementation may replace this call, in which case it owns collision.
    @WrapOperation(method = "move", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;collide(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;"), require = 0)
    private Vec3 blacklight$settledHive(Entity entity, Vec3 step, Operation<Vec3> original) {
        if (entity instanceof BlacklightHive hive && HiveSupport.restsOnBlock(hive, step)) return Vec3.ZERO;
        return original.call(entity, step);
    }

    @Inject(method = "remove", at = @At("HEAD"), cancellable = true)
    private void blacklight$guardExternalDiscard(Entity.RemovalReason reason, CallbackInfo ci) {
        if (ParasiteSupremacy.blockExternalDiscard((Entity)(Object)this, reason)) {
            ci.cancel();
        }
    }
}
