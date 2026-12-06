package com.codex.blacklight.mixin;

import com.codex.blacklight.disguise.MorphBodyManager;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Mob.class)
public abstract class MorphBodyMobMixin {
    @Inject(method = "serverAiStep()V", at = @At("HEAD"), cancellable = true)
    private void blacklight$freezeMorphMobAi(CallbackInfo ci) {
        if (MorphBodyManager.isAnyMorphProxy((Mob) (Object) this)) {
            ci.cancel();
        }
    }

    @Inject(method = "interact(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResult;",
            at = @At("HEAD"), cancellable = true)
    private void blacklight$blockMorphMobInteract(Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
        if (MorphBodyManager.isAnyMorphProxy((Mob) (Object) this)) {
            cir.setReturnValue(InteractionResult.PASS);
        }
    }

    @Inject(method = "convertTo(Lnet/minecraft/world/entity/EntityType;Z)Lnet/minecraft/world/entity/Mob;",
            at = @At("HEAD"), cancellable = true)
    private <T extends Mob> void blacklight$preventMorphConversion(EntityType<T> type, boolean keepEquipment, CallbackInfoReturnable<T> cir) {
        if (MorphBodyManager.isAnyMorphProxy((Mob) (Object) this)) {
            cir.setReturnValue(null);
        }
    }

    @Inject(method = "isSunBurnTick()Z", at = @At("HEAD"), cancellable = true)
    private void blacklight$preventMorphSunBurn(CallbackInfoReturnable<Boolean> cir) {
        if (MorphBodyManager.isAnyMorphProxy((Mob) (Object) this)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "canPickUpLoot()Z", at = @At("HEAD"), cancellable = true)
    private void blacklight$preventMorphLootPickup(CallbackInfoReturnable<Boolean> cir) {
        if (MorphBodyManager.isAnyMorphProxy((Mob) (Object) this)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "checkDespawn()V", at = @At("HEAD"), cancellable = true)
    private void blacklight$preventMorphPeacefulDespawn(CallbackInfo ci) {
        if (MorphBodyManager.isAnyMorphProxy((Mob) (Object) this)) {
            ci.cancel();
        }
    }
}
