package com.codex.blacklight.client.renderer;

import com.codex.blacklight.disguise.DisguiseIdentity;
import com.codex.blacklight.disguise.DisguiseMorph;
import com.codex.blacklight.disguise.DisguiseSystem;
import com.codex.blacklight.registry.ModAttachments;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

/**
 * Native Blacklight organic morph transformation VFX (Forge 1.20.1):
 * pairs real-mesh liquid biomass coating (via BiomassCoatBuffers) with anatomical jointed
 * charcoal-muscle fiber bundles, molting sinew flaps, muted arterial tendons, grounded root
 * anchors, and a peripheral textured first-person tendril creep.
 */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class MorphTendrilVfx {
    private static final double GOLDEN_ANGLE = 2.399963229728653D;
    private static final int[] CHARCOAL_TINTS = {0xFFFFFFFF, 0xFFE6E2E5, 0xFFD8CACD};
    private static final int[] FLAP_TINTS = {0xFFE6E2E5, 0xFFD0BCC0};
    private static final int[] ARTERIAL_TINTS = {0xFFBD9692, 0xFFA8646A, 0xFF964C52};

    private MorphTendrilVfx() {}

    /**
     * Computes {coverage, reshape} for BiomassCoatBuffers during morph transitions.
     * Phase 1 (!incoming, 0.0 -> 0.50): creeps upward 0 -> 1.0 and softens silhouette up to 0.54.
     * Phase 2 (incoming, 0.50 -> 1.0): recedes 1.0 -> 0 and unfolds the emerging form cleanly.
     */
    public static float[] bodyCoatParams(float progress, boolean incoming) {
        if (progress <= 0.005F || progress >= 0.995F) {
            return new float[]{0.0F, 0.0F};
        }
        if (!incoming) {
            float p1 = Mth.clamp(progress * 2.0F, 0.0F, 1.0F);
            float coverage = smoothstep(0.02F, 0.84F, p1);
            float reshape = BiomassSurfaceBounds.ease((p1 - 0.28F) / 0.72F) * 0.54F;
            return new float[]{coverage, reshape};
        }
        float p2 = Mth.clamp((progress - 0.50F) * 2.0F, 0.0F, 1.0F);
        float coverage = 1.0F - smoothstep(0.08F, 0.94F, p2);
        float reshape = (1.0F - BiomassSurfaceBounds.ease(p2 / 0.72F)) * 0.54F;
        return new float[]{coverage, reshape};
    }

    public static void render3dMorphCocoon(Player p, Mob targetBody, DisguiseIdentity identity,
                                           PoseStack stack, MultiBufferSource buffers, int light,
                                           float progress, float partial, boolean entering) {
        if (progress <= 0.005F || progress >= 0.995F || VisionPowerRenderer.drawingSilhouettes()) return;

        float mobW = 0.70F;
        float mobH = 1.85F;
        if (targetBody != null) {
            mobW = Mth.clamp(targetBody.getBbWidth(), 0.45F, 4.5F);
            mobH = Mth.clamp(targetBody.getBbHeight(), 0.55F, 5.5F);
        } else if (identity != null && identity.valid() && !identity.profile().stats().isEmpty()) {
            mobW = Mth.clamp(identity.profile().stats().width(), 0.45F, 4.5F);
            mobH = Mth.clamp(identity.profile().stats().height(), 0.55F, 5.5F);
        }

        float morphT = smoothstep(0.20F, 0.78F, progress);
        float curW = Mth.lerp(morphT, entering ? 0.60F : mobW, entering ? mobW : 0.60F);
        float curH = Mth.lerp(morphT, entering ? 1.80F : mobH, entering ? mobH : 1.80F);
        double animTime = (p.tickCount + partial) * 0.32D;
        float bodyYaw = Mth.rotLerp(partial, p.yBodyRotO, p.yBodyRot);
        float peak = (float) Math.sin(progress * Math.PI);
        double coatFront = progress < 0.50F ? progress * 2.0D : (1.0D - progress) * 2.0D;

        stack.pushPose();
        stack.mulPose(Axis.YP.rotationDegrees(-bodyYaw));

        VertexConsumer out = buffers.getBuffer(RenderType.entityCutoutNoCull(ConsumeTendrilSegmentMesh.TEXTURE));

        // Layer 1: 14 asymmetric anatomical skin-hugging charcoal muscle bundles (jointed + forked)
        for (int i = 0; i < 14; i++) {
            float stagger = (i / 14.0F) * 0.14F;
            float growT = smoothstep(stagger, 0.46F + stagger * 0.45F, progress);
            float retractT = smoothstep(0.54F + stagger * 0.45F, 0.96F, progress);
            double span = growT * (1.0D - retractT * 0.94D);
            if (span < 0.04D) continue;

            double baseAngle = i * GOLDEN_ANGLE;
            double dir = (i % 3 == 0) ? -1.0D : 1.0D;
            double yOrigin = (0.14D + ((i * 5) % 9) * 0.08D) * curH;
            double yDest = ((i % 2 == 0) ? 0.88D : 0.18D) * curH + ((i % 4) - 1.5D) * 0.07D * curH;
            double sweep = (0.65D + (i % 4) * 0.28D) * Math.PI * dir;
            double peel = Math.sin(retractT * Math.PI) * (0.14D + 0.16D * curW);

            Vec3[] path = new Vec3[13];
            double[] widths = new double[13];
            double baseWidth = (0.032D + 0.015D * curW) * (0.65D + 0.45D * peak) * (1.0D - 0.35D * retractT);

            for (int k = 0; k < path.length; k++) {
                double u = k / (double) (path.length - 1);
                double t = u * span;
                double y = Mth.clamp(Mth.lerp(t, yOrigin, yDest) + Math.sin(u * Math.PI * 2.0D + i) * 0.05D * curH,
                        0.03D, curH * 1.08D);
                double sNorm = Mth.clamp(y / curH, 0.0D, 1.0D);
                double angle = baseAngle + t * sweep + 0.22D * Math.sin(t * 5.0D + animTime * 0.8D + i);
                double r = organicRadius(sNorm, angle, curW, animTime + i * 0.7D) * (0.95D + 0.08D * Math.sin(u * 6.0D + i))
                        + peel * u * u;
                path[k] = new Vec3(Math.cos(angle) * r, y, Math.sin(angle) * r);
                double muscleBelly = Math.pow(Math.sin(Math.PI * u), 0.55D) * (1.15D - 0.35D * u)
                        * (0.88D + 0.18D * Math.sin(u * 10.0D + animTime + i));
                widths[k] = Math.max(0.004D, baseWidth * muscleBelly);
            }
            widths[0] = baseWidth * 0.35D;
            widths[path.length - 1] = 0.002D;
            Vec3 side = new Vec3(Math.cos(baseAngle), 0.0D, Math.sin(baseAngle));
            ConsumeTendrilSegmentMesh.draw(stack, out, light, path, widths, side,
                    CHARCOAL_TINTS[i % CHARCOAL_TINTS.length], true);
        }

        // Layer 2: 8 molting / tearing sinew flaps gripping in Phase 1 and peeling off in Phase 2
        for (int m = 0; m < 8; m++) {
            float cling = smoothstep(0.08F + m * 0.02F, 0.44F, progress);
            float peelPhase = smoothstep(0.48F + m * 0.015F, 0.92F, progress);
            if (cling < 0.03F || peelPhase >= 0.98F) continue;

            double a0 = m * GOLDEN_ANGLE + 0.85D;
            double dir = (m % 2 == 0) ? 1.0D : -1.0D;
            double y0 = curH * (0.28D + 0.065D * m);
            double tear = Math.sin(peelPhase * Math.PI);
            double reach = curW * (0.48D + 0.22D * cling * (1.0D - 0.35D * peelPhase) + 0.62D * tear);

            Vec3[] path = new Vec3[11];
            double[] widths = new double[11];
            double rootW = (0.036D + 0.014D * curW) * (1.0D - 0.45D * peelPhase);

            for (int k = 0; k < path.length; k++) {
                double u = k / (double) (path.length - 1);
                double sNorm = Mth.clamp((y0 + (u - 0.35D) * 0.32D * curH) / curH, 0.05D, 0.96D);
                double ang = a0 + u * (1.15D - 0.45D * peelPhase) * dir + Math.sin(animTime * 0.9D + m) * 0.16D * u;
                double bodyR = organicRadius(sNorm, ang, curW, animTime * 0.8D + m);
                double r = Mth.lerp(u * (0.45D + 0.55D * tear), bodyR * 0.94D, reach)
                        + Math.sin(u * Math.PI) * 0.10D * curW * tear;
                double y = Mth.clamp(y0 + (0.20D - (m % 3) * 0.14D) * u * curH + tear * 0.18D * curH * Math.sin(u * Math.PI),
                        0.04D, curH * 1.06D);
                path[k] = new Vec3(Math.cos(ang) * r, y, Math.sin(ang) * r);
                widths[k] = Math.max(0.003D, rootW * Math.pow(1.0D - u * 0.82D, 0.75D) * (0.85D + 0.20D * Math.sin(u * 8.0D)));
            }
            widths[path.length - 1] = 0.002D;
            Vec3 side = new Vec3(Math.cos(a0), 0.0D, Math.sin(a0));
            ConsumeTendrilSegmentMesh.draw(stack, out, light, path, widths, side,
                    FLAP_TINTS[m % FLAP_TINTS.length], true);
        }

        // Layer 3: 10 fine exposed arterial muscle filaments tracing the liquid coat front (continuous grain, no neon)
        double heartbeat = 1.0D + 0.14D * Math.sin(animTime * 2.2D) + 0.08D * Math.sin(animTime * 4.4D + 0.8D);
        for (int j = 0; j < 10; j++) {
            float stagger = (j / 10.0F) * 0.10F;
            float growT = smoothstep(0.06F + stagger, 0.48F + stagger * 0.4F, progress);
            float retractT = smoothstep(0.55F + stagger * 0.4F, 0.95F, progress);
            double span = growT * (1.0D - retractT * 0.92D);
            if (span < 0.04D) continue;

            double baseAngle = j * GOLDEN_ANGLE + 1.7D;
            double dir = (j % 2 == 0) ? -1.0D : 1.0D;
            double centerBand = Mth.clamp(coatFront * (0.72D + 0.22D * ((j % 3) - 1)), 0.12D, 0.92D);

            Vec3[] path = new Vec3[12];
            double[] widths = new double[12];
            double veinBase = (0.013D + 0.006D * curW) * (0.65D + 0.40D * peak) * heartbeat * (1.0D - 0.40D * retractT);

            for (int k = 0; k < path.length; k++) {
                double u = k / (double) (path.length - 1);
                double yWave = (u - 0.5D) * (0.44D + 0.14D * (j % 3)) * span;
                double sNorm = Mth.clamp(centerBand + yWave + Math.sin(u * 7.0D + animTime * 1.1D + j) * 0.04D, 0.06D, 0.95D);
                double ang = baseAngle + u * span * (1.65D + (j % 3) * 0.35D) * dir;
                double r = organicRadius(sNorm, ang, curW, animTime * 1.1D + j) * 1.04D
                        + Math.sin(retractT * Math.PI) * 0.14D * curW * u;
                path[k] = new Vec3(Math.cos(ang) * r, sNorm * curH, Math.sin(ang) * r);
                widths[k] = Math.max(0.002D, veinBase * Math.pow(Math.sin(Math.PI * u), 0.50D));
            }
            widths[0] = veinBase * 0.35D;
            widths[path.length - 1] = 0.002D;
            Vec3 side = new Vec3(Math.cos(baseAngle), 0.0D, Math.sin(baseAngle));
            ConsumeTendrilSegmentMesh.draw(stack, out, light, path, widths, side,
                    ARTERIAL_TINTS[j % ARTERIAL_TINTS.length], false);
        }

        // Layer 4: 6 grounded biomass root anchors surging up legs/lower torso
        for (int g = 0; g < 6; g++) {
            float surge = smoothstep(0.03F + g * 0.025F, 0.42F, progress);
            float snapBack = smoothstep(0.56F + g * 0.02F, 0.88F, progress);
            double grip = surge * (1.0D - snapBack);
            if (grip < 0.05D) continue;

            double baseAngle = g * GOLDEN_ANGLE + 0.42D;
            double outerR = curW * (0.72D + 0.22D * ((g % 3) / 2.0D));
            double reachH = curH * (0.28D + 0.09D * (g % 3)) * grip;

            Vec3[] path = new Vec3[9];
            double[] widths = new double[9];
            double rootW = (0.030D + 0.012D * curW) * (0.60D + 0.40D * grip);

            for (int k = 0; k < path.length; k++) {
                double u = k / (double) (path.length - 1);
                double sNorm = Mth.clamp((u * reachH) / curH, 0.01D, 0.72D);
                double ang = baseAngle + u * 0.65D * ((g % 2 == 0) ? 1.0D : -1.0D);
                double attachR = organicRadius(sNorm, ang, curW, animTime + g);
                double r = Mth.lerp(Math.pow(u, 0.68D), outerR, attachR * 0.96D);
                double y = Mth.lerp(u, 0.01D, reachH) + Math.sin(u * Math.PI) * 0.05D * curH;
                path[k] = new Vec3(Math.cos(ang) * r, y, Math.sin(ang) * r);
                widths[k] = Math.max(0.004D, rootW * (1.05D - 0.78D * u));
            }
            widths[path.length - 1] = 0.003D;
            Vec3 side = new Vec3(Math.cos(baseAngle), 0.0D, Math.sin(baseAngle));
            ConsumeTendrilSegmentMesh.draw(stack, out, light, path, widths, side, 0xFFE2D8DC, true);
        }

        stack.popPose();
    }

    /** Elliptical anatomical silhouette radius modulated by height contour and slow organic ripples. */
    private static double organicRadius(double sNorm, double angle, double curW, double phase) {
        double rx = curW * 0.49D;
        double rz = curW * 0.41D;
        double sinA = Math.sin(angle);
        double cosA = Math.cos(angle);
        double ellip = (rx * rz) / Math.max(0.001D, Math.hypot(rx * sinA, rz * cosA));
        double shoulderCurve = 0.78D + 0.28D * Math.sin(Mth.clamp((sNorm - 0.10D) / 0.85D, 0.0D, 1.0D) * Math.PI);
        double waistPinch = 1.0D - 0.14D * Math.exp(-Math.pow((sNorm - 0.44D) / 0.14D, 2.0D));
        double headTaper = sNorm > 0.86D ? 1.0D - ((sNorm - 0.86D) / 0.14D) * 0.34D : 1.0D;
        double ripple = 1.0D + 0.08D * Math.sin(sNorm * 8.0D + phase) + 0.06D * Math.cos(angle * 3.0D - phase * 0.65D);
        return Math.max(0.11D, ellip * shoulderCurve * waistPinch * headTaper * ripple);
    }

    @SubscribeEvent
    public static void renderFirstPersonOverlay(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.screen != null || mc.options.hideGui
                || !mc.options.getCameraType().isFirstPerson() || !DisguiseSystem.morphing(mc.player)) {
            return;
        }
        DisguiseMorph morph = ModAttachments.getData(mc.player, ModAttachments.DISGUISE_MORPH);
        float partial = event.getPartialTick();
        float progress = morph.progress(mc.level.getGameTime(), partial);
        if (progress <= 0.01F || progress >= 0.99F) return;

        GuiGraphics g = event.getGuiGraphics();
        int sw = g.guiWidth();
        int sh = g.guiHeight();
        float reachT = (float) Math.pow(Math.sin(progress * Math.PI), 0.78D);

        // Soft peripheral charcoal-crimson vignette leaving central aim clear
        int vigH = Math.max(18, Math.round(sh * 0.22F * reachT));
        int edgeA = Mth.clamp(Math.round(145.0F * reachT), 0, 145);
        int edgeCol = (edgeA << 24) | 0x16070B;
        g.fillGradient(0, 0, sw, vigH, edgeCol, 0x00120709);
        g.fillGradient(0, sh - vigH, sw, sh, 0x00120709, edgeCol);

        int vigW = Math.max(16, Math.round(sw * 0.16F * reachT));
        int bands = 5;
        for (int b = 0; b < bands; b++) {
            float falloff = 1.0F - (b / (float) bands);
            int ba = Mth.clamp(Math.round(115.0F * reachT * falloff * falloff), 0, 115);
            if (ba <= 1) continue;
            int col = (ba << 24) | 0x14060A;
            int x0 = (vigW * b) / bands;
            int x1 = (vigW * (b + 1)) / bands;
            g.fill(x0, 0, x1, sh, col);
            g.fill(sw - x1, 0, sw - x0, sh, col);
        }

        // 14 curved, tapering, forked textured tendrils creeping from corners/edges
        int cx = sw / 2;
        int cy = sh / 2;
        float alpha = Mth.clamp(0.92F * reachT, 0.10F, 0.92F);
        boolean wasBlend = true;
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        try {
            for (int i = 0; i < 14; i++) {
                float cornerBias = ((i % 7) / 6.0F);
                int edge = i / 4;
                float sx;
                float sy;
                if (edge == 0) {
                    sx = sw * (cornerBias < 0.5F ? cornerBias * 0.45F : 1.0F - (1.0F - cornerBias) * 0.45F);
                    sy = -6.0F;
                } else if (edge == 1) {
                    sx = sw * (cornerBias < 0.5F ? cornerBias * 0.45F : 1.0F - (1.0F - cornerBias) * 0.45F);
                    sy = sh + 6.0F;
                } else if (edge == 2) {
                    sx = -6.0F;
                    sy = sh * (0.14F + cornerBias * 0.72F);
                } else {
                    sx = sw + 6.0F;
                    sy = sh * (0.14F + cornerBias * 0.72F);
                }

                float tx = Mth.lerp(0.32F, sx, cx);
                float ty = Mth.lerp(0.32F, sy, cy);
                float reach = reachT * (0.68F + (i % 3) * 0.14F);
                float phase = progress * 9.0F + i * 1.37F;
                boolean arterial = (i % 3 == 1);
                if (arterial) {
                    RenderSystem.setShaderColor(0.76F, 0.42F, 0.44F, alpha);
                } else {
                    RenderSystem.setShaderColor(0.88F, 0.84F, 0.86F, alpha);
                }

                float dxBase = tx - sx;
                float dyBase = ty - sy;
                float invLen = 1.0F / Math.max(1.0F, (float) Math.hypot(dxBase, dyBase));
                float nx = -dyBase * invLen;
                float ny = dxBase * invLen;

                int texCol = i & 3;
                int segs = 10;
                for (int seg = 0; seg < segs; seg++) {
                    float t0 = (seg / (float) segs) * reach;
                    float t1 = ((seg + 1) / (float) segs) * reach;
                    float bend0 = (float) Math.sin(phase + seg * 0.72F) * 20.0F * t0;
                    float bend1 = (float) Math.sin(phase + (seg + 1) * 0.72F) * 20.0F * t1;

                    float px0 = Mth.lerp(t0, sx, tx) + nx * bend0;
                    float py0 = Mth.lerp(t0, sy, ty) + ny * bend0;
                    float px1 = Mth.lerp(t1, sx, tx) + nx * bend1;
                    float py1 = Mth.lerp(t1, sy, ty) + ny * bend1;

                    float uFrac = (seg + 0.5F) / segs;
                    int widthPx = Math.max(2, Math.round((1.0F - uFrac * 0.78F) * 14.0F));
                    drawTexturedSegment(g, px0, py0, px1, py1, widthPx, texCol, seg);

                    if ((seg == 4 || seg == 7) && uFrac < 0.92F) {
                        float baseAngle = (float) Math.atan2(py1 - py0, px1 - px0);
                        float forkSign = ((i + seg) % 2 == 0) ? 0.55F : -0.55F;
                        float forkAngle = baseAngle + forkSign;
                        float forkLen = Math.max(8.0F, (float) Math.hypot(px1 - px0, py1 - py0) * 1.45F);
                        float fx1 = px1 + (float) Math.cos(forkAngle) * forkLen;
                        float fy1 = py1 + (float) Math.sin(forkAngle) * forkLen;
                        drawTexturedSegment(g, px1, py1, fx1, fy1, Math.max(2, widthPx / 2), (texCol + 1) & 3, seg);
                    }
                }
                g.flush();
            }
        } finally {
            g.flush();
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            if (wasBlend) RenderSystem.disableBlend();
        }
    }

    private static void drawTexturedSegment(GuiGraphics g, float x0, float y0, float x1, float y1,
                                            int widthPx, int texCol, int segIndex) {
        float dx = x1 - x0;
        float dy = y1 - y0;
        int len = Math.max(2, Math.round((float) Math.hypot(dx, dy)) + 2);
        float angle = (float) Math.atan2(dy, dx) - (float) (Math.PI * 0.5D);
        int halfW = Math.max(1, widthPx / 2);
        g.pose().pushPose();
        g.pose().translate(x0, y0, 0.0F);
        g.pose().rotateAround(Axis.ZP.rotation(angle), 0.0F, 0.0F, 0.0F);
        g.blit(ConsumeTendrilSegmentMesh.TEXTURE, -halfW, -1, Math.max(2, halfW * 2), len,
                texCol * 8.0F, (segIndex % 4) * 6.0F, 8, 8, 32, 32);
        g.pose().popPose();
    }

    private static float smoothstep(float edge0, float edge1, float x) {
        if (edge1 <= edge0) return x >= edge1 ? 1.0F : 0.0F;
        float t = Mth.clamp((x - edge0) / (edge1 - edge0), 0.0F, 1.0F);
        return t * t * (3.0F - 2.0F * t);
    }
}
