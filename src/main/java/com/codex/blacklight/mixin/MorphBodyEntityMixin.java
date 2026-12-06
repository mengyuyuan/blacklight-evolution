package com.codex.blacklight.mixin;

import com.codex.blacklight.disguise.MorphBodyManager;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Ensures live symbiont morph bodies never produce solid entity collision boxes. */
@Mixin(Entity.class)
public abstract class MorphBodyEntityMixin {
    @Inject(method = "canBeCollidedWith()Z", at = @At("HEAD"), cancellable = true)
    private void blacklight$morphProxyNoSolidCollision(CallbackInfoReturnable<Boolean> cir) {
        if (MorphBodyManager.isAnyMorphProxy((Entity) (Object) this)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "canCollideWith(Lnet/minecraft/world/entity/Entity;)Z", at = @At("HEAD"), cancellable = true)
    private void blacklight$morphProxyNoMutualCollision(Entity other, CallbackInfoReturnable<Boolean> cir) {
        if (MorphBodyManager.isAnyMorphProxy((Entity) (Object) this) || MorphBodyManager.isAnyMorphProxy(other)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "isInvulnerableTo(Lnet/minecraft/world/damagesource/DamageSource;)Z", at = @At("HEAD"), cancellable = true)
    private void blacklight$morphProxyInvulnerable(net.minecraft.world.damagesource.DamageSource source, CallbackInfoReturnable<Boolean> cir) {
        if (MorphBodyManager.isAnyMorphProxy((Entity) (Object) this)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "playSound(Lnet/minecraft/sounds/SoundEvent;FF)V", at = @At("HEAD"), cancellable = true)
    private void blacklight$redirectMorphStepSound(net.minecraft.sounds.SoundEvent sound, float volume, float pitch,
                                                    org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        net.minecraft.world.entity.player.Player owner = MorphBodyManager.stepSoundOwner();
        if (owner != null && self != owner && MorphBodyManager.isAnyMorphProxy(self)) {
            owner.playSound(sound, volume, pitch);
            ci.cancel();
        }
    }
}
