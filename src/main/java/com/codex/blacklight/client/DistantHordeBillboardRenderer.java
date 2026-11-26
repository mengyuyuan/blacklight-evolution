package com.codex.blacklight.client;

import com.codex.blacklight.config.BattlefieldVisualConfig;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

/**
 * Tier 2 (140-450 blocks) far-range animated cluster ribbon renderer along major urban avenues.
 * Renders dense undulating silhouettes of marching infected waves & opposing military lines across up to 4 fronts,
 * smoothly fading into Tier 1 proxies at 140-165m and into Tier 3 macro skyline war smoke at 410-450m.
 * Zero extra server TPS; skips completely when FAR_BILLBOARD_ENABLED is false or PRESET == OFF.
 */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class DistantHordeBillboardRenderer {
    public static final double TIER2_MIN_DIST = 140.0;
    public static final double TIER2_MAX_DIST = 450.0;

    private DistantHordeBillboardRenderer() {}

    /** Pure smooth band alpha factor (0 outside 140-450m, smooth fade at handoff edges). */
    public static float bandAlpha(double distance) {
        if (distance < TIER2_MIN_DIST || distance > TIER2_MAX_DIST) return 0.0F;
        if (distance < 165.0) return (float) ((distance - TIER2_MIN_DIST) / 25.0);
        if (distance > 410.0) return (float) ((TIER2_MAX_DIST - distance) / 40.0);
        return 1.0F;
    }

    public static boolean isEnabledNow() {
        if (!BattlefieldVisualConfig.isLoaded()) return false;
        if (BattlefieldVisualConfig.PRESET.get() == BattlefieldVisualConfig.QualityPreset.OFF) return false;
        return BattlefieldVisualConfig.FAR_BILLBOARD_ENABLED.get();
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != ShaderPackCompat.effectStage()) return;
        if (!isEnabledNow()) return;
        var fronts = CrowdProxySimulation.collectFronts(CityMassingData.skyline(), HordeVista.activeFront());
        if (fronts.isEmpty()) return;

        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;

        var cam = event.getCamera().getPosition();
        float time = (mc.level.getGameTime() % 12000L) + event.getPartialTick().getGameTimeDeltaPartialTick(false);
        float yaw = event.getCamera().getYRot() * Mth.DEG_TO_RAD;
        float rightX = Mth.cos(yaw), rightZ = Mth.sin(yaw);

        Matrix4f savedProj = new Matrix4f(RenderSystem.getProjectionMatrix());
        VertexSorting savedSorting = RenderSystem.getVertexSorting();
        boolean wasDepth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean wasBlend = GL11.glIsEnabled(GL11.GL_BLEND);

        try {
            // Preserve live FOV/aspect and vanilla zNear (0.05F) so far cluster ribbons occlude properly behind real buildings.
            Matrix4f liveProj = event.getProjectionMatrix();
            float m11 = Math.max(0.01F, liveProj.m11());
            float m00 = Math.max(0.01F, liveProj.m00());
            float fovRad = (float) (2.0 * Math.atan(1.0 / m11));
            float aspect = m11 / m00;
            Matrix4f wideProj = new Matrix4f().setPerspective(fovRad, aspect, GameRenderer.PROJECTION_Z_NEAR, 640.0F);
            RenderSystem.setProjectionMatrix(wideProj, savedSorting);

            // RenderSystem.getModelViewMatrix() already holds frustumMatrix; only apply camera translation.
            Matrix4f mv = new Matrix4f().translation((float) -cam.x, (float) -cam.y, (float) -cam.z);

            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.setShader(GameRenderer::getPositionColorShader);

            var buf = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            int emitted = 0;

            for (var front : fronts) {
                double dist = Math.hypot(front.x() - cam.x, front.z() - cam.z);
                float alpha = bandAlpha(dist);
                if (alpha <= 0.01F) continue;

                float dirX = (float) front.dirX(), dirZ = (float) front.dirZ();
                float perpX = -dirZ, perpZ = dirX;
                int ribbons = Math.clamp(6 + front.intensity() / 12, 6, 14);

                // Animated infected wave cluster ribbons surging along the avenue
                for (int r = 0; r < ribbons; r++) {
                    float slide = ((time * 0.14F) + r * 7.5F) % 68.0F;
                    float lateral = Mth.sin(r * 1.9F + front.seed()) * 16.0F;
                    float cx = (float) front.x() - dirX * (10.0F + slide) + perpX * lateral;
                    float cz = (float) front.z() - dirZ * (10.0F + slide) + perpZ * lateral;
                    float cy = (float) front.y() + 0.15F;
                    float halfW = 5.5F + (r % 3) * 2.2F;
                    float h = 2.0F + 0.35F * Mth.sin(time * 0.25F + r);
                    int a = (int) (alpha * 195.0F);
                    emitQuad(buf, mv, cx, cy, cz, rightX, rightZ, halfW, h, 56, 22, 24, a);
                    emitted++;
                }

                // Opposing military/Blackwatch defense line ribbon + muzzle flicker
                for (int r = 0; r < 4; r++) {
                    float lateral = (r - 1.5F) * 11.0F;
                    float cx = (float) front.x() + dirX * 14.0F + perpX * lateral;
                    float cz = (float) front.z() + dirZ * 14.0F + perpZ * lateral;
                    float cy = (float) front.y() + 0.15F;
                    int a = (int) (alpha * 190.0F);
                    if (front.blackwatchFront()) {
                        emitQuad(buf, mv, cx, cy, cz, rightX, rightZ, 4.5F, 2.0F, 32, 36, 44, a);
                    } else {
                        emitQuad(buf, mv, cx, cy, cz, rightX, rightZ, 4.5F, 2.0F, 72, 86, 66, a);
                    }
                    if ((((int) (time * 0.5F) + r * 5) & 7) == 0) {
                        emitQuad(buf, mv, cx - dirX * 1.2F, cy + 1.1F, cz - dirZ * 1.2F, rightX, rightZ,
                                1.1F, 1.1F, 255, 206, 98, (int) (alpha * 220.0F));
                    }
                    emitted++;
                }
            }

            if (emitted > 0) {
                var mesh = buf.build();
                if (mesh != null) BufferUploader.drawWithShader(mesh);
            } else {
                var empty = buf.build();
                if (empty != null) empty.close();
            }
        } finally {
            RenderSystem.setProjectionMatrix(savedProj, savedSorting);
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
            if (wasBlend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
            if (wasDepth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
        }
    }

    private static void emitQuad(com.mojang.blaze3d.vertex.BufferBuilder buf, Matrix4f mv,
                                 float cx, float cy, float cz, float rx, float rz, float halfW, float h,
                                 int r, int g, int b, int a) {
        buf.addVertex(mv, cx - rx * halfW, cy, cz - rz * halfW).setColor(r, g, b, a);
        buf.addVertex(mv, cx + rx * halfW, cy, cz + rz * halfW).setColor(r, g, b, a);
        buf.addVertex(mv, cx + rx * halfW, cy + h, cz + rz * halfW).setColor(r, g, b, a);
        buf.addVertex(mv, cx - rx * halfW, cy + h, cz - rz * halfW).setColor(r, g, b, a);
    }
}
