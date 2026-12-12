package com.codex.blacklight.mixin;

import com.codex.blacklight.disguise.MorphBodyManager;
import net.minecraft.world.entity.monster.Shulker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Ensures Shulker morph bodies never expose a solid block-like collision box. */
@Mixin(Shulker.class)
public abstract class MorphBodyShulkerMixin {
    @Inject(method = "canBeCollidedWith()Z", at = @At("HEAD"), cancellable = true)
    private void blacklight$morphShulkerNoSolidCollision(CallbackInfoReturnable<Boolean> cir) {
        if (MorphBodyManager.isAnyMorphProxy((Shulker) (Object) this)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "teleportSomewhere()Z", at = @At("HEAD"), cancellable = true)
    private void blacklight$morphShulkerNoTeleport(CallbackInfoReturnable<Boolean> cir) {
        if (MorphBodyManager.isAnyMorphProxy((Shulker) (Object) this)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "findNewAttachment()V", at = @At("HEAD"), cancellable = true)
    private void blacklight$morphShulkerNoAttachmentSnap(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if (MorphBodyManager.isAnyMorphProxy((Shulker) (Object) this)) {
            ci.cancel();
        }
    }

    @Inject(method = "onPeekAmountChange()V", at = @At("HEAD"), cancellable = true)
    private void blacklight$morphShulkerNoPeekMoveEntities(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        // A detached appearance ticks its lid for animation only. Vanilla's
        // lid displacement can otherwise lift its real host or a bystander.
        var shell = (Shulker) (Object) this;
        if (MorphBodyManager.isAnyMorphProxy(shell) || (shell.level().isClientSide && !shell.isAddedToLevel())) {
            ci.cancel();
        }
    }
}
