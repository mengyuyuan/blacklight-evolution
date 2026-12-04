package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.camera.CosmicOpeningTimeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;

/**
 * Shader-pack-safe 3D Minecraft voxel solar system renderer (Director's Cut):
 * - Colossal Cubic Sun with swirling sunspots, surging voxel magma plumes, meteorite impact splash,
 *   expanding square shockwaves, crater-origin Blacklight tendrils, and 8-ray blood-eclipse rays
 * - Coalescing Blacklight asteroid cluster hurtling out of deep space with trailing tendrils
 * - Interplanetary crimson space lightning, sonic rings, and lunar shatter debris belt
 * - 3D extruded voxel Earth continents with polar aurora curtains, viral storm vortex & plasma re-entry flames
 */
public final class CosmicOpeningRenderer {
    private static final int STAR_COUNT = 260;
    private static final float[][] STARS = buildStarTable();
    private static final float[][] CLOUD_SLABS = buildCloudSlabTable();

    private CosmicOpeningRenderer() {}

    public static void render(GuiGraphics guiGraphics, int fbWidth, int fbHeight,
                              int guiW, int guiH, CosmicOpeningTimeline.Frame frame) {
        if (frame.cosmicAlpha() <= 0.001F
                && frame.cloudWipeAlpha() <= 0.001F
                && frame.reentryFlash() <= 0.001F
                && frame.cutFlash() <= 0.005F
                && frame.sunImpactFlash() <= 0.005F
                && frame.plasmaHeat() <= 0.005F) {
            return;
        }

        guiGraphics.flush();

        Matrix4f oldProj = new Matrix4f(RenderSystem.getProjectionMatrix());
        VertexSorting oldSort = RenderSystem.getVertexSorting();
        PoseStack mv = RenderSystem.getModelViewStack();
        boolean wasDepth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean wasBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean wasCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);

        mv.pushPose();
        try {
            if (frame.cosmicAlpha() > 0.001F) {
                renderCosmicBackdrop(frame.cosmicAlpha(), frame.earthInfection(), frame.sunEclipse());
                renderCosmic3DScene(fbWidth, fbHeight, frame);
            }
            if (frame.cloudWipeAlpha() > 0.005F
                    || frame.reentryFlash() > 0.005F
                    || frame.cutFlash() > 0.005F
                    || frame.sunImpactFlash() > 0.005F
                    || frame.plasmaHeat() > 0.005F) {
                renderScreenOverlays(frame);
            }
        } finally {
            RenderSystem.depthMask(true);
            RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
            mv.popPose();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(oldProj, oldSort);
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            if (wasDepth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            if (wasBlend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
            if (wasCull) RenderSystem.enableCull(); else RenderSystem.disableCull();
        }
    }

    private static void renderCosmicBackdrop(float alpha, float earthInfection, float sunEclipse) {
        mvIdentity();
        RenderSystem.setProjectionMatrix(new Matrix4f().setOrtho(0.0F, 1.0F, 1.0F, 0.0F, -1.0F, 1.0F),
                VertexSorting.ORTHOGRAPHIC_Z);
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        float crimsonBias = Math.max(earthInfection, sunEclipse * 0.45F);
        int topCol = argb(alpha, 0.010F + 0.022F * crimsonBias, 0.007F, 0.028F);
        int botCol = argb(alpha, 0.042F + 0.058F * crimsonBias, 0.011F, 0.042F);

        BufferBuilder mesh = Tesselator.getInstance().getBuilder();
        mesh.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
        Matrix4f id = new Matrix4f();
        emitTri(mesh, id, 0, 0, 0, topCol, 0, 1, 0, botCol, 1, 1, 0, botCol);
        emitTri(mesh, id, 0, 0, 0, topCol, 1, 1, 0, botCol, 1, 0, 0, topCol);
        drawBuilt(mesh);
    }

    private static void renderCosmic3DScene(int fbWidth, int fbHeight, CosmicOpeningTimeline.Frame frame) {
        float aspect = Math.max(0.5F, fbWidth / (float) Math.max(1, fbHeight));
        Matrix4f persp = new Matrix4f().setPerspective(
                (float) Math.toRadians(frame.fov()), aspect, 0.12F, 460.0F);
        RenderSystem.setProjectionMatrix(persp, VertexSorting.DISTANCE_TO_ORIGIN);

        PoseStack mv = RenderSystem.getModelViewStack();
        mv.setIdentity();
        mv.mulPoseMatrix(new Matrix4f().lookAt(
                new Vector3f((float) frame.camPos().x, (float) frame.camPos().y, (float) frame.camPos().z),
                new Vector3f((float) frame.lookAt().x, (float) frame.lookAt().y, (float) frame.lookAt().z),
                new Vector3f((float) frame.camUp().x, (float) frame.camUp().y, (float) frame.camUp().z)));
        RenderSystem.applyModelViewMatrix();

        float alpha = frame.cosmicAlpha();

        // 1. Starfield & deep space dust squares
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        renderStarfield(frame, alpha);

        // 2. Opaque Voxel Celestial Cubes, Sunspots/Magma, Coalescing Meteorite, Lunar Debris, 3D Earth
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        RenderSystem.disableBlend();

        BufferBuilder solid = Tesselator.getInstance().getBuilder();
        solid.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
        emitVoxelSun(solid, frame, alpha);
        emitBlacklightMeteorite(solid, frame, alpha);
        emitCompanionPlanets(solid, frame, alpha);
        emitVoxelMoon(solid, frame, alpha);
        emitLunarDebris(solid, frame, alpha);
        emitVoxelEarth(solid, frame, alpha);
        emitEarthVoxelClouds(solid, frame, alpha);
        emitBridgeEmberCubes(solid, frame, alpha);
        drawBuilt(solid);

        // 3. Textured Square-Section Blacklight Tendrils
        List<CosmicOpeningTimeline.TendrilRibbon> activeRibbons = collectActiveTendrils(frame);
        if (!activeRibbons.isEmpty()) {
            RenderSystem.setShaderTexture(0, ConsumeTendrilSegmentMesh.TEXTURE);
            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            BufferBuilder tendrilMesh = Tesselator.getInstance().getBuilder();
            tendrilMesh.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR);
            int solidCol = argb(alpha, 1.0F, 0.96F, 0.98F);
            for (var r : activeRibbons) {
                emitTexturedTendril(tendrilMesh, r.points(), r.widths(), r.initialSide(), r.primary(), solidCol);
            }
            drawBuilt(tendrilMesh);

            // Blacklight dark aura + pulsing crimson arterial veins + spear tips + space lightning arcs
            RenderSystem.depthMask(false);
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            BufferBuilder auraMesh = Tesselator.getInstance().getBuilder();
            auraMesh.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
            int auraCol = argb(0.50F * alpha, 0.025F, 0.010F, 0.045F);
            for (var r : activeRibbons) {
                if (r.primary()) {
                    emitColoredTendril(auraMesh, r.points(), scaleWidths(r.widths(), 1.38), r.initialSide(), auraCol);
                }
            }
            emitCrimsonArteryStrands(auraMesh, activeRibbons, frame.timeSec(), alpha);
            emitSpaceLightningArcs(auraMesh, frame, alpha);
            drawBuilt(auraMesh);
        }

        // 4. Translucent Atmospheres, Shockwaves, 8-Ray Eclipse, Aurora, Storm Vortex & Cloud Dive
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        renderTranslucentCoronasAndDive(frame, alpha);
    }

    private static void renderStarfield(CosmicOpeningTimeline.Frame frame, float alpha) {
        BufferBuilder mesh = Tesselator.getInstance().getBuilder();
        mesh.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
        Vec3 cam = frame.camPos();
        Vec3 fwd = frame.lookAt().subtract(cam).normalize();
        Vec3 right = fwd.cross(frame.camUp()).normalize();
        Vec3 up = right.cross(fwd).normalize();

        for (int i = 0; i < STAR_COUNT; i++) {
            float[] s = STARS[i];
            Vec3 pos = new Vec3(cam.x * 0.20 + s[0], cam.y * 0.20 + s[1], cam.z * 0.20 + s[2]);
            float twinkle = 0.68F + 0.32F * Mth.sin(frame.timeSec() * (2.0F + s[4]) + i);
            float size = s[3];
            int col = argb(alpha * twinkle * s[5], s[6], s[7], s[8]);
            emitBillboardQuad(mesh, pos, right, up, size, col);
        }

        for (int i = 0; i < 36; i++) {
            float a = i * 2.39996F;
            double dist = 210.0 + (i % 5) * 18.0;
            Vec3 pos = new Vec3(
                    Math.cos(a) * dist,
                    Math.sin(a * 1.7) * 65.0,
                    Math.sin(a) * dist + 40.0);
            float size = 5.5F + (i % 4) * 2.4F;
            int col = argb(alpha * 0.08F, 0.55F, 0.10F, 0.22F);
            emitBillboardQuad(mesh, pos, right, up, size, col);
        }
        drawBuilt(mesh);
    }

