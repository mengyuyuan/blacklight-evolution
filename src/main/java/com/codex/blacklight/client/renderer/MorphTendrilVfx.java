package com.codex.blacklight.client.renderer;

import com.codex.blacklight.disguise.DisguiseIdentity;
import com.codex.blacklight.disguise.DisguiseMorph;
import com.codex.blacklight.disguise.DisguiseSystem;
import com.codex.blacklight.registry.ModAttachments;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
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
 * Multi-layered Blacklight tendril wrap, pulsing living biomass cocoon, emissive crimson veins,
 * and first-person edge tendril overlay for morph transformations (Forge 1.20.1).
 */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class MorphTendrilVfx {
    private static final int[] DARK_STRAND_COLORS = {0xFF150E16, 0xFF24111A, 0xFF34131E};

    private MorphTendrilVfx() {}

    public static void render3dMorphCocoon(Player p, Mob targetBody, DisguiseIdentity identity,
                                           PoseStack stack, MultiBufferSource buffers, int light,
                                           float progress, boolean entering) {
        if (progress <= 0.005F || progress >= 0.995F) return;

        float mobW = 0.70F;
        float mobH = 1.85F;
        if (targetBody != null) {
            mobW = Mth.clamp(targetBody.getBbWidth(), 0.45F, 4.5F);
            mobH = Mth.clamp(targetBody.getBbHeight(), 0.55F, 5.5F);
        } else if (identity != null && identity.valid() && !identity.profile().stats().isEmpty()) {
            mobW = Mth.clamp(identity.profile().stats().width(), 0.45F, 4.5F);
            mobH = Mth.clamp(identity.profile().stats().height(), 0.55F, 5.5F);
        }

        float morphT = smoothstep(0.22F, 0.76F, progress);
        float curW = Mth.lerp(morphT, entering ? 0.60F : mobW, entering ? mobW : 0.60F);
        float curH = Mth.lerp(morphT, entering ? 1.80F : mobH, entering ? mobH : 1.80F);
        float peakBell = (float) Math.pow(Math.sin(progress * Math.PI), 2.0D);
        float swell = 1.0F + 0.16F * peakBell;
        double animTime = (p.tickCount + progress * DisguiseMorph.TICKS) * 0.45D;

        stack.pushPose();
        stack.mulPose(Axis.YP.rotationDegrees(-p.yBodyRot));

        VertexConsumer texOut = buffers.getBuffer(RenderType.entityCutoutNoCull(BiomassGeometry.TEXTURE));

        // Layer 1: 16 helical wrapping Blacklight tendrils (8 ascending + 8 descending)
        for (int i = 0; i < 16; i++) {
            boolean ascending = i < 8;
            double dir = (i % 2 == 0) ? 1.0D : -1.0D;
            float stagger = ((i % 8) / 8.0F) * 0.12F;
            float growT = smoothstep(stagger, 0.46F + stagger * 0.5F, progress);
            float retractT = smoothstep(0.58F + stagger * 0.4F, 0.98F, progress);
            double activeSpan = growT * (1.0D - retractT * 0.95D);
            if (activeSpan < 0.04D) continue;

            double baseAngle = (i % 8) * (Math.PI * 2.0D / 8.0D) + (ascending ? 0.0D : Math.PI / 8.0D);
            double turns = (1.35D + (i % 3) * 0.35D) * dir;
            double flare = Math.sin(retractT * Math.PI) * (0.34D + 0.24D * curW);

            Vec3[] pts = new Vec3[14];
            for (int k = 0; k < pts.length; k++) {
                double rawT = k / (double) (pts.length - 1);
                double s = ascending ? rawT * activeSpan : 1.0D - rawT * activeSpan * 0.96D;
                double angle = baseAngle + rawT * activeSpan * turns * Math.PI * 2.0D + animTime * 0.35D * dir;
                double rBase = curW * 0.56D * swell * (0.62D + 0.42D * Math.sin(s * Math.PI));
                double rWave = Math.sin(rawT * 9.0D + animTime + i) * 0.045D * curW;
                double rWhip = flare * rawT * rawT;
                double r = Math.max(0.12D, rBase + rWave + rWhip);
                double y = Mth.clamp(s * curH * 1.04D + Math.cos(rawT * 5.0D + i) * 0.04D * curH + flare * 0.12D * rawT, 0.02D, curH * 1.15D);
                pts[k] = new Vec3(Math.cos(angle) * r, y, Math.sin(angle) * r);
            }
            double thickScale = (0.65D + 0.55D * Math.sin(progress * Math.PI)) * (1.0D - retractT * 0.45D);
            double rootR = (0.048D + 0.022D * curW) * thickScale;
            double tipR = 0.008D * thickScale;
            BiomassGeometry.strand(stack, texOut, light, pts, rootR, tipR, DARK_STRAND_COLORS[i % DARK_STRAND_COLORS.length]);
        }

        // Layer 2: 6 dramatic outer anchor/whip tendrils erupting, constricting, and whipping open
        for (int w = 0; w < 6; w++) {
            float erupt = smoothstep(0.04F + w * 0.02F, 0.36F, progress);
            float snap = smoothstep(0.36F, 0.56F, progress);
            float whip = smoothstep(0.56F, 0.92F, progress);
            if (erupt < 0.03F || whip >= 0.98F) continue;

            double a0 = w * (Math.PI * 2.0D / 6.0D) + animTime * 0.25D;
            double y0 = curH * (0.35D + 0.06D * w);
            double reach = curW * (0.50D + 0.48D * erupt * (1.0D - 0.65D * snap) + 0.85D * Math.sin(whip * Math.PI));
            Vec3[] pts = new Vec3[12];
            for (int k = 0; k < pts.length; k++) {
                double t = k / (double) (pts.length - 1);
                double arc = Math.sin(t * Math.PI);
                double r = Mth.lerp(t, curW * 0.28D, reach) + arc * 0.14D * curW;
                double ang = a0 + t * (0.55D + 1.35D * snap + 0.55D * whip) * ((w % 2 == 0) ? 1.0D : -1.0D);
                double y = Mth.clamp(y0 + t * ((0.26D - w * 0.08D) * curH) + arc * 0.16D * curH, 0.04D, curH * 1.12D);
                pts[k] = new Vec3(Math.cos(ang) * r, y, Math.sin(ang) * r);
            }
            double rootR = (0.058D + 0.024D * curW) * (1.0D - whip * 0.48D);
            BiomassGeometry.strand(stack, texOut, light, pts, rootR, 0.010D, (w % 2 == 0) ? 0xFF120B13 : 0xFF2C1019);
        }

        // Layer 3: 6 layered pulsing biomass cocoon lobes
        float cocoon = smoothstep(0.18F, 0.45F, progress) * (1.0F - smoothstep(0.56F, 0.84F, progress));
        if (cocoon > 0.02F) {
            for (int k = 0; k < 6; k++) {
                double y = (0.16D + 0.14D * k) * curH;
                double a = k * 1.35D + animTime * 0.40D;
                double off = curW * 0.11D * Math.sin(animTime * 0.60D + k);
                double lobeScale = 0.86D + 0.16D * Math.sin(k * 1.7D + animTime);
                double rx = (curW * 0.56D + 0.14D) * lobeScale * cocoon;
                double ry = (curH * 0.19D + 0.08D) * cocoon;
                double rz = (curW * 0.56D + 0.14D) * (1.88D - lobeScale) * cocoon;
                BiomassGeometry.ellipsoid(
                        stack, texOut, light,
                        new Vec3(Math.cos(a) * off, y, Math.sin(a) * off),
                        rx, ry, rz, animTime + k * 2.1D,
                        (k % 2 == 0) ? 0xFF1A1018 : 0xFF36111B);
            }
        }

        // Layer 4: 12 glowing emissive crimson vein filaments
        VertexConsumer glowOut = buffers.getBuffer(RenderType.entityTranslucentEmissive(ConsumedMobVisuals.WHITE));
        float peak = (float) Math.sin(progress * Math.PI);
        int alpha = Mth.clamp(Math.round(235.0F * peak), 20, 235);
        int colA = (alpha << 24) | 0xE81E38;
        int colB = (alpha << 24) | 0xFF3A52;
        for (int j = 0; j < 12; j++) {
            boolean ascending = j < 6;
            double dir = (j % 2 == 0) ? -1.0D : 1.0D;
            float stagger = ((j % 6) / 6.0F) * 0.10F;
            float growT = smoothstep(0.05F + stagger, 0.50F + stagger * 0.4F, progress);
            float retractT = smoothstep(0.56F + stagger * 0.4F, 0.96F, progress);
            double activeSpan = growT * (1.0D - retractT * 0.94D);
            if (activeSpan < 0.04D) continue;

            double baseAngle = (j % 6) * (Math.PI * 2.0D / 6.0D) + 0.35D;
            double turns = (1.55D + (j % 2) * 0.40D) * dir;
            double flare = Math.sin(retractT * Math.PI) * (0.38D + 0.26D * curW);

            Vec3[] pts = new Vec3[12];
            for (int k = 0; k < pts.length; k++) {
                double rawT = k / (double) (pts.length - 1);
                double s = ascending ? rawT * activeSpan : 1.0D - rawT * activeSpan * 0.95D;
                double angle = baseAngle + rawT * activeSpan * turns * Math.PI * 2.0D + animTime * 0.50D * dir;
                double rBase = curW * 0.61D * swell * (0.64D + 0.42D * Math.sin(s * Math.PI));
                double rWave = Math.cos(rawT * 10.0D + animTime * 1.2D + j) * 0.035D * curW;
                double rWhip = flare * rawT * rawT;
                double r = Math.max(0.14D, rBase + rWave + rWhip);
                double y = Mth.clamp(s * curH * 1.05D + Math.sin(rawT * 6.0D + j) * 0.03D * curH + flare * 0.14D * rawT, 0.03D, curH * 1.15D);
                pts[k] = new Vec3(Math.cos(angle) * r, y, Math.sin(angle) * r);
            }
            double veinScale = (0.70D + 0.45D * peak) * (1.0D - retractT * 0.45D);
            double rootR = (0.018D + 0.008D * curW) * veinScale;
            BiomassGeometry.strand(stack, glowOut, LightTexture.FULL_BRIGHT, pts, rootR, 0.004D * veinScale, (j % 2 == 0) ? colA : colB);
        }

        stack.popPose();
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
        int vigA = Mth.clamp(Math.round(115.0F * reachT), 0, 115);
        int border = Math.max(12, Math.round(Math.min(sw, sh) * 0.12F * reachT));
        int vigCol = (vigA << 24) | 0x160308;
        g.fill(0, 0, sw, border, vigCol);
        g.fill(0, sh - border, sw, sh, vigCol);
        g.fill(0, border, border, sh - border, vigCol);
        g.fill(sw - border, border, sw, sh - border, vigCol);

        int cx = sw / 2;
        int cy = sh / 2;
        int outerA = Mth.clamp(Math.round(220.0F * reachT), 30, 220);
        int veinA = Mth.clamp(Math.round(240.0F * reachT), 40, 240);
        int outerCol = (outerA << 24) | 0x14070D;
        int veinCol = (veinA << 24) | 0xE6223C;

        for (int i = 0; i < 12; i++) {
            int side = i % 4;
            float anchor = ((i / 4) + 0.5F) / 3.0F;
            float sx = switch (side) {
                case 0 -> sw * anchor;
                case 1 -> sw * (1.0F - anchor);
                case 2 -> 0.0F;
                default -> (float) sw;
            };
            float sy = switch (side) {
                case 0 -> 0.0F;
                case 1 -> (float) sh;
                case 2 -> sh * anchor;
                default -> sh * (1.0F - anchor);
            };
            float reach = reachT * (0.44F + (i % 3) * 0.09F);
            float wigglePhase = progress * 10.0F + i * 1.1F;
            for (int seg = 0; seg < 9; seg++) {
                float t0 = (seg / 9.0F) * reach;
                float t1 = ((seg + 1) / 9.0F) * reach;
                float bend0 = (float) Math.sin(wigglePhase + seg * 0.7F) * 18.0F * reachT;
                float bend1 = (float) Math.sin(wigglePhase + (seg + 1) * 0.7F) * 18.0F * reachT;
                float px0 = Mth.lerp(t0, sx, cx) + (side < 2 ? bend0 : 0.0F);
                float py0 = Mth.lerp(t0, sy, cy) + (side >= 2 ? bend0 : 0.0F);
                float px1 = Mth.lerp(t1, sx, cx) + (side < 2 ? bend1 : 0.0F);
                float py1 = Mth.lerp(t1, sy, cy) + (side >= 2 ? bend1 : 0.0F);

                int halfThick = Math.max(2, Math.round((1.0F - seg / 9.0F) * 12.0F + 2.0F));
                int xMin = Math.round(Math.min(px0, px1)) - halfThick;
                int xMax = Math.round(Math.max(px0, px1)) + halfThick;
                int yMin = Math.round(Math.min(py0, py1)) - halfThick;
                int yMax = Math.round(Math.max(py0, py1)) + halfThick;
                g.fill(xMin, yMin, xMax, yMax, outerCol);

                int veinHalf = Math.max(1, halfThick / 3);
                g.fill(Math.round(Math.min(px0, px1)) - veinHalf,
                        Math.round(Math.min(py0, py1)) - veinHalf,
                        Math.round(Math.max(px0, px1)) + veinHalf,
                        Math.round(Math.max(py0, py1)) + veinHalf,
                        veinCol);
            }
        }
    }

    private static float smoothstep(float edge0, float edge1, float x) {
        if (edge1 <= edge0) return x >= edge1 ? 1.0F : 0.0F;
        float t = Mth.clamp((x - edge0) / (edge1 - edge0), 0.0F, 1.0F);
        return t * t * (3.0F - 2.0F * t);
    }
}
