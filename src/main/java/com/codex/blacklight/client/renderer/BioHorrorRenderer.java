package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.model.BioHorrorModel;
import com.codex.blacklight.entity.BioHorrorKind;
import com.codex.blacklight.entity.BioHorrorRules;
import com.codex.blacklight.entity.BlacklightBioHorror;
import com.codex.blacklight.entity.BlacklightCocoon;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.LivingEntity;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

import java.util.function.Function;

/**
 * Emissive GeckoLib renderer for all Blacklight Bio-Horror monsters & evolution cocoons.
 */
public final class BioHorrorRenderer<T extends LivingEntity & GeoEntity> extends BlacklightCreatureRenderer<T> {
    private float partialTick;

    public BioHorrorRenderer(EntityRendererProvider.Context context, Function<T, String> asset, float shadowRadius) {
        super(context, new BioHorrorModel<>(asset));
        this.shadowRadius = shadowRadius;
        addRenderLayer(new AutoGlowingGeoLayer<>(this));
    }

    @Override
    public void renderCubesOfBone(PoseStack stack, GeoBone bone, VertexConsumer out, int light, int overlay, float red, float green, float blue, float alpha) {
        if (getAnimatable() instanceof BlacklightBioHorror horror && horror.kind() == BioHorrorKind.BROODMOTHER) {
            float flash = horror.sacFlashWeight(partialTick);
            if (flash > 0.0F && bone.getName().startsWith("sac_")) {
                light = LightTexture.FULL_BRIGHT;
                overlay = OverlayTexture.pack(OverlayTexture.u(flash * 0.6F), OverlayTexture.v(true));
            }
        }
        super.renderCubesOfBone(stack, bone, out, light, overlay, red, green, blue, alpha);
    }

    @Override
    public void render(T entity, float yaw, float partial, PoseStack stack, MultiBufferSource buffer, int light) {
        partialTick = partial;
        stack.pushPose();
        if (entity instanceof BlacklightBioHorror horror && horror.kind() == BioHorrorKind.AMALGAM) {
            float s = BioHorrorRules.amalgamScale(horror.stacks());
            stack.scale(s, s, s);
        } else if (entity instanceof BlacklightCocoon cocoon) {
            float s = BioHorrorRules.cocoonScale(cocoon.progress());
            stack.scale(s, s, s);
        }
        try {
            super.render(entity, yaw, partial, stack, buffer, light);
        } finally {
            stack.popPose();
        }
    }
}