    private static void emitVoxelSun(BufferBuilder out, CosmicOpeningTimeline.Frame frame, float alpha) {
        Vec3 c = CosmicOpeningTimeline.SUN_CENTER;
        double half = CosmicOpeningTimeline.SUN_HALF;
        float eclipse = frame.sunEclipse();
        float time = frame.timeSec();
        double rotY = time * 0.05;
        int grid = 10;

        // 3 active swirling dark sunspot centers (front impact zone, lower-right, right face)
        Vec3 spot0 = CosmicOpeningTimeline.METEOR_IMPACT_LOCAL.normalize();
        Vec3 spot1 = new Vec3(0.45, -0.48, 0.75).normalize();
        Vec3 spot2 = new Vec3(0.88, 0.22, -0.38).normalize();

        for (int face = 0; face < 6; face++) {
            for (int iy = 0; iy < grid; iy++) {
                for (int ix = 0; ix < grid; ix++) {
                    float u0 = (ix / (float) grid) * 2.0F - 1.0F;
                    float u1 = ((ix + 1) / (float) grid) * 2.0F - 1.0F;
                    float v0 = (iy / (float) grid) * 2.0F - 1.0F;
                    float v1 = ((iy + 1) / (float) grid) * 2.0F - 1.0F;
                    float uc = (u0 + u1) * 0.5F;
                    float vc = (v0 + v1) * 0.5F;

                    Vec3 localDir = faceCoord(face, uc, vc, 1.0).normalize();
                    float n = hash3(face * 19 + ix * 7 + iy * 13);
                    float pulse = 0.5F + 0.5F * Mth.sin(time * 4.4F + face * 1.7F + ix * 0.85F - iy * 0.95F);
                    float r = Mth.lerp(pulse, 0.98F, 1.00F);
                    float g = Mth.lerp(pulse * 0.7F + n * 0.3F, 0.48F, 0.95F);
                    float b = Mth.lerp(pulse, 0.09F, 0.62F);

                    // Boiling sunspot umbra (dark crimson-charcoal) + blazing magma penumbra rim
                    double dSpot = Math.min(localDir.distanceTo(spot0),
                            Math.min(localDir.distanceTo(spot1), localDir.distanceTo(spot2)));
                    double swirlSpot = dSpot + 0.07 * Math.sin(time * 3.5 + ix * 1.1 + iy * 1.3);
                    double tileLift = 0.0;
                    if (swirlSpot < 0.24) {
                        r = 0.14F + 0.12F * pulse;
                        g = 0.03F;
                        b = 0.04F;
                        tileLift = -0.25;
                    } else if (swirlSpot < 0.36) {
                        r = 1.00F;
                        g = 0.76F + 0.22F * pulse;
                        b = 0.25F + 0.35F * pulse;
                        tileLift = 0.28 * pulse;
                    }

                    // Blacklight eclipse radiates outward from the meteorite impact crater
                    double distFromImpact = localDir.distanceTo(spot0);
                    float corruptMask = Mth.clamp((eclipse * 2.25F) - (float) distFromImpact * 0.88F - n * 0.25F, 0.0F, 1.0F);
                    if (corruptMask > 0.18F) {
                        boolean vein = ((ix + iy + face) % 3 == 0) && pulse > 0.38F;
                        float cr = vein ? 0.90F : 0.06F;
                        float cg = vein ? 0.10F : 0.03F;
                        float cb = vein ? 0.15F : 0.05F;
                        float k = smoothstep(0.18F, 0.78F, corruptMask);
                        r = Mth.lerp(k, r, cr);
                        g = Mth.lerp(k, g, cg);
                        b = Mth.lerp(k, b, cb);
                    }

                    Vec3 p0 = cubeFacePoint(face, u0, v0, half + tileLift, rotY, 0.0).add(c);
                    Vec3 p1 = cubeFacePoint(face, u1, v0, half + tileLift, rotY, 0.0).add(c);
                    Vec3 p2 = cubeFacePoint(face, u1, v1, half + tileLift, rotY, 0.0).add(c);
                    Vec3 p3 = cubeFacePoint(face, u0, v1, half + tileLift, rotY, 0.0).add(c);
                    emitQuad(out, p0, p1, p2, p3, argb(alpha, r, g, b));
                }
            }
        }

        // 26 surging solar magma plumes boiling off the surface
        for (int i = 0; i < 26; i++) {
            int face = i % 6;
            float u = (hash3(i * 23 + 5) * 1.56F - 0.78F);
            float v = (hash3(i * 37 + 11) * 1.56F - 0.78F);
            float surge = 0.5F + 0.5F * Mth.sin(time * (2.6F + (i % 4) * 0.65F) + i * 1.7F);
            double rise = 0.25 + surge * 1.85;
            Vec3 local = faceCoord(face, u, v, half + rise * 0.5);
            Vec3 worldPos = c.add(CosmicOpeningTimeline.rotatePlanetLocal(local, rotY, 0.0));
            double w = 0.45 + 0.32 * (i % 3);
            double h = 0.45 + rise * 0.55;
            float darkMix = Mth.clamp(eclipse * 1.15F - hash3(i * 17) * 0.35F, 0.0F, 1.0F);
            float mr = Mth.lerp(darkMix, 1.00F, (i % 2 == 0) ? 0.86F : 0.10F);
            float mg = Mth.lerp(darkMix, 0.48F + 0.44F * surge, 0.08F);
            float mb = Mth.lerp(darkMix, 0.12F + 0.28F * surge, 0.12F);
            emitBox(out, worldPos, w, h, w, argb(alpha, mr, mg, mb));
        }

        // 24 blazing solar magma splash chunks erupting radially from the meteorite impact crater
        if (frame.sunImpactWave() > 0.005F && frame.sunImpactWave() < 0.99F) {
            float iw = frame.sunImpactWave();
            Vec3 impactLocal = CosmicOpeningTimeline.METEOR_IMPACT_LOCAL;
            Vec3 impactWorld = c.add(CosmicOpeningTimeline.rotatePlanetLocal(impactLocal, rotY, 0.0));
            Vec3 outDir = impactWorld.subtract(c).normalize();
            Vec3[] basis = ApexSkyGeometry.basisAround(outDir);
            for (int i = 0; i < 24; i++) {
                double ang = (i / 24.0) * Mth.TWO_PI + i * 0.41;
                double speed = 5.0 + (i % 5) * 3.4;
                double outward = iw * speed;
                double radial = iw * (3.5 + (i % 4) * 2.8);
                Vec3 splashPos = impactWorld
                        .add(outDir.scale(outward * (1.0 - iw * 0.45)))
                        .add(basis[0].scale(Math.cos(ang) * radial))
                        .add(basis[1].scale(Math.sin(ang) * radial));
                double s = (0.38 + (i % 3) * 0.18) * (1.0 - iw * 0.45);
                int col = (i % 3 == 0) ? argb(alpha, 1.0F, 0.90F, 0.35F) : argb(alpha, 0.95F, 0.28F, 0.12F);
                emitAxisCube(out, splashPos, s, col);
            }
        }

        // Orbiting solar prominence cubes
        for (int i = 0; i < 14; i++) {
            double ang = i * 0.4488 + time * (0.28 + (i % 3) * 0.08);
            double elev = Math.sin(i * 1.9 + time * 1.2) * (half * 0.55);
            double dist = half * (1.20 + 0.14 * Math.sin(time * 1.8 + i));
            Vec3 p = c.add(Math.cos(ang) * dist, elev, Math.sin(ang) * dist);
            double s = 0.65 + 0.30 * (i % 2);
            int col = eclipse > 0.55F && (i % 2 == 0)
                    ? argb(alpha, 0.82F, 0.12F, 0.16F)
                    : argb(alpha, 1.0F, 0.72F, 0.22F);
            emitAxisCube(out, p, s, col);
        }
    }

    private static void emitBlacklightMeteorite(BufferBuilder out, CosmicOpeningTimeline.Frame frame, float alpha) {
        if (!frame.meteorVisible()) return;

        Vec3 pos = frame.meteorPos();
        float time = frame.timeSec();
        float coalesce = frame.meteorCoalesce();
        double spin = time * 3.8;

        // Jagged obsidian-charcoal Blacklight core cluster + pulsing crimson core veins
        double[][] coreOffsets = {
                {0.0, 0.0, 0.0, 1.35},
                {0.85, 0.45, -0.35, 0.88},
                {-0.80, -0.40, 0.50, 0.92},
                {0.35, -0.75, -0.45, 0.78},
                {-0.45, 0.65, 0.65, 0.82}
        };
        for (int i = 0; i < coreOffsets.length; i++) {
            double[] o = coreOffsets[i];
            Vec3 off = CosmicOpeningTimeline.rotatePlanetLocal(new Vec3(o[0], o[1], o[2]), spin, spin * 0.6);
            int col = (i == 0) ? argb(alpha, 0.12F, 0.03F, 0.06F) : argb(alpha, 0.05F, 0.025F, 0.055F);
            emitAxisCube(out, pos.add(off), o[3] * (0.72 + 0.28 * coalesce), col);
        }
        // Glowing crimson core fissure blocks inside the meteorite
        float pulse = 0.65F + 0.35F * Mth.sin(time * 9.0F);
        emitAxisCube(out, pos.add(0.4, 0.1, 0.55), 0.55, argb(alpha, 0.98F * pulse, 0.12F, 0.18F));
        emitAxisCube(out, pos.add(-0.5, -0.2, 0.45), 0.46, argb(alpha, 0.92F * pulse, 0.15F, 0.20F));

        // 16 inward-coalescing Blacklight asteroid shards spiraling into the core
        for (int i = 0; i < 16; i++) {
            double ang = i * 1.15 + time * (4.5 + (i % 3));
            double spread = Mth.lerp(coalesce, 5.4, 0.85) * (0.7 + 0.35 * (i % 3));
            double elev = Math.sin(ang * 1.4 + i) * spread * 0.65;
            Vec3 shardPos = pos.add(Math.cos(ang) * spread, elev, Math.sin(ang) * spread);
            double size = 0.22 + (i % 4) * 0.09;
            int col = (i % 3 == 0) ? argb(alpha, 0.94F, 0.14F, 0.20F) : argb(alpha, 0.07F, 0.04F, 0.09F);
            emitAxisCube(out, shardPos, size, col);
        }
    }

