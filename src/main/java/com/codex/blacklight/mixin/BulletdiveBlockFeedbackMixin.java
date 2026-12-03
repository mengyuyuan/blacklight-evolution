package com.codex.blacklight.mixin;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.level.Level;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
@Mixin(Level.class)
public abstract class BulletdiveBlockFeedbackMixin {
    @WrapOperation(method="destroyBlock(Lnet/minecraft/core/BlockPos;ZLnet/minecraft/world/entity/Entity;I)Z",
            at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;levelEvent(ILnet/minecraft/core/BlockPos;I)V"))
    private void blacklight$budgetBreakFeedback(Level level,int event,BlockPos pos,int data,Operation<Void> original) {
        if(com.codex.blacklight.combat.BulletdiveBreakEffects.allowFeedback(level,event))original.call(level,event,pos,data);
    }
}
