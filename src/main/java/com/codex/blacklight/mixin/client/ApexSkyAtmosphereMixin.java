package com.codex.blacklight.mixin.client;

import com.codex.blacklight.client.ApexClientState;
import com.codex.blacklight.client.renderer.ApexSkyRenderer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClientLevel.class)
public abstract class ApexSkyAtmosphereMixin {
    @Inject(method = "getSkyColor", at = @At("RETURN"), cancellable = true)
    private void blacklight$tintApexSkyColor(Vec3 pos, float partialTick, CallbackInfoReturnable<Vec3> cir) {
        if (ApexClientState.displayStage(partialTick) > 0.01F) {
            cir.setReturnValue(ApexSkyRenderer.tintSkyColor(cir.getReturnValue(), partialTick));
        }
    }

    @Inject(method = "getCloudColor", at = @At("RETURN"), cancellable = true)
    private void blacklight$tintApexCloudColor(float partialTick, CallbackInfoReturnable<Vec3> cir) {
        if (ApexClientState.displayStage(partialTick) > 0.01F) {
            cir.setReturnValue(ApexSkyRenderer.tintCloudColor(cir.getReturnValue(), partialTick));
        }
    }
}
