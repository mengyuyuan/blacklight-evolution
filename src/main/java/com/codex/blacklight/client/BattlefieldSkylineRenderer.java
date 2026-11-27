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

    /** Number of geometric quads composing each distant patrol gunship silhouette (fuselage, canopy, engine spine, boom, fin, tail rotor, wings, mast, spinning rotor disc + blades, strobe). */
    public static int gunshipQuadCount() { return 11; }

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
                    int salvos = intensity > 0.55F ? 2 : 1;
                    double sx = spot.originX(), sy = 88.0, sz = spot.originZ();
                    double ex = spot.x(), ey = spot.y(), ez = spot.z();
                    double arcBase = 95.0 + Math.sqrt(Math.max(1.0, (ex - sx) * (ex - sx) + (ez - sz) * (ez - sz))) * 0.14;
                    for (int sIdx = 0; sIdx < salvos; sIdx++) {
                        float cycle = ((time * 0.016F) + i * 0.37F + sIdx * 0.48F) % 1.0F;
                        float t0 = Math.max(0.0F, cycle - 0.09F);
                        float t1 = Math.min(1.0F, cycle);
                        double arcH = arcBase + sIdx * 18.0;
                        double xOff = (sIdx == 0 ? 0.0 : 8.0);
                        double zOff = (sIdx == 0 ? 0.0 : -6.0);

                        double x0 = Mth.lerp(t0, sx, ex + xOff), z0 = Mth.lerp(t0, sz, ez + zOff);
                        double y0 = Mth.lerp(t0, sy, ey) + 4.0 * arcH * t0 * (1.0 - t0);
                        double x1 = Mth.lerp(t1, sx, ex + xOff), z1 = Mth.lerp(t1, sz, ez + zOff);
                        double y1 = Mth.lerp(t1, sy, ey) + 4.0 * arcH * t1 * (1.0 - t1);

                        var p0 = projectIntoWorldDepth(x0, y0, z0, cam.x, cam.y, cam.z, worldDepthFar);
                        var p1 = projectIntoWorldDepth(x1, y1, z1, cam.x, cam.y, cam.z, worldDepthFar);
                        if (clearsNearPlane(p0.rx(), p0.ry(), p0.rz(), look.x, look.y, look.z, 1.8F * p0.scale())
                                && clearsNearPlane(p1.rx(), p1.ry(), p1.rz(), look.x, look.y, look.z, 1.8F * p1.scale())) {
                            int tracerCol = sIdx == 0 ? argb(0.94F, 1.0F, 0.66F, 0.24F) : argb(0.88F, 1.0F, 0.44F, 0.18F);
                            ribbon(buf, p0.rx(), p0.ry(), p0.rz(), p1.rx(), p1.ry(), p1.rz(),
                                    1.6F * p0.scale(), 1.6F * p1.scale(), tracerCol);
                            emitted++;
                        }

                        // Dual-layer fireball impact flash near arrival (outer orange bloom + bright white-gold core)
                        if (cycle > 0.88F) {
                            float flash = (1.0F - (cycle - 0.88F) / 0.12F);
                            var pe = projectIntoWorldDepth(ex + xOff, ey + 4.5, ez + zOff, cam.x, cam.y, cam.z, worldDepthFar);
                            float outerH = (15.0F + 6.0F * intensity) * flash * pe.scale();
                            float coreH = outerH * 0.46F;
                            if (clearsNearPlane(pe.rx(), pe.ry(), pe.rz(), look.x, look.y, look.z, outerH)) {
                                billboard(buf, pe.rx(), pe.ry(), pe.rz(), rightX, rightZ,
                                        outerH, outerH,
                                        argb(0.76F * flash, 1.0F, 0.45F, 0.12F));
                                billboard(buf, pe.rx(), pe.ry(), pe.rz(), rightX, rightZ,
                                        coreH, coreH,
                                        argb(0.95F * flash, 1.0F, 0.92F, 0.65F));
                                emitted += 2;
                            }
                        }
                    }
                }

                if (drawTracers && spot.kind() == TheaterSkylinePayload.HOTSPOT_HELI_PATROL) {
                    float ang = time * 0.014F + i * 1.9F;
                    double hx = spot.x() + Mth.cos(ang) * 44.0;
                    double hz = spot.z() + Mth.sin(ang) * 44.0;
                    double hy = spot.y() + 56.0 + Mth.sin(time * 0.05F + i) * 4.0;
                    // Align silhouette nose with patrol orbit heading projected onto screen-right plane so it is never squashed edge-on.
                    float tanX = -Mth.sin(ang);
                    float tanZ = Mth.cos(ang);
                    float facingSign = (tanX * rightX + tanZ * rightZ) >= 0.0F ? 1.0F : -1.0F;
                    float fx = rightX * facingSign;
                    float fz = rightZ * facingSign;
                    var ph = projectIntoWorldDepth(hx, hy, hz, cam.x, cam.y, cam.z, worldDepthFar);
                    float gunshipScale = (0.90F + 0.30F * intensity) * ph.scale();
                    if (clearsNearPlane(ph.rx(), ph.ry(), ph.rz(), look.x, look.y, look.z, 4.0F * gunshipScale)) {
                        emitted += emitGunshipSilhouette(buf, ph.rx(), ph.ry(), ph.rz(), fx, fz, gunshipScale, time + i * 13.0F);
                    }
                    double sweepX = spot.x() + Mth.sin(time * 0.03F + i) * 24.0;
                    double sweepZ = spot.z() + Mth.cos(time * 0.025F + i) * 24.0;
                    double worldScale = 0.90 + 0.30 * intensity;
                    var ptTop = projectIntoWorldDepth(hx + fx * 3.2 * worldScale, hy - 0.9 * worldScale, hz + fz * 3.2 * worldScale,
                            cam.x, cam.y, cam.z, worldDepthFar);
                    var ptBot = projectIntoWorldDepth(sweepX, spot.y() - 6.0, sweepZ, cam.x, cam.y, cam.z, worldDepthFar);
                    if (clearsNearPlane(ptTop.rx(), ptTop.ry(), ptTop.rz(), look.x, look.y, look.z, 0.6F)
                            && clearsNearPlane(ptBot.rx(), ptBot.ry(), ptBot.rz(), look.x, look.y, look.z, 0.6F)) {
                        int beamCol = argb(0.24F, 0.96F, 0.96F, 0.85F);
                        cone(buf, ptTop.rx(), ptTop.ry(), ptTop.rz(), ptBot.rx(), ptBot.ry(), ptBot.rz(),
                                rightX, rightZ, 1.1F * ptTop.scale(), 11.5F * ptBot.scale(), beamCol);
                        emitted++;
                    }
                    if (((int) (time + i * 17) % 52) < 14) {
                        var ptGun = projectIntoWorldDepth(hx + fx * 2.8 * worldScale, hy - 1.1 * worldScale, hz + fz * 2.8 * worldScale,
                                cam.x, cam.y, cam.z, worldDepthFar);
                        var ptHit = projectIntoWorldDepth(sweepX, spot.y(), sweepZ, cam.x, cam.y, cam.z, worldDepthFar);
                        if (clearsNearPlane(ptGun.rx(), ptGun.ry(), ptGun.rz(), look.x, look.y, look.z, 0.8F * ptGun.scale())
                                && clearsNearPlane(ptHit.rx(), ptHit.ry(), ptHit.rz(), look.x, look.y, look.z, 0.8F * ptHit.scale())) {
                            ribbon(buf, ptGun.rx(), ptGun.ry(), ptGun.rz(), ptHit.rx(), ptHit.ry(), ptHit.rz(),
                                    0.8F * ptGun.scale(), 0.8F * ptHit.scale(), argb(0.92F, 1.0F, 0.34F, 0.20F));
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

    /** Emit a recognizable 11-quad military attack gunship silhouette (fuselage, canopy, engine spine, tail boom, fin, tail rotor, stub wing, mast, spinning main rotor + blades, nav strobe). */
    private static int emitGunshipSilhouette(BufferBuilder b, float cx, float cy, float cz,
                                             float fx, float fz, float s, float time) {
        int hullDark = argb(0.96F, 0.09F, 0.11F, 0.13F);
        int hullMid = argb(0.95F, 0.16F, 0.19F, 0.22F);
        int glass = argb(0.92F, 0.42F, 0.62F, 0.72F);
        int rotorBlur = argb(0.42F, 0.22F, 0.25F, 0.28F);
        int bladeCol = argb(0.88F, 0.12F, 0.14F, 0.16F);
        int strobe = ((int) (time * 0.45F) % 6) < 2 ? argb(0.98F, 1.0F, 0.22F, 0.18F) : argb(0.55F, 0.45F, 0.10F, 0.10F);

        // 1) Main armored fuselage belly + tapered chin sensor nose (+4.0 forward to -2.6 aft)
        profileQuad(b, cx, cy, cz, fx, fz, -2.6F * s, -0.9F * s, 3.4F * s, -0.8F * s, 4.4F * s, 0.15F * s, -2.2F * s, 0.95F * s, hullDark);
        // 2) Raised tandem cockpit canopy with glass sheen
        profileQuad(b, cx, cy, cz, fx, fz, 0.4F * s, 0.85F * s, 3.6F * s, 0.10F * s, 2.5F * s, 1.15F * s, 0.7F * s, 1.45F * s, glass);
        // 3) Engine nacelle spine & rotor mast housing
        profileQuad(b, cx, cy, cz, fx, fz, -2.1F * s, 0.85F * s, 0.9F * s, 0.85F * s, 0.6F * s, 1.85F * s, -1.6F * s, 1.80F * s, hullMid);
        // 4) Narrow tapered tail boom extending aft (-2.2 to -8.0)
        profileQuad(b, cx, cy, cz, fx, fz, -8.0F * s, 0.35F * s, -2.2F * s, -0.35F * s, -2.2F * s, 0.95F * s, -8.0F * s, 1.05F * s, hullDark);
        // 5) Swept vertical tail fin
        profileQuad(b, cx, cy, cz, fx, fz, -8.2F * s, 0.75F * s, -6.5F * s, 0.75F * s, -7.4F * s, 3.25F * s, -9.0F * s, 3.05F * s, hullMid);
        // 6) Spinning tail rotor blur disc
        float trSpin = 0.75F + 0.35F * Math.abs(Mth.sin(time * 2.4F));
        profileQuad(b, cx, cy, cz, fx, fz, (-8.3F - trSpin) * s, (2.2F - trSpin) * s, (-8.3F + trSpin) * s, (2.2F - trSpin) * s,
                (-8.3F + trSpin) * s, (2.2F + trSpin) * s, (-8.3F - trSpin) * s, (2.2F + trSpin) * s, rotorBlur);
        // 7) Stub weapon wing & rocket pod mid-fuselage
        profileQuad(b, cx, cy, cz, fx, fz, -1.1F * s, -1.35F * s, 1.6F * s, -1.35F * s, 1.3F * s, -0.45F * s, -0.8F * s, -0.45F * s, hullMid);
        // 8) Rotor shaft mast
        profileQuad(b, cx, cy, cz, fx, fz, -0.45F * s, 1.80F * s, 0.25F * s, 1.80F * s, 0.20F * s, 2.70F * s, -0.40F * s, 2.70F * s, hullDark);
        // 9) Sweeping main rotor blur disc (wide thin silhouette) + animated dual blade sweep
        float bladeReach = (4.8F + 3.0F * Math.abs(Mth.cos(time * 1.9F))) * s;
        profileQuad(b, cx, cy, cz, fx, fz, -7.8F * s, 2.55F * s, 7.6F * s, 2.55F * s, 7.4F * s, 2.95F * s, -7.6F * s, 2.95F * s, rotorBlur);
        profileQuad(b, cx, cy, cz, fx, fz, -bladeReach, 2.66F * s, bladeReach, 2.66F * s, bladeReach * 0.96F, 2.86F * s, -bladeReach * 0.96F, 2.86F * s, bladeCol);
        // 10) Blinking red anti-collision strobe atop vertical fin
        profileQuad(b, cx, cy, cz, fx, fz, -8.55F * s, 3.05F * s, -7.85F * s, 3.05F * s, -7.85F * s, 3.70F * s, -8.55F * s, 3.70F * s, strobe);
        return 11;
    }

    private static void profileQuad(BufferBuilder b, float cx, float cy, float cz, float fx, float fz,
                                    float u0, float v0, float u1, float v1, float u2, float v2, float u3, float v3, int argb) {
        b.addVertex(cx + fx * u0, cy + v0, cz + fz * u0).setColor(argb);
        b.addVertex(cx + fx * u1, cy + v1, cz + fz * u1).setColor(argb);
        b.addVertex(cx + fx * u2, cy + v2, cz + fz * u2).setColor(argb);
        b.addVertex(cx + fx * u3, cy + v3, cz + fz * u3).setColor(argb);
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