    private static void emitCompanionPlanets(BufferBuilder out, CosmicOpeningTimeline.Frame frame, float alpha) {
        float time = frame.timeSec();
        for (int idx = 0; idx < CosmicOpeningTimeline.COMPANION_PLANETS.size(); idx++) {
            var p = CosmicOpeningTimeline.COMPANION_PLANETS.get(idx);
            Vec3 toSun = CosmicOpeningTimeline.SUN_CENTER.subtract(p.center()).normalize();
            double rotY = time * (0.04 + idx * 0.015);
            double tiltZ = p.hasRing() ? Math.toRadians(22.0) : 0.0;

            int grid = 3;
            for (int face = 0; face < 6; face++) {
                Vec3 fn = CosmicOpeningTimeline.rotatePlanetLocal(faceNormal(face), rotY, tiltZ).normalize();
                float light = Mth.clamp(0.24F + 0.76F * Math.max(0.0F, (float) fn.dot(toSun) * 0.82F + 0.32F), 0.18F, 1.0F);
                for (int iy = 0; iy < grid; iy++) {
                    for (int ix = 0; ix < grid; ix++) {
                        float u0 = (ix / (float) grid) * 2.0F - 1.0F;
                        float u1 = ((ix + 1) / (float) grid) * 2.0F - 1.0F;
                        float v0 = (iy / (float) grid) * 2.0F - 1.0F;
                        float v1 = ((iy + 1) / (float) grid) * 2.0F - 1.0F;
                        float band = 0.88F + 0.14F * hash3(idx * 53 + face * 17 + ix * 7 + iy * 11);
                        if (p.hasRing() && iy == 1) band *= 1.08F;

                        Vec3 q0 = cubeFacePoint(face, u0, v0, p.halfSize(), rotY, tiltZ).add(p.center());
                        Vec3 q1 = cubeFacePoint(face, u1, v0, p.halfSize(), rotY, tiltZ).add(p.center());
                        Vec3 q2 = cubeFacePoint(face, u1, v1, p.halfSize(), rotY, tiltZ).add(p.center());
                        Vec3 q3 = cubeFacePoint(face, u0, v1, p.halfSize(), rotY, tiltZ).add(p.center());
                        emitQuad(out, q0, q1, q2, q3, argb(alpha,
                                Mth.clamp(p.r() * band * light, 0.0F, 1.0F),
                                Mth.clamp(p.g() * band * light, 0.0F, 1.0F),
                                Mth.clamp(p.b() * band * light, 0.0F, 1.0F)));
                    }
                }
            }

            if (p.hasRing()) {
                int segs = 24;
                double innerR = p.halfSize() * 1.48;
                double outerR = p.halfSize() * 2.48;
                for (int s = 0; s < segs; s++) {
                    double a0 = (s / (double) segs) * Mth.TWO_PI;
                    double a1 = ((s + 1) / (double) segs) * Mth.TWO_PI;
                    Vec3 r0 = CosmicOpeningTimeline.rotatePlanetLocal(
                            new Vec3(Math.cos(a0) * innerR, 0.0, Math.sin(a0) * innerR), rotY, tiltZ).add(p.center());
                    Vec3 r1 = CosmicOpeningTimeline.rotatePlanetLocal(
                            new Vec3(Math.cos(a0) * outerR, 0.0, Math.sin(a0) * outerR), rotY, tiltZ).add(p.center());
                    Vec3 r2 = CosmicOpeningTimeline.rotatePlanetLocal(
                            new Vec3(Math.cos(a1) * outerR, 0.0, Math.sin(a1) * outerR), rotY, tiltZ).add(p.center());
                    Vec3 r3 = CosmicOpeningTimeline.rotatePlanetLocal(
                            new Vec3(Math.cos(a1) * innerR, 0.0, Math.sin(a1) * innerR), rotY, tiltZ).add(p.center());
                    float stripe = (s % 2 == 0) ? 0.92F : 0.76F;
                    emitQuad(out, r0, r1, r2, r3, argb(alpha, 0.86F * stripe, 0.78F * stripe, 0.58F * stripe));
                }
            }
        }
    }

    private static void emitVoxelMoon(BufferBuilder out, CosmicOpeningTimeline.Frame frame, float alpha) {
        Vec3 c = CosmicOpeningTimeline.MOON_CENTER;
        double half = CosmicOpeningTimeline.MOON_HALF;
        float eclipse = frame.moonEclipse();
        float time = frame.timeSec();
        Vec3 toSun = CosmicOpeningTimeline.SUN_CENTER.subtract(c).normalize();
        double rotY = time * 0.08;
        int grid = 8;

        for (int face = 0; face < 6; face++) {
            Vec3 normal = CosmicOpeningTimeline.rotatePlanetLocal(faceNormal(face), rotY, 0.0).normalize();
            float sunDot = (float) normal.dot(toSun);
            float light = Mth.clamp(0.32F + 0.68F * Math.max(0.0F, sunDot * 0.85F + 0.30F), 0.22F, 1.0F);

            for (int iy = 0; iy < grid; iy++) {
                for (int ix = 0; ix < grid; ix++) {
                    float u0 = (ix / (float) grid) * 2.0F - 1.0F;
                    float u1 = ((ix + 1) / (float) grid) * 2.0F - 1.0F;
                    float v0 = (iy / (float) grid) * 2.0F - 1.0F;
                    float v1 = ((iy + 1) / (float) grid) * 2.0F - 1.0F;

                    float n = hash3(face * 31 + ix * 11 + iy * 17);
                    boolean crater = n < 0.28F;
                    float shade = crater ? 0.62F : (0.86F + 0.14F * n);
                    float r = 0.78F * shade * light;
                    float g = 0.82F * shade * light;
                    float b = 0.92F * shade * light;

                    float corrupt = Mth.clamp(eclipse * 1.35F - n * 0.45F, 0.0F, 1.0F);
                    if (corrupt > 0.2F) {
                        boolean vein = crater && ((ix + iy) % 2 == 0);
                        float tr = vein ? 0.86F : 0.06F;
                        float tg = vein ? 0.10F : 0.04F;
                        float tb = vein ? 0.15F : 0.06F;
                        float k = smoothstep(0.2F, 0.85F, corrupt);
                        r = Mth.lerp(k, r, tr);
                        g = Mth.lerp(k, g, tg);
                        b = Mth.lerp(k, b, tb);
                    }

                    double elev = crater ? -0.025 * half : 0.015 * half;
                    Vec3 p0 = cubeFacePoint(face, u0, v0, half + elev, rotY, 0.0).add(c);
                    Vec3 p1 = cubeFacePoint(face, u1, v0, half + elev, rotY, 0.0).add(c);
                    Vec3 p2 = cubeFacePoint(face, u1, v1, half + elev, rotY, 0.0).add(c);
                    Vec3 p3 = cubeFacePoint(face, u0, v1, half + elev, rotY, 0.0).add(c);
                    emitQuad(out, p0, p1, p2, p3, argb(alpha, r, g, b));
                }
            }
        }
    }

    private static void emitLunarDebris(BufferBuilder out, CosmicOpeningTimeline.Frame frame, float alpha) {
        if (frame.moonImpactWave() <= 0.005F) return;
        float mw = frame.moonImpactWave();
        float time = frame.timeSec();
        Vec3 c = CosmicOpeningTimeline.MOON_CENTER;

        for (int i = 0; i < 22; i++) {
            double ang = (i / 22.0) * Mth.TWO_PI + time * (0.65 + (i % 3) * 0.18);
            double radius = CosmicOpeningTimeline.MOON_HALF * (1.35 + mw * (0.45 + (i % 4) * 0.22));
            double elev = Math.sin(i * 1.9 + time * 1.5) * 0.45;
            Vec3 p = c.add(Math.cos(ang) * radius, elev, Math.sin(ang) * radius);
            double size = 0.05 + (i % 3) * 0.025;
            int col = (i % 4 == 0) ? argb(alpha, 0.90F, 0.14F, 0.18F)
                    : (i % 2 == 0) ? argb(alpha, 0.16F, 0.14F, 0.18F)
                    : argb(alpha, 0.62F, 0.66F, 0.74F);
            emitAxisCube(out, p, size, col);
        }
    }

