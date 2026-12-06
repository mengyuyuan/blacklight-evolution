package com.codex.blacklight.mixin;

import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(LivingEntity.class)
public interface LivingEntitySoundAccess {
    @Invoker("getHurtSound")
    SoundEvent blacklight$getHurtSound(DamageSource source);

    @Invoker("getDeathSound")
    SoundEvent blacklight$getDeathSound();
}
