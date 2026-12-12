package com.codex.blacklight.client.renderer;

import com.codex.blacklight.entity.TendrilWebEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.List;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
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
    // The two render passes share a pose. Network offsets are encoded as
    // decimal strings, so parse once per client tick, not twice every frame.
    private static final WeakHashMap<TendrilWebEntity, WebPose> POSES = new WeakHashMap<>();

    static final class WebPose {
        private int tick = -1;
        private double sampledAt = -1;
        private List<Vec3> offsets;
        WeaponEffectMotion.Strand[] strands;

        void update(TendrilWebEntity web, double age) {
            if (tick != web.tickCount) {
                tick = web.tickCount;
                offsets = web.strandOffsets();
                if (strands == null || strands.length != offsets.size())
                    strands = new WeaponEffectMotion.Strand[offsets.size()];
            } else if (sampledAt == age) return;
            sampledAt = age;
            for (int i = 0; i < strands.length; i++) {
                strands[i] = WeaponEffectMotion.strand(offsets.get(i), i, age, web.maxLife(), web.webTier() >= 3);
            }
        }
    }

    static WeaponEffectMotion.Strand[] sample(TendrilWebEntity web, double age) {
        WebPose pose = POSES.computeIfAbsent(web, ignored -> new WebPose());
        pose.update(web, age);
        return pose.strands;
    }

    static double detail(double distance) {
        return 1 - WeaponEffectMotion.ease((distance - 14) / 18);
    }

    public TendrilWebRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public boolean shouldRender(TendrilWebEntity entity, Frustum frustum, double camX, double camY, double camZ) {
        double maxDist = entity.webRadius() + 48.0;
        return entity.distanceToSqr(camX, camY, camZ) <= maxDist * maxDist
                && frustum.isVisible(entity.getBoundingBox().inflate(entity.webRadius() + 3));
    }

    @Override
    public ResourceLocation getTextureLocation(TendrilWebEntity entity) {
        return BiomassGeometry.TEXTURE;
    }

    @Override
    public void render(TendrilWebEntity entity, float entityYaw, float partialTick, PoseStack poseStack,
                       MultiBufferSource buffers, int packedLight) {
        if (com.codex.blacklight.client.ShaderPackCompat.shadowPass() || VisionPowerRenderer.drawingSilhouettes()) return;
        // Only older, untagged servers need this second layer of veins.
        if (entity.bioBombMode() || entity.strandFrame().contains(";!A")) return;
        double time = entity.tickCount + (double) partialTick;
        float progress = (float) WeaponEffectMotion.unit(time / entity.maxLife());
        double distance = Math.sqrt(entity.distanceToSqr(Minecraft.getInstance().gameRenderer.getMainCamera().getPosition()));
        double detail = detail(distance);
        float swell = (float) Math.sin(progress * Math.PI);
        int tier = entity.webTier();
        boolean bioBomb = tier >= 3;
        float coreScale = (bioBomb ? 0.28F : tier == 2 ? 0.22F : tier == 1 ? 0.18F : 0.15F)
                * (0.76F + 0.38F * swell + 0.12F * Mth.sin((float) time * 1.1F));
        double pressure = WeaponEffectMotion.ease((progress - .70) / .24);
        coreScale *= 1 + .34 * pressure;
        Vec3 hub = Vec3.ZERO;

        poseStack.pushPose();
        try {
            // Solid 3D muscular tendrils & barbed spikes render via AuthoredDevastatorMesh in WeaponAttackRenderer;
            // this pass overlays the emissive crimson arterial heart, detonation shockwave, and glowing bio-vein coils.
            VertexConsumer glow = buffers.getBuffer(RenderType.entityTranslucentEmissive(BiomassGeometry.TEXTURE));
            int coreColor = crimson(pressure, bioBomb ? 220 : 205);
            BiomassGeometry.ellipsoid(poseStack, glow, LightTexture.FULL_BRIGHT, hub,
                    coreScale, coreScale * 0.88, coreScale, time * 1.4, coreColor);

            if (bioBomb && time < 12.0) {
                float waveT = (float) (time / 12.0);
                double waveR = 0.8 + (entity.webRadius() - 0.8) * (1.0 - (1.0 - waveT) * (1.0 - waveT));
                int alpha = Math.max(0, Math.min(204, (int) (204.0F * (1.0F - waveT))));
                int ringColor = (alpha << 24) | 0xDF2838;
                final int segs = detail > .25 ? 32 : 16;
                Vec3[] ringPts = new Vec3[segs + 1];
                for (int s = 0; s <= segs; s++) {
                    double a = (s % segs) * (Math.PI * 2.0 / segs) + time * 0.08;
                    double rad = waveR * (1.0 + 0.035 * Math.sin(a * 5.0 + time * 0.4));
                    ringPts[s] = new Vec3(Math.cos(a) * rad, -0.82, Math.sin(a) * rad);
                }
                BiomassGeometry.strand(poseStack, glow, LightTexture.FULL_BRIGHT, ringPts, 0.095 * (1.0 - 0.55 * waveT), 0.095 * (1.0 - 0.55 * waveT), ringColor);
            }

            var strands = sample(entity, time);
            double baseVein = bioBomb ? 0.044 : tier == 2 ? 0.036 : tier == 1 ? 0.028 : 0.022;
            for (int i = 0; i < strands.length; i++) {
                var strand = strands[i];
                if (strand == null) continue;
                double pulse = .5 + .5 * Math.cos(time * .62 - i * 1.73);
                int color = crimson(.82 * pressure + .18 * pulse, (int)(156 + 44 * pulse));
                double width = baseVein * (.83 + .20 * pulse + .18 * pressure);
                int steps = detail > .25 && strand.tip().lengthSqr() > 4 ? 11 : 6;
                BiomassGeometry.strand(poseStack, glow, LightTexture.FULL_BRIGHT,
                        vein(strand, steps, false), width, width * .28, color);
                if (bioBomb && (i & 1) == 0 && detail > .05) {
                    BiomassGeometry.strand(poseStack, glow, LightTexture.FULL_BRIGHT,
                            vein(strand, steps, true), width * .67 * detail, width * .20 * detail, color);
                }
                if (tier >= 2 && detail > .05 && strands.length >= 3) {
                    var other = strands[(i + 1) % strands.length];
                    if (other == null) continue;
                    double span = strand.tip().distanceToSqr(other.tip());
                    if (span <= .5 || span >= 72) continue;
                    Vec3 ma = strand.at(.44), mb = other.at(.44);
                    Vec3 mid = ma.lerp(mb, .5).add(0, .07 + .04 * Math.sin(time * .4 + i), 0);
                    BiomassGeometry.strand(poseStack, glow, LightTexture.FULL_BRIGHT, new Vec3[]{ma, mid, mb},
                            baseVein * .48 * detail, baseVein * .48 * detail, 0x78C81E2C);
                }
            }
        } finally {
            poseStack.popPose();
        }
    }

    private static int crimson(double pressure, int alpha) {
        return alpha << 24 | (202 + (int)(53 * pressure)) << 16
                | (28 + (int)(48 * pressure)) << 8 | (42 + (int)(50 * pressure));
    }

    private static Vec3[] vein(WeaponEffectMotion.Strand strand, int steps, boolean reverse) {
        Vec3[] path = new Vec3[steps];
        for (int s = 0; s < steps; s++) {
            double t = s / (steps - 1.0);
            double phase = strand.phase() + t * Math.PI * 2.5 + (reverse ? Math.PI : 0);
            double radius = Math.sin(t * Math.PI) * .115;
            path[s] = strand.at(t).add(strand.side().scale(radius * Math.cos(phase)))
                    .add(strand.up().scale(radius * Math.sin(phase)));
        }
        return path;
    }
}
