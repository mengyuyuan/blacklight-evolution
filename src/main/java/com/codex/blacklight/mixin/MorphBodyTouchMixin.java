package com.codex.blacklight.mixin;

import com.codex.blacklight.disguise.MorphBodyManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Pufferfish;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({Pufferfish.class, Slime.class})
public abstract class MorphBodyTouchMixin {
    @Inject(method = "playerTouch(Lnet/minecraft/world/entity/player/Player;)V", at = @At("HEAD"), cancellable = true)
    private void blacklight$disableMorphPassiveTouchDamage(Player player, CallbackInfo ci) {
        if (MorphBodyManager.isAnyMorphProxy((Entity) (Object) this)) {
            ci.cancel();
        }
    }
}
