package com.codex.blacklight.mixin.client;

import com.codex.blacklight.client.renderer.PhysicsDeathBridge;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/** Physics Mod can set deathTime=20 before a fatal blade packet in the same tick. */
@Pseudo
@Mixin(targets="net.diebuddies.physics.PhysicsMod", remap=false)
public abstract class OptionalPhysicsDeathMixin {
    @WrapMethod(method="blockifyEntity(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;)V", require=0)
    private static void blacklight$routeCorpse(Level level, LivingEntity mob, Operation<Void> original) {
        if (!PhysicsDeathBridge.offer(level, mob, () -> original.call(level,mob))) original.call(level,mob);
    }
}