    private static void emitVoxelEarth(BufferBuilder out, CosmicOpeningTimeline.Frame frame, float alpha) {
        Vec3 c = CosmicOpeningTimeline.EARTH_CENTER;
        double half = CosmicOpeningTimeline.EARTH_HALF;
        double rotY = frame.earthRotY();
        double tiltZ = CosmicOpeningTimeline.EARTH_TILT_RAD;
        float inf = frame.earthInfection();
        float time = frame.timeSec();
        Vec3 toSun = CosmicOpeningTimeline.SUN_CENTER.subtract(c).normalize();
        Vec3 epicenterLocal = new Vec3(0.15, 0.12, 1.0).normalize();
        int grid = 12;

        for (int face = 0; face < 6; face++) {
            Vec3 faceN = CosmicOpeningTimeline.rotatePlanetLocal(faceNormal(face), rotY, tiltZ).normalize();
            float sunDot = (float) faceN.dot(toSun);
            float dayLight = Mth.clamp(0.30F + 0.74F * Math.max(0.0F, sunDot * 0.72F + 0.42F), 0.24F, 1.04F);
            boolean nightSide = sunDot < -0.15F;

            for (int iy = 0; iy < grid; iy++) {
                for (int ix = 0; ix < grid; ix++) {
                    float u0 = (ix / (float) grid) * 2.0F - 1.0F;
                    float u1 = ((ix + 1) / (float) grid) * 2.0F - 1.0F;
                    float v0 = (iy / (float) grid) * 2.0F - 1.0F;
                    float v1 = ((iy + 1) / (float) grid) * 2.0F - 1.0F;
                    float uc = (u0 + u1) * 0.5F;
                    float vc = (v0 + v1) * 0.5F;

                    Vec3 localPos = faceCoord(face, uc, vc, 1.0).normalize();
                    double lat = localPos.y;
                    double lon = Math.atan2(localPos.z, localPos.x);

                    double cont = 0.54 * Math.sin(lon * 2.1 + 0.4) * Math.cos(lat * 1.9)
                            + 0.34 * Math.cos(lon * 3.7 - lat * 2.6 + 1.1)
                            + 0.22 * Math.sin(lon * 5.8 + lat * 4.3);
                    float tileNoise = hash3(face * 43 + ix * 17 + iy * 29);

                    float r, g, b;
                    double extrude = 0.0;

                    if (Math.abs(lat) > 0.78 - tileNoise * 0.10) {
                        r = 0.88F; g = 0.94F; b = 0.98F;
                        extrude = 0.032 * half;
                    } else if (cont > 0.28) {
                        r = 0.49F; g = 0.52F; b = 0.55F;
                        extrude = 0.082 * half;
                    } else if (cont > 0.07) {
                        if (Math.abs(lat) < 0.26 && tileNoise > 0.58F) {
                            r = 0.84F; g = 0.74F; b = 0.44F;
                        } else if (tileNoise > 0.52F) {
                            r = 0.17F; g = 0.43F; b = 0.17F;
                        } else {
                            r = 0.31F; g = 0.64F; b = 0.22F;
                        }
                        extrude = 0.048 * half;
                    } else if (cont > -0.04) {
                        r = 0.16F; g = 0.48F; b = 0.66F;
                    } else {
                        r = 0.08F + 0.03F * tileNoise;
                        g = 0.24F + 0.05F * tileNoise;
                        b = 0.50F + 0.06F * tileNoise;
                    }

                    r *= dayLight;
                    g *= dayLight;
                    b *= dayLight;

                    if (nightSide && cont > 0.07 && Math.abs(lat) < 0.70 && tileNoise > 0.84F) {
                        r = Math.max(r, 0.96F);
                        g = Math.max(g, 0.72F);
                        b = Math.max(b, 0.28F);
                    }

                    if (inf > 0.01F) {
                        double angDist = Math.acos(Mth.clamp(localPos.dot(epicenterLocal), -1.0, 1.0));
                        double reach = inf * 2.55 + 0.20 * Math.sin(lon * 6.0 + lat * 5.0);
                        if (angDist < reach) {
                            float localInf = Mth.clamp((float) ((reach - angDist) / 0.45), 0.0F, 1.0F);
                            float pulse = 0.5F + 0.5F * Mth.sin(time * 5.0F + ix * 1.2F - iy * 0.9F);
                            boolean vein = ((ix * 3 + iy * 5 + face) % 4 == 0) && pulse > 0.35F;
                            float tr = vein ? 0.92F : 0.07F;
                            float tg = vein ? 0.10F : 0.035F;
                            float tb = vein ? 0.15F : 0.055F;
                            r = Mth.lerp(localInf, r, tr);
                            g = Mth.lerp(localInf, g, tg);
                            b = Mth.lerp(localInf, b, tb);
                            if (vein) extrude += 0.022 * half * localInf;
                        }
                    }

                    int topCol = argb(alpha, r, g, b);
                    Vec3 p0 = cubeFacePoint(face, u0, v0, half + extrude, rotY, tiltZ).add(c);
                    Vec3 p1 = cubeFacePoint(face, u1, v0, half + extrude, rotY, tiltZ).add(c);
                    Vec3 p2 = cubeFacePoint(face, u1, v1, half + extrude, rotY, tiltZ).add(c);
                    Vec3 p3 = cubeFacePoint(face, u0, v1, half + extrude, rotY, tiltZ).add(c);
                    emitQuad(out, p0, p1, p2, p3, topCol);

                    // True 3D Minecraft voxel side-skirts on extruded continents & mountain blocks
                    if (extrude > 0.01) {
                        int skirtCol = darken(topCol, 0.68F);
                        Vec3 b0 = cubeFacePoint(face, u0, v0, half, rotY, tiltZ).add(c);
                        Vec3 b1 = cubeFacePoint(face, u1, v0, half, rotY, tiltZ).add(c);
                        Vec3 b2 = cubeFacePoint(face, u1, v1, half, rotY, tiltZ).add(c);
                        Vec3 b3 = cubeFacePoint(face, u0, v1, half, rotY, tiltZ).add(c);
                        emitQuad(out, b0, b1, p1, p0, skirtCol);
                        emitQuad(out, b1, b2, p2, p1, skirtCol);
                        emitQuad(out, b2, b3, p3, p2, skirtCol);
                        emitQuad(out, b3, b0, p0, p3, skirtCol);
                    }
                }
            }
        }
    }

    private static void emitEarthVoxelClouds(BufferBuilder out, CosmicOpeningTimeline.Frame frame, float alpha) {
        Vec3 c = CosmicOpeningTimeline.EARTH_CENTER;
        double baseR = CosmicOpeningTimeline.EARTH_HALF * 1.135;
        float inf = frame.earthInfection();
        float time = frame.timeSec();

        for (int i = 0; i < CLOUD_SLABS.length; i++) {
            float[] slab = CLOUD_SLABS[i];
            double lon = slab[0] + time * (0.06 + slab[3] * 0.04);
            double lat = slab[1];
            Vec3 dir = new Vec3(Math.cos(lat) * Math.cos(lon), Math.sin(lat), Math.cos(lat) * Math.sin(lon));
            Vec3 pos = CosmicOpeningTimeline.projectToCubeSurface(dir, baseR, 0.06);
            pos = CosmicOpeningTimeline.rotatePlanetLocal(pos, frame.earthRotY() * 0.7, CosmicOpeningTimeline.EARTH_TILT_RAD);

            float r = Mth.lerp(inf, 0.94F, 0.56F);
            float g = Mth.lerp(inf, 0.97F, 0.24F);
            float b = Mth.lerp(inf, 1.00F, 0.26F);
            emitBox(out, c.add(pos), slab[2], 0.06, slab[2] * 0.75, argb(alpha, r, g, b));
        }
    }

    private static void emitBridgeEmberCubes(BufferBuilder out, CosmicOpeningTimeline.Frame frame, float alpha) {
        float time = frame.timeSec();
        if (frame.sunToMoonBridge() > 0.05F && frame.sunToMoonBridge() < 0.99F) {
            emitBridgeSparks(out, CosmicOpeningTimeline.SUN_CENTER, CosmicOpeningTimeline.MOON_CENTER,
                    frame.sunToMoonBridge(), time, alpha, 0.42, 3.2);
        }
        if (frame.moonToEarthBridge() > 0.05F && frame.moonToEarthBridge() < 0.99F) {
            emitBridgeSparks(out, CosmicOpeningTimeline.MOON_CENTER, CosmicOpeningTimeline.EARTH_CENTER,
                    frame.moonToEarthBridge(), time + 2.0F, alpha, 0.08, 0.65);
        }
    }

    private static void emitBridgeSparks(BufferBuilder out, Vec3 from, Vec3 to, float growth,
                                         float time, float alpha, double cubeSize, double spread) {
        for (int i = 0; i < 12; i++) {
            float u = ((i / 12.0F) * growth + (time * 0.35F)) % Math.max(0.08F, growth);
            Vec3 p = from.lerp(to, u);
            double ang = i * 1.4 + time * 4.0;
            Vec3 jitter = new Vec3(Math.cos(ang) * spread, Math.sin(ang * 1.3) * spread, Math.sin(ang) * spread * 0.7);
            int col = (i % 3 == 0) ? argb(alpha, 0.95F, 0.14F, 0.20F) : argb(alpha, 0.08F, 0.04F, 0.08F);
            emitAxisCube(out, p.add(jitter), cubeSize, col);
        }
    }

    private static List<CosmicOpeningTimeline.TendrilRibbon> collectActiveTendrils(CosmicOpeningTimeline.Frame frame) {
        List<CosmicOpeningTimeline.TendrilRibbon> list = new ArrayList<>(64);
        float t = frame.timeSec();

        // Trailing tendrils streaming behind the incoming Blacklight meteorite
        if (frame.meteorVisible() && frame.meteorProgress() > 0.04F && frame.meteorProgress() < 0.98F) {
            Vec3 head = frame.meteorPos();
            Vec3 prev = CosmicOpeningTimeline.meteorPosition(Math.max(0.0F, frame.meteorProgress() - 0.14F), t * 0.05);
            Vec3 tailDir = prev.subtract(head);
            if (tailDir.lengthSqr() > 1.0e-5) {
                Vec3 fwd = tailDir.normalize();
                Vec3[] basis = ApexSkyGeometry.basisAround(fwd);
                for (int s = 0; s < 3; s++) {
                    Vec3[] pts = new Vec3[10];
                    double[] widths = new double[10];
                    double a = s * 2.094 + t * 4.0;
                    for (int k = 0; k < 10; k++) {
                        float u = k / 9.0F;
                        double r = 0.9 * u * (0.7 + 0.3 * Math.sin(u * 5.0 + t * 8.0));
                        pts[k] = head.add(fwd.scale(u * 10.5))
                                .add(basis[0].scale(Math.cos(a + u * 2.2) * r))
                                .add(basis[1].scale(Math.sin(a + u * 2.2) * r));
                        widths[k] = (0.48 - 0.38 * u) * (k == 0 ? 0.8 : 1.0);
                    }
                    list.add(new CosmicOpeningTimeline.TendrilRibbon(pts, widths, basis[0], true));
                }
            }
        }

        // Giant Blacklight tendrils erupting out of the meteorite impact crater to envelop the Sun
        if (frame.sunWrap() > 0.02F) {
            Vec3 impactDir = CosmicOpeningTimeline.METEOR_IMPACT_LOCAL.normalize();
            for (int i = 0; i < 12; i++) {
                addIfPresent(list, CosmicOpeningTimeline.buildImpactWrapTendril(
                        CosmicOpeningTimeline.SUN_CENTER, CosmicOpeningTimeline.SUN_HALF, 1.15, impactDir,
                        i, 12, frame.sunWrap(), t, t * 0.05, 0.0, true));
            }
            for (int i = 0; i < 8; i++) {
                addIfPresent(list, CosmicOpeningTimeline.buildImpactWrapTendril(
                        CosmicOpeningTimeline.SUN_CENTER, CosmicOpeningTimeline.SUN_HALF, 0.85, impactDir,
                        i, 8, Mth.clamp((frame.sunWrap() - 0.12F) / 0.88F, 0.0F, 1.0F), t * 1.1F, t * 0.05, 0.0, false));
            }
        }

        if (frame.sunToMoonBridge() > 0.02F) {
            for (int i = 0; i < 4; i++) {
                addIfPresent(list, CosmicOpeningTimeline.buildCosmicBridgeTendril(
                        CosmicOpeningTimeline.SUN_CENTER, CosmicOpeningTimeline.MOON_CENTER,
                        CosmicOpeningTimeline.SUN_HALF, CosmicOpeningTimeline.MOON_HALF,
                        i, 4, frame.sunToMoonBridge(), t));
            }
        }

        if (frame.moonWrap() > 0.02F) {
            for (int i = 0; i < 8; i++) {
                addIfPresent(list, CosmicOpeningTimeline.buildCubeWrapTendril(
                        CosmicOpeningTimeline.MOON_CENTER, CosmicOpeningTimeline.MOON_HALF, 0.065,
                        i, 8, frame.moonWrap(), t, t * 0.08, 0.0, true));
            }
            for (int i = 0; i < 4; i++) {
                addIfPresent(list, CosmicOpeningTimeline.buildCubeWrapTendril(
                        CosmicOpeningTimeline.MOON_CENTER, CosmicOpeningTimeline.MOON_HALF, 0.048,
                        i, 4, Mth.clamp((frame.moonWrap() - 0.15F) / 0.85F, 0.0F, 1.0F), t * 1.15F, t * 0.08, 0.0, false));
            }
        }

        if (frame.moonToEarthBridge() > 0.02F) {
            for (int i = 0; i < 6; i++) {
                addIfPresent(list, CosmicOpeningTimeline.buildCosmicBridgeTendril(
                        CosmicOpeningTimeline.MOON_CENTER, CosmicOpeningTimeline.EARTH_CENTER,
                        CosmicOpeningTimeline.MOON_HALF, CosmicOpeningTimeline.EARTH_HALF,
                        i, 6, frame.moonToEarthBridge(), t));
            }
        }

        if (frame.earthWrap() > 0.02F) {
            for (int i = 0; i < 10; i++) {
                addIfPresent(list, CosmicOpeningTimeline.buildCubeWrapTendril(
                        CosmicOpeningTimeline.EARTH_CENTER, CosmicOpeningTimeline.EARTH_HALF, 0.21,
                        i, 10, frame.earthWrap(), t, frame.earthRotY(), CosmicOpeningTimeline.EARTH_TILT_RAD, true));
            }
            for (int i = 0; i < 6; i++) {
                addIfPresent(list, CosmicOpeningTimeline.buildCubeWrapTendril(
                        CosmicOpeningTimeline.EARTH_CENTER, CosmicOpeningTimeline.EARTH_HALF, 0.15,
                        i, 6, Mth.clamp((frame.earthWrap() - 0.12F) / 0.88F, 0.0F, 1.0F),
                        t * 1.2F, frame.earthRotY(), CosmicOpeningTimeline.EARTH_TILT_RAD, false));
            }
        }

        return list;
    }

