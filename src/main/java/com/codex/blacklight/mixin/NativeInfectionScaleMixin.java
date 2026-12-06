package com.codex.blacklight.mixin;

import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.infection.NativeInfection;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Pose;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Entity.class)
public abstract class NativeInfectionScaleMixin {
    @WrapOperation(method = "refreshDimensions", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;getDimensions(Lnet/minecraft/world/entity/Pose;)Lnet/minecraft/world/entity/EntityDimensions;"))
    private EntityDimensions blacklight$nativeInfectionScale(Entity self, Pose pose, Operation<EntityDimensions> original) {
        EntityDimensions base = original.call(self, pose);
        if (self instanceof Mob mob && !(mob instanceof BlacklightInfectedHost) && NativeInfection.active(mob)) {
            float scale = NativeInfection.bodyScale(mob);
            if (scale > 1.001F) return base.scale(scale);
        }
        return base;
    }
}
