package com.codex.blacklight.client.renderer;

import com.codex.blacklight.entity.BlacklightSporePod;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

/** Pulsing glowing crimson-amber spore cocoon projectile fired by the Broodmother. */
public final class SporePodRenderer extends EntityRenderer<BlacklightSporePod> {
    public SporePodRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public ResourceLocation getTextureLocation(BlacklightSporePod entity) {
        return ConsumedMobVisuals.WHITE;
    }

    @Override
    public void render(BlacklightSporePod entity, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        var out = buffers.getBuffer(RenderType.entityCutoutNoCull(ConsumedMobVisuals.WHITE));
        float pulse = 1.0F + 0.14F * (float) Math.sin((entity.tickCount + partial) * 0.65D);
        InfectionCombatVisuals.flesh(pose, out, LightTexture.FULL_BRIGHT, Vec3.ZERO, 0.28D, pulse);
        var vel = entity.getDeltaMovement();
        if (vel.lengthSqr() > 1e-4D) {
            var behind = vel.normalize().scale(-0.55D);
            ConsumedMobVisuals.tube(pose, out, LightTexture.FULL_BRIGHT, Vec3.ZERO, behind, 0.045D, 0xFFFF4A28);
        }
        super.render(entity, yaw, partial, pose, buffers, light);
    }
}
