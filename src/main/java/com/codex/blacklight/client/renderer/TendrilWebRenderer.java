package com.codex.blacklight.client.renderer;

import com.codex.blacklight.entity.TendrilWebEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.List;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Renders the 3D writhing obsidian-and-crimson Prototype 2 Black Hole / Bio-Bomb tendril web. */
public final class TendrilWebRenderer extends EntityRenderer<TendrilWebEntity> {
    public TendrilWebRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public boolean shouldRender(TendrilWebEntity entity, Frustum frustum, double camX, double camY, double camZ) {
        double maxDist = entity.webRadius() + 48.0;
        return entity.distanceToSqr(camX, camY, camZ) <= maxDist * maxDist;
    }

    @Override
    public ResourceLocation getTextureLocation(TendrilWebEntity entity) {
        return BiomassGeometry.TEXTURE;
    }

    @Override
    public void render(TendrilWebEntity entity, float entityYaw, float partialTick, PoseStack poseStack,
                       MultiBufferSource buffers, int packedLight) {
        double time = entity.tickCount + partialTick;
        float progress = Mth.clamp((float) time / (float) entity.maxLife(), 0.0F, 1.0F);
        float swell = (float) Math.sin(progress * Math.PI);
        int tier = entity.webTier();
        boolean bioBomb = tier >= 3;
        float coreScale = (bioBomb ? 0.28F : tier == 2 ? 0.22F : tier == 1 ? 0.18F : 0.15F)
                * (0.76F + 0.38F * swell + 0.12F * Mth.sin((float) time * 1.1F));
        Vec3 hub = Vec3.ZERO;

        poseStack.pushPose();
        try {
            // Solid 3D muscular tendrils & barbed spikes render via AuthoredDevastatorMesh in WeaponAttackRenderer;
            // this pass overlays the emissive crimson arterial heart, detonation shockwave, and glowing bio-vein coils.
            VertexConsumer glow = buffers.getBuffer(RenderType.entityTranslucentEmissive(BiomassGeometry.TEXTURE));
            int coreColor = bioBomb ? (progress > 0.68F ? 0xE8FF4E5C : 0xD8D81E2E) : progress > 0.72F ? 0xE0FF4250 : 0xD0C81D2B;
            BiomassGeometry.ellipsoid(poseStack, glow, LightTexture.FULL_BRIGHT, hub,
                    coreScale, coreScale * 0.88, coreScale, time * 1.4, coreColor);

            if (bioBomb && time < 12.0) {
                float waveT = (float) (time / 12.0);
                double waveR = 0.8 + 9.8 * (1.0 - (1.0 - waveT) * (1.0 - waveT));
                int alpha = Math.max(0, Math.min(204, (int) (204.0F * (1.0F - waveT))));
                int ringColor = (alpha << 24) | 0xDF2838;
                final int segs = 16;
                Vec3[] ringPts = new Vec3[segs + 1];
                for (int s = 0; s <= segs; s++) {
                    double a = (s % segs) * (Math.PI * 2.0 / segs) + time * 0.08;
                    double rad = waveR * (1.0 + 0.10 * Math.sin(a * 5.0 + time * 0.9));
                    ringPts[s] = new Vec3(Math.cos(a) * rad, -0.82, Math.sin(a) * rad);
                }
                BiomassGeometry.strand(poseStack, glow, LightTexture.FULL_BRIGHT, ringPts, 0.095 * (1.0 - 0.55 * waveT), 0.095 * (1.0 - 0.55 * waveT), ringColor);
            }

            List<Vec3> targets = entity.strandOffsets();
            double baseVein = bioBomb ? 0.044 : tier == 2 ? 0.036 : tier == 1 ? 0.028 : 0.022;
            int veinColor = bioBomb ? (progress > 0.68F ? 0xEEFF5562 : 0xD8DC2434) : progress > 0.72F ? 0xDEFF4555 : 0xCCCE2030;
            for (int i = 0; i < targets.size(); i++) {
                Vec3 end = targets.get(i);
                double len = end.length();
                if (len < 0.25) continue;

                Vec3[] innerPts = buildTendrilArc(hub, end, time, i, progress, true);
                BiomassGeometry.strand(poseStack, glow, LightTexture.FULL_BRIGHT, innerPts,
                        baseVein, baseVein * 0.28, veinColor);
                if (bioBomb && (i & 1) == 0) {
                    Vec3[] outerPts = buildTendrilArc(hub, end, time + 1.4, i, progress, false);
                    BiomassGeometry.strand(poseStack, glow, LightTexture.FULL_BRIGHT, outerPts,
                            baseVein * 0.72, baseVein * 0.20, veinColor);
                }
            }
            if ((bioBomb || tier >= 2) && targets.size() >= 3) {
                int crossColor = (0x98 << 24) | 0xC81E2C;
                for (int i = 0; i < targets.size(); i++) {
                    Vec3 a = targets.get(i);
                    Vec3 b = targets.get((i + 1) % targets.size());
                    if (a.distanceToSqr(b) > 0.5 && a.distanceToSqr(b) < 72.0) {
                        Vec3 ma = hub.lerp(a, 0.44).add(0.0, 0.30, 0.0);
                        Vec3 mb = hub.lerp(b, 0.44).add(0.0, 0.30, 0.0);
                        BiomassGeometry.strand(poseStack, glow, LightTexture.FULL_BRIGHT, new Vec3[]{ma, ma.lerp(mb, 0.5).add(0.0, 0.10, 0.0), mb}, baseVein * 0.48, baseVein * 0.48, crossColor);
                    }
                }
            }
        } finally {
            poseStack.popPose();
        }
    }

    private static Vec3[] buildTendrilArc(Vec3 hub, Vec3 end, double time, int index, float progress, boolean secondary) {
        final int steps = 11;
        Vec3[] pts = new Vec3[steps];
        Vec3 span = end.subtract(hub);
        double len = span.length();
        Vec3 dir = len > 1e-4 ? span.scale(1.0 / len) : new Vec3(0, 1, 0);
        Vec3 perp = dir.cross(Math.abs(dir.y) > 0.9 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0)).normalize();
        Vec3 up = perp.cross(dir).normalize();
        double tighten = Math.max(0.38, 1.0 - 0.55 * progress);
        double archHeight = Math.min(1.15, Math.max(0.20, len * 0.12)) * (dir.y <= 0.18 ? 1.0 : 0.40);
        double phase = index * 1.73 + time * (secondary ? 0.42 : 0.28);
        for (int s = 0; s < steps; s++) {
            double t = s / (steps - 1.0);
            double envelope = Math.sin(t * Math.PI) * tighten;
            double arch = archHeight * Math.sin(Math.pow(t, 0.72) * Math.PI);
            double w1 = Math.sin(t * Math.PI * 2.0 + phase) * 0.34 * envelope;
            double w2 = Math.cos(t * Math.PI * 1.5 - phase * 0.8) * 0.24 * envelope;
            if (secondary) {
                w1 = -w1 * 0.75 + 0.08 * envelope;
                w2 = w2 * 0.75;
            }
            pts[s] = hub.lerp(end, t).add(0.0, arch, 0.0).add(perp.scale(w1)).add(up.scale(w2));
        }
        return pts;
    }
}
