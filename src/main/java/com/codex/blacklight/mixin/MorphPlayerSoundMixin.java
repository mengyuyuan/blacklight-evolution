package com.codex.blacklight.mixin;

import com.codex.blacklight.disguise.DisguiseSystem;
import com.codex.blacklight.disguise.MorphBodyManager;
import com.codex.blacklight.disguise.MorphMovementProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Player.class)
public abstract class MorphPlayerSoundMixin {
    @Inject(method = "getHurtSound(Lnet/minecraft/world/damagesource/DamageSource;)Lnet/minecraft/sounds/SoundEvent;",
            at = @At("HEAD"), cancellable = true)
    private void blacklight$morphHurtSound(DamageSource source, CallbackInfoReturnable<SoundEvent> cir) {
        Player self = (Player) (Object) this;
        if (!DisguiseSystem.active(self)) return;
        Mob body = MorphBodyManager.activeBodyAnySide(self);
        if (body == null || (Object) body == (Object) self) return;
        try {
            SoundEvent sound = ((LivingEntitySoundAccess) body).blacklight$getHurtSound(source);
            if (sound != null) {
                cir.setReturnValue(sound);
            }
        } catch (Throwable ignored) {}
    }

    @Inject(method = "getDeathSound()Lnet/minecraft/sounds/SoundEvent;",
            at = @At("HEAD"), cancellable = true)
    private void blacklight$morphDeathSound(CallbackInfoReturnable<SoundEvent> cir) {
        Player self = (Player) (Object) this;
        var state = com.codex.blacklight.registry.ModAttachments.peekData(self, com.codex.blacklight.registry.ModAttachments.PLAYER_STATE, null);
        if (state == null || !state.isInfected() || !state.isPrototypeMode() || !state.isDisguised()) return;
        Mob body = MorphBodyManager.activeBodyAnySide(self);
        if (body == null || (Object) body == (Object) self) return;
        try {
            SoundEvent sound = ((LivingEntitySoundAccess) body).blacklight$getDeathSound();
            if (sound != null) {
                cir.setReturnValue(sound);
            }
        } catch (Throwable ignored) {}
    }

    @Inject(method = "playStepSound(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V",
            at = @At("HEAD"), cancellable = true)
    private void blacklight$morphStepSound(BlockPos pos, BlockState state, CallbackInfo ci) {
        Player self = (Player) (Object) this;
        if (!DisguiseSystem.active(self)) return;
        Mob body = MorphBodyManager.activeBodyAnySide(self);
        if (body == null || (Object) body == (Object) self) return;
        if (MorphMovementProfile.isFullFlier(body, null) && !self.onGround()) {
            ci.cancel();
            return;
        }
        try {
            MorphBodyManager.runWithStepSoundOwner(self, () -> ((EntitySoundAccess) body).blacklight$playStepSound(pos, state));
            ci.cancel();
        } catch (Throwable ignored) {}
    }
}
