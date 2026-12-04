package com.codex.blacklight.mixin.client;

import com.codex.blacklight.client.renderer.ApexSkyRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.LevelRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public abstract class ApexCloudSuppressMixin {
    @Inject(method = "renderClouds", at = @At("HEAD"), cancellable = true)
    private void blacklight$suppressVanillaClouds(PoseStack poseStack, Matrix4f frustumMatrix, Matrix4f projectionMatrix,
                                                  float partialTick, double camX, double camY, double camZ,
                                                  CallbackInfo ci) {
        if (ApexSkyRenderer.suppressVanillaClouds()) {
            ci.cancel();
        }
    }
}