    private static void addIfPresent(List<CosmicOpeningTimeline.TendrilRibbon> list,
                                     CosmicOpeningTimeline.TendrilRibbon r) {
        if (r != null) list.add(r);
    }

    private static void emitTexturedTendril(BufferBuilder out, Vec3[] path, double[] widths,
                                            Vec3 initialSide, boolean jointed, int color) {
        ConsumeFiberShape.draw(path, widths, initialSide, jointed, (span, fork, face, a, b, c, d, v0, v1) -> {
            int col = (face + (fork ? 1 : 0)) & 3;
            float u0 = (col * 8 + 0.5F) / 32.0F;
            float u1 = (col * 8 + 7.5F) / 32.0F;
            float low = (0.5F + 31.0F * v0) / 32.0F;
            float high = (0.5F + 31.0F * v1) / 32.0F;
            emitTexTri(out, a, u0, low, b, u1, low, c, u1, high, color);
            emitTexTri(out, a, u0, low, c, u1, high, d, u0, high, color);
        });
    }

    private static void emitColoredTendril(BufferBuilder out, Vec3[] path, double[] widths,
                                           Vec3 initialSide, int color) {
        ConsumeFiberShape.draw(path, widths, initialSide, false, (span, fork, face, a, b, c, d, v0, v1) -> {
            emitPosTri(out, a, b, c, color);
            emitPosTri(out, a, c, d, color);
        });
    }

    private static void emitCrimsonArteryStrands(BufferBuilder out, List<CosmicOpeningTimeline.TendrilRibbon> ribbons,
                                                 float timeSec, float alpha) {
        for (int idx = 0; idx < ribbons.size(); idx++) {
            var r = ribbons.get(idx);
            if (!r.primary()) continue;
            Vec3[] pts = r.points();
            double[] widths = scaleWidths(r.widths(), 0.24);
            float pulse = 0.55F + 0.45F * Mth.sin(timeSec * 5.0F + idx);
            int veinCol = argb(0.78F * pulse * alpha, 0.92F, 0.10F, 0.16F);
            emitColoredTendril(out, pts, widths, r.initialSide(), veinCol);

            Vec3 tip = pts[pts.length - 1];
            double tipSize = Math.max(0.045, r.widths()[Math.max(0, pts.length - 3)] * 0.9);
            emitAxisCube(out, tip, tipSize, argb(0.90F * alpha, 1.0F, 0.18F, 0.22F));
        }
    }

    private static void emitSpaceLightningArcs(BufferBuilder out, CosmicOpeningTimeline.Frame frame, float alpha) {
        float time = frame.timeSec();
        if (frame.sunToMoonBridge() > 0.08F && frame.sunToMoonBridge() < 0.99F) {
            emitLightningAndSonicRings(out, CosmicOpeningTimeline.SUN_CENTER, CosmicOpeningTimeline.MOON_CENTER,
                    CosmicOpeningTimeline.SUN_HALF, CosmicOpeningTimeline.MOON_HALF,
                    frame.sunToMoonBridge(), time, alpha, 0.34F, 4.2F);
        }
        if (frame.moonToEarthBridge() > 0.08F && frame.moonToEarthBridge() < 0.99F) {
            emitLightningAndSonicRings(out, CosmicOpeningTimeline.MOON_CENTER, CosmicOpeningTimeline.EARTH_CENTER,
                    CosmicOpeningTimeline.MOON_HALF, CosmicOpeningTimeline.EARTH_HALF,
                    frame.moonToEarthBridge(), time + 1.5F, alpha, 0.08F, 0.72F);
        }
    }

    private static void emitLightningAndSonicRings(BufferBuilder out, Vec3 from, Vec3 to,
                                                   double fromHalf, double toHalf, float growth,
                                                   float time, float alpha, float thickness, float ringRadius) {
        Vec3 span = to.subtract(from);
        double dist = span.length();
        if (dist < 1.0e-4) return;
        Vec3 fwd = span.scale(1.0 / dist);
        Vec3[] basis = ApexSkyGeometry.basisAround(fwd);
        Vec3 start = from.add(fwd.scale(fromHalf * 1.02));
        Vec3 end = to.subtract(fwd.scale(toHalf * 0.98));

        // High-frequency flickering crimson space lightning bolt
        int segs = 14;
        int seed = Math.round(time * 16.0F);
        Vec3 prev = start;
        int boltCol = argb(0.88F * alpha, 1.0F, 0.22F, 0.28F);
        for (int i = 1; i <= segs; i++) {
            float u = (i / (float) segs) * growth;
            Vec3 base = start.lerp(end, u);
            float env = Mth.sin((i / (float) segs) * Mth.PI);
            double jx = (hash3(seed * 31 + i * 17) - 0.5) * ringRadius * 1.3 * env;
            double jy = (hash3(seed * 47 + i * 23) - 0.5) * ringRadius * 1.3 * env;
            Vec3 curr = base.add(basis[0].scale(jx)).add(basis[1].scale(jy));
            emitThickLine(out, prev, curr, basis[0], thickness, boltCol);
            emitThickLine(out, prev, curr, basis[1], thickness, boltCol);
            prev = curr;
        }

        // Spaced crimson sonic rings along the bridge
        for (int r = 0; r < 3; r++) {
            float u = Mth.clamp(growth * (0.28F + r * 0.28F), 0.05F, 0.95F);
            Vec3 center = start.lerp(end, u);
            float pulse = 0.75F + 0.35F * Mth.sin(time * 8.0F - r * 2.0F);
            emitSquareRing(out, center, basis[0], basis[1], ringRadius * pulse, thickness * 1.2F,
                    argb(0.55F * alpha, 0.95F, 0.14F, 0.20F));
        }
    }

    private static void renderTranslucentCoronasAndDive(CosmicOpeningTimeline.Frame frame, float alpha) {
        Vec3 cam = frame.camPos();
        Vec3 fwd = frame.lookAt().subtract(cam).normalize();
        Vec3 right = fwd.cross(frame.camUp()).normalize();
        Vec3 up = right.cross(fwd).normalize();

        // Additive glow halos & 8-ray blood eclipse
        RenderSystem.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        BufferBuilder add = Tesselator.getInstance().getBuilder();
        add.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);

        float se = frame.sunEclipse();
        float sunR = Mth.lerp(se, 1.0F, 0.92F);
        float sunG = Mth.lerp(se, 0.72F, 0.14F);
        float sunB = Mth.lerp(se, 0.22F, 0.16F);
        emitBillboardQuad(add, CosmicOpeningTimeline.SUN_CENTER, right, up, 29.0F,
                argb(0.26F * alpha, sunR, sunG, sunB));
        emitBillboardQuad(add, CosmicOpeningTimeline.SUN_CENTER, right, up, 41.0F,
                argb(0.11F * alpha, sunR, sunG * 0.7F, sunB));

        // 8-ray Minecraft angular blood-crimson eclipse god rays behind colossal Sun
        if (se > 0.22F) {
            float rayAlpha = CosmicOpeningTimeline.smoothstep(0.22F, 0.75F, se) * alpha;
            for (int i = 0; i < 8; i++) {
                double a = (i / 8.0) * Mth.TWO_PI + frame.timeSec() * 0.12;
                Vec3 dir = right.scale(Math.cos(a)).add(up.scale(Math.sin(a)));
                Vec3 perp = right.scale(-Math.sin(a)).add(up.scale(Math.cos(a)));
                float reach = 36.0F + 14.0F * ((i % 2 == 0) ? 1.0F : 0.6F) * se;
                Vec3 baseL = CosmicOpeningTimeline.SUN_CENTER.add(dir.scale(15.0)).add(perp.scale(-3.8));
                Vec3 baseR = CosmicOpeningTimeline.SUN_CENTER.add(dir.scale(15.0)).add(perp.scale(3.8));
                Vec3 tipL = CosmicOpeningTimeline.SUN_CENTER.add(dir.scale(reach)).add(perp.scale(-0.7));
                Vec3 tipR = CosmicOpeningTimeline.SUN_CENTER.add(dir.scale(reach)).add(perp.scale(0.7));
                int baseCol = argb(0.32F * rayAlpha, 0.95F, 0.12F, 0.18F);
                int tipCol = argb(0.0F, 0.95F, 0.12F, 0.18F);
                emitGradQuad(add, baseL, baseR, tipR, tipL, baseCol, baseCol, tipCol, tipCol);
            }
        }

