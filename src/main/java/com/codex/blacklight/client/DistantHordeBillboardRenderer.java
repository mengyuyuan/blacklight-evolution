package com.codex.blacklight.client;

import com.codex.blacklight.config.BattlefieldVisualConfig;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL32;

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
        if (ShaderPackCompat.isShadowPass()) return;
        if (!isEnabledNow()) return;
        var fronts = CrowdProxySimulation.collectFronts(CityMassingData.skyline(), HordeVista.activeFront());
        if (fronts.isEmpty()) return;

        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;

        var cam = event.getCamera().getPosition();
        var look = event.getCamera().getLookVector();
        float time = (mc.level.getGameTime() % 12000L) + event.getPartialTick().getGameTimeDeltaPartialTick(false);
        float yaw = event.getCamera().getYRot() * Mth.DEG_TO_RAD;
        float rightX = Mth.cos(yaw), rightZ = Mth.sin(yaw);
        float fallbackFar = Math.max(64.0F, mc.options.getEffectiveRenderDistance() * 64.0F);
        float worldDepthFar = BattlefieldSkylineRenderer.extractProjectionFar(event.getProjectionMatrix(), fallbackFar);

        boolean wasDepth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean wasBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean wasCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        boolean wasDepthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        boolean wasDepthClamp = GL11.glIsEnabled(GL32.GL_DEPTH_CLAMP);
        int prevDepthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
        int prevBlendSrcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        int prevBlendDstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int prevBlendSrcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        int prevBlendDstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        var prevShader = RenderSystem.getShader();
        float[] prevShaderColor = RenderSystem.getShaderColor().clone();

        try {
            // Preserve the exact event projection matrix + hardware GL_DEPTH_CLAMP + GL_LEQUAL with unmodified world depth.
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            GL11.glEnable(GL32.GL_DEPTH_CLAMP);
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);

            var buf = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            int emitted = 0;

            var sortedFronts = new java.util.ArrayList<>(fronts);
            sortedFronts.sort((a, b) -> Double.compare(
                    (b.x() - cam.x) * (b.x() - cam.x) + (b.z() - cam.z) * (b.z() - cam.z),
                    (a.x() - cam.x) * (a.x() - cam.x) + (a.z() - cam.z) * (a.z() - cam.z)));

            for (var front : sortedFronts) {
                double dist = Math.hypot(front.x() - cam.x, front.z() - cam.z);
                float alpha = bandAlpha(dist);
                if (alpha <= 0.01F) continue;

                double dirX = front.dirX(), dirZ = front.dirZ();
                double perpX = -dirZ, perpZ = dirX;
                int ribbons = Math.clamp(8 + front.intensity() / 8, 8, 22);
                float seedPhase = ((front.seed() & 0xFFFF) / 65536.0F) * Mth.TWO_PI;

                // Multi-rank surging infected tide ribbons (vanguard wall + deep main wave + trailing rear surge)
                for (int r = 0; r < ribbons; r++) {
                    int rank = r % 3;
                    double slide = ((time * (0.16 + rank * 0.02)) + r * 6.2) % 86.0;
                    double lateral = Mth.sin(r * 1.73F + seedPhase) * (18.0 + rank * 10.0);
                    double wx = front.x() - dirX * (8.0 + slide + rank * 14.0) + perpX * lateral;
                    double wz = front.z() - dirZ * (8.0 + slide + rank * 14.0) + perpZ * lateral;
                    double wy = front.y() + 0.15;
                    var pt = BattlefieldSkylineRenderer.projectIntoWorldDepth(wx, wy, wz, cam.x, cam.y, cam.z, worldDepthFar);
                    float halfW = (6.8F + (r % 4) * 2.4F) * pt.scale();
                    float h = (2.1F + 0.42F * Mth.sin(time * 0.27F + r)) * pt.scale();
                    if (!BattlefieldSkylineRenderer.clearsNearPlane(pt.rx(), pt.ry() + h * 0.5F, pt.rz(), look.x, look.y, look.z, h * 0.5F)) continue;
                    int a = (int) (alpha * (rank == 0 ? 215.0F : rank == 1 ? 190.0F : 165.0F));
                    int rr = rank == 0 ? 68 : 50;
                    int gg = rank == 0 ? 20 : 18;
                    int bb = rank == 0 ? 22 : 20;
                    emitQuad(buf, pt.rx(), pt.ry(), pt.rz(), rightX, rightZ, halfW, h, rr, gg, bb, a);
                    emitted++;
                }

                // Opposing military/Blackwatch defense line ribbon + active heavy muzzle flicker
                int defCount = front.intensity() >= 75 ? 6 : 4;
                for (int r = 0; r < defCount; r++) {
                    double lateral = (r - (defCount - 1) * 0.5) * 10.0;
                    double wx = front.x() + dirX * 14.0 + perpX * lateral;
                    double wz = front.z() + dirZ * 14.0 + perpZ * lateral;
                    double wy = front.y() + 0.15;
                    var pt = BattlefieldSkylineRenderer.projectIntoWorldDepth(wx, wy, wz, cam.x, cam.y, cam.z, worldDepthFar);
                    float lineH = 2.1F * pt.scale();
                    if (!BattlefieldSkylineRenderer.clearsNearPlane(pt.rx(), pt.ry() + lineH * 0.5F, pt.rz(), look.x, look.y, look.z, lineH * 0.5F)) continue;
                    int a = (int) (alpha * 200.0F);
                    if (front.blackwatchFront()) {
                        emitQuad(buf, pt.rx(), pt.ry(), pt.rz(), rightX, rightZ, 5.0F * pt.scale(), lineH, 30, 34, 42, a);
                    } else {
                        emitQuad(buf, pt.rx(), pt.ry(), pt.rz(), rightX, rightZ, 5.0F * pt.scale(), lineH, 72, 86, 66, a);
                    }
                    if ((((int) (time * 0.65F) + r * 5) & 5) == 0) {
                        var pf = BattlefieldSkylineRenderer.projectIntoWorldDepth(wx - dirX * 1.4, wy + 1.15, wz - dirZ * 1.4, cam.x, cam.y, cam.z, worldDepthFar);
                        float flashH = 1.45F * pf.scale();
                        if (BattlefieldSkylineRenderer.clearsNearPlane(pf.rx(), pf.ry() + flashH * 0.5F, pf.rz(), look.x, look.y, look.z, flashH * 0.5F)) {
                            emitQuad(buf, pf.rx(), pf.ry(), pf.rz(), rightX, rightZ,
                                    1.45F * pf.scale(), flashH, 255, 212, 108, (int) (alpha * 235.0F));
                        }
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
            if (wasDepthClamp) GL11.glEnable(GL32.GL_DEPTH_CLAMP); else GL11.glDisable(GL32.GL_DEPTH_CLAMP);
            RenderSystem.depthFunc(prevDepthFunc);
            RenderSystem.depthMask(wasDepthMask);
            if (wasCull) RenderSystem.enableCull(); else RenderSystem.disableCull();
            RenderSystem.blendFuncSeparate(prevBlendSrcRgb, prevBlendDstRgb, prevBlendSrcAlpha, prevBlendDstAlpha);
            if (wasBlend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
            if (wasDepth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            if (prevShader != null) RenderSystem.setShader(() -> prevShader);
            RenderSystem.setShaderColor(prevShaderColor[0], prevShaderColor[1], prevShaderColor[2], prevShaderColor[3]);
        }
    }

    private static void emitQuad(com.mojang.blaze3d.vertex.BufferBuilder buf,
                                 float cx, float cy, float cz, float rx, float rz, float halfW, float h,
                                 int r, int g, int b, int a) {
        buf.addVertex(cx - rx * halfW, cy, cz - rz * halfW).setColor(r, g, b, a);
        buf.addVertex(cx + rx * halfW, cy, cz + rz * halfW).setColor(r, g, b, a);
        buf.addVertex(cx + rx * halfW, cy + h, cz + rz * halfW).setColor(r, g, b, a);
        buf.addVertex(cx - rx * halfW, cy + h, cz - rz * halfW).setColor(r, g, b, a);
    }
}
