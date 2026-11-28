package com.codex.blacklight.client;

import com.codex.blacklight.config.BattlefieldVisualConfig;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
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
 * Single-draw-call GPU VertexBuffer renderer for the Resident Evil 5-scale Fortress Mega-Siege.
 * Uploads up to 20,000 surging infected silhouettes + 4 dynamic climbing body-pyramid ramps
 * into ONE persistent GPU VertexBuffer at 5 Hz (0 server TPS, 1 draw call/frame, < 48m entity mask,
 * instant zero-VRAM release on OFF preset or logout, 100% Vanilla/Sodium/Iris compatible).
 */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class MegaSiegeHordeRenderer {
    private static VertexBuffer hordeBuffer;
    private static int uploadedSimVersion = -1;
    private static double uploadedCamX = Double.NaN;
    private static double uploadedCamY = Double.NaN;
    private static double uploadedCamZ = Double.NaN;
    private static int lastRenderedCount;
    private static int lastDrawCallCount;

    private MegaSiegeHordeRenderer() {}

    public static boolean hasAllocatedBuffer() { return hordeBuffer != null; }
    public static int lastRenderedCount() { return lastRenderedCount; }
    public static int lastDrawCallCount() { return lastDrawCallCount; }

    public static void onConfigDisabled() {
        var mc = Minecraft.getInstance();
        if (mc != null) {
            mc.execute(MegaSiegeHordeRenderer::releaseGpuResources);
        } else {
            releaseGpuResources();
        }
    }

    public static void releaseGpuResources() {
        if (hordeBuffer != null) {
            try { hordeBuffer.close(); } catch (Throwable ignored) {}
            hordeBuffer = null;
        }
        uploadedSimVersion = -1;
        uploadedCamX = uploadedCamY = uploadedCamZ = Double.NaN;
        lastRenderedCount = 0;
        lastDrawCallCount = 0;
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        if (ShaderPackCompat.isShadowPass()) return;
        lastDrawCallCount = 0;
        if (!BattlefieldVisualConfig.megaSiegeActive() || MegaSiegeSimulation.activeCount() <= 0) {
            if (hordeBuffer != null) releaseGpuResources();
            return;
        }
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;

        var cam = event.getCamera().getPosition();
        int wallX = MegaSiegeSimulation.wallX();
        int wallZ = MegaSiegeSimulation.wallZ();
        double distToFrontSq = (cam.x - wallX) * (cam.x - wallX) + (cam.z - (wallZ - 120.0)) * (cam.z - (wallZ - 120.0));
        if (distToFrontSq > 1100.0 * 1100.0) {
            return;
        }

        int curVersion = MegaSiegeSimulation.simVersion();
        boolean camShifted = Double.isNaN(uploadedCamX)
                || (cam.x - uploadedCamX) * (cam.x - uploadedCamX)
                + (cam.y - uploadedCamY) * (cam.y - uploadedCamY)
                + (cam.z - uploadedCamZ) * (cam.z - uploadedCamZ) > 4.0;
        if (hordeBuffer == null || uploadedSimVersion != curVersion || camShifted) {
            rebuildBuffer(cam.x, cam.y, cam.z, wallX, wallZ);
            uploadedSimVersion = curVersion;
            uploadedCamX = cam.x;
            uploadedCamY = cam.y;
            uploadedCamZ = cam.z;
        }

        if (hordeBuffer == null || lastRenderedCount <= 0) return;

        boolean wasDepth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean wasBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean wasCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        boolean wasDepthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        var prevShader = RenderSystem.getShader();
        float[] prevShaderColor = RenderSystem.getShaderColor().clone();

        try {
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            RenderSystem.disableBlend();
            RenderSystem.disableCull();
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);

            // Translate persistent VBO cleanly from its upload anchor to exact current camera position!
            Matrix4f mv = new Matrix4f(event.getModelViewMatrix());
            mv.translate((float) (uploadedCamX - cam.x), (float) (uploadedCamY - cam.y), (float) (uploadedCamZ - cam.z));

            hordeBuffer.bind();
            try {
                hordeBuffer.drawWithShader(mv, event.getProjectionMatrix(), GameRenderer.getPositionColorShader());
                lastDrawCallCount = 1;
            } finally {
                VertexBuffer.unbind();
            }
        } finally {
            RenderSystem.depthMask(wasDepthMask);
            if (wasCull) RenderSystem.enableCull(); else RenderSystem.disableCull();
            if (wasBlend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
            if (wasDepth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            if (prevShader != null) RenderSystem.setShader(() -> prevShader);
            RenderSystem.setShaderColor(prevShaderColor[0], prevShaderColor[1], prevShaderColor[2], prevShaderColor[3]);
        }
    }

    private static void rebuildBuffer(double originX, double originY, double originZ, int wallX, int wallZ) {
        int count = MegaSiegeSimulation.activeCount();
        float[] xs = MegaSiegeSimulation.posX();
        float[] ys = MegaSiegeSimulation.posY();
        float[] zs = MegaSiegeSimulation.posZ();
        byte[] kinds = MegaSiegeSimulation.kinds();
        int[] seeds = MegaSiegeSimulation.seeds();

        BufferBuilder buf = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        int rendered = 0;
        // 50m upload-time exclusion radius guarantees strict <48m melee clearance even across the 2m camera shift window!
        final double safeMinDistSq = 50.0 * 50.0;
        final double maxDistSq = 950.0 * 950.0;

        // 1) Emit 4 organic climbing body-pyramid mounds piled cleanly against the north exterior face (z=1558.8) of the 4 MG bastions!
        int[] offsets = {-40, -14, 14, 40};
        for (int off : offsets) {
            double bx = wallX + off;
            double bz = wallZ - 9.2;
            // Exact closest-point distance from camera to ramp AABB [bx-13.5..bx+13.5] x [64..72.2] x [bz-18..bz]
            double cx = Math.clamp(originX, bx - 13.5, bx + 13.5);
            double cy = Math.clamp(originY, 64.0, 72.2);
            double cz = Math.clamp(originZ, bz - 18.0, bz);
            double nearSq = (cx - originX) * (cx - originX) + (cy - originY) * (cy - originY) + (cz - originZ) * (cz - originZ);
            if (nearSq < safeMinDistSq || nearSq > maxDistSq) continue;
            emitBodyPyramidRamp(buf, (float) (bx - originX), (float) (64.0 - originY), (float) (bz - originZ));
        }

        // 2) Emit up to 20,000 crossed-quad surging infected silhouettes in ONE vertex buffer!
        for (int i = 0; i < count; i++) {
            double dx = xs[i] - originX;
            double dy = ys[i] - originY;
            double dz = zs[i] - originZ;
            double distSq = dx * dx + dy * dy + dz * dz;
            if (distSq < safeMinDistSq || MegaSiegeSimulation.isExcludedNearCamera(distSq) || distSq > maxDistSq) continue;

            float rx = (float) dx;
            float ry = (float) dy;
            float rz = (float) dz;
            byte k = kinds[i];
            int s = seeds[i];

            float hw;
            float h;
            int colTop;
            int colBot;
            if (k == MegaSiegeSimulation.KIND_BRUTE) {
                hw = 0.88F;
                h = 3.65F;
                colTop = 0xFF7D202A;
                colBot = 0xFF3E1015;
            } else if (k == MegaSiegeSimulation.KIND_CLIMBER) {
                hw = 0.48F;
                h = 1.95F;
                colTop = 0xFF6B1E24;
                colBot = 0xFF321114;
            } else if (k == MegaSiegeSimulation.KIND_FLANKER) {
                hw = 0.44F;
                h = 1.85F;
                colTop = 0xFF5C1A32;
                colBot = 0xFF2C0E1A;
            } else {
                hw = 0.46F + ((s & 7) * 0.025F);
                h = 1.80F + (((s >>> 3) & 7) * 0.055F);
                int shade = (s >>> 6) & 31;
                colTop = 0xFF000000 | ((70 + shade) << 16) | ((22 + shade / 3) << 8) | (24 + shade / 3);
                colBot = 0xFF000000 | ((36 + shade / 2) << 16) | (14 << 8) | 16;
            }

            // Slight forward lunge lean toward fortress (+Z)
            float leanZ = 0.24F;
            // Crossed X-quads (2 quads = 8 vertices) give full 3D volumetric silhouette from any camera yaw/elevation
            buf.addVertex(rx - hw, ry, rz).setColor(colBot);
            buf.addVertex(rx + hw, ry, rz).setColor(colBot);
            buf.addVertex(rx + hw * 0.72F, ry + h, rz + leanZ).setColor(colTop);
            buf.addVertex(rx - hw * 0.72F, ry + h, rz + leanZ).setColor(colTop);

            buf.addVertex(rx, ry, rz - hw).setColor(colBot);
            buf.addVertex(rx, ry, rz + hw).setColor(colBot);
            buf.addVertex(rx, ry + h, rz + hw * 0.72F + leanZ).setColor(colTop);
            buf.addVertex(rx, ry + h, rz - hw * 0.72F + leanZ).setColor(colTop);
            rendered++;
        }

        lastRenderedCount = rendered;
        MeshData mesh = buf.build();
        if (mesh == null) {
            if (hordeBuffer != null) {
                try { hordeBuffer.close(); } catch (Throwable ignored) {}
                hordeBuffer = null;
            }
            return;
        }
        if (hordeBuffer == null) {
            hordeBuffer = new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
        }
        hordeBuffer.bind();
        try {
            hordeBuffer.upload(mesh);
        } finally {
            VertexBuffer.unbind();
        }
    }

    /** Layered dark crimson-charcoal sloped body-pyramid ramp piled against the 8m concrete curtain wall. */
    private static void emitBodyPyramidRamp(BufferBuilder buf, float cx, float cy, float wallZ) {
        int colWall = 0xFF47151A;
        int colMid = 0xFF361216;
        int colBase = 0xFF240D10;
        // 3 stepped trapezoidal sloped layers forming a dramatic climbing corpse ramp from z-18m up to y+8.2m!
        float[][] tiers = {
                {13.5F, 18.0F, 0.0F, 3.2F},
                {10.5F, 11.5F, 3.0F, 6.0F},
                {7.5F, 6.0F, 5.8F, 8.2F}
        };
        for (int t = 0; t < tiers.length; t++) {
            float hw = tiers[t][0];
            float reach = tiers[t][1];
            float y0 = cy + tiers[t][2];
            float y1 = cy + tiers[t][3];
            int cTop = t == 2 ? colWall : colMid;
            // Sloped north climbing face
            buf.addVertex(cx - hw, y0, wallZ - reach).setColor(colBase);
            buf.addVertex(cx + hw, y0, wallZ - reach).setColor(colBase);
            buf.addVertex(cx + hw * 0.78F, y1, wallZ).setColor(cTop);
            buf.addVertex(cx - hw * 0.78F, y1, wallZ).setColor(cTop);
            // West flank slope
            buf.addVertex(cx - hw, y0, wallZ - reach).setColor(colBase);
            buf.addVertex(cx - hw * 0.78F, y1, wallZ).setColor(cTop);
            buf.addVertex(cx - hw * 0.85F, y0, wallZ).setColor(colBase);
            buf.addVertex(cx - hw, y0, wallZ - reach).setColor(colBase);
            // East flank slope
            buf.addVertex(cx + hw, y0, wallZ - reach).setColor(colBase);
            buf.addVertex(cx + hw * 0.85F, y0, wallZ).setColor(colBase);
            buf.addVertex(cx + hw * 0.78F, y1, wallZ).setColor(cTop);
            buf.addVertex(cx + hw, y0, wallZ - reach).setColor(colBase);
        }
    }
}
