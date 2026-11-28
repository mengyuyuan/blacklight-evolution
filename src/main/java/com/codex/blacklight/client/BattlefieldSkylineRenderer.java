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

    /** Number of geometric quads composing each high-altitude supersonic strike jet silhouette (fuselage, canopy, swept wings, twin stabilizers, afterburner). */
    public static int strikeJetQuadCount() { return 7; }

    /** Smooth near-approach alpha fade over [32..52]m preventing abrupt 40m skyline plume pop-out during high-to-low dives. */
    public static float approachFade(double dist) {
        if (dist <= 32.0) return 0.0F;
        if (dist >= 52.0) return 1.0F;
        return (float) ((dist - 32.0) / 20.0);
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
                if (spot.kind() == TheaterSkylinePayload.HOTSPOT_HUB_STATE) continue;
                double distSq = dists[i];
                boolean isFortressSiege = spot.kind() == TheaterSkylinePayload.HOTSPOT_FORTRESS_SIEGE;
                if ((!isFortressSiege && distSq < 32.0 * 32.0) || distSq > 1650.0 * 1650.0) continue;
                float approach = approachFade(Math.sqrt(distSq));
                float intensity = Math.clamp(spot.intensity() / 100.0F, 0.2F, 1.0F);

                if (drawSmoke && (spot.kind() == TheaterSkylinePayload.HOTSPOT_BATTLE_SMOKE
                        || spot.kind() == TheaterSkylinePayload.HOTSPOT_RED_SPORE)) {
                    boolean red = spot.kind() == TheaterSkylinePayload.HOTSPOT_RED_SPORE;
                    // Base fire-lit / crimson bio-spore crater glow anchoring the plume to the burning street
                    var pBase = projectIntoWorldDepth(spot.x(), spot.y() + 6.0, spot.z(), cam.x, cam.y, cam.z, worldDepthFar);
                    float glowW = (10.5F + 2.5F * Mth.sin(time * 0.17F + i)) * intensity * pBase.scale();
                    float glowH = 6.5F * intensity * pBase.scale();
                    if (clearsNearPlane(pBase.rx(), pBase.ry(), pBase.rz(), look.x, look.y, look.z, glowH)) {
                        int baseCol = red ? argb(0.42F * intensity * approach, 0.85F, 0.14F, 0.22F)
                                : argb(0.40F * intensity * approach, 1.0F, 0.42F, 0.12F);
                        diamond(buf, pBase.rx(), pBase.ry(), pBase.rz(), rightX, rightZ, glowW, glowH, baseCol);
                        emitted++;
                    }
                    // Organic tapered multi-puff billowing column (diamond puffs + soft offset lobes, never blocky rectangles)
                    for (int p = 0; p < 7; p++) {
                        float cycle = ((time * 0.0075F) + p * (1.0F / 7.0F) + i * 0.13F) % 1.0F;
                        double py = spot.y() + 4.0 + cycle * 102.0;
                        double windX = cycle * cycle * 26.0 + Mth.sin(time * 0.022F + p * 1.4F + i) * (3.5 + cycle * 4.5);
                        double windZ = cycle * 12.0 + Mth.cos(time * 0.019F + p + i) * 3.0;
                        var pt = projectIntoWorldDepth(spot.x() + windX, py, spot.z() + windZ, cam.x, cam.y, cam.z, worldDepthFar);
                        float puffW = (6.5F + cycle * 16.5F) * intensity * pt.scale();
                        float puffH = (4.8F + cycle * 11.0F) * intensity * pt.scale();
                        if (!clearsNearPlane(pt.rx(), pt.ry(), pt.rz(), look.x, look.y, look.z, puffH * 1.3F)) continue;
                        float fade = Mth.sin(cycle * Mth.PI) * (1.0F - cycle * 0.35F) * approach;
                        float coreAlpha = fade * (0.26F + 0.16F * intensity);
                        float haloAlpha = coreAlpha * 0.52F;
                        float soot = 0.10F + cycle * 0.14F;
                        int coreCol = red
                                ? argb(coreAlpha, 0.62F - cycle * 0.18F, 0.09F, 0.14F)
                                : argb(coreAlpha, soot + (1.0F - cycle) * 0.08F, soot, soot + 0.02F);
                        int haloCol = red
                                ? argb(haloAlpha, 0.45F, 0.08F, 0.12F)
                                : argb(haloAlpha, soot + 0.08F, soot + 0.08F, soot + 0.10F);
                        // Outer soft billowing diamond + shifted twin side lobes for natural silhouette breakup
                        diamond(buf, pt.rx(), pt.ry(), pt.rz(), rightX, rightZ, puffW * 1.25F, puffH * 1.15F, haloCol);
                        diamond(buf, pt.rx() + rightX * puffW * 0.36F, pt.ry() + puffH * 0.22F, pt.rz() + rightZ * puffW * 0.36F,
                                rightX, rightZ, puffW * 0.78F, puffH * 0.72F, coreCol);
                        diamond(buf, pt.rx() - rightX * puffW * 0.32F, pt.ry() - puffH * 0.15F, pt.rz() - rightZ * puffW * 0.32F,
                                rightX, rightZ, puffW * 0.72F, puffH * 0.68F, coreCol);
                        emitted += 3;
                    }
                    // Parachute illumination flare drifting slowly over high-intensity battle zones!
                    if (drawTracers && !red && intensity >= 0.72F) {
                        float fCycle = ((time * 0.0045F) + i * 0.41F) % 1.0F;
                        double fy = spot.y() + 112.0 - fCycle * 52.0;
                        double fx = spot.x() - 18.0 + Mth.sin(time * 0.015F + i) * 6.0;
                        double fz = spot.z() + 12.0;
                        var pf = projectIntoWorldDepth(fx, fy, fz, cam.x, cam.y, cam.z, worldDepthFar);
                        float haloR = (6.8F + 1.4F * Mth.sin(time * 0.35F + i)) * pf.scale();
                        if (clearsNearPlane(pf.rx(), pf.ry(), pf.rz(), look.x, look.y, look.z, haloR + 3.0F * pf.scale())) {
                            float fFade = Math.min(1.0F, Math.min(fCycle * 8.0F, (1.0F - fCycle) * 6.0F)) * approach;
                            // Soft warm illumination halo + bright incandescent white-amber flare core + tiny canopy above
                            diamond(buf, pf.rx(), pf.ry(), pf.rz(), rightX, rightZ, haloR, haloR, argb(0.28F * fFade, 1.0F, 0.88F, 0.56F));
                            diamond(buf, pf.rx(), pf.ry(), pf.rz(), rightX, rightZ, haloR * 0.28F, haloR * 0.28F, argb(0.96F * fFade, 1.0F, 0.98F, 0.88F));
                            billboard(buf, pf.rx(), pf.ry() + 2.8F * pf.scale(), pf.rz(), rightX, rightZ,
                                    1.6F * pf.scale(), 0.7F * pf.scale(), argb(0.75F * fFade, 0.82F, 0.84F, 0.86F));
                            emitted += 3;
                        }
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
                            int tracerCol = sIdx == 0 ? argb(0.94F * approach, 1.0F, 0.66F, 0.24F) : argb(0.88F * approach, 1.0F, 0.44F, 0.18F);
                            ribbon(buf, p0.rx(), p0.ry(), p0.rz(), p1.rx(), p1.ry(), p1.rz(),
                                    1.6F * p0.scale(), 1.6F * p1.scale(), tracerCol);
                            emitted++;
                        }

                        // Dual-layer fireball impact flash near arrival (outer orange bloom + bright white-gold core)
                        if (cycle > 0.88F) {
                            float flash = (1.0F - (cycle - 0.88F) / 0.12F) * approach;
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
                        emitted += emitGunshipSilhouette(buf, ph.rx(), ph.ry(), ph.rz(), fx, fz, gunshipScale, time + i * 13.0F, approach);
                    }
                    double sweepX = spot.x() + Mth.sin(time * 0.03F + i) * 24.0;
                    double sweepZ = spot.z() + Mth.cos(time * 0.025F + i) * 24.0;
                    double worldScale = 0.90 + 0.30 * intensity;
                    var ptTop = projectIntoWorldDepth(hx + fx * 3.2 * worldScale, hy - 0.9 * worldScale, hz + fz * 3.2 * worldScale,
                            cam.x, cam.y, cam.z, worldDepthFar);
                    var ptBot = projectIntoWorldDepth(sweepX, spot.y() - 6.0, sweepZ, cam.x, cam.y, cam.z, worldDepthFar);
                    if (clearsNearPlane(ptTop.rx(), ptTop.ry(), ptTop.rz(), look.x, look.y, look.z, 0.6F)
                            && clearsNearPlane(ptBot.rx(), ptBot.ry(), ptBot.rz(), look.x, look.y, look.z, 0.6F)) {
                        int beamCol = argb(0.24F * approach, 0.96F, 0.96F, 0.85F);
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
                                    0.8F * ptGun.scale(), 0.8F * ptHit.scale(), argb(0.92F * approach, 1.0F, 0.34F, 0.20F));
                            emitted++;
                        }
                    }

                    // High-altitude supersonic fighter jet strike pass (+120m fixed world-space flight corridor above low-altitude gunships!)
                    if (intensity >= 0.78F) {
                        float jCycle = ((time * 0.011F) + i * 0.53F) % 1.0F;
                        if (jCycle < 0.72F) {
                            float u = jCycle / 0.72F;
                            // Fixed world-space track heading derived from hotspot index (camera panning never swings the jet's flight track!)
                            float trackAngle = (i * 1.15F) + 0.35F;
                            float trackX = Mth.cos(trackAngle), trackZ = Mth.sin(trackAngle);
                            float jetFaceSign = (trackX * rightX + trackZ * rightZ) >= 0.0F ? 1.0F : -1.0F;
                            float jfx = rightX * jetFaceSign, jfz = rightZ * jetFaceSign;
                            double span = (u - 0.5) * 320.0;
                            double jx = spot.x() + trackX * span;
                            double jz = spot.z() + trackZ * span;
                            double jy = spot.y() + 118.0 + Math.abs(u - 0.5) * 16.0;
                            var pj = projectIntoWorldDepth(jx, jy, jz, cam.x, cam.y, cam.z, worldDepthFar);
                            float jScale = 1.05F * pj.scale();
                            if (clearsNearPlane(pj.rx(), pj.ry(), pj.rz(), look.x, look.y, look.z, 3.2F * jScale)) {
                                emitted += emitStrikeJetSilhouette(buf, pj.rx(), pj.ry(), pj.rz(), jfx, jfz, jScale, approach);
                                // Twin crisp white condensation contrails trailing 44m aft along the fixed world track
                                float wingPerpX = -trackZ, wingPerpZ = trackX;
                                for (float wingSign : new float[]{-1.0F, 1.0F}) {
                                    double tipX = jx - trackX * 4.5 + wingPerpX * wingSign * 2.2;
                                    double tipZ = jz - trackZ * 4.5 + wingPerpZ * wingSign * 2.2;
                                    double tailX = jx - trackX * 46.0 + wingPerpX * wingSign * 2.8;
                                    double tailZ = jz - trackZ * 46.0 + wingPerpZ * wingSign * 2.8;
                                    var pTip = projectIntoWorldDepth(tipX, jy - 0.2, tipZ, cam.x, cam.y, cam.z, worldDepthFar);
                                    var pTail = projectIntoWorldDepth(tailX, jy + 1.1, tailZ, cam.x, cam.y, cam.z, worldDepthFar);
                                    if (clearsNearPlane(pTip.rx(), pTip.ry(), pTip.rz(), look.x, look.y, look.z, 1.0F * pTip.scale())
                                            && clearsNearPlane(pTail.rx(), pTail.ry(), pTail.rz(), look.x, look.y, look.z, 1.8F * pTail.scale())) {
                                        ribbon(buf, pTip.rx(), pTip.ry(), pTip.rz(),
                                                pTail.rx(), pTail.ry(), pTail.rz(),
                                                0.36F * pTip.scale(), 1.15F * pTail.scale(), argb(0.30F * approach, 0.94F, 0.96F, 1.0F));
                                        emitted++;
                                    }
                                }
                                // Mid-pass precision air-to-ground missile dive streak!
                                if (u > 0.38F && u < 0.54F) {
                                    float mFrac = (u - 0.38F) / 0.16F;
                                    double mx0 = Mth.lerp(Math.max(0.0F, mFrac - 0.25F), jx, spot.x());
                                    double my0 = Mth.lerp(Math.max(0.0F, mFrac - 0.25F), jy - 1.5, spot.y() + 4.0);
                                    double mz0 = Mth.lerp(Math.max(0.0F, mFrac - 0.25F), jz, spot.z());
                                    double mx1 = Mth.lerp(mFrac, jx, spot.x());
                                    double my1 = Mth.lerp(mFrac, jy - 1.5, spot.y() + 4.0);
                                    double mz1 = Mth.lerp(mFrac, jz, spot.z());
                                    var pm0 = projectIntoWorldDepth(mx0, my0, mz0, cam.x, cam.y, cam.z, worldDepthFar);
                                    var pm1 = projectIntoWorldDepth(mx1, my1, mz1, cam.x, cam.y, cam.z, worldDepthFar);
                                    if (clearsNearPlane(pm0.rx(), pm0.ry(), pm0.rz(), look.x, look.y, look.z, 1.0F * pm0.scale())
                                            && clearsNearPlane(pm1.rx(), pm1.ry(), pm1.rz(), look.x, look.y, look.z, 1.0F * pm1.scale())) {
                                        ribbon(buf, pm0.rx(), pm0.ry(), pm0.rz(), pm1.rx(), pm1.ry(), pm1.rz(),
                                                0.9F * pm0.scale(), 0.9F * pm1.scale(), argb(0.95F * approach, 1.0F, 0.82F, 0.38F));
                                        emitted++;
                                    }
                                }
                            }
                        }
                    }
                }

                if (drawTracers && spot.kind() == TheaterSkylinePayload.HOTSPOT_FORTRESS_SIEGE) {
                    emitted += emitFortressMegaSiegeFirepower(buf, spot, cam.x, cam.y, cam.z,
                            look.x, look.y, look.z, rightX, rightZ, worldDepthFar, time, intensity);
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

    /**
     * Resident Evil 5-scale Fortress Mega-Siege firepower spectacle:
     * 1) 4 sweeping searchlight cones from the Fortress towers across the surging horde,
     * 2) Crisscrossing heavy MG fan tracer nets from all 4 wall bastions into the climbing body pyramids,
     * 3) 3 slow-drifting high-altitude parachute illumination flares lighting the kill-zone,
     * 4) 4 synchronized artillery impact fireballs matching MegaSiegeSimulation's blast craters,
     * 5) Low-pass strike jet carving a 180m blazing napalm fire wall across the zombie sea.
     */
    private static int emitFortressMegaSiegeFirepower(BufferBuilder buf, TheaterSkylinePayload.Hotspot spot,
                                                      double camX, double camY, double camZ,
                                                      float lookX, float lookY, float lookZ,
                                                      float rightX, float rightZ, float worldDepthFar,
                                                      float time, float intensity) {
        int emitted = 0;
        int wallX = spot.x();
        int wallZ = spot.z();

        // 1) Four towering Fortress Searchlight Cones sweeping across the zombie tsunami
        int[] towerOffsets = {-44, -12, 12, 44};
        for (int t = 0; t < towerOffsets.length; t++) {
            double tx = wallX + towerOffsets[t];
            double ty = 83.5;
            double tz = wallZ + 7.0;
            double sweepX = tx + Mth.sin(time * 0.022F + t * 1.57F) * 58.0;
            double sweepZ = (wallZ - 95.0) + Mth.cos(time * 0.017F + t * 1.1F) * 62.0;
            var pTop = projectIntoWorldDepth(tx, ty, tz, camX, camY, camZ, worldDepthFar);
            var pBot = projectIntoWorldDepth(sweepX, 64.0, sweepZ, camX, camY, camZ, worldDepthFar);
            if (clearsNearPlane(pTop.rx(), pTop.ry(), pTop.rz(), lookX, lookY, lookZ, 1.0F)
                    && clearsNearPlane(pBot.rx(), pBot.ry(), pBot.rz(), lookX, lookY, lookZ, 2.0F)) {
                cone(buf, pTop.rx(), pTop.ry(), pTop.rz(), pBot.rx(), pBot.ry(), pBot.rz(),
                        rightX, rightZ, 1.2F, 16.5F, argb(0.26F * intensity, 0.94F, 0.96F, 1.0F));
                emitted++;
            }
        }

        // 2) Four Heavy MG Concrete Bastions firing rapid crisscrossing golden-orange tracer fans!
        int[] mgOffsets = {-40, -14, 14, 40};
        for (int b = 0; b < mgOffsets.length; b++) {
            double mx = wallX + mgOffsets[b];
            double my = 71.5;
            double mz = wallZ - 8.5;
            for (int ray = 0; ray < 3; ray++) {
                float burst = ((time * 0.34F) + b * 0.27F + ray * 0.33F) % 1.0F;
                double fanAngle = Mth.sin(time * 0.08F + b * 1.3F + ray * 2.1F) * 0.58;
                double reach = 42.0 + ray * 34.0;
                double ex = mx + Math.sin(fanAngle) * reach;
                double ez = mz - Math.cos(fanAngle) * reach;
                double ey = 64.5 + (ray == 0 ? 3.5 : 0.6);
                float t0 = Math.max(0.0F, burst - 0.24F);
                float t1 = Math.min(1.0F, burst);
                double x0 = Mth.lerp(t0, mx, ex), y0 = Mth.lerp(t0, my, ey), z0 = Mth.lerp(t0, mz, ez);
                double x1 = Mth.lerp(t1, mx, ex), y1 = Mth.lerp(t1, my, ey), z1 = Mth.lerp(t1, mz, ez);
                var p0 = projectIntoWorldDepth(x0, y0, z0, camX, camY, camZ, worldDepthFar);
                var p1 = projectIntoWorldDepth(x1, y1, z1, camX, camY, camZ, worldDepthFar);
                if (clearsNearPlane(p0.rx(), p0.ry(), p0.rz(), lookX, lookY, lookZ, 0.8F)
                        && clearsNearPlane(p1.rx(), p1.ry(), p1.rz(), lookX, lookY, lookZ, 0.8F)) {
                    int tracerCol = ray == 0 ? argb(0.95F, 1.0F, 0.80F, 0.30F) : argb(0.90F, 1.0F, 0.48F, 0.16F);
                    ribbon(buf, p0.rx(), p0.ry(), p0.rz(), p1.rx(), p1.ry(), p1.rz(), 0.42F, 0.38F, tracerCol);
                    emitted++;
                }
            }
            // Muzzle flash strobe on active bastion gunport
            if (((int) (time * 1.4F + b * 3) & 3) == 0) {
                var pm = projectIntoWorldDepth(mx, my, mz - 0.8, camX, camY, camZ, worldDepthFar);
                if (clearsNearPlane(pm.rx(), pm.ry(), pm.rz(), lookX, lookY, lookZ, 2.0F)) {
                    diamond(buf, pm.rx(), pm.ry(), pm.rz(), rightX, rightZ, 2.2F, 1.8F, argb(0.92F, 1.0F, 0.88F, 0.48F));
                    emitted++;
                }
            }
        }

        // 3) Three Slow-Drifting Parachute Illumination Flares suspended over the kill-zone
        for (int f = 0; f < 3; f++) {
            float cycle = ((time * 0.0042F) + f * 0.333F) % 1.0F;
            double fx = wallX + (f - 1) * 68.0 + Mth.sin(time * 0.015F + f) * 7.0;
            double fy = 128.0 - cycle * 44.0;
            double fz = (wallZ - 85.0) - f * 32.0;
            var pf = projectIntoWorldDepth(fx, fy, fz, camX, camY, camZ, worldDepthFar);
            if (clearsNearPlane(pf.rx(), pf.ry(), pf.rz(), lookX, lookY, lookZ, 12.0F)) {
                float fade = Math.min(1.0F, Math.min(cycle * 8.0F, (1.0F - cycle) * 6.0F));
                diamond(buf, pf.rx(), pf.ry(), pf.rz(), rightX, rightZ, 11.0F, 11.0F, argb(0.30F * fade, 1.0F, 0.90F, 0.62F));
                diamond(buf, pf.rx(), pf.ry(), pf.rz(), rightX, rightZ, 2.8F, 2.8F, argb(0.98F * fade, 1.0F, 0.99F, 0.90F));
                billboard(buf, pf.rx(), pf.ry() + 3.4F, pf.rz(), rightX, rightZ, 2.0F, 0.9F, argb(0.80F * fade, 0.86F, 0.88F, 0.90F));
                emitted += 3;
            }
        }

        // 4) Four Synchronized Artillery Barrage Blast Fireballs carving craters into MegaSiegeSimulation
        for (int c = 0; c < MegaSiegeSimulation.CRATERS.length; c++) {
            float shock = MegaSiegeSimulation.craterShockFactor(c, time);
            if (shock <= 0.05F) continue;
            double cx = MegaSiegeSimulation.CRATERS[c][0];
            double cz = MegaSiegeSimulation.CRATERS[c][1];
            double cy = 66.0 + (1.0F - shock) * 14.0;
            var pc = projectIntoWorldDepth(cx, cy, cz, camX, camY, camZ, worldDepthFar);
            float rad = (8.0F + 16.0F * (1.0F - shock)) * intensity;
            if (clearsNearPlane(pc.rx(), pc.ry(), pc.rz(), lookX, lookY, lookZ, rad)) {
                diamond(buf, pc.rx(), pc.ry(), pc.rz(), rightX, rightZ, rad, rad * 0.92F,
                        argb(0.75F * shock, 1.0F, 0.42F, 0.10F));
                diamond(buf, pc.rx(), pc.ry(), pc.rz(), rightX, rightZ, rad * 0.48F, rad * 0.48F,
                        argb(0.95F * shock, 1.0F, 0.92F, 0.62F));
                emitted += 2;
            }
        }

        // 5) Low-Pass Supersonic Strike Jet carving a 180m Blazing Napalm Fire Wall across z = wallZ - 106!
        float jCycle = (time * 0.009F) % 1.0F;
        double napalmZ = wallZ - 106.0;
        if (jCycle < 0.78F) {
            float u = jCycle / 0.78F;
            double jx = (wallX + 180.0) - u * 360.0;
            double jy = 94.0 + Math.abs(u - 0.5) * 18.0;
            var pj = projectIntoWorldDepth(jx, jy, napalmZ, camX, camY, camZ, worldDepthFar);
            if (clearsNearPlane(pj.rx(), pj.ry(), pj.rz(), lookX, lookY, lookZ, 4.0F)) {
                float faceSign = (-rightX) >= 0.0F ? 1.0F : -1.0F;
                emitted += emitStrikeJetSilhouette(buf, pj.rx(), pj.ry(), pj.rz(), rightX * faceSign, rightZ * faceSign, 1.25F, 1.0F);
            }
            // Blazing napalm carpet wall trailing behind the jet across the advancing horde!
            int fireCols = 14;
            for (int fc = 0; fc < fireCols; fc++) {
                float fPos = fc / (float) (fireCols - 1);
                if (u < 0.16F + fPos * 0.52F) continue;
                float age = Math.clamp((u - (0.16F + fPos * 0.52F)) * 2.2F, 0.0F, 1.0F);
                float burn = Mth.sin(age * Mth.PI);
                if (burn <= 0.04F) continue;
                double fx = (wallX + 96.0) - fPos * 192.0;
                double fy = 65.0 + burn * 9.5;
                var pf = projectIntoWorldDepth(fx, fy, napalmZ + Mth.sin(fc * 1.7F) * 5.0, camX, camY, camZ, worldDepthFar);
                float fh = (6.0F + 8.5F * burn) * intensity;
                if (clearsNearPlane(pf.rx(), pf.ry(), pf.rz(), lookX, lookY, lookZ, fh)) {
                    diamond(buf, pf.rx(), pf.ry(), pf.rz(), rightX, rightZ, 9.5F, fh,
                            argb(0.72F * burn, 1.0F, 0.36F, 0.08F));
                    diamond(buf, pf.rx(), pf.ry() - fh * 0.2F, pf.rz(), rightX, rightZ, 4.8F, fh * 0.52F,
                            argb(0.92F * burn, 1.0F, 0.82F, 0.34F));
                    emitted += 2;
                }
            }
        }
        return emitted;
    }

    /** Emit a recognizable 11-quad military attack gunship silhouette (fuselage, canopy, engine spine, tail boom, fin, tail rotor, stub wing, mast, spinning main rotor + blades, nav strobe). */
    private static int emitGunshipSilhouette(BufferBuilder b, float cx, float cy, float cz,
                                             float fx, float fz, float s, float time, float alphaScale) {
        int hullDark = argb(0.96F * alphaScale, 0.09F, 0.11F, 0.13F);
        int hullMid = argb(0.95F * alphaScale, 0.16F, 0.19F, 0.22F);
        int glass = argb(0.92F * alphaScale, 0.42F, 0.62F, 0.72F);
        int rotorBlur = argb(0.42F * alphaScale, 0.22F, 0.25F, 0.28F);
        int bladeCol = argb(0.88F * alphaScale, 0.12F, 0.14F, 0.16F);
        int strobe = ((int) (time * 0.45F) % 6) < 2 ? argb(0.98F * alphaScale, 1.0F, 0.22F, 0.18F) : argb(0.55F * alphaScale, 0.45F, 0.10F, 0.10F);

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

    /** Emit a sleek 7-quad high-altitude swept-wing supersonic strike jet silhouette with blazing afterburner. */
    private static int emitStrikeJetSilhouette(BufferBuilder b, float cx, float cy, float cz,
                                               float fx, float fz, float s, float alphaScale) {
        int airframeDark = argb(0.96F * alphaScale, 0.14F, 0.16F, 0.20F);
        int airframeLight = argb(0.95F * alphaScale, 0.24F, 0.28F, 0.34F);
        int canopy = argb(0.94F * alphaScale, 0.56F, 0.78F, 0.92F);
        int burnerOuter = argb(0.86F * alphaScale, 1.0F, 0.48F, 0.16F);
        int burnerCore = argb(0.98F * alphaScale, 1.0F, 0.92F, 0.70F);

        // 1) Pointed needle nose & forward fuselage
        profileQuad(b, cx, cy, cz, fx, fz, 1.5F * s, -0.45F * s, 6.8F * s, -0.08F * s, 6.8F * s, 0.16F * s, 1.5F * s, 0.55F * s, airframeDark);
        // 2) Main central fuselage body
        profileQuad(b, cx, cy, cz, fx, fz, -5.2F * s, -0.58F * s, 1.8F * s, -0.48F * s, 1.8F * s, 0.62F * s, -5.0F * s, 0.66F * s, airframeLight);
        // 3) Bubble fighter cockpit canopy
        profileQuad(b, cx, cy, cz, fx, fz, 1.0F * s, 0.50F * s, 3.8F * s, 0.25F * s, 2.8F * s, 1.08F * s, 1.3F * s, 1.10F * s, canopy);
        // 4) Swept delta wing silhouette (angled slight bank so wings read unmistakably from below)
        profileQuad(b, cx, cy, cz, fx, fz, -3.6F * s, -1.55F * s, 1.2F * s, -0.42F * s, 0.6F * s, 0.05F * s, -4.0F * s, -0.45F * s, airframeDark);
        // 5) Canted twin vertical tail fin
        profileQuad(b, cx, cy, cz, fx, fz, -5.2F * s, 0.55F * s, -3.1F * s, 0.55F * s, -4.3F * s, 2.35F * s, -5.8F * s, 2.15F * s, airframeDark);
        // 6) Outer orange afterburner exhaust cone
        profileQuad(b, cx, cy, cz, fx, fz, -8.4F * s, -0.10F * s, -5.1F * s, -0.44F * s, -5.1F * s, 0.44F * s, -8.4F * s, 0.10F * s, burnerOuter);
        // 7) Bright white-gold afterburner core
        profileQuad(b, cx, cy, cz, fx, fz, -6.9F * s, -0.05F * s, -5.1F * s, -0.22F * s, -5.1F * s, 0.22F * s, -6.9F * s, 0.05F * s, burnerCore);
        return 7;
    }

    private static void diamond(BufferBuilder b, float cx, float cy, float cz,
                                float rx, float rz, float hw, float hh, int argb) {
        b.addVertex(cx, cy - hh, cz).setColor(argb);
        b.addVertex(cx + rx * hw, cy, cz + rz * hw).setColor(argb);
        b.addVertex(cx, cy + hh, cz).setColor(argb);
        b.addVertex(cx - rx * hw, cy, cz - rz * hw).setColor(argb);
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
