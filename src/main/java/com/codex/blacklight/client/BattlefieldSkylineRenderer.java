package com.codex.blacklight.client;

import com.codex.blacklight.config.BattlefieldVisualConfig;
import com.codex.blacklight.network.TheaterSkylinePayload;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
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
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL32;

/**
 * Tier 3 full-city macro battlefield spectacle renderer (zero extra server TPS, Iris/Sodium safe):
 * 1) Drifting battle smoke plumes & dark-red red-zone spore clouds above contested/fallen districts,
 * 2) Cross-city parabolic naval/artillery tracer arcs & impact flash bursts,
 * 3) Distant patrolling silhouette helicopters sweeping searchlight cones & tracer bursts.
 *
 * Preserves the exact event projection matrix with hardware GL_DEPTH_CLAMP + GL_LEQUAL and unmodified
 * camera-relative world coordinates, sorted back-to-front:
 * - Every fragment inside (near, far) keeps its exact real-world depth with zero radial distortion at any FOV.
 * - Every fragment beyond the active far plane clamps strictly to NDC z = 1.0, so it renders cleanly over sky/proxy
 *   skylines (depth == 1.0) yet can NEVER bypass any real foreground wall anywhere in (near, far).
 */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class BattlefieldSkylineRenderer {
    public record ProjectedPoint(float rx, float ry, float rz, float scale) {}

    private BattlefieldSkylineRenderer() {}

    /** Extract the exact far clip distance from a standard right-handed OpenGL perspective projection matrix. */
    public static float extractProjectionFar(Matrix4f proj, float fallbackFar) {
        if (proj == null) return fallbackFar;
        float denom = proj.m22() + 1.0F;
        if (Math.abs(denom) < 1e-7F) return fallbackFar;
        float far = proj.m32() / denom;
        return Float.isFinite(far) && far > 16.0F ? far : fallbackFar;
    }

    /**
     * Exact unmodified camera-relative world projection (paired with hardware GL_DEPTH_CLAMP + GL_LEQUAL).
     * Never pulls points inward in front of near-far or wide-FOV off-axis walls.
     */
    public static ProjectedPoint projectIntoWorldDepth(double wx, double wy, double wz,
                                                       double camX, double camY, double camZ,
                                                       float worldDepthFar) {
        return new ProjectedPoint((float) (wx - camX), (float) (wy - camY), (float) (wz - camZ), 1.0F);
    }

    /** Exact OpenGL 3.2 GL_DEPTH_CLAMP normalized device depth in [-1, 1] for a camera-relative point. */
    public static float clampedNdcZ(Matrix4f proj, float rx, float ry, float rz) {
        var clip = new Vector4f(rx, ry, rz, 1.0F).mul(proj);
        if (clip.w <= 1e-6F) return -1.0F;
        return Math.clamp(clip.z / clip.w, -1.0F, 1.0F);
    }

    /** Depth test predicate matching GL_LEQUAL against scene NDC depth (sky = 1.0, real geometry in [-1, 1)). */
    public static boolean passesDepthTest(float fragNdcZ, float sceneNdcZ) {
        return fragNdcZ <= sceneNdcZ;
    }

    /**
     * Near-plane safety guard under GL_DEPTH_CLAMP: rejects any billboard/ribbon vertex whose vertical half-extent
     * could cross behind the near clip plane at steep camera pitch (which would otherwise near-clamp to NDC z = -1.0).
     */
    public static boolean clearsNearPlane(float rx, float ry, float rz,
                                          float lookX, float lookY, float lookZ,
                                          float halfVerticalExtent) {
        float viewZ = rx * lookX + ry * lookY + rz * lookZ;
        return viewZ > Math.abs(lookY) * Math.max(0.0F, halfVerticalExtent) + 1.5F;
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != ShaderPackCompat.effectStage()) return;
        if (ShaderPackCompat.isShadowPass()) return;
        if (!BattlefieldVisualConfig.smokeSporeActive() && !BattlefieldVisualConfig.tracersAndLightsActive()) return;
        var skyline = CityMassingData.skyline();
        if (skyline == null || skyline.hotspots().isEmpty()) return;

        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;

        boolean drawSmoke = BattlefieldVisualConfig.smokeSporeActive();
        boolean drawTracers = BattlefieldVisualConfig.tracersAndLightsActive();
        float time = (mc.level.getGameTime() % 24000L) + event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var cam = event.getCamera().getPosition();
        var look = event.getCamera().getLookVector();
        float yaw = event.getCamera().getYRot() * Mth.DEG_TO_RAD;
        float rightX = Mth.cos(yaw), rightZ = Mth.sin(yaw);
        float fallbackFar = Math.max(64.0F, mc.options.getEffectiveRenderDistance() * 64.0F);
        float worldDepthFar = extractProjectionFar(event.getProjectionMatrix(), fallbackFar);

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
            // Preserve the exact event projection matrix + hardware GL_DEPTH_CLAMP + GL_LEQUAL so far-beyond plumes stay unclipped
            // over sky yet can NEVER bypass any real foreground geometry anywhere in (near, far).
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

            var spots = skyline.hotspots();
            int[] order = new int[spots.size()];
            double[] dists = new double[spots.size()];
            for (int i = 0; i < spots.size(); i++) {
                order[i] = i;
                var sp = spots.get(i);
                double dx = sp.x() - cam.x, dz = sp.z() - cam.z;
                dists[i] = dx * dx + dz * dz;
            }
            // Painter's back-to-front sort for clean alpha blending on far-clamped plumes/tracers.
            for (int a = 1; a < order.length; a++) {
                int idx = order[a];
                double d = dists[idx];
                int b = a - 1;
                while (b >= 0 && dists[order[b]] < d) {
                    order[b + 1] = order[b];
                    b--;
                }
                order[b + 1] = idx;
            }

            for (int idx : order) {
                int i = idx;
                var spot = spots.get(i);
                double distSq = dists[i];
                if (distSq < 40.0 * 40.0 || distSq > 1650.0 * 1650.0) continue;
                float intensity = Math.clamp(spot.intensity() / 100.0F, 0.2F, 1.0F);

                if (drawSmoke && (spot.kind() == TheaterSkylinePayload.HOTSPOT_BATTLE_SMOKE
                        || spot.kind() == TheaterSkylinePayload.HOTSPOT_RED_SPORE)) {
                    boolean red = spot.kind() == TheaterSkylinePayload.HOTSPOT_RED_SPORE;
                    for (int p = 0; p < 5; p++) {
                        float cycle = ((time * 0.008F) + p * 0.2F + i * 0.13F) % 1.0F;
                        double py = spot.y() + cycle * 96.0;
                        double driftX = spot.x() + cycle * 18.0 + Mth.sin(time * 0.02F + p + i) * 4.5;
                        double driftZ = spot.z() + cycle * 10.0;
                        var pt = projectIntoWorldDepth(driftX, py, driftZ, cam.x, cam.y, cam.z, worldDepthFar);
                        float halfW = (7.5F + cycle * 18.0F) * intensity * pt.scale();
                        float halfH = (6.0F + cycle * 14.0F) * intensity * pt.scale();
                        if (!clearsNearPlane(pt.rx(), pt.ry(), pt.rz(), look.x, look.y, look.z, halfH)) continue;
                        float a = (1.0F - cycle) * (0.28F + 0.18F * intensity);
                        int col = red
                                ? argb(a, 0.56F, 0.10F, 0.13F)
                                : argb(a, 0.13F + cycle * 0.12F, 0.13F + cycle * 0.12F, 0.15F + cycle * 0.12F);
                        billboard(buf, pt.rx(), pt.ry(), pt.rz(), rightX, rightZ, halfW, halfH, col);
                        emitted++;
                    }
                }

                if (drawTracers && spot.kind() == TheaterSkylinePayload.HOTSPOT_ARTILLERY && spot.originX() != 0) {
                    float cycle = ((time * 0.015F) + i * 0.37F) % 1.0F;
                    float t0 = Math.max(0.0F, cycle - 0.08F);
                    float t1 = Math.min(1.0F, cycle);
                    double sx = spot.originX(), sy = 88.0, sz = spot.originZ();
                    double ex = spot.x(), ey = spot.y(), ez = spot.z();
                    double arcH = 95.0 + Math.sqrt(Math.max(1.0, (ex - sx) * (ex - sx) + (ez - sz) * (ez - sz))) * 0.14;

                    double x0 = Mth.lerp(t0, sx, ex), z0 = Mth.lerp(t0, sz, ez);
                    double y0 = Mth.lerp(t0, sy, ey) + 4.0 * arcH * t0 * (1.0 - t0);
                    double x1 = Mth.lerp(t1, sx, ex), z1 = Mth.lerp(t1, sz, ez);
                    double y1 = Mth.lerp(t1, sy, ey) + 4.0 * arcH * t1 * (1.0 - t1);

                    var p0 = projectIntoWorldDepth(x0, y0, z0, cam.x, cam.y, cam.z, worldDepthFar);
                    var p1 = projectIntoWorldDepth(x1, y1, z1, cam.x, cam.y, cam.z, worldDepthFar);
                    if (clearsNearPlane(p0.rx(), p0.ry(), p0.rz(), look.x, look.y, look.z, 1.4F * p0.scale())
                            && clearsNearPlane(p1.rx(), p1.ry(), p1.rz(), look.x, look.y, look.z, 1.4F * p1.scale())) {
                        int tracerCol = argb(0.90F, 1.0F, 0.62F, 0.24F);
                        ribbon(buf, p0.rx(), p0.ry(), p0.rz(), p1.rx(), p1.ry(), p1.rz(),
                                1.4F * p0.scale(), 1.4F * p1.scale(), tracerCol);
                        emitted++;
                    }

                    // Impact flash near arrival
                    if (cycle > 0.90F) {
                        float flash = (1.0F - (cycle - 0.90F) / 0.10F);
                        var pe = projectIntoWorldDepth(ex, ey + 4.0, ez, cam.x, cam.y, cam.z, worldDepthFar);
                        float flashH = 12.0F * flash * pe.scale();
                        if (clearsNearPlane(pe.rx(), pe.ry(), pe.rz(), look.x, look.y, look.z, flashH)) {
                            billboard(buf, pe.rx(), pe.ry(), pe.rz(), rightX, rightZ,
                                    flashH, flashH,
                                    argb(0.85F * flash, 1.0F, 0.72F, 0.32F));
                            emitted++;
                        }
                    }
                }

                if (drawTracers && spot.kind() == TheaterSkylinePayload.HOTSPOT_HELI_PATROL) {
                    float ang = time * 0.014F + i * 1.9F;
                    double hx = spot.x() + Mth.cos(ang) * 44.0;
                    double hz = spot.z() + Mth.sin(ang) * 44.0;
                    double hy = spot.y() + 56.0 + Mth.sin(time * 0.05F + i) * 4.0;
                    var ph = projectIntoWorldDepth(hx, hy, hz, cam.x, cam.y, cam.z, worldDepthFar);
                    if (clearsNearPlane(ph.rx(), ph.ry(), ph.rz(), look.x, look.y, look.z, 1.5F * ph.scale())) {
                        billboard(buf, ph.rx(), ph.ry(), ph.rz(), rightX, rightZ,
                                4.2F * ph.scale(), 1.5F * ph.scale(), argb(0.92F, 0.10F, 0.12F, 0.14F));
                        emitted++;
                    }
                    double sweepX = spot.x() + Mth.sin(time * 0.03F + i) * 20.0;
                    double sweepZ = spot.z() + Mth.cos(time * 0.025F + i) * 20.0;
                    var ptTop = projectIntoWorldDepth(hx, hy - 1.5, hz, cam.x, cam.y, cam.z, worldDepthFar);
                    var ptBot = projectIntoWorldDepth(sweepX, spot.y() - 6.0, sweepZ, cam.x, cam.y, cam.z, worldDepthFar);
                    if (clearsNearPlane(ptTop.rx(), ptTop.ry(), ptTop.rz(), look.x, look.y, look.z, 0.5F)
                            && clearsNearPlane(ptBot.rx(), ptBot.ry(), ptBot.rz(), look.x, look.y, look.z, 0.5F)) {
                        int beamCol = argb(0.22F, 0.96F, 0.96F, 0.85F);
                        cone(buf, ptTop.rx(), ptTop.ry(), ptTop.rz(), ptBot.rx(), ptBot.ry(), ptBot.rz(),
                                rightX, rightZ, 1.2F * ptTop.scale(), 11.0F * ptBot.scale(), beamCol);
                        emitted++;
                    }
                    if (((int) (time + i * 17) % 60) < 12) {
                        var ptGun = projectIntoWorldDepth(hx, hy - 2.0, hz, cam.x, cam.y, cam.z, worldDepthFar);
                        var ptHit = projectIntoWorldDepth(sweepX, spot.y(), sweepZ, cam.x, cam.y, cam.z, worldDepthFar);
                        if (clearsNearPlane(ptGun.rx(), ptGun.ry(), ptGun.rz(), look.x, look.y, look.z, 0.7F * ptGun.scale())
                                && clearsNearPlane(ptHit.rx(), ptHit.ry(), ptHit.rz(), look.x, look.y, look.z, 0.7F * ptHit.scale())) {
                            ribbon(buf, ptGun.rx(), ptGun.ry(), ptGun.rz(), ptHit.rx(), ptHit.ry(), ptHit.rz(),
                                    0.7F * ptGun.scale(), 0.7F * ptHit.scale(), argb(0.88F, 1.0F, 0.28F, 0.22F));
                            emitted++;
                        }
                    }
                }
            }

            if (emitted > 0) {
                var built = buf.build();
                if (built != null) BufferUploader.drawWithShader(built);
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
            if (wasDepth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            if (wasBlend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
            if (prevShader != null) RenderSystem.setShader(() -> prevShader);
            RenderSystem.setShaderColor(prevShaderColor[0], prevShaderColor[1], prevShaderColor[2], prevShaderColor[3]);
        }
    }

    private static void billboard(BufferBuilder b, float cx, float cy, float cz,
                                  float rx, float rz, float hw, float hh, int argb) {
        b.addVertex(cx - rx * hw, cy - hh, cz - rz * hw).setColor(argb);
        b.addVertex(cx + rx * hw, cy - hh, cz + rz * hw).setColor(argb);
        b.addVertex(cx + rx * hw, cy + hh, cz + rz * hw).setColor(argb);
        b.addVertex(cx - rx * hw, cy + hh, cz - rz * hw).setColor(argb);
    }

    private static void ribbon(BufferBuilder b, float x0, float y0, float z0,
                               float x1, float y1, float z1, float thick0, float thick1, int argb) {
        b.addVertex(x0, y0 - thick0, z0).setColor(argb);
        b.addVertex(x1, y1 - thick1, z1).setColor(argb);
        b.addVertex(x1, y1 + thick1, z1).setColor(argb);
        b.addVertex(x0, y0 + thick0, z0).setColor(argb);
    }

    private static void cone(BufferBuilder b, float tx, float ty, float tz,
                             float bx, float by, float bz, float rx, float rz,
                             float topHalf, float bottomHalf, int argb) {
        b.addVertex(bx - rx * bottomHalf, by, bz - rz * bottomHalf).setColor(argb & 0x00FFFFFF);
        b.addVertex(bx + rx * bottomHalf, by, bz + rz * bottomHalf).setColor(argb & 0x00FFFFFF);
        b.addVertex(tx + rx * topHalf, ty, tz + rz * topHalf).setColor(argb);
        b.addVertex(tx - rx * topHalf, ty, tz - rz * topHalf).setColor(argb);
    }

    private static int argb(float a, float r, float g, float b) {
        int ia = Math.clamp(Math.round(a * 255.0F), 0, 255);
        int ir = Math.clamp(Math.round(r * 255.0F), 0, 255);
        int ig = Math.clamp(Math.round(g * 255.0F), 0, 255);
        int ib = Math.clamp(Math.round(b * 255.0F), 0, 255);
        return (ia << 24) | (ir << 16) | (ig << 8) | ib;
    }
}
