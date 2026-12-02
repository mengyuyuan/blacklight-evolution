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
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.resources.ResourceLocation;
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
 * R11 AAA Volumetric Battlefield Spectacle Renderer (zero flat diamonds, zero alpha-discard pop, Iris/Sodium safe):
 * - Pass 1 (DefaultVertexFormat.BLOCK + GameRenderer::getRendertypeBeaconBeamShader + 512x512 4x4 bilinear atlas):
 *   Uses beacon_beam shader (no <0.1 alpha discard!) with fog range saved/pushed to Float.MAX_VALUE so soft
 *   searchlight beams, fading smoke/spore puffs, 4-frame explosions, ground shockwave rings, Gaussian flares,
 *   and irregular napalm walls blend silky-smooth all the way to alpha = 0 without mid-air cutoffs.
 * - Pass 2 (POSITION_COLOR): Crisp 11-quad attack gunship & 7-quad supersonic strike jet silhouettes + camera-facing contrails.
 *
 * Preserves the exact event projection matrix with hardware GL_DEPTH_CLAMP + GL_LEQUAL and unmodified
 * camera-relative world coordinates, sorted back-to-front, with both vertical AND horizontal XZ near-plane guards.
 */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class BattlefieldSkylineRenderer {
    public record ProjectedPoint(float rx, float ry, float rz, float scale) {}

    public static final ResourceLocation VFX_ATLAS =
            ResourceLocation.fromNamespaceAndPath("blacklight", "textures/effect/battlefield_vfx_atlas.png");

    private record C130Flyover(String dimId, double sx, double sy, double sz,
                               double ex, double ey, double ez,
                               long startTick, int durationTicks, boolean blackwatch) {}

    private static final java.util.List<C130Flyover> ACTIVE_C130 = new java.util.ArrayList<>();

    public static void acceptC130Flyover(com.codex.blacklight.network.C130FlyoverPayload p) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || p == null || p.durationTicks() <= 0) return;
        if (ACTIVE_C130.size() >= 6) ACTIVE_C130.removeFirst();
        ACTIVE_C130.add(new C130Flyover(
                mc.level.dimension().location().toString(),
                p.startX(), p.startY(), p.startZ(),
                p.endX(), p.endY(), p.endZ(),
                mc.level.getGameTime(),
                Math.max(10, p.durationTicks()),
                p.blackwatch()));
    }

    @SubscribeEvent
    public static void onLogout(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) {
        ACTIVE_C130.clear();
    }

    private BattlefieldSkylineRenderer() {}

    /** Pure headless-testable UV bounds [u0, v0, u1, v1] for a cell in the 4x4 battlefield_vfx_atlas.png (padded to avoid bilinear bleed). */
    public static float[] vfxCellUv(int col, int row) {
        int c = Math.clamp(col, 0, 3);
        int r = Math.clamp(row, 0, 3);
        float eps = 0.004F;
        return new float[]{
                c * 0.25F + eps,
                r * 0.25F + eps,
                (c + 1) * 0.25F - eps,
                (r + 1) * 0.25F - eps
        };
    }

    /** Maps normalized explosion progression [0..1] to the 4 animated volumetric explosion frames (0..3). */
    public static int explosionFrame(float age01) {
        return Math.clamp((int) Math.floor(Math.clamp(age01, 0.0F, 0.999F) * 4.0F), 0, 3);
    }

    /** Extract the exact far clip distance from a standard right-handed OpenGL perspective projection matrix. */
    public static float extractProjectionFar(Matrix4f proj, float fallbackFar) {
        if (proj == null) return fallbackFar;
        float denom = proj.m22() + 1.0F;
        if (Math.abs(denom) < 1e-7F) return fallbackFar;
        float far = proj.m32() / denom;
        return Float.isFinite(far) && far > 16.0F ? far : fallbackFar;
    }

    /** Exact unmodified camera-relative world projection (paired with hardware GL_DEPTH_CLAMP + GL_LEQUAL). */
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

    /** Number of geometric quads composing each distant patrol gunship silhouette. */
    public static int gunshipQuadCount() { return 11; }

    /** Number of geometric quads composing each high-altitude supersonic strike jet silhouette. */
    public static int strikeJetQuadCount() { return 7; }

    /** Smooth near-approach alpha fade over [32..52]m preventing abrupt 40m skyline plume pop-out. */
    public static float approachFade(double dist) {
        if (dist <= 32.0) return 0.0F;
        if (dist >= 52.0) return 1.0F;
        return (float) ((dist - 32.0) / 20.0);
    }

    /** Vertical billboard near-plane safety guard under GL_DEPTH_CLAMP. */
    public static boolean clearsNearPlane(float rx, float ry, float rz,
                                          float lookX, float lookY, float lookZ,
                                          float halfVerticalExtent) {
        float viewZ = rx * lookX + ry * lookY + rz * lookZ;
        return viewZ > Math.abs(lookY) * Math.max(0.0F, halfVerticalExtent) + 1.5F;
    }

    /** Horizontal XZ ground-quad near-plane safety guard under GL_DEPTH_CLAMP (prevents near corners clamping to NDC Z=-1). */
    public static boolean clearsNearPlaneGround(float rx, float ry, float rz,
                                                float lookX, float lookY, float lookZ,
                                                float halfW, float halfD) {
        float viewZ = rx * lookX + ry * lookY + rz * lookZ;
        return viewZ > Math.abs(lookX) * Math.max(0.0F, halfW) + Math.abs(lookZ) * Math.max(0.0F, halfD) + 1.5F;
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != ShaderPackCompat.effectStage()) return;
        if (ShaderPackCompat.isShadowPass()) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;

        long gameTick = mc.level.getGameTime();
        String curDim = mc.level.dimension().location().toString();
        ACTIVE_C130.removeIf(f -> !curDim.equals(f.dimId) || gameTick > f.startTick + f.durationTicks + 4L || gameTick < f.startTick - 20L);
        boolean hasC130 = !ACTIVE_C130.isEmpty();

        boolean drawSmoke = BattlefieldVisualConfig.smokeSporeActive();
        boolean drawTracers = BattlefieldVisualConfig.tracersAndLightsActive();
        var skyline = CityMassingData.skyline();
        boolean hasSkyline = skyline != null && !skyline.hotspots().isEmpty() && (drawSmoke || drawTracers);
        if (!hasSkyline && !hasC130) return;

        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        float time = (gameTick % 24000L) + partial;
        var cam = event.getCamera().getPosition();
        var look = event.getCamera().getLookVector();
        float yaw = event.getCamera().getYRot() * Mth.DEG_TO_RAD;
        float rightX = Mth.cos(yaw), rightZ = Mth.sin(yaw);
        float fallbackFar = Math.max(64.0F, mc.options.getEffectiveRenderDistance() * 64.0F);
        float worldDepthFar = extractProjectionFar(event.getProjectionMatrix(), fallbackFar);

        var spots = hasSkyline ? skyline.hotspots() : java.util.List.<TheaterSkylinePayload.Hotspot>of();
        int[] order = new int[spots.size()];
        double[] dists = new double[spots.size()];
        for (int i = 0; i < spots.size(); i++) {
            order[i] = i;
            var sp = spots.get(i);
            double dx = sp.x() - cam.x, dz = sp.z() - cam.z;
            dists[i] = dx * dx + dz * dz;
        }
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
        int prevTex0 = RenderSystem.getShaderTexture(0);
        float[] prevShaderColor = RenderSystem.getShaderColor().clone();
        float prevFogStart = RenderSystem.getShaderFogStart();
        float prevFogEnd = RenderSystem.getShaderFogEnd();

        try {
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            GL11.glEnable(GL32.GL_DEPTH_CLAMP);
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            // Distinct finite far bounds prevent GLSL smoothstep(start, end, d) / 0-div NaN explosions under Iris shaderpacks!
            RenderSystem.setShaderFogStart(1_000_000.0F);
            RenderSystem.setShaderFogEnd(2_000_000.0F);

            // =========================================================================
            // PASS 1: Volumetric Soft-Edged Textured VFX Atlas (beacon_beam shader = zero <0.1 alpha discard!)
            // =========================================================================
            RenderSystem.setShader(GameRenderer::getRendertypeBeaconBeamShader);
            RenderSystem.setShaderTexture(0, VFX_ATLAS);
            var texBuf = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
            int texEmitted = 0;

            for (int idx : order) {
                var spot = spots.get(idx);
                if (spot.kind() == TheaterSkylinePayload.HOTSPOT_HUB_STATE) continue;
                double distSq = dists[idx];
                boolean isFortressSiege = spot.kind() == TheaterSkylinePayload.HOTSPOT_FORTRESS_SIEGE;
                if ((!isFortressSiege && distSq < 32.0 * 32.0) || distSq > 1650.0 * 1650.0) continue;
                float approach = approachFade(Math.sqrt(distSq));
                float intensity = Math.clamp(spot.intensity() / 100.0F, 0.2F, 1.0F);

                // 1) Volumetric FBM Battle Smoke Plumes & Red-Zone Spore Clouds + Parachute Flares
                if (drawSmoke && (spot.kind() == TheaterSkylinePayload.HOTSPOT_BATTLE_SMOKE
                        || spot.kind() == TheaterSkylinePayload.HOTSPOT_RED_SPORE)) {
                    boolean red = spot.kind() == TheaterSkylinePayload.HOTSPOT_RED_SPORE;
                    var pBase = projectIntoWorldDepth(spot.x(), spot.y() + 4.0, spot.z(), cam.x, cam.y, cam.z, worldDepthFar);
                    float glowW = (11.5F + 2.4F * Mth.sin(time * 0.16F + idx)) * intensity;
                    if (clearsNearPlane(pBase.rx(), pBase.ry(), pBase.rz(), look.x, look.y, look.z, glowW * 0.6F)) {
                        int baseCol = red ? argb(0.55F * intensity * approach, 0.90F, 0.22F, 0.28F)
                                : argb(0.58F * intensity * approach, 1.0F, 0.62F, 0.30F);
                        atlasBillboard(texBuf, pBase.rx(), pBase.ry(), pBase.rz(), rightX, rightZ, glowW, glowW * 0.72F, 3, 3, false, baseCol);
                        texEmitted++;
                    }
                    for (int p = 0; p < 7; p++) {
                        float cycle = ((time * 0.0072F) + p * (1.0F / 7.0F) + idx * 0.13F) % 1.0F;
                        double py = spot.y() + 5.0 + cycle * 106.0;
                        double windX = cycle * cycle * 28.0 + Mth.sin(time * 0.021F + p * 1.4F + idx) * (3.5 + cycle * 4.5);
                        double windZ = cycle * 13.0 + Mth.cos(time * 0.018F + p + idx) * 3.0;
                        var pt = projectIntoWorldDepth(spot.x() + windX, py, spot.z() + windZ, cam.x, cam.y, cam.z, worldDepthFar);
                        float puffR = (8.0F + cycle * 19.0F) * intensity;
                        if (!clearsNearPlane(pt.rx(), pt.ry(), pt.rz(), look.x, look.y, look.z, puffR)) continue;
                        float fade = Mth.sin(cycle * Mth.PI) * (1.0F - cycle * 0.28F) * approach;
                        float alpha = fade * (0.48F + 0.22F * intensity);
                        int cellCol = red ? 3 : ((p + idx) & 1);
                        int col = red
                                ? argb(alpha, 0.95F - cycle * 0.25F, 0.55F, 0.62F)
                                : argb(alpha, 0.32F + (1.0F - cycle) * 0.22F, 0.30F + (1.0F - cycle) * 0.10F, 0.32F);
                        atlasBillboard(texBuf, pt.rx(), pt.ry(), pt.rz(), rightX, rightZ, puffR, puffR * 0.88F, cellCol, 2, ((p ^ idx) & 1) == 1, col);
                        texEmitted++;
                    }
                    if (drawTracers && !red && intensity >= 0.72F) {
                        float fCycle = ((time * 0.0045F) + idx * 0.41F) % 1.0F;
                        double fy = spot.y() + 114.0 - fCycle * 52.0;
                        double fx = spot.x() - 18.0 + Mth.sin(time * 0.015F + idx) * 6.0;
                        double fz = spot.z() + 12.0;
                        var pf = projectIntoWorldDepth(fx, fy, fz, cam.x, cam.y, cam.z, worldDepthFar);
                        float flareR = 9.5F + 1.4F * Mth.sin(time * 0.35F + idx);
                        if (clearsNearPlane(pf.rx(), pf.ry(), pf.rz(), look.x, look.y, look.z, flareR)) {
                            float fFade = Math.min(1.0F, Math.min(fCycle * 8.0F, (1.0F - fCycle) * 6.0F)) * approach;
                            atlasBillboard(texBuf, pf.rx(), pf.ry(), pf.rz(), rightX, rightZ, flareR, flareR,
                                    2, 2, false, argb(0.95F * fFade, 1.0F, 0.96F, 0.84F));
                            texEmitted++;
                        }
                    }
                }

                // 2) Cross-City Artillery Comet Arcs + Volumetric 4-Frame Impact Fireballs & Shockwave Rings
                if (drawTracers && spot.kind() == TheaterSkylinePayload.HOTSPOT_ARTILLERY && spot.originX() != 0) {
                    int salvos = intensity > 0.55F ? 2 : 1;
                    double sx = spot.originX(), sy = 88.0, sz = spot.originZ();
                    double ex = spot.x(), ey = spot.y(), ez = spot.z();
                    double arcBase = 95.0 + Math.sqrt(Math.max(1.0, (ex - sx) * (ex - sx) + (ez - sz) * (ez - sz))) * 0.14;
                    for (int sIdx = 0; sIdx < salvos; sIdx++) {
                        float cycle = ((time * 0.016F) + idx * 0.37F + sIdx * 0.48F) % 1.0F;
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
                        if (clearsNearPlane(p0.rx(), p0.ry(), p0.rz(), look.x, look.y, look.z, 2.2F)
                                && clearsNearPlane(p1.rx(), p1.ry(), p1.rz(), look.x, look.y, look.z, 2.2F)) {
                            int tracerCol = sIdx == 0 ? argb(0.96F * approach, 1.0F, 0.85F, 0.55F)
                                    : argb(0.92F * approach, 1.0F, 0.65F, 0.38F);
                            atlasRibbon(texBuf, p0.rx(), p0.ry(), p0.rz(), p1.rx(), p1.ry(), p1.rz(), 2.2F, 2.2F, 0, 3, tracerCol);
                            texEmitted++;
                        }

                        if (cycle > 0.82F) {
                            float age01 = Math.clamp((cycle - 0.82F) / 0.18F, 0.0F, 1.0F);
                            float fade = (1.0F - age01 * 0.72F) * approach;
                            int frame = explosionFrame(age01);
                            var pe = projectIntoWorldDepth(ex + xOff, ey + 5.0 + age01 * 10.0, ez + zOff, cam.x, cam.y, cam.z, worldDepthFar);
                            float rad = (10.0F + 14.0F * age01) * intensity;
                            if (clearsNearPlane(pe.rx(), pe.ry(), pe.rz(), look.x, look.y, look.z, rad)) {
                                atlasBillboard(texBuf, pe.rx(), pe.ry(), pe.rz(), rightX, rightZ, rad, rad,
                                        frame, 0, (idx & 1) == 1, argb(0.95F * fade, 1.0F, 1.0F, 1.0F));
                                texEmitted++;
                            }
                            if (age01 < 0.65F) {
                                var pg = projectIntoWorldDepth(ex + xOff, ey + 0.8, ez + zOff, cam.x, cam.y, cam.z, worldDepthFar);
                                float ringR = (8.0F + 22.0F * age01) * intensity;
                                if (clearsNearPlaneGround(pg.rx(), pg.ry(), pg.rz(), look.x, look.y, look.z, ringR, ringR)) {
                                    atlasGroundQuad(texBuf, pg.rx(), pg.ry(), pg.rz(), ringR, ringR,
                                            2, 1, argb(0.70F * (1.0F - age01 / 0.65F) * approach, 1.0F, 0.88F, 0.72F));
                                    texEmitted++;
                                }
                            }
                        }
                    }
                }

                // 3) Patrol Gunship Volumetric Searchlight Beam + Comet Gun Burst + Missile Streak
                if (drawTracers && spot.kind() == TheaterSkylinePayload.HOTSPOT_HELI_PATROL) {
                    float ang = time * 0.014F + idx * 1.9F;
                    double hx = spot.x() + Mth.cos(ang) * 44.0;
                    double hz = spot.z() + Mth.sin(ang) * 44.0;
                    double hy = spot.y() + 56.0 + Mth.sin(time * 0.05F + idx) * 4.0;
                    float tanX = -Mth.sin(ang), tanZ = Mth.cos(ang);
                    float facingSign = (tanX * rightX + tanZ * rightZ) >= 0.0F ? 1.0F : -1.0F;
                    float fx = rightX * facingSign, fz = rightZ * facingSign;
                    double sweepX = spot.x() + Mth.sin(time * 0.03F + idx) * 24.0;
                    double sweepZ = spot.z() + Mth.cos(time * 0.025F + idx) * 24.0;
                    double worldScale = 0.90 + 0.30 * intensity;
                    var ptTop = projectIntoWorldDepth(hx + fx * 3.2 * worldScale, hy - 0.9 * worldScale, hz + fz * 3.2 * worldScale,
                            cam.x, cam.y, cam.z, worldDepthFar);
                    var ptBot = projectIntoWorldDepth(sweepX, spot.y() - 6.0, sweepZ, cam.x, cam.y, cam.z, worldDepthFar);
                    if (clearsNearPlane(ptTop.rx(), ptTop.ry(), ptTop.rz(), look.x, look.y, look.z, 0.6F)
                            && clearsNearPlane(ptBot.rx(), ptBot.ry(), ptBot.rz(), look.x, look.y, look.z, 0.6F)) {
                        atlasCone(texBuf, ptTop.rx(), ptTop.ry(), ptTop.rz(), ptBot.rx(), ptBot.ry(), ptBot.rz(),
                                rightX, rightZ, 1.4F, 13.5F, 2, 3, argb(0.42F * approach, 0.96F, 0.98F, 0.90F));
                        texEmitted++;
                    }
                    if (((int) (time + idx * 17) % 52) < 14) {
                        var ptGun = projectIntoWorldDepth(hx + fx * 2.8 * worldScale, hy - 1.1 * worldScale, hz + fz * 2.8 * worldScale,
                                cam.x, cam.y, cam.z, worldDepthFar);
                        var ptHit = projectIntoWorldDepth(sweepX, spot.y(), sweepZ, cam.x, cam.y, cam.z, worldDepthFar);
                        if (clearsNearPlane(ptGun.rx(), ptGun.ry(), ptGun.rz(), look.x, look.y, look.z, 1.2F)
                                && clearsNearPlane(ptHit.rx(), ptHit.ry(), ptHit.rz(), look.x, look.y, look.z, 1.2F)) {
                            atlasRibbon(texBuf, ptGun.rx(), ptGun.ry(), ptGun.rz(), ptHit.rx(), ptHit.ry(), ptHit.rz(),
                                    1.2F, 1.2F, 0, 3, argb(0.95F * approach, 1.0F, 0.52F, 0.28F));
                            texEmitted++;
                        }
                    }
                    if (intensity >= 0.78F) {
                        float jCycle = ((time * 0.011F) + idx * 0.53F) % 1.0F;
                        if (jCycle < 0.72F) {
                            float u = jCycle / 0.72F;
                            if (u > 0.38F && u < 0.54F) {
                                float trackAngle = (idx * 1.15F) + 0.35F;
                                float trackX = Mth.cos(trackAngle), trackZ = Mth.sin(trackAngle);
                                double span = (u - 0.5) * 320.0;
                                double jx = spot.x() + trackX * span;
                                double jz = spot.z() + trackZ * span;
                                double jy = spot.y() + 118.0 + Math.abs(u - 0.5) * 16.0;
                                float mFrac = (u - 0.38F) / 0.16F;
                                double mx0 = Mth.lerp(Math.max(0.0F, mFrac - 0.25F), jx, spot.x());
                                double my0 = Mth.lerp(Math.max(0.0F, mFrac - 0.25F), jy - 1.5, spot.y() + 4.0);
                                double mz0 = Mth.lerp(Math.max(0.0F, mFrac - 0.25F), jz, spot.z());
                                double mx1 = Mth.lerp(mFrac, jx, spot.x());
                                double my1 = Mth.lerp(mFrac, jy - 1.5, spot.y() + 4.0);
                                double mz1 = Mth.lerp(mFrac, jz, spot.z());
                                var pm0 = projectIntoWorldDepth(mx0, my0, mz0, cam.x, cam.y, cam.z, worldDepthFar);
                                var pm1 = projectIntoWorldDepth(mx1, my1, mz1, cam.x, cam.y, cam.z, worldDepthFar);
                                if (clearsNearPlane(pm0.rx(), pm0.ry(), pm0.rz(), look.x, look.y, look.z, 1.4F)
                                        && clearsNearPlane(pm1.rx(), pm1.ry(), pm1.rz(), look.x, look.y, look.z, 1.4F)) {
                                    atlasRibbon(texBuf, pm0.rx(), pm0.ry(), pm0.rz(), pm1.rx(), pm1.ry(), pm1.rz(),
                                            1.4F, 1.4F, 0, 3, argb(0.98F * approach, 1.0F, 0.90F, 0.58F));
                                    texEmitted++;
                                }
                            }
                        }
                    }
                }

                // 4) Fortress Mega-Siege Volumetric Firepower
                if (drawTracers && spot.kind() == TheaterSkylinePayload.HOTSPOT_FORTRESS_SIEGE) {
                    texEmitted += emitFortressVolumetricFirepower(texBuf, spot, cam.x, cam.y, cam.z,
                            look.x, look.y, look.z, rightX, rightZ, worldDepthFar, time, intensity);
                }
            }

            if (texEmitted > 0) {
                var built = texBuf.build();
                if (built != null) BufferUploader.drawWithShader(built);
            } else {
                var empty = texBuf.build();
                if (empty != null) empty.close();
            }

            // =========================================================================
            // PASS 2: Crisp Geometric Aircraft Silhouettes, Camera-Facing Contrails & 3D C-130 Paratroop Flyovers
            // =========================================================================
            if ((hasSkyline && drawTracers) || hasC130) {
                RenderSystem.setShader(GameRenderer::getPositionColorShader);
                var geoBuf = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
                int geoEmitted = 0;

                // Live 3D C-130 Hercules low-altitude transport flyovers (true 3D fuselage + 24m high wings + 4 props + T-tail!)
                for (var fly : ACTIVE_C130) {
                    double frac = Mth.clamp(((gameTick - fly.startTick) + partial) / (double) fly.durationTicks, 0.0, 1.0);
                    double px = Mth.lerp(frac, fly.sx, fly.ex);
                    double py = Mth.lerp(frac, fly.sy, fly.ey);
                    double pz = Mth.lerp(frac, fly.sz, fly.ez);
                    double hdx = fly.ex - fly.sx, hdz = fly.ez - fly.sz;
                    double hlen = Math.max(1.0, Math.hypot(hdx, hdz));
                    float fx = (float) (hdx / hlen), fz = (float) (hdz / hlen);
                    var pc = projectIntoWorldDepth(px, py, pz, cam.x, cam.y, cam.z, worldDepthFar);
                    float c130ViewZ = pc.rx() * look.x + pc.ry() * look.y + pc.rz() * look.z;
                    if (c130ViewZ > 15.0F) {
                        float alpha = (float) Math.min(1.0, Math.min(frac * 8.0, (1.0 - frac) * 8.0));
                        geoEmitted += emitC130Hercules3D(geoBuf, pc.rx(), pc.ry(), pc.rz(), fx, fz, time, alpha, fly.blackwatch);
                        float wx = -fz, wz = fx;
                        float cScale = com.codex.blacklight.military.vehicle.VehicleDisplayScale.C130_TRANSPORT;
                        for (float side : new float[]{-1.0F, 1.0F}) {
                            var pTip = projectIntoWorldDepth(px - fx * 1.5 * cScale + wx * side * 12.2 * cScale, py + 1.1 * cScale, pz - fz * 1.5 * cScale + wz * side * 12.2 * cScale,
                                    cam.x, cam.y, cam.z, worldDepthFar);
                            var pTail = projectIntoWorldDepth(px - fx * 42.0 + wx * side * 13.0 * cScale, py + 1.8, pz - fz * 42.0 + wz * side * 13.0 * cScale,
                                    cam.x, cam.y, cam.z, worldDepthFar);
                            if (clearsNearPlane(pTip.rx(), pTip.ry(), pTip.rz(), look.x, look.y, look.z, 1.2F)
                                    && clearsNearPlane(pTail.rx(), pTail.ry(), pTail.rz(), look.x, look.y, look.z, 1.6F)) {
                                ribbon(geoBuf, pTip.rx(), pTip.ry(), pTip.rz(), pTail.rx(), pTail.ry(), pTail.rz(),
                                        0.38F, 1.25F, argb(0.42F * alpha, 0.94F, 0.96F, 1.0F));
                                geoEmitted++;
                            }
                        }
                    }
                }

                if (hasSkyline && drawTracers) {
                for (int idx : order) {
                    var spot = spots.get(idx);
                    if (spot.kind() == TheaterSkylinePayload.HOTSPOT_HUB_STATE) continue;
                    double distSq = dists[idx];
                    boolean isFortressSiege = spot.kind() == TheaterSkylinePayload.HOTSPOT_FORTRESS_SIEGE;
                    if ((!isFortressSiege && distSq < 32.0 * 32.0) || distSq > 1650.0 * 1650.0) continue;
                    float approach = approachFade(Math.sqrt(distSq));
                    float intensity = Math.clamp(spot.intensity() / 100.0F, 0.2F, 1.0F);

                    if (spot.kind() == TheaterSkylinePayload.HOTSPOT_HELI_PATROL) {
                        float ang = time * 0.014F + idx * 1.9F;
                        double hx = spot.x() + Mth.cos(ang) * 44.0;
                        double hz = spot.z() + Mth.sin(ang) * 44.0;
                        double hy = spot.y() + 56.0 + Mth.sin(time * 0.05F + idx) * 4.0;
                        float tanX = -Mth.sin(ang), tanZ = Mth.cos(ang);
                        float facingSign = (tanX * rightX + tanZ * rightZ) >= 0.0F ? 1.0F : -1.0F;
                        var ph = projectIntoWorldDepth(hx, hy, hz, cam.x, cam.y, cam.z, worldDepthFar);
                        float gunshipScale = 1.30F + 0.38F * intensity;
                        if (clearsNearPlane(ph.rx(), ph.ry(), ph.rz(), look.x, look.y, look.z, 4.0F * gunshipScale)) {
                            geoEmitted += emitGunshipSilhouette(geoBuf, ph.rx(), ph.ry(), ph.rz(),
                                    rightX * facingSign, rightZ * facingSign, gunshipScale, time + idx * 13.0F, approach);
                        }
                        if (intensity >= 0.78F) {
                            float jCycle = ((time * 0.011F) + idx * 0.53F) % 1.0F;
                            if (jCycle < 0.72F) {
                                float u = jCycle / 0.72F;
                                float trackAngle = (idx * 1.15F) + 0.35F;
                                float trackX = Mth.cos(trackAngle), trackZ = Mth.sin(trackAngle);
                                float jetFaceSign = (trackX * rightX + trackZ * rightZ) >= 0.0F ? 1.0F : -1.0F;
                                double span = (u - 0.5) * 320.0;
                                double jx = spot.x() + trackX * span;
                                double jz = spot.z() + trackZ * span;
                                double jy = spot.y() + 118.0 + Math.abs(u - 0.5) * 16.0;
                                var pj = projectIntoWorldDepth(jx, jy, jz, cam.x, cam.y, cam.z, worldDepthFar);
                                if (clearsNearPlane(pj.rx(), pj.ry(), pj.rz(), look.x, look.y, look.z, 3.5F)) {
                                    geoEmitted += emitStrikeJetSilhouette(geoBuf, pj.rx(), pj.ry(), pj.rz(),
                                            rightX * jetFaceSign, rightZ * jetFaceSign, 1.40F, approach);
                                    float wingPerpX = -trackZ, wingPerpZ = trackX;
                                    for (float wingSign : new float[]{-1.0F, 1.0F}) {
                                        var pTip = projectIntoWorldDepth(jx - trackX * 4.5 + wingPerpX * wingSign * 2.2, jy - 0.2,
                                                jz - trackZ * 4.5 + wingPerpZ * wingSign * 2.2, cam.x, cam.y, cam.z, worldDepthFar);
                                        var pTail = projectIntoWorldDepth(jx - trackX * 46.0 + wingPerpX * wingSign * 2.8, jy + 1.1,
                                                jz - trackZ * 46.0 + wingPerpZ * wingSign * 2.8, cam.x, cam.y, cam.z, worldDepthFar);
                                        if (clearsNearPlane(pTip.rx(), pTip.ry(), pTip.rz(), look.x, look.y, look.z, 1.2F)
                                                && clearsNearPlane(pTail.rx(), pTail.ry(), pTail.rz(), look.x, look.y, look.z, 1.8F)) {
                                            ribbon(geoBuf, pTip.rx(), pTip.ry(), pTip.rz(), pTail.rx(), pTail.ry(), pTail.rz(),
                                                    0.36F, 1.15F, argb(0.30F * approach, 0.94F, 0.96F, 1.0F));
                                            geoEmitted++;
                                        }
                                    }
                                }
                            }
                        }
                    } else if (spot.kind() == TheaterSkylinePayload.HOTSPOT_FORTRESS_SIEGE) {
                        float jCycle = (time * 0.009F) % 1.0F;
                        if (jCycle < 0.78F) {
                            float u = jCycle / 0.78F;
                            double jx = (spot.x() + 180.0) - u * 360.0;
                            double jy = 94.0 + Math.abs(u - 0.5) * 18.0;
                            double napalmZ = spot.z() - 106.0;
                            var pj = projectIntoWorldDepth(jx, jy, napalmZ, cam.x, cam.y, cam.z, worldDepthFar);
                            if (clearsNearPlane(pj.rx(), pj.ry(), pj.rz(), look.x, look.y, look.z, 4.0F)) {
                                float faceSign = (-rightX) >= 0.0F ? 1.0F : -1.0F;
                                geoEmitted += emitStrikeJetSilhouette(geoBuf, pj.rx(), pj.ry(), pj.rz(),
                                        rightX * faceSign, rightZ * faceSign, 1.25F, 1.0F);
                            }
                        }
                    }
                }
                }

                if (geoEmitted > 0) {
                    var built = geoBuf.build();
                    if (built != null) BufferUploader.drawWithShader(built);
                } else {
                    var empty = geoBuf.build();
                    if (empty != null) empty.close();
                }
            }
        } finally {
            RenderSystem.setShaderFogStart(prevFogStart);
            RenderSystem.setShaderFogEnd(prevFogEnd);
            if (wasDepthClamp) GL11.glEnable(GL32.GL_DEPTH_CLAMP); else GL11.glDisable(GL32.GL_DEPTH_CLAMP);
            RenderSystem.depthFunc(prevDepthFunc);
            RenderSystem.depthMask(wasDepthMask);
            if (wasCull) RenderSystem.enableCull(); else RenderSystem.disableCull();
            RenderSystem.blendFuncSeparate(prevBlendSrcRgb, prevBlendDstRgb, prevBlendSrcAlpha, prevBlendDstAlpha);
            if (wasDepth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            if (wasBlend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
            if (prevShader != null) RenderSystem.setShader(() -> prevShader);
            RenderSystem.setShaderTexture(0, prevTex0);
            RenderSystem.setShaderColor(prevShaderColor[0], prevShaderColor[1], prevShaderColor[2], prevShaderColor[3]);
        }
    }

    private static int emitFortressVolumetricFirepower(BufferBuilder buf, TheaterSkylinePayload.Hotspot spot,
                                                       double camX, double camY, double camZ,
                                                       float lookX, float lookY, float lookZ,
                                                       float rightX, float rightZ, float worldDepthFar,
                                                       float time, float intensity) {
        int emitted = 0;
        int wallX = spot.x();
        int wallZ = spot.z();

        // 1) Four Volumetric Fortress Searchlight Cones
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
                atlasCone(buf, pTop.rx(), pTop.ry(), pTop.rz(), pBot.rx(), pBot.ry(), pBot.rz(),
                        rightX, rightZ, 1.6F, 18.0F, 2, 3, argb(0.45F * intensity, 0.94F, 0.97F, 1.0F));
                emitted++;
            }
        }

        // 2) Four Heavy MG Bastions firing camera-facing tapered glowing comet tracer fans + starburst muzzle flashes!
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
                float t0 = Math.max(0.0F, burst - 0.22F);
                float t1 = Math.min(1.0F, burst);
                double x0 = Mth.lerp(t0, mx, ex), y0 = Mth.lerp(t0, my, ey), z0 = Mth.lerp(t0, mz, ez);
                double x1 = Mth.lerp(t1, mx, ex), y1 = Mth.lerp(t1, my, ey), z1 = Mth.lerp(t1, mz, ez);
                var p0 = projectIntoWorldDepth(x0, y0, z0, camX, camY, camZ, worldDepthFar);
                var p1 = projectIntoWorldDepth(x1, y1, z1, camX, camY, camZ, worldDepthFar);
                if (clearsNearPlane(p0.rx(), p0.ry(), p0.rz(), lookX, lookY, lookZ, 0.9F)
                        && clearsNearPlane(p1.rx(), p1.ry(), p1.rz(), lookX, lookY, lookZ, 0.9F)) {
                    int tracerCol = ray == 0 ? argb(0.98F, 1.0F, 0.92F, 0.56F) : argb(0.92F, 1.0F, 0.64F, 0.34F);
                    atlasRibbon(buf, p0.rx(), p0.ry(), p0.rz(), p1.rx(), p1.ry(), p1.rz(), 0.72F, 0.65F, 0, 3, tracerCol);
                    emitted++;
                }
            }
            if (((int) (time * 1.4F + b * 3) & 3) == 0) {
                var pm = projectIntoWorldDepth(mx, my, mz - 0.8, camX, camY, camZ, worldDepthFar);
                if (clearsNearPlane(pm.rx(), pm.ry(), pm.rz(), lookX, lookY, lookZ, 2.5F)) {
                    atlasBillboard(buf, pm.rx(), pm.ry(), pm.rz(), rightX, rightZ, 2.8F, 2.8F,
                            1, 3, (b & 1) == 1, argb(0.96F, 1.0F, 0.94F, 0.72F));
                    emitted++;
                }
            }
        }

        // 3) Three Smooth Circular Gaussian Parachute Illumination Flares
        for (int f = 0; f < 3; f++) {
            float cycle = ((time * 0.0042F) + f * 0.333F) % 1.0F;
            double fx = wallX + (f - 1) * 68.0 + Mth.sin(time * 0.015F + f) * 7.0;
            double fy = 126.0 - cycle * 44.0;
            double fz = (wallZ - 85.0) - f * 32.0;
            var pf = projectIntoWorldDepth(fx, fy, fz, camX, camY, camZ, worldDepthFar);
            if (clearsNearPlane(pf.rx(), pf.ry(), pf.rz(), lookX, lookY, lookZ, 13.0F)) {
                float fade = Math.min(1.0F, Math.min(cycle * 8.0F, (1.0F - cycle) * 6.0F));
                float r = 12.0F + 1.5F * Mth.sin(time * 0.28F + f);
                atlasBillboard(buf, pf.rx(), pf.ry(), pf.rz(), rightX, rightZ, r, r,
                        2, 2, false, argb(0.96F * fade, 1.0F, 0.97F, 0.86F));
                emitted++;
            }
        }

        // 4) Four Synchronized Animated 4-Frame Volumetric Artillery Blast Craters + Guarded Ground Shockwave Rings + Sparks!
        for (int c = 0; c < MegaSiegeSimulation.CRATERS.length; c++) {
            float shock = MegaSiegeSimulation.craterShockFactor(c, time);
            if (shock <= 0.04F) continue;
            float age01 = 1.0F - shock;
            int frame = explosionFrame(age01);
            double cx = MegaSiegeSimulation.CRATERS[c][0];
            double cz = MegaSiegeSimulation.CRATERS[c][1];
            double cy = 66.5 + age01 * 14.0;
            var pc = projectIntoWorldDepth(cx, cy, cz, camX, camY, camZ, worldDepthFar);
            float rad = (11.0F + 18.0F * age01) * intensity;
            if (clearsNearPlane(pc.rx(), pc.ry(), pc.rz(), lookX, lookY, lookZ, rad)) {
                float blastAlpha = Math.clamp(shock * 1.25F, 0.0F, 1.0F);
                atlasBillboard(buf, pc.rx(), pc.ry(), pc.rz(), rightX, rightZ, rad, rad * 1.05F,
                        frame, 0, (c & 1) == 1, argb(blastAlpha, 1.0F, 1.0F, 1.0F));
                emitted++;
                if (age01 < 0.55F) {
                    float sparkR = rad * 1.15F;
                    atlasBillboard(buf, pc.rx(), pc.ry() + 2.0F, pc.rz(), rightX, rightZ, sparkR, sparkR,
                            3, 1, (c & 1) == 0, argb(0.90F * (1.0F - age01 / 0.55F), 1.0F, 0.92F, 0.72F));
                    emitted++;
                }
            }
            if (age01 < 0.70F) {
                var pg = projectIntoWorldDepth(cx, 64.4, cz, camX, camY, camZ, worldDepthFar);
                float ringR = (9.0F + 26.0F * age01) * intensity;
                if (clearsNearPlaneGround(pg.rx(), pg.ry(), pg.rz(), lookX, lookY, lookZ, ringR, ringR)) {
                    atlasGroundQuad(buf, pg.rx(), pg.ry(), pg.rz(), ringR, ringR,
                            2, 1, argb(0.75F * (1.0F - age01 / 0.70F), 1.0F, 0.88F, 0.70F));
                    emitted++;
                }
            }
        }

        // 5) Organic Clustered Multi-Pool Napalm Firestorm (East->West synced w/ strike jet!) + Warm Ground Firelight + Black Oil Smoke
        float jCycle = (time * 0.009F) % 1.0F;
        double napalmZ = wallZ - 106.0;
        if (jCycle < 0.85F) {
            float u = jCycle / 0.85F;
            for (int pi = 0; pi < NAPALM_POOL_X.length; pi++) {
                float pStart = 0.08F + pi * 0.11F;
                if (u < pStart) continue;
                float age = Math.clamp((u - pStart) * 1.85F, 0.0F, 1.0F);
                float burn = Mth.sin(age * Mth.PI);
                if (burn <= 0.04F) continue;
                double px = wallX + NAPALM_POOL_X[pi];
                double pz = napalmZ + NAPALM_POOL_Z[pi];
                // Wide glowing ground firelight carpet illuminating surrounding terrain & horde feet
                var pg = projectIntoWorldDepth(px, 64.35, pz, camX, camY, camZ, worldDepthFar);
                if (clearsNearPlaneGround(pg.rx(), pg.ry(), pg.rz(), lookX, lookY, lookZ, 22.0F, 16.0F)) {
                    atlasGroundQuad(buf, pg.rx(), pg.ry(), pg.rz(), 22.0F, 16.0F,
                            3, 3, argb(0.84F * burn, 1.0F, 0.56F, 0.18F));
                    emitted++;
                }
                // Rising thick black oil-smoke plumes per cluster (3 staggered puffs)
                for (int s = 0; s < 3; s++) {
                    double sx = px + Mth.sin(pi * 3.1F + s * 2.3F) * 9.0 + age * 10.0;
                    double sz = pz + Mth.cos(pi * 2.7F + s * 1.9F) * 8.0 + age * 5.0;
                    double sy = 70.0 + s * 7.5 + age * 28.0;
                    var ps = projectIntoWorldDepth(sx, sy, sz, camX, camY, camZ, worldDepthFar);
                    float sr = (9.5F + age * 13.0F + s * 2.4F) * intensity;
                    if (clearsNearPlane(ps.rx(), ps.ry(), ps.rz(), lookX, lookY, lookZ, sr)) {
                        float underGlow = Math.max(0.0F, 1.0F - age * 1.4F - s * 0.25F);
                        atlasBillboard(buf, ps.rx(), ps.ry(), ps.rz(), rightX, rightZ, sr, sr * 0.94F,
                                (pi + s) & 1, 2, ((pi ^ s) & 1) == 0,
                                argb(0.68F * burn, 0.20F + underGlow * 0.42F, 0.16F + underGlow * 0.16F, 0.15F));
                        emitted++;
                    }
                }
                // Irregular clustered flames (5-6 overlapping tongues of wildly varied height 0.55x..1.85x!)
                for (int fc = 0; fc < 6; fc++) {
                    float h1 = Mth.sin((pi * 7 + fc) * 12.9898F + 1.23F);
                    float h2 = Mth.cos((pi * 11 + fc) * 7.1234F + 3.45F);
                    float flicker = 0.78F + 0.30F * Mth.sin(time * 0.44F + pi * 2.1F + fc * 1.7F);
                    double fx = px + h1 * 13.5;
                    double fz = pz + h2 * 10.5;
                    float heightScale = fc == 0 ? 1.65F : (0.60F + Math.abs(h1) * 1.05F);
                    float fh = (4.6F + 7.4F * burn * flicker) * heightScale * intensity;
                    float fw = (5.0F + Math.abs(h2) * 4.8F) * (0.85F + 0.30F * burn);
                    double fy = 64.15 + fh * 0.70;
                    var pf = projectIntoWorldDepth(fx, fy, fz, camX, camY, camZ, worldDepthFar);
                    if (clearsNearPlane(pf.rx(), pf.ry(), pf.rz(), lookX, lookY, lookZ, fh)) {
                        int flameCell = (pi + fc + ((int) (time * 0.28F))) & 1;
                        boolean flip = ((fc ^ (int) (time * 0.16F)) & 1) == 1;
                        atlasBillboard(buf, pf.rx(), pf.ry(), pf.rz(), rightX, rightZ, fw, fh,
                                flameCell, 1, flip, argb(0.95F * burn, 1.0F, 0.92F, 0.82F));
                        emitted++;
                    }
                }
            }
        }
        return emitted;
    }

    private static final double[] NAPALM_POOL_X = {82.0, 46.0, 4.0, -36.0, -78.0};
    private static final double[] NAPALM_POOL_Z = {-9.0, 14.0, -6.0, 9.0, -12.0};

    /** Emit a BLOCK-format vertex (POSITION, COLOR, UV0, UV2=FULL_BRIGHT, NORMAL=UP) for beacon_beam shader. */
    private static void vfxVertex(BufferBuilder b, float x, float y, float z, float u, float v, int argb) {
        b.addVertex(x, y, z)
                .setColor(argb)
                .setUv(u, v)
                .setLight(LightTexture.FULL_BRIGHT)
                .setNormal(0.0F, 1.0F, 0.0F);
    }

    /** Emit a soft-edged textured billboard from our 4x4 battlefield_vfx_atlas.png. */
    private static void atlasBillboard(BufferBuilder b, float cx, float cy, float cz,
                                       float rx, float rz, float hw, float hh,
                                       int col, int row, boolean flipX, int argb) {
        float[] uv = vfxCellUv(col, row);
        float u0 = flipX ? uv[2] : uv[0];
        float u1 = flipX ? uv[0] : uv[2];
        float v0 = uv[1], v1 = uv[3];
        vfxVertex(b, cx - rx * hw, cy - hh, cz - rz * hw, u0, v1, argb);
        vfxVertex(b, cx + rx * hw, cy - hh, cz + rz * hw, u1, v1, argb);
        vfxVertex(b, cx + rx * hw, cy + hh, cz + rz * hw, u1, v0, argb);
        vfxVertex(b, cx - rx * hw, cy + hh, cz - rz * hw, u0, v0, argb);
    }

    /** Emit a horizontal ground-hugging textured shockwave ring or ember carpet quad. */
    private static void atlasGroundQuad(BufferBuilder b, float cx, float cy, float cz,
                                        float hw, float hd, int col, int row, int argb) {
        float[] uv = vfxCellUv(col, row);
        vfxVertex(b, cx - hw, cy, cz - hd, uv[0], uv[1], argb);
        vfxVertex(b, cx + hw, cy, cz - hd, uv[2], uv[1], argb);
        vfxVertex(b, cx + hw, cy, cz + hd, uv[2], uv[3], argb);
        vfxVertex(b, cx - hw, cy, cz + hd, uv[0], uv[3], argb);
    }

    /** Computes a camera-facing unit perpendicular side vector to segment (p0 -> p1) in camera-relative space. */
    private static float[] cameraFacingSide(float x0, float y0, float z0, float x1, float y1, float z1) {
        float dx = x1 - x0, dy = y1 - y0, dz = z1 - z0;
        float mx = (x0 + x1) * 0.5F, my = (y0 + y1) * 0.5F, mz = (z0 + z1) * 0.5F;
        // cross(dir, mid) is perpendicular to BOTH the tracer ray AND the vector to the camera (0,0,0)!
        float sx = dy * mz - dz * my;
        float sy = dz * mx - dx * mz;
        float sz = dx * my - dy * mx;
        float len = Mth.sqrt(sx * sx + sy * sy + sz * sz);
        if (len > 1e-4F) {
            return new float[]{sx / len, sy / len, sz / len};
        }
        // Safe orthogonal fallback if ray points straight at camera
        float ax = Math.abs(dx) < 0.9F ? 1.0F : 0.0F;
        float ay = ax == 0.0F ? 1.0F : 0.0F;
        sx = dy * 0.0F - dz * ay;
        sy = dz * ax - dx * 0.0F;
        sz = dx * ay - dy * ax;
        len = Mth.sqrt(sx * sx + sy * sy + sz * sz);
        return len > 1e-4F ? new float[]{sx / len, sy / len, sz / len} : new float[]{0.0F, 1.0F, 0.0F};
    }

    /** Emit a camera-facing tapered comet-tail textured tracer ribbon visible from ALL aerial and ground angles. */
    private static void atlasRibbon(BufferBuilder b, float x0, float y0, float z0,
                                    float x1, float y1, float z1, float thick0, float thick1,
                                    int col, int row, int argb) {
        float[] uv = vfxCellUv(col, row);
        float[] side = cameraFacingSide(x0, y0, z0, x1, y1, z1);
        float sx = side[0], sy = side[1], sz = side[2];
        vfxVertex(b, x0 - sx * thick0, y0 - sy * thick0, z0 - sz * thick0, uv[0], uv[3], argb);
        vfxVertex(b, x1 - sx * thick1, y1 - sy * thick1, z1 - sz * thick1, uv[2], uv[3], argb);
        vfxVertex(b, x1 + sx * thick1, y1 + sy * thick1, z1 + sz * thick1, uv[2], uv[1], argb);
        vfxVertex(b, x0 + sx * thick0, y0 + sy * thick0, z0 + sz * thick0, uv[0], uv[1], argb);
    }

    /** Emit a soft radial volumetric searchlight cone from top origin to ground sweep footprint. */
    private static void atlasCone(BufferBuilder b, float tx, float ty, float tz,
                                  float bx, float by, float bz, float rx, float rz,
                                  float topHalf, float bottomHalf, int col, int row, int argb) {
        float[] uv = vfxCellUv(col, row);
        vfxVertex(b, bx - rx * bottomHalf, by, bz - rz * bottomHalf, uv[0], uv[3], argb);
        vfxVertex(b, bx + rx * bottomHalf, by, bz + rz * bottomHalf, uv[2], uv[3], argb);
        vfxVertex(b, tx + rx * topHalf, ty, tz + rz * topHalf, uv[2], uv[1], argb);
        vfxVertex(b, tx - rx * topHalf, ty, tz - rz * topHalf, uv[0], uv[1], argb);
    }

    /** Emit a recognizable 11-quad military attack gunship silhouette. */
    private static int emitGunshipSilhouette(BufferBuilder b, float cx, float cy, float cz,
                                             float fx, float fz, float s, float time, float alphaScale) {
        int hullDark = argb(0.96F * alphaScale, 0.09F, 0.11F, 0.13F);
        int hullMid = argb(0.95F * alphaScale, 0.16F, 0.19F, 0.22F);
        int glass = argb(0.92F * alphaScale, 0.42F, 0.62F, 0.72F);
        int rotorBlur = argb(0.42F * alphaScale, 0.22F, 0.25F, 0.28F);
        int bladeCol = argb(0.88F * alphaScale, 0.12F, 0.14F, 0.16F);
        int strobe = ((int) (time * 0.45F) % 6) < 2 ? argb(0.98F * alphaScale, 1.0F, 0.22F, 0.18F) : argb(0.55F * alphaScale, 0.45F, 0.10F, 0.10F);

        profileQuad(b, cx, cy, cz, fx, fz, -2.6F * s, -0.9F * s, 3.4F * s, -0.8F * s, 4.4F * s, 0.15F * s, -2.2F * s, 0.95F * s, hullDark);
        profileQuad(b, cx, cy, cz, fx, fz, 0.4F * s, 0.85F * s, 3.6F * s, 0.10F * s, 2.5F * s, 1.15F * s, 0.7F * s, 1.45F * s, glass);
        profileQuad(b, cx, cy, cz, fx, fz, -2.1F * s, 0.85F * s, 0.9F * s, 0.85F * s, 0.6F * s, 1.85F * s, -1.6F * s, 1.80F * s, hullMid);
        profileQuad(b, cx, cy, cz, fx, fz, -8.0F * s, 0.35F * s, -2.2F * s, -0.35F * s, -2.2F * s, 0.95F * s, -8.0F * s, 1.05F * s, hullDark);
        profileQuad(b, cx, cy, cz, fx, fz, -8.2F * s, 0.75F * s, -6.5F * s, 0.75F * s, -7.4F * s, 3.25F * s, -9.0F * s, 3.05F * s, hullMid);
        float trSpin = 0.75F + 0.35F * Math.abs(Mth.sin(time * 2.4F));
        profileQuad(b, cx, cy, cz, fx, fz, (-8.3F - trSpin) * s, (2.2F - trSpin) * s, (-8.3F + trSpin) * s, (2.2F - trSpin) * s,
                (-8.3F + trSpin) * s, (2.2F + trSpin) * s, (-8.3F - trSpin) * s, (2.2F + trSpin) * s, rotorBlur);
        profileQuad(b, cx, cy, cz, fx, fz, -1.1F * s, -1.35F * s, 1.6F * s, -1.35F * s, 1.3F * s, -0.45F * s, -0.8F * s, -0.45F * s, hullMid);
        profileQuad(b, cx, cy, cz, fx, fz, -0.45F * s, 1.80F * s, 0.25F * s, 1.80F * s, 0.20F * s, 2.70F * s, -0.40F * s, 2.70F * s, hullDark);
        float bladeReach = (4.8F + 3.0F * Math.abs(Mth.cos(time * 1.9F))) * s;
        profileQuad(b, cx, cy, cz, fx, fz, -7.8F * s, 2.55F * s, 7.6F * s, 2.55F * s, 7.4F * s, 2.95F * s, -7.6F * s, 2.95F * s, rotorBlur);
        profileQuad(b, cx, cy, cz, fx, fz, -bladeReach, 2.66F * s, bladeReach, 2.66F * s, bladeReach * 0.96F, 2.86F * s, -bladeReach * 0.96F, 2.86F * s, bladeCol);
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

        profileQuad(b, cx, cy, cz, fx, fz, 1.5F * s, -0.45F * s, 6.8F * s, -0.08F * s, 6.8F * s, 0.16F * s, 1.5F * s, 0.55F * s, airframeDark);
        profileQuad(b, cx, cy, cz, fx, fz, -5.2F * s, -0.58F * s, 1.8F * s, -0.48F * s, 1.8F * s, 0.62F * s, -5.0F * s, 0.66F * s, airframeLight);
        profileQuad(b, cx, cy, cz, fx, fz, 1.0F * s, 0.50F * s, 3.8F * s, 0.25F * s, 2.8F * s, 1.08F * s, 1.3F * s, 1.10F * s, canopy);
        profileQuad(b, cx, cy, cz, fx, fz, -3.6F * s, -1.55F * s, 1.2F * s, -0.42F * s, 0.6F * s, 0.05F * s, -4.0F * s, -0.45F * s, airframeDark);
        profileQuad(b, cx, cy, cz, fx, fz, -5.2F * s, 0.55F * s, -3.1F * s, 0.55F * s, -4.3F * s, 2.35F * s, -5.8F * s, 2.15F * s, airframeDark);
        profileQuad(b, cx, cy, cz, fx, fz, -8.4F * s, -0.10F * s, -5.1F * s, -0.44F * s, -5.1F * s, 0.44F * s, -8.4F * s, 0.10F * s, burnerOuter);
        profileQuad(b, cx, cy, cz, fx, fz, -6.9F * s, -0.05F * s, -5.1F * s, -0.22F * s, -5.1F * s, 0.22F * s, -6.9F * s, 0.05F * s, burnerCore);
        return 7;
    }

    /** Emit a true 3D multi-quad C-130 Hercules military heavy transport (24m wingspan, 4 props, T-tail, wingtip strobes). */
    private static int emitC130Hercules3D(BufferBuilder b, float cx, float cy, float cz,
                                          float fx, float fz, float time, float alphaScale, boolean blackwatch) {
        float wx = -fz, wz = fx;
        int hullTop = blackwatch ? argb(0.97F * alphaScale, 0.16F, 0.17F, 0.20F) : argb(0.97F * alphaScale, 0.44F, 0.48F, 0.50F);
        int hullSide = blackwatch ? argb(0.97F * alphaScale, 0.12F, 0.13F, 0.16F) : argb(0.97F * alphaScale, 0.34F, 0.38F, 0.41F);
        int hullBelly = blackwatch ? argb(0.96F * alphaScale, 0.09F, 0.10F, 0.12F) : argb(0.96F * alphaScale, 0.26F, 0.30F, 0.33F);
        int stripeCol = blackwatch ? argb(0.96F * alphaScale, 0.78F, 0.18F, 0.20F) : argb(0.96F * alphaScale, 0.54F, 0.62F, 0.48F);
        int cockpit = argb(0.95F * alphaScale, 0.16F, 0.30F, 0.40F);
        int propBlur = argb(0.55F * alphaScale, 0.78F, 0.82F, 0.86F);
        boolean blink = ((int) (time * 0.5F) % 4) < 2;
        int portStrobe = blink ? argb(0.98F * alphaScale, 1.0F, 0.22F, 0.18F) : argb(0.45F * alphaScale, 0.5F, 0.1F, 0.1F);
        int stbdStrobe = blink ? argb(0.98F * alphaScale, 0.22F, 1.0F, 0.42F) : argb(0.45F * alphaScale, 0.1F, 0.5F, 0.2F);

        int quads = 0;
        // Fuselage top/bottom + left/right walls (length -10..+9.5, half-width 1.65, height -1.3..+1.5)
        quad3d(b, cx, cy, cz, fx, fz, wx, wz, -9.5F, 1.5F, -1.6F,  9.2F, 1.3F, -1.4F,  9.2F, 1.3F, 1.4F, -9.5F, 1.5F, 1.6F, hullTop); quads++;
        quad3d(b, cx, cy, cz, fx, fz, wx, wz, -9.5F, -1.2F, -1.6F, 9.2F, -1.0F, -1.4F, 9.2F, -1.0F, 1.4F, -9.5F, -1.2F, 1.6F, hullBelly); quads++;
        quad3d(b, cx, cy, cz, fx, fz, wx, wz, -9.5F, -1.2F, -1.6F, 9.5F, -0.7F, -1.4F, 9.2F, 1.3F, -1.4F, -9.5F, 1.5F, -1.6F, hullSide); quads++;
        quad3d(b, cx, cy, cz, fx, fz, wx, wz, -9.5F, -1.2F, 1.6F,  9.5F, -0.7F, 1.4F,  9.2F, 1.3F, 1.4F,  -9.5F, 1.5F, 1.6F, hullSide); quads++;
        // Nose cone & cockpit band
        quad3d(b, cx, cy, cz, fx, fz, wx, wz, 9.0F, -0.6F, -1.2F, 11.4F, -0.2F, -0.5F, 11.4F, 0.4F, 0.5F, 9.0F, 0.9F, 1.2F, hullTop); quads++;
        quad3d(b, cx, cy, cz, fx, fz, wx, wz, 7.6F, 0.55F, -1.42F, 9.7F, 0.35F, -1.15F, 9.7F, 0.35F, 1.15F, 7.6F, 0.55F, 1.42F, cockpit); quads++;
        // Broad high-mounted main wings spanning +/-12.5m with faction invasion stripes
        quad3d(b, cx, cy, cz, fx, fz, wx, wz, -1.8F, 1.35F, -12.5F, 2.2F, 1.42F, -12.5F, 2.6F, 1.55F, 12.5F, -2.0F, 1.45F, 12.5F, hullTop); quads++;
        quad3d(b, cx, cy, cz, fx, fz, wx, wz, -1.6F, 1.10F, -12.5F, 2.0F, 1.18F, -12.5F, 2.4F, 1.25F, 12.5F, -1.8F, 1.20F, 12.5F, hullBelly); quads++;
        quad3d(b, cx, cy, cz, fx, fz, wx, wz, -1.4F, 1.48F, -6.4F, 1.8F, 1.52F, -6.4F, 1.8F, 1.52F, -5.0F, -1.4F, 1.48F, -5.0F, stripeCol); quads++;
        quad3d(b, cx, cy, cz, fx, fz, wx, wz, -1.4F, 1.48F, 5.0F, 1.8F, 1.52F, 5.0F, 1.8F, 1.52F, 6.4F, -1.4F, 1.48F, 6.4F, stripeCol); quads++;
        // Horizontal tailplane & towering vertical fin
        quad3d(b, cx, cy, cz, fx, fz, wx, wz, -10.8F, 1.45F, -4.8F, -7.8F, 1.50F, -4.8F, -7.8F, 1.50F, 4.8F, -10.8F, 1.45F, 4.8F, hullTop); quads++;
        quad3d(b, cx, cy, cz, fx, fz, wx, wz, -10.6F, 1.4F, 0.0F, -6.8F, 1.4F, 0.0F, -8.8F, 6.2F, 0.0F, -11.0F, 5.9F, 0.0F, hullSide); quads++;
        // 4 under-wing turboprop nacelles + spinning propeller discs
        float propR = 1.45F + 0.20F * Mth.sin(time * 2.8F);
        for (float wy : new float[]{-7.5F, -4.1F, 4.1F, 7.5F}) {
            quad3d(b, cx, cy, cz, fx, fz, wx, wz, -0.4F, 0.55F, wy - 0.45F, 3.6F, 0.55F, wy - 0.45F, 3.6F, 1.25F, wy + 0.45F, -0.4F, 1.25F, wy + 0.45F, hullBelly); quads++;
            quad3d(b, cx, cy, cz, fx, fz, wx, wz, 3.7F, 0.9F - propR, wy - propR, 3.7F, 0.9F - propR, wy + propR, 3.7F, 0.9F + propR, wy + propR, 3.7F, 0.9F + propR, wy - propR, propBlur); quads++;
        }
        // Wingtip navigation strobes (red port, green starboard)
        quad3d(b, cx, cy, cz, fx, fz, wx, wz, -0.5F, 1.0F, -12.8F, 0.9F, 1.0F, -12.8F, 0.9F, 1.8F, -12.2F, -0.5F, 1.8F, -12.2F, portStrobe); quads++;
        quad3d(b, cx, cy, cz, fx, fz, wx, wz, -0.5F, 1.0F, 12.2F, 0.9F, 1.0F, 12.2F, 0.9F, 1.8F, 12.8F, -0.5F, 1.8F, 12.8F, stbdStrobe); quads++;
        return quads;
    }

    private static void quad3d(BufferBuilder b, float cx, float cy, float cz,
                               float fx, float fz, float wx, float wz,
                               float f0, float y0, float w0,
                               float f1, float y1, float w1,
                               float f2, float y2, float w2,
                               float f3, float y3, float w3, int argb) {
        float s = com.codex.blacklight.military.vehicle.VehicleDisplayScale.C130_TRANSPORT;
        b.addVertex(cx + (fx * f0 + wx * w0) * s, cy + y0 * s, cz + (fz * f0 + wz * w0) * s).setColor(argb);
        b.addVertex(cx + (fx * f1 + wx * w1) * s, cy + y1 * s, cz + (fz * f1 + wz * w1) * s).setColor(argb);
        b.addVertex(cx + (fx * f2 + wx * w2) * s, cy + y2 * s, cz + (fz * f2 + wz * w2) * s).setColor(argb);
        b.addVertex(cx + (fx * f3 + wx * w3) * s, cy + y3 * s, cz + (fz * f3 + wz * w3) * s).setColor(argb);
    }

    private static void profileQuad(BufferBuilder b, float cx, float cy, float cz, float fx, float fz,
                                    float u0, float v0, float u1, float v1, float u2, float v2, float u3, float v3, int argb) {
        b.addVertex(cx + fx * u0, cy + v0, cz + fz * u0).setColor(argb);
        b.addVertex(cx + fx * u1, cy + v1, cz + fz * u1).setColor(argb);
        b.addVertex(cx + fx * u2, cy + v2, cz + fz * u2).setColor(argb);
        b.addVertex(cx + fx * u3, cy + v3, cz + fz * u3).setColor(argb);
    }

    /** Camera-facing untextured ribbon (for high-altitude jet contrails visible from ground looking up). */
    private static void ribbon(BufferBuilder b, float x0, float y0, float z0,
                               float x1, float y1, float z1, float thick0, float thick1, int argb) {
        float[] side = cameraFacingSide(x0, y0, z0, x1, y1, z1);
        float sx = side[0], sy = side[1], sz = side[2];
        b.addVertex(x0 - sx * thick0, y0 - sy * thick0, z0 - sz * thick0).setColor(argb);
        b.addVertex(x1 - sx * thick1, y1 - sy * thick1, z1 - sz * thick1).setColor(argb);
        b.addVertex(x1 + sx * thick1, y1 + sy * thick1, z1 + sz * thick1).setColor(argb);
        b.addVertex(x0 + sx * thick0, y0 + sy * thick0, z0 + sz * thick0).setColor(argb);
    }

    private static int argb(float a, float r, float g, float b) {
        int ia = Math.clamp(Math.round(a * 255.0F), 0, 255);
        int ir = Math.clamp(Math.round(r * 255.0F), 0, 255);
        int ig = Math.clamp(Math.round(g * 255.0F), 0, 255);
        int ib = Math.clamp(Math.round(b * 255.0F), 0, 255);
        return (ia << 24) | (ir << 16) | (ig << 8) | ib;
    }
}
