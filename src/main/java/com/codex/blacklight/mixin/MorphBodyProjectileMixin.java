package com.codex.blacklight.mixin;

import com.codex.blacklight.disguise.MorphBodyManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.neoforged.neoforge.entity.PartEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Projectile.class)
public abstract class MorphBodyProjectileMixin {
    @Inject(method = "canHitEntity(Lnet/minecraft/world/entity/Entity;)Z", at = @At("HEAD"), cancellable = true)
    private void blacklight$ignoreMorphProxyHit(Entity target, CallbackInfoReturnable<Boolean> cir) {
        if (MorphBodyManager.isAnyMorphProxy(target)
                || (target instanceof PartEntity<?> part && MorphBodyManager.isAnyMorphProxy(part.getParent()))) {
            cir.setReturnValue(false);
        }
    }
}
