package com.codex.blacklight.mixin;

import com.codex.blacklight.disguise.MorphBodyManager;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.boss.EnderDragonPart;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EnderDragon.class)
public abstract class MorphBodyDragonMixin {
    @Inject(method = "aiStep", at = @At("HEAD"), cancellable = true)
    private void blacklight$freezeMorphDragonAi(CallbackInfo ci) {
        EnderDragon self = (EnderDragon) (Object) this;
        if (!MorphBodyManager.isAnyMorphProxy(self)) {
            return;
        }
        self.inWall = false;
        self.oFlapTime = self.flapTime;
        self.flapTime += self.onGround() ? 0.04F : 0.13F;
        if (self.posPointer < 0) {
            for (int i = 0; i < self.positions.length; ++i) {
                self.positions[i][0] = self.getYRot();
                self.positions[i][1] = self.getY();
                self.positions[i][2] = 0.0D;
            }
            self.posPointer = 0;
        }
        if (++self.posPointer >= self.positions.length) {
            self.posPointer = 0;
        }
        self.positions[self.posPointer][0] = self.getYRot();
        self.positions[self.posPointer][1] = self.getY();
        self.positions[self.posPointer][2] = 0.0D;
        for (EnderDragonPart part : self.getSubEntities()) {
            part.xo = self.getX();
            part.yo = self.getY();
            part.zo = self.getZ();
            part.xOld = self.getX();
            part.yOld = self.getY();
            part.zOld = self.getZ();
            part.setPos(self.getX(), self.getY(), self.getZ());
        }
        ci.cancel();
    }

    @Inject(method = "getAmbientSound", at = @At("HEAD"), cancellable = true)
    private void blacklight$muteMorphDragonAmbient(CallbackInfoReturnable<SoundEvent> cir) {
        EnderDragon self = (EnderDragon) (Object) this;
        if (MorphBodyManager.isAnyMorphProxy(self)) {
            cir.setReturnValue(null);
        }
    }
}
