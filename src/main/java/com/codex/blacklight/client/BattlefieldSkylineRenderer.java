package com.codex.blacklight.client;

import com.codex.blacklight.config.BattlefieldVisualConfig;
import com.codex.blacklight.network.TheaterSkylinePayload;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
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
 * Tier 3 full-city macro battlefield spectacle renderer (zero extra server TPS, Iris/Sodium safe):
 * 1) Drifting battle smoke plumes & dark-red red-zone spore clouds above contested/fallen districts,
 * 2) Cross-city parabolic naval/artillery tracer arcs & impact flash bursts,
 * 3) Distant patrolling silhouette helicopters sweeping searchlight cones & tracer bursts.
 */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class BattlefieldSkylineRenderer {
    private BattlefieldSkylineRenderer() {}

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != ShaderPackCompat.effectStage()) return;
        if (!BattlefieldVisualConfig.smokeSporeActive() && !BattlefieldVisualConfig.tracersAndLightsActive()) return;
        var skyline = CityMassingData.skyline();
        if (skyline == null || skyline.hotspots().isEmpty()) return;

        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;

        boolean drawSmoke = BattlefieldVisualConfig.smokeSporeActive();
        boolean drawTracers = BattlefieldVisualConfig.tracersAndLightsActive();
        float time = (mc.level.getGameTime() % 24000L) + event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var cam = event.getCamera().getPosition();
        float yaw = event.getCamera().getYRot() * Mth.DEG_TO_RAD;
        float rightX = Mth.cos(yaw), rightZ = Mth.sin(yaw);

        Matrix4f savedProj = new Matrix4f(RenderSystem.getProjectionMatrix());
        VertexSorting savedSorting = RenderSystem.getVertexSorting();
        boolean wasDepth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean wasBlend = GL11.glIsEnabled(GL11.GL_BLEND);

        try {
            // Preserve live FOV/aspect and vanilla zNear (0.05F) so scene depth comparisons match solid buildings exactly.
            Matrix4f liveProj = event.getProjectionMatrix();
            float m11 = Math.max(0.01F, liveProj.m11());
            float m00 = Math.max(0.01F, liveProj.m00());
            float fovRad = (float) (2.0 * Math.atan(1.0 / m11));
            float aspect = m11 / m00;
            Matrix4f wideProj = new Matrix4f().setPerspective(fovRad, aspect, GameRenderer.PROJECTION_Z_NEAR, 2048.0F);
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

            for (int i = 0; i < skyline.hotspots().size(); i++) {
                var spot = skyline.hotspots().get(i);
                double distSq = (spot.x() - cam.x) * (spot.x() - cam.x) + (spot.z() - cam.z) * (spot.z() - cam.z);
                if (distSq < 40.0 * 40.0 || distSq > 1650.0 * 1650.0) continue;
                float intensity = Math.clamp(spot.intensity() / 100.0F, 0.2F, 1.0F);

                if (drawSmoke && (spot.kind() == TheaterSkylinePayload.HOTSPOT_BATTLE_SMOKE
                        || spot.kind() == TheaterSkylinePayload.HOTSPOT_RED_SPORE)) {
                    boolean red = spot.kind() == TheaterSkylinePayload.HOTSPOT_RED_SPORE;
                    for (int p = 0; p < 5; p++) {
                        float cycle = ((time * 0.008F) + p * 0.2F + i * 0.13F) % 1.0F;
                        float py = spot.y() + cycle * 96.0F;
                        float driftX = spot.x() + cycle * 18.0F + Mth.sin(time * 0.02F + p + i) * 4.5F;
                        float driftZ = spot.z() + cycle * 10.0F;
                        float halfW = (7.5F + cycle * 18.0F) * intensity;
                        float halfH = (6.0F + cycle * 14.0F) * intensity;
                        float a = (1.0F - cycle) * (0.28F + 0.18F * intensity);
                        int col = red
                                ? argb(a, 0.56F, 0.10F, 0.13F)
                                : argb(a, 0.13F + cycle * 0.12F, 0.13F + cycle * 0.12F, 0.15F + cycle * 0.12F);
                        billboard(buf, mv, driftX, py, driftZ, rightX, rightZ, halfW, halfH, col);
                        emitted++;
                    }
                }

                if (drawTracers && spot.kind() == TheaterSkylinePayload.HOTSPOT_ARTILLERY && spot.originX() != 0) {
                    float cycle = ((time * 0.015F) + i * 0.37F) % 1.0F;
                    float t0 = Math.max(0.0F, cycle - 0.08F);
                    float t1 = Math.min(1.0F, cycle);
                    float sx = spot.originX(), sy = 88.0F, sz = spot.originZ();
                    float ex = spot.x(), ey = spot.y(), ez = spot.z();
                    float arcH = 95.0F + (float) Math.sqrt(Math.max(1.0, (ex - sx) * (ex - sx) + (ez - sz) * (ez - sz))) * 0.14F;

                    float x0 = Mth.lerp(t0, sx, ex), z0 = Mth.lerp(t0, sz, ez);
                    float y0 = Mth.lerp(t0, sy, ey) + 4.0F * arcH * t0 * (1.0F - t0);
                    float x1 = Mth.lerp(t1, sx, ex), z1 = Mth.lerp(t1, sz, ez);
                    float y1 = Mth.lerp(t1, sy, ey) + 4.0F * arcH * t1 * (1.0F - t1);

                    int tracerCol = argb(0.90F, 1.0F, 0.62F, 0.24F);
                    ribbon(buf, mv, x0, y0, z0, x1, y1, z1, 1.4F, tracerCol);
                    emitted++;

                    // Impact flash near arrival
                    if (cycle > 0.90F) {
                        float flash = (1.0F - (cycle - 0.90F) / 0.10F);
                        billboard(buf, mv, ex, ey + 4.0F, ez, rightX, rightZ,
                                12.0F * flash, 12.0F * flash, argb(0.85F * flash, 1.0F, 0.72F, 0.32F));
                        emitted++;
                    }
                }

                if (drawTracers && spot.kind() == TheaterSkylinePayload.HOTSPOT_HELI_PATROL) {
                    float ang = time * 0.014F + i * 1.9F;
                    float hx = spot.x() + Mth.cos(ang) * 44.0F;
                    float hz = spot.z() + Mth.sin(ang) * 44.0F;
                    float hy = spot.y() + 56.0F + Mth.sin(time * 0.05F + i) * 4.0F;
                    // Distant silhouette body + rotor line
                    billboard(buf, mv, hx, hy, hz, rightX, rightZ, 4.2F, 1.5F, argb(0.92F, 0.10F, 0.12F, 0.14F));
                    // Sweeping searchlight cone down toward the contested street
                    float sweepX = spot.x() + Mth.sin(time * 0.03F + i) * 20.0F;
                    float sweepZ = spot.z() + Mth.cos(time * 0.025F + i) * 20.0F;
                    int beamCol = argb(0.22F, 0.96F, 0.96F, 0.85F);
                    cone(buf, mv, hx, hy - 1.5F, hz, sweepX, spot.y() - 6.0F, sweepZ, rightX, rightZ, 1.2F, 11.0F, beamCol);
                    emitted += 2;
                    // Periodic red autocannon tracer burst
                    if (((int) (time + i * 17) % 60) < 12) {
                        ribbon(buf, mv, hx, hy - 2.0F, hz, sweepX, spot.y(), sweepZ, 0.7F, argb(0.88F, 1.0F, 0.28F, 0.22F));
                        emitted++;
                    }
                }
            }

            if (emitted > 0) {
                var built = buf.build();
                if (built != null) BufferUploader.drawWithShader(built);
            }
        } finally {
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
            RenderSystem.setProjectionMatrix(savedProj, savedSorting);
            if (wasDepth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            if (wasBlend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
        }
    }

    private static void billboard(BufferBuilder b, Matrix4f m, float cx, float cy, float cz,
                                  float rx, float rz, float hw, float hh, int argb) {
        b.addVertex(m, cx - rx * hw, cy - hh, cz - rz * hw).setColor(argb);
        b.addVertex(m, cx + rx * hw, cy - hh, cz + rz * hw).setColor(argb);
        b.addVertex(m, cx + rx * hw, cy + hh, cz + rz * hw).setColor(argb);
        b.addVertex(m, cx - rx * hw, cy + hh, cz - rz * hw).setColor(argb);
    }

    private static void ribbon(BufferBuilder b, Matrix4f m, float x0, float y0, float z0,
                               float x1, float y1, float z1, float thickness, int argb) {
        b.addVertex(m, x0, y0 - thickness, z0).setColor(argb);
        b.addVertex(m, x1, y1 - thickness, z1).setColor(argb);
        b.addVertex(m, x1, y1 + thickness, z1).setColor(argb);
        b.addVertex(m, x0, y0 + thickness, z0).setColor(argb);
    }

    private static void cone(BufferBuilder b, Matrix4f m, float tx, float ty, float tz,
                             float bx, float by, float bz, float rx, float rz,
                             float topHalf, float bottomHalf, int argb) {
        b.addVertex(m, bx - rx * bottomHalf, by, bz - rz * bottomHalf).setColor(argb & 0x00FFFFFF);
        b.addVertex(m, bx + rx * bottomHalf, by, bz + rz * bottomHalf).setColor(argb & 0x00FFFFFF);
        b.addVertex(m, tx + rx * topHalf, ty, tz + rz * topHalf).setColor(argb);
        b.addVertex(m, tx - rx * topHalf, ty, tz - rz * topHalf).setColor(argb);
    }

    private static int argb(float a, float r, float g, float b) {
        int ia = Math.clamp(Math.round(a * 255.0F), 0, 255);
        int ir = Math.clamp(Math.round(r * 255.0F), 0, 255);
        int ig = Math.clamp(Math.round(g * 255.0F), 0, 255);
        int ib = Math.clamp(Math.round(b * 255.0F), 0, 255);
        return (ia << 24) | (ir << 16) | (ig << 8) | ib;
    }
}
