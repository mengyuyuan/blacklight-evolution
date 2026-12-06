package com.codex.blacklight.mixin;

import com.codex.blacklight.disguise.MorphBodyManager;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Ravager;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Ravager.class)
public abstract class MorphBodyRavagerMixin {
    @Inject(method = "roar()V", at = @At("HEAD"), cancellable = true)
    private void blacklight$stopMorphRavagerRoar(CallbackInfo ci) {
        if (MorphBodyManager.isAnyMorphProxy((Ravager) (Object) this)) {
            ci.cancel();
        }
    }

    @WrapOperation(method = "aiStep()V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;destroyBlock(Lnet/minecraft/core/BlockPos;ZLnet/minecraft/world/entity/Entity;)Z"))
    private boolean blacklight$preventMorphRavagerLeafGrief(Level level, BlockPos pos, boolean drop, Entity entity,
                                                             Operation<Boolean> original) {
        if (MorphBodyManager.isAnyMorphProxy((Ravager) (Object) this)) {
            return false;
        }
        return original.call(level, pos, drop, entity);
    }
}