        // Meteorite atmospheric bow flare
        if (frame.meteorVisible()) {
            emitBillboardQuad(add, frame.meteorPos(), right, up, 2.8F, argb(0.32F * alpha, 0.96F, 0.16F, 0.22F));
        }

        float me = frame.moonEclipse();
        if (me > 0.05F) {
            emitBillboardQuad(add, CosmicOpeningTimeline.MOON_CENTER, right, up, 1.35F,
                    argb(0.24F * me * alpha, 0.90F, 0.12F, 0.18F));
        }

        float inf = frame.earthInfection();
        emitBillboardQuad(add, CosmicOpeningTimeline.EARTH_CENTER, right, up, 4.2F,
                argb(0.20F * alpha, Mth.lerp(inf, 0.24F, 0.85F), Mth.lerp(inf, 0.62F, 0.12F), Mth.lerp(inf, 1.0F, 0.20F)));

        drawBuilt(add);

        // Normal alpha blend for shockwaves, orbits, Earth atmosphere, polar aurora, storm vortex & cloud dive
        RenderSystem.defaultBlendFunc();
        BufferBuilder trans = Tesselator.getInstance().getBuilder();
        trans.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);

        if (frame.orbitGuideAlpha() > 0.01F) {
            emitSolarSystemOrbitGuides(trans, frame.orbitGuideAlpha() * alpha);
        }

        // 3 staggered square shockwave rings expanding from the Sun meteorite impact crater
        if (frame.sunImpactWave() > 0.005F && frame.sunImpactWave() < 0.99F) {
            Vec3 impactWorld = CosmicOpeningTimeline.SUN_CENTER.add(
                    CosmicOpeningTimeline.rotatePlanetLocal(CosmicOpeningTimeline.METEOR_IMPACT_LOCAL, frame.timeSec() * 0.05, 0.0));
            Vec3 normal = impactWorld.subtract(CosmicOpeningTimeline.SUN_CENTER).normalize();
            Vec3[] basis = ApexSkyGeometry.basisAround(normal);
            for (int w = 0; w < 3; w++) {
                float localP = Mth.clamp((frame.sunImpactWave() - w * 0.12F) / 0.72F, 0.0F, 1.0F);
                if (localP <= 0.01F || localP >= 0.99F) continue;
                float r = Mth.lerp(localP, 1.2F, 26.0F);
                float waveA = (1.0F - localP) * 0.78F * alpha;
                int wCol = (w == 0) ? argb(waveA, 1.0F, 0.82F, 0.28F) : argb(waveA, 0.94F, 0.14F, 0.18F);
                emitSquareRing(trans, impactWorld.add(normal.scale(0.8 + localP * 3.5)),
                        basis[0], basis[1], r, 0.48F, wCol);
            }
        }

        // Lunar impact crimson shockwave ring
        if (frame.moonImpactWave() > 0.005F && frame.moonImpactWave() < 0.99F) {
            float mw = frame.moonImpactWave();
            float r = Mth.lerp(mw, 0.65F, 3.2F);
            emitSquareRing(trans, CosmicOpeningTimeline.MOON_CENTER, right, up, r, 0.08F,
                    argb((1.0F - mw) * 0.75F * alpha, 0.96F, 0.16F, 0.22F));
        }

        // Voxel Earth atmosphere shell + Polar Aurora ribbons + Viral Storm Vortex
        int atmoCol = argb(0.16F * alpha, Mth.lerp(inf, 0.30F, 0.82F), Mth.lerp(inf, 0.68F, 0.14F), Mth.lerp(inf, 1.0F, 0.22F));
        emitRotatedBox(trans, CosmicOpeningTimeline.EARTH_CENTER,
                CosmicOpeningTimeline.EARTH_HALF * 1.22,
                frame.earthRotY(), CosmicOpeningTimeline.EARTH_TILT_RAD, atmoCol);

        emitEarthPolarAuroras(trans, frame, alpha);
        if (inf > 0.15F) {
            emitEarthStormVortex(trans, frame, alpha);
        }

        // Tactical lock-on brackets on Earth during ticks 158..198
        if (frame.ticks() >= 158.0F && frame.ticks() <= 200.0F) {
            float lockA = CosmicOpeningTimeline.smoothstep(158.0F, 166.0F, frame.ticks())
                    * (1.0F - CosmicOpeningTimeline.smoothstep(192.0F, 200.0F, frame.ticks()));
            float shrink = Mth.lerp(CosmicOpeningTimeline.smoothstep(158.0F, 178.0F, frame.ticks()), 3.2F, 1.55F);
            Vec3 lockCenter = CosmicOpeningTimeline.EARTH_CENTER.add(0.0, 0.18, CosmicOpeningTimeline.EARTH_HALF + 0.50);
            int lockCol = argb(0.75F * lockA * alpha, 0.96F, 0.18F, 0.22F);
            emitTargetingBrackets(trans, lockCenter, right, up, shrink, 0.075F, lockCol);
        }

        // 3D square Minecraft cloud slabs rushing past during atmospheric dive
        if (frame.diveProgress() > 0.05F) {
            float d = frame.diveProgress();
            Vec3 diveStart = new Vec3(0.7, 1.15, 85.4);
            Vec3 diveEnd = CosmicOpeningTimeline.EARTH_CENTER.add(0.0, 0.20, CosmicOpeningTimeline.EARTH_HALF + 0.25);
            for (int i = 0; i < 36; i++) {
                float slot = i / 36.0F;
                float u = Mth.clamp(0.15F + slot * 0.85F, 0.0F, 1.0F);
                Vec3 center = diveStart.lerp(diveEnd, u);
                double spread = 0.65 + (1.0 - slot) * 2.1;
                double ang = i * 2.39996;
                Vec3 offset = right.scale(Math.cos(ang) * spread).add(up.scale(Math.sin(ang) * spread));
                float slabAlpha = alpha * CosmicOpeningTimeline.smoothstep(0.05F, 0.55F, d) * 0.72F;
                float tone = (i % 3 == 0) ? 0.52F : 0.86F;
                int cCol = argb(slabAlpha, tone, Mth.lerp(inf, tone, 0.36F), Mth.lerp(inf, tone, 0.38F));
                emitBox(trans, center.add(offset), 0.64 + (i % 4) * 0.26, 0.11, 0.64 + (i % 3) * 0.24, cCol);
            }
        }

        drawBuilt(trans);
    }

    private static void emitEarthPolarAuroras(BufferBuilder out, CosmicOpeningTimeline.Frame frame, float alpha) {
        Vec3 c = CosmicOpeningTimeline.EARTH_CENTER;
        double half = CosmicOpeningTimeline.EARTH_HALF;
        double rotY = frame.earthRotY();
        double tiltZ = CosmicOpeningTimeline.EARTH_TILT_RAD;
        float inf = frame.earthInfection();
        float time = frame.timeSec();

        float ar = Mth.lerp(inf, 0.22F, 0.94F);
        float ag = Mth.lerp(inf, 0.92F, 0.16F);
        float ab = Mth.lerp(inf, 0.66F, 0.28F);

        for (int pole = -1; pole <= 1; pole += 2) {
            int segs = 12;
            double ringR = half * 0.68;
            double yBase = pole * (half * 1.08);
            for (int s = 0; s < segs; s++) {
                double a0 = (s / (double) segs) * Mth.TWO_PI + time * 0.25 * pole;
                double a1 = ((s + 1) / (double) segs) * Mth.TWO_PI + time * 0.25 * pole;
                double h0 = 0.24 + 0.12 * Math.sin(time * 2.8 + s * 1.1);
                double h1 = 0.24 + 0.12 * Math.sin(time * 2.8 + (s + 1) * 1.1);
                Vec3 p0 = CosmicOpeningTimeline.rotatePlanetLocal(new Vec3(Math.cos(a0) * ringR, yBase, Math.sin(a0) * ringR), rotY, tiltZ).add(c);
                Vec3 p1 = CosmicOpeningTimeline.rotatePlanetLocal(new Vec3(Math.cos(a1) * ringR, yBase, Math.sin(a1) * ringR), rotY, tiltZ).add(c);
                Vec3 p2 = CosmicOpeningTimeline.rotatePlanetLocal(new Vec3(Math.cos(a1) * ringR, yBase + pole * h1, Math.sin(a1) * ringR), rotY, tiltZ).add(c);
                Vec3 p3 = CosmicOpeningTimeline.rotatePlanetLocal(new Vec3(Math.cos(a0) * ringR, yBase + pole * h0, Math.sin(a0) * ringR), rotY, tiltZ).add(c);
                int botCol = argb(0.45F * alpha, ar, ag, ab);
                int topCol = argb(0.04F * alpha, ar, ag, ab);
                emitGradQuad(out, p0, p1, p2, p3, botCol, botCol, topCol, topCol);
            }
        }
    }

    private static void emitEarthStormVortex(BufferBuilder out, CosmicOpeningTimeline.Frame frame, float alpha) {
        float inf = frame.earthInfection();
        float time = frame.timeSec();
        float vortexA = CosmicOpeningTimeline.smoothstep(0.15F, 0.55F, inf) * 0.72F * alpha;
        Vec3 epi = CosmicOpeningTimeline.EARTH_CENTER.add(
                CosmicOpeningTimeline.rotatePlanetLocal(
                        new Vec3(0.15, 0.12, CosmicOpeningTimeline.EARTH_HALF * 1.16),
                        frame.earthRotY(), CosmicOpeningTimeline.EARTH_TILT_RAD));
        Vec3 normal = epi.subtract(CosmicOpeningTimeline.EARTH_CENTER).normalize();
        Vec3[] basis = ApexSkyGeometry.basisAround(normal);

        for (int i = 0; i < 24; i++) {
            double arm = (i % 3) * (Mth.TWO_PI / 3.0);
            double u = (i / 24.0);
            double ang = arm + u * Math.PI * 2.2 - time * 3.6;
            double r = 0.25 + u * 1.45 * inf;
            Vec3 p = epi.add(basis[0].scale(Math.cos(ang) * r)).add(basis[1].scale(Math.sin(ang) * r));
            int col = (i % 2 == 0) ? argb(vortexA, 0.82F, 0.10F, 0.14F) : argb(vortexA, 0.08F, 0.03F, 0.06F);
            emitBox(out, p, 0.16, 0.04, 0.12, col);
        }
    }

    private static void emitSolarSystemOrbitGuides(BufferBuilder out, float alpha) {
        int ringCol = argb(0.24F * alpha, 0.55F, 0.72F, 0.95F);
        int earthRingCol = argb(0.42F * alpha, 0.35F, 0.82F, 1.00F);
        emitOrbitCircle(out, CosmicOpeningTimeline.SUN_CENTER, 30.0, 0.22, ringCol);
        emitOrbitCircle(out, CosmicOpeningTimeline.SUN_CENTER, 46.0, 0.26, ringCol);
        emitOrbitCircle(out, CosmicOpeningTimeline.SUN_CENTER, 78.0, 0.36, earthRingCol);
        emitOrbitCircle(out, CosmicOpeningTimeline.SUN_CENTER, 103.6, 0.34, ringCol);
        emitOrbitCircle(out, CosmicOpeningTimeline.SUN_CENTER, 137.4, 0.42, ringCol);
        double moonOrbitR = CosmicOpeningTimeline.MOON_CENTER.distanceTo(CosmicOpeningTimeline.EARTH_CENTER);
        emitOrbitCircle(out, CosmicOpeningTimeline.EARTH_CENTER, moonOrbitR, 0.14, earthRingCol);
    }

    private static void emitOrbitCircle(BufferBuilder out, Vec3 center, double radius, double halfWidth, int col) {
        int segs = 48;
        for (int i = 0; i < segs; i++) {
            double a0 = (i / (double) segs) * Mth.TWO_PI;
            double a1 = ((i + 1) / (double) segs) * Mth.TWO_PI;
            double c0 = Math.cos(a0), s0 = Math.sin(a0);
            double c1 = Math.cos(a1), s1 = Math.sin(a1);
            double rIn = radius - halfWidth;
            double rOut = radius + halfWidth;
            Vec3 p0 = center.add(c0 * rIn, 0.0, s0 * rIn);
            Vec3 p1 = center.add(c0 * rOut, 0.0, s0 * rOut);
            Vec3 p2 = center.add(c1 * rOut, 0.0, s1 * rOut);
            Vec3 p3 = center.add(c1 * rIn, 0.0, s1 * rIn);
            emitQuad(out, p0, p1, p2, p3, col);
        }
    }

    private static void renderScreenOverlays(CosmicOpeningTimeline.Frame frame) {
        mvIdentity();
        RenderSystem.setProjectionMatrix(new Matrix4f().setOrtho(0.0F, 1.0F, 1.0F, 0.0F, -1.0F, 1.0F),
                VertexSorting.ORTHOGRAPHIC_Z);
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        BufferBuilder mesh = Tesselator.getInstance().getBuilder();
        mesh.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
        Matrix4f id = new Matrix4f();

        float wipeAlpha = frame.cloudWipeAlpha();
        float timeSec = frame.timeSec();

        // Blocky orange-crimson atmospheric re-entry plasma flames licking screen edges
        if (frame.plasmaHeat() > 0.005F) {
            float heat = frame.plasmaHeat();
            for (int i = 0; i < 20; i++) {
                float u = i / 20.0F;
                float flicker = 0.55F + 0.45F * Mth.sin(timeSec * 22.0F + i * 2.1F);
                float depth = (0.06F + 0.09F * flicker) * heat;
                int col = (i % 2 == 0)
                        ? argb(heat * 0.42F * flicker, 1.0F, 0.44F, 0.12F)
                        : argb(heat * 0.38F * flicker, 0.92F, 0.12F, 0.16F);
                emitRect(mesh, id, u, 0.0F, u + 0.055F, depth, col);
                emitRect(mesh, id, u, 1.0F - depth, u + 0.055F, 1.0F, col);
            }
            for (int i = 0; i < 12; i++) {
                float v = i / 12.0F;
                float flicker = 0.55F + 0.45F * Mth.cos(timeSec * 19.0F + i * 1.7F);
                float depth = (0.045F + 0.065F * flicker) * heat;
                int col = argb(heat * 0.36F * flicker, 1.0F, 0.28F, 0.14F);
                emitRect(mesh, id, 0.0F, v, depth, v + 0.088F, col);
                emitRect(mesh, id, 1.0F - depth, v, 1.0F, v + 0.088F, col);
            }
        }

        if (wipeAlpha > 0.005F) {
            int veilCol = argb(wipeAlpha * 0.86F, 0.16F, 0.12F, 0.16F);
            emitTri(mesh, id, 0, 0, 0, veilCol, 0, 1, 0, veilCol, 1, 1, 0, veilCol);
            emitTri(mesh, id, 0, 0, 0, veilCol, 1, 1, 0, veilCol, 1, 0, 0, veilCol);

            for (int i = 0; i < 24; i++) {
                float a = i * 0.2618F + timeSec * 0.15F;
                float r = 0.08F + (i % 5) * 0.11F * (1.15F - wipeAlpha * 0.45F);
                float cx = 0.5F + Mth.cos(a) * r;
                float cy = 0.5F + Mth.sin(a) * r * 0.72F;
                float hw = 0.16F + (i % 4) * 0.06F;
                float hh = 0.10F + (i % 3) * 0.05F;
                float shade = 0.45F + 0.45F * ((i % 3) / 2.0F);
                int cCol = argb(wipeAlpha * 0.75F, shade, shade * 0.78F, shade * 0.82F);
                emitRect(mesh, id, cx - hw, cy - hh, cx + hw, cy + hh, cCol);
            }

            for (int i = 0; i < 28; i++) {
                float a = (i / 28.0F) * Mth.TWO_PI + 0.11F;
                float ca = Mth.cos(a);
                float sa = Mth.sin(a);
                float r0 = 0.22F + (i % 3) * 0.06F;
                float r1 = 0.76F;
                float px = -sa * 0.004F;
                float py = ca * 0.004F;
                int innerCol = argb(0.0F, 0.96F, 0.26F, 0.28F);
                int outerCol = argb(wipeAlpha * 0.45F, 0.96F, 0.30F, 0.32F);
                emitTri(mesh, id,
                        0.5F + ca * r0 - px, 0.5F + sa * r0 - py, 0, innerCol,
                        0.5F + ca * r1 - px * 2.5F, 0.5F + sa * r1 - py * 2.5F, 0, outerCol,
                        0.5F + ca * r1 + px * 2.5F, 0.5F + sa * r1 + py * 2.5F, 0, outerCol);
            }
        }

        if (frame.cutFlash() > 0.005F) {
            float a = Math.min(0.32F, frame.cutFlash() * 0.75F);
            emitRect(mesh, id, 0.0F, 0.0F, 1.0F, 1.0F, argb(a * 0.45F, 0.85F, 0.16F, 0.20F));
            emitRect(mesh, id, 0.0F, 0.485F, 1.0F, 0.515F, argb(a, 1.0F, 0.45F, 0.45F));
        }

        if (frame.sunImpactFlash() > 0.005F) {
            emitRect(mesh, id, 0, 0, 1, 1, argb(frame.sunImpactFlash() * 0.58F, 1.0F, 0.62F, 0.24F));
        }

        if (frame.reentryFlash() > 0.005F) {
            emitRect(mesh, id, 0, 0, 1, 1, argb(frame.reentryFlash() * 0.55F, 0.95F, 0.38F, 0.36F));
        }

        drawBuilt(mesh);
    }

    private static void emitSquareRing(BufferBuilder out, Vec3 center, Vec3 right, Vec3 up,
                                       float radius, float halfWidth, int col) {
        float rIn = Math.max(0.05F, radius - halfWidth);
        float rOut = radius + halfWidth;
        Vec3[] inC = {
                center.add(right.scale(-rIn)).add(up.scale(-rIn)),
                center.add(right.scale(rIn)).add(up.scale(-rIn)),
                center.add(right.scale(rIn)).add(up.scale(rIn)),
                center.add(right.scale(-rIn)).add(up.scale(rIn))
        };
        Vec3[] outC = {
                center.add(right.scale(-rOut)).add(up.scale(-rOut)),
                center.add(right.scale(rOut)).add(up.scale(-rOut)),
                center.add(right.scale(rOut)).add(up.scale(rOut)),
                center.add(right.scale(-rOut)).add(up.scale(rOut))
        };
        for (int s = 0; s < 4; s++) {
            int n = (s + 1) & 3;
            emitQuad(out, inC[s], inC[n], outC[n], outC[s], col);
        }
    }

    private static void emitTargetingBrackets(BufferBuilder out, Vec3 center, Vec3 right, Vec3 up,
                                              float radius, float thickness, int col) {
        float arm = radius * 0.36F;
        for (int sx = -1; sx <= 1; sx += 2) {
            for (int sy = -1; sy <= 1; sy += 2) {
                Vec3 corner = center.add(right.scale(sx * radius)).add(up.scale(sy * radius));
                Vec3 hInner = corner.add(right.scale(-sx * arm));
                Vec3 vInner = corner.add(up.scale(-sy * arm));
                emitThickLine(out, corner, hInner, up, thickness, col);
                emitThickLine(out, corner, vInner, right, thickness, col);
            }
        }
    }

    private static void emitThickLine(BufferBuilder out, Vec3 a, Vec3 b, Vec3 perp, float halfW, int col) {
        Vec3 off = perp.scale(halfW);
        emitQuad(out, a.subtract(off), b.subtract(off), b.add(off), a.add(off), col);
    }

    private static void emitBillboardQuad(BufferBuilder out, Vec3 center, Vec3 right, Vec3 up, float halfSize, int col) {
        Vec3 r = right.scale(halfSize);
        Vec3 u = up.scale(halfSize);
        emitQuad(out,
                center.subtract(r).subtract(u),
                center.add(r).subtract(u),
                center.add(r).add(u),
                center.subtract(r).add(u),
                col);
    }

    private static void emitAxisCube(BufferBuilder out, Vec3 center, double half, int col) {
        emitBox(out, center, half, half, half, col);
    }

    private static void emitBox(BufferBuilder out, Vec3 c, double hx, double hy, double hz, int col) {
        int side = darken(col, 0.82F);
        int bot = darken(col, 0.68F);
        emitQuad(out, c.add(-hx, hy, -hz), c.add(hx, hy, -hz), c.add(hx, hy, hz), c.add(-hx, hy, hz), col);
        emitQuad(out, c.add(-hx, -hy, hz), c.add(hx, -hy, hz), c.add(hx, -hy, -hz), c.add(-hx, -hy, -hz), bot);
        emitQuad(out, c.add(-hx, -hy, hz), c.add(hx, -hy, hz), c.add(hx, hy, hz), c.add(-hx, hy, hz), col);
        emitQuad(out, c.add(hx, -hy, -hz), c.add(-hx, -hy, -hz), c.add(-hx, hy, -hz), c.add(hx, hy, -hz), side);
        emitQuad(out, c.add(-hx, -hy, -hz), c.add(-hx, -hy, hz), c.add(-hx, hy, hz), c.add(-hx, hy, -hz), side);
        emitQuad(out, c.add(hx, -hy, hz), c.add(hx, -hy, -hz), c.add(hx, hy, -hz), c.add(hx, hy, hz), side);
    }

    private static void emitRotatedBox(BufferBuilder out, Vec3 center, double half, double rotY, double tiltZ, int col) {
        for (int face = 0; face < 6; face++) {
            Vec3 p0 = cubeFacePoint(face, -1.0F, -1.0F, half, rotY, tiltZ).add(center);
            Vec3 p1 = cubeFacePoint(face, 1.0F, -1.0F, half, rotY, tiltZ).add(center);
            Vec3 p2 = cubeFacePoint(face, 1.0F, 1.0F, half, rotY, tiltZ).add(center);
            Vec3 p3 = cubeFacePoint(face, -1.0F, 1.0F, half, rotY, tiltZ).add(center);
            emitQuad(out, p0, p1, p2, p3, col);
        }
    }

    private static Vec3 cubeFacePoint(int face, float u, float v, double half, double rotY, double tiltZ) {
        Vec3 local = faceCoord(face, u, v, half);
        return CosmicOpeningTimeline.rotatePlanetLocal(local, rotY, tiltZ);
    }

    private static Vec3 faceCoord(int face, float u, float v, double half) {
        return switch (face) {
            case 0 -> new Vec3(u * half, v * half, half);
            case 1 -> new Vec3(-u * half, v * half, -half);
            case 2 -> new Vec3(half, v * half, -u * half);
            case 3 -> new Vec3(-half, v * half, u * half);
            case 4 -> new Vec3(u * half, half, -v * half);
            default -> new Vec3(u * half, -half, v * half);
        };
    }

    private static Vec3 faceNormal(int face) {
        return switch (face) {
            case 0 -> new Vec3(0, 0, 1);
            case 1 -> new Vec3(0, 0, -1);
            case 2 -> new Vec3(1, 0, 0);
            case 3 -> new Vec3(-1, 0, 0);
            case 4 -> new Vec3(0, 1, 0);
            default -> new Vec3(0, -1, 0);
        };
    }

    private static void emitQuad(BufferBuilder out, Vec3 a, Vec3 b, Vec3 c, Vec3 d, int col) {
        emitPosTri(out, a, b, c, col);
        emitPosTri(out, a, c, d, col);
    }

    private static void emitGradQuad(BufferBuilder out, Vec3 a, Vec3 b, Vec3 c, Vec3 d,
                                     int ca, int cb, int cc, int cd) {
        out.vertex((float) a.x, (float) a.y, (float) a.z).color(ca).endVertex();
        out.vertex((float) b.x, (float) b.y, (float) b.z).color(cb).endVertex();
        out.vertex((float) c.x, (float) c.y, (float) c.z).color(cc).endVertex();
        out.vertex((float) a.x, (float) a.y, (float) a.z).color(ca).endVertex();
        out.vertex((float) c.x, (float) c.y, (float) c.z).color(cc).endVertex();
        out.vertex((float) d.x, (float) d.y, (float) d.z).color(cd).endVertex();
    }

    private static void emitPosTri(BufferBuilder out, Vec3 a, Vec3 b, Vec3 c, int col) {
        out.vertex((float) a.x, (float) a.y, (float) a.z).color(col).endVertex();
        out.vertex((float) b.x, (float) b.y, (float) b.z).color(col).endVertex();
        out.vertex((float) c.x, (float) c.y, (float) c.z).color(col).endVertex();
    }

    private static void emitTexTri(BufferBuilder out,
                                   Vec3 a, float ua, float va,
                                   Vec3 b, float ub, float vb,
                                   Vec3 c, float uc, float vc, int col) {
        out.vertex((float) a.x, (float) a.y, (float) a.z).uv(ua, va).color(col).endVertex();
        out.vertex((float) b.x, (float) b.y, (float) b.z).uv(ub, vb).color(col).endVertex();
        out.vertex((float) c.x, (float) c.y, (float) c.z).uv(uc, vc).color(col).endVertex();
    }

    private static void emitTri(BufferBuilder b, Matrix4f m,
                                float x1, float y1, float z1, int c1,
                                float x2, float y2, float z2, int c2,
                                float x3, float y3, float z3, int c3) {
        b.vertex(m, x1, y1, z1).color(c1).endVertex();
        b.vertex(m, x2, y2, z2).color(c2).endVertex();
        b.vertex(m, x3, y3, z3).color(c3).endVertex();
    }

    private static void emitRect(BufferBuilder b, Matrix4f m, float x0, float y0, float x1, float y1, int col) {
        emitTri(b, m, x0, y0, 0, col, x0, y1, 0, col, x1, y1, 0, col);
        emitTri(b, m, x0, y0, 0, col, x1, y1, 0, col, x1, y0, 0, col);
    }

    private static void drawBuilt(BufferBuilder mesh) {
        BufferBuilder.RenderedBuffer built = mesh.endOrDiscardIfEmpty();
        if (built != null) {
            BufferUploader.drawWithShader(built);
        }
    }

    private static void mvIdentity() {
        PoseStack mv = RenderSystem.getModelViewStack();
        mv.setIdentity();
        RenderSystem.applyModelViewMatrix();
    }

    private static double[] scaleWidths(double[] src, double mul) {
        double[] out = new double[src.length];
        for (int i = 0; i < src.length; i++) out[i] = src[i] * mul;
        return out;
    }

    private static float smoothstep(float e0, float e1, float x) {
        return CosmicOpeningTimeline.smoothstep(e0, e1, x);
    }

    private static int darken(int argb, float mul) {
        int a = (argb >>> 24) & 0xFF;
        int r = Mth.clamp(Math.round(((argb >>> 16) & 0xFF) * mul), 0, 255);
        int g = Mth.clamp(Math.round(((argb >>> 8) & 0xFF) * mul), 0, 255);
        int b = Mth.clamp(Math.round((argb & 0xFF) * mul), 0, 255);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static int argb(float a, float r, float g, float b) {
        int ia = Mth.clamp(Math.round(a * 255.0F), 0, 255);
        int ir = Mth.clamp(Math.round(r * 255.0F), 0, 255);
        int ig = Mth.clamp(Math.round(g * 255.0F), 0, 255);
        int ib = Mth.clamp(Math.round(b * 255.0F), 0, 255);
        return (ia << 24) | (ir << 16) | (ig << 8) | ib;
    }

    private static float hash3(int seed) {
        int n = seed * 0x27d4eb2d;
        n = (n ^ (n >>> 15)) * 0x85ebca6b;
        n = n ^ (n >>> 13);
        return ((n & 0x7FFFFFFF) % 10000) / 10000.0F;
    }

    private static float[][] buildStarTable() {
        float[][] table = new float[STAR_COUNT][9];
        for (int i = 0; i < STAR_COUNT; i++) {
            double theta = hash3(i * 11 + 3) * Math.PI * 2.0;
            double zCos = hash3(i * 17 + 7) * 2.0 - 1.0;
            double rHoriz = Math.sqrt(Math.max(0.0, 1.0 - zCos * zCos));
            double dist = 240.0 + hash3(i * 23 + 13) * 70.0;
            table[i][0] = (float) (rHoriz * Math.cos(theta) * dist);
            table[i][1] = (float) (zCos * dist);
            table[i][2] = (float) (rHoriz * Math.sin(theta) * dist + 40.0);
            table[i][3] = 0.28F + hash3(i * 31 + 19) * 0.45F;
            table[i][4] = hash3(i * 37 + 5) * 3.0F;
            table[i][5] = 0.55F + hash3(i * 41 + 29) * 0.45F;
            int tint = i % 6;
            if (tint == 0) {
                table[i][6] = 1.0F; table[i][7] = 0.88F; table[i][8] = 0.68F;
            } else if (tint == 1) {
                table[i][6] = 0.72F; table[i][7] = 0.86F; table[i][8] = 1.0F;
            } else if (tint == 2) {
                table[i][6] = 1.0F; table[i][7] = 0.72F; table[i][8] = 0.75F;
            } else {
                table[i][6] = 0.96F; table[i][7] = 0.96F; table[i][8] = 1.0F;
            }
        }
        return table;
    }

    private static float[][] buildCloudSlabTable() {
        float[][] slabs = new float[18][4];
        for (int i = 0; i < slabs.length; i++) {
            slabs[i][0] = hash3(i * 29 + 11) * Mth.TWO_PI;
            slabs[i][1] = (hash3(i * 43 + 7) - 0.5F) * 1.45F;
            slabs[i][2] = 0.32F + hash3(i * 53 + 3) * 0.36F;
            slabs[i][3] = hash3(i * 61 + 17);
        }
        return slabs;
    }
}
