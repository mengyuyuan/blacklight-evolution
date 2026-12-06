package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.ShaderPackCompat;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.infection.*;
import com.mojang.blaze3d.vertex.*;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

/**
 * Compact dorsal exoskeleton & slash-trail fallback for opaque custom renderers
 * that neither expose ModelParts nor GeckoLib/Citadel skeletal joints.
 */
final class NativeEnvelopeVisuals {
    private NativeEnvelopeVisuals() {}

    static float clampWidth(float bbWidth) {
        return Math.max(0.35F, Math.min(6.0F, bbWidth));
    }

    static float clampHeight(float bbHeight) {
        return Math.max(0.35F, Math.min(8.0F, bbHeight));
    }

    static int spineCount(long age, long acquiredOrgans) {
        if (age < 1200L && acquiredOrgans <= 0L) return 0;
        if (age >= TissueGrowth.ANCIENT_TICKS && acquiredOrgans >= 2L || acquiredOrgans >= 3L) return 5;
        if (age >= TissueGrowth.ANCIENT_TICKS || acquiredOrgans >= 1L) return 4;
        return 3;
    }

    static void render(Mob mob, BlacklightInfectedHost view, Matrix4f rootPose, Matrix3f rootNormal,
                       float partial, MultiBufferSource buffers) {
        if (mob == null || view == null || mob.isInvisible() || !mob.isAlive()
                || ShaderPackCompat.shadowPass() || EvolvedDonorCapture.capturing()) return;
        long age = NativeInfection.age(mob);
        float growth = TissueGrowth.progress(age);
        var genes = NativeTissue.inheritance(mob);
        long seed = NativeInfection.seed(mob);
        if (growth < 0.08F && genes.acquiredOrgans() <= 0L) return;

        float beat = TissueShading.heartbeat(mob.level().getGameTime() + partial, TissueGrowth.sample(seed, 977));
        float melee = (float) Math.sin(Math.PI * mob.getAttackAnim(partial));
        float combatCharge = Math.min(1F, Math.max((mob.isAggressive() || mob.getTarget() != null) ? 0.22F : 0F,
                Math.max(melee * 0.85F, TissueActions.core(mob) != null ? 0.75F : 0F)));
        int light = Minecraft.getInstance().getEntityRenderDispatcher().getPackedLightCoords(mob, partial);

        float w = clampWidth(mob.getBbWidth());
        float h = clampHeight(mob.getBbHeight());
        boolean quad = w > h * 0.92F || view.quadruped();
        float bodyYaw = Mth.rotLerp(partial, mob.yBodyRotO, mob.yBodyRot);
        float reveal = 0.35F + 0.65F * growth;
        int domSide = TissueOrgans.dominantArm(seed) == ConsumeAnatomy.LEFT_ARM ? 1 : -1;

        var stack = new PoseStack();
        stack.last().pose().set(rootPose);
        stack.last().normal().set(rootNormal);

        var solidOut = buffers.getBuffer(RenderType.entityCutoutNoCull(ConsumedMobVisuals.WHITE));
        var glowOut = buffers.getBuffer(RenderType.entityTranslucentEmissive(ConsumedMobVisuals.WHITE));

        stack.pushPose();
        stack.mulPose(Axis.YP.rotationDegrees(180F - bodyYaw));
        int spines = spineCount(age, genes.acquiredOrgans());
        int glowAlpha = Math.min(220, Math.round(90F + 85F * beat + 50F * combatCharge));
        int glowCol = (glowAlpha << 24) | 0xe82436;
        for (int i = 0; i < spines; i++) {
            float t = spines == 1 ? 0.5F : i / (float) (spines - 1);
            float scale = (1F - Math.abs(t - 0.35F) * 0.45F) * reveal;
            double sx = Math.max(0.05, w * 0.065) * scale;
            double sy = Math.max(0.08, (quad ? h * 0.16 : w * 0.14)) * scale;
            double sz = Math.max(0.09, w * 0.12) * scale;
            double py = quad ? h * 0.86 + sy * 0.22 : h * (0.50 + 0.28 * (1F - t));
            double pz = quad ? w * (-0.20 + 0.50 * t) : w * 0.28 + sz * 0.22;
            int plateCol = i % 2 == 0 ? 0xff16141c : 0xff262230;
            InfectionCombatVisuals.box(stack, solidOut, light, new Vec3(0, py, pz), sx, sy, sz, plateCol);
            InfectionCombatVisuals.box(stack, glowOut, LightTexture.FULL_BRIGHT,
                    new Vec3(0, py - sy * 0.20, pz - (quad ? 0 : sz * 0.18)),
                    sx * 0.60, sy * 0.38, sz * 0.50, glowCol);
        }

        if (mob.swinging || TissueActions.core(mob) != null) {
            float angle = (mob.getAttackAnim(partial) - 0.5F) * 2.1F;
            InfectedLimbTrails.capture(view, TissueOrgans.dominantArm(seed), stack.last(),
                    new Vec3(domSide * w * 0.48, h * (0.55 + 0.28 * Math.sin(angle)),
                            -w * (0.32 + 0.42 * Math.cos(angle))));
        }
        stack.popPose();
    }
}
