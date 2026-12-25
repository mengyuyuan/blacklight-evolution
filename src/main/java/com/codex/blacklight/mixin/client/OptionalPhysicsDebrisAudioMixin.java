package com.codex.blacklight.mixin.client;

import com.codex.blacklight.client.audio.DiveDebrisAudio;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** Optional physics contact mixer. Unknown versions keep their own callback unchanged. */
@Pseudo
@Mixin(targets="net.diebuddies.physics.sound.ContactSimulationCallback", remap=false)
public abstract class OptionalPhysicsDebrisAudioMixin {
    @WrapWithCondition(method="onContact", remap=false, require=0, at={
            @At(value="INVOKE",target="Lnet/minecraft/world/level/Level;playLocalSound(DDDLnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;FFZ)V"),
            @At(value="INVOKE",target="Lnet/minecraft/world/level/Level;m_7785_(DDDLnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;FFZ)V")
    })
    private boolean blacklight$debris(Level level, double x, double y, double z, SoundEvent sound,
                                      SoundSource source, float volume, float pitch, boolean distanceDelay) {
        return source != SoundSource.BLOCKS || DiveDebrisAudio.allow(level,x,y,z,volume);
    }
}
