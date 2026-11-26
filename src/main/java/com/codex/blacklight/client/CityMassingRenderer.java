package com.codex.blacklight.client;

import com.codex.blacklight.city.CityTravel;
import com.codex.blacklight.city.LosAngelesMap;
import com.codex.blacklight.config.BattlefieldVisualConfig;
import com.codex.blacklight.network.TheaterSkylinePayload;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

/**
 * Original offline-baked City Massing LOD skyline renderer for Futian and Los Angeles.
 * Renders crisp architectural silhouettes ONLY outside loaded real chunks with smooth fog/skirt
 * handoff, widened far clip plane (up to 1600 blocks), Distant Horizons soft-compatibility,
 * living district power/blackout night lights, and immediate VRAM release when toggled OFF.
 */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class CityMassingRenderer {
    private static VertexBuffer staticBuffer;
    private static int builtChunkX = Integer.MIN_VALUE;
    private static int builtChunkZ = Integer.MIN_VALUE;
    private static int builtRenderDist = -1;
    private static int builtMaxDist = -1;
    private static int builtSkylineRev = -1;
    private static boolean builtNight;
    private static boolean builtLivingLights;
    private static String builtDim = "";
    private static int lastQuadCount;

    static {
        BattlefieldVisualConfig.addChangeListener(CityMassingRenderer::onConfigChanged);
    }

    private CityMassingRenderer() {}

    public static int lastQuadCount() { return lastQuadCount; }
    public static boolean hasAllocatedBuffer() { return staticBuffer != null; }
    /** Pure day/night classifier for ClientLevel.getSkyDarken (1.0 = noon daylight, ~0.2 = midnight). */
    public static boolean isNightSkyDarken(float skyDarken) { return skyDarken < 0.55F; }

    public static void onConfigChanged() {
        var mc = Minecraft.getInstance();
        if (mc != null) {
            mc.execute(() -> {
                if (!isActiveNow()) {
                    releaseGpuResources();
                } else {
                    invalidateMesh();
                }
            });
        }
    }

    public static void invalidateMesh() {
        builtChunkX = Integer.MIN_VALUE;
        builtChunkZ = Integer.MIN_VALUE;
        builtSkylineRev = -1;
    }

    /** Immediately frees GPU VertexBuffer memory so disabled users pay zero VRAM cost. */
    public static void releaseGpuResources() {
        if (staticBuffer != null) {
            try { staticBuffer.close(); } catch (Throwable ignored) {}
            staticBuffer = null;
        }
        invalidateMesh();
        lastQuadCount = 0;
    }

    public static boolean isActiveNow() {
        if (!BattlefieldVisualConfig.isLoaded()) return false;
        if (BattlefieldVisualConfig.PRESET.get() == BattlefieldVisualConfig.QualityPreset.OFF) return false;
        return DistantHorizonsCompat.shouldRenderCityMassing(
                BattlefieldVisualConfig.MASSING_MODE.get(),
                BattlefieldVisualConfig.DH_POLICY.get());
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_SKY) return;
        if (!isActiveNow()) {
            if (staticBuffer != null) releaseGpuResources();
            return;
        }
        var mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null) {
            if (staticBuffer != null) releaseGpuResources();
            return;
        }

        boolean futian = CityMassingData.isFutianDimension(level.dimension().location());
        boolean worldLa = level.dimension().equals(CityTravel.WORLD)
                && LosAngelesMap.inside(mc.player.getBlockX(), mc.player.getBlockZ());
        if (!futian && !worldLa) {
            if (staticBuffer != null) releaseGpuResources();
            return;
        }

        var grid = futian ? CityMassingData.futian() : CityMassingData.losAngeles();
        if (grid == null) return;

        int maxDist = BattlefieldVisualConfig.MASSING_DISTANCE.get();
        int renderDist = mc.options.getEffectiveRenderDistance();
        int pcx = mc.player.chunkPosition().x;
        int pcz = mc.player.chunkPosition().z;
        // ClientLevel.getSkyDarken returns 1.0F at bright noon and ~0.2F at midnight.
        float skyDarken = level.getSkyDarken(event.getPartialTick().getGameTimeDeltaPartialTick(false));
        boolean night = isNightSkyDarken(skyDarken);
        boolean livingLights = BattlefieldVisualConfig.LIVING_SKYLINE_LIGHTS.get();
        int skylineRev = CityMassingData.skylineRevision();
        String dimKey = level.dimension().location().toString();

        boolean needsRebuild = staticBuffer == null
                || !dimKey.equals(builtDim)
                || Math.abs(pcx - builtChunkX) >= 2
                || Math.abs(pcz - builtChunkZ) >= 2
                || renderDist != builtRenderDist
                || maxDist != builtMaxDist
                || skylineRev != builtSkylineRev
                || night != builtNight
                || livingLights != builtLivingLights;

        if (needsRebuild) {
            rebuildMesh(level, grid, pcx, pcz, renderDist, maxDist, night, livingLights,
                    CityMassingData.skyline(), futian ? 0 : 0);
            builtDim = dimKey;
            builtChunkX = pcx;
            builtChunkZ = pcz;
            builtRenderDist = renderDist;
            builtMaxDist = maxDist;
            builtSkylineRev = skylineRev;
            builtNight = night;
            builtLivingLights = livingLights;
        }
        if (staticBuffer == null || lastQuadCount == 0) return;

        var cam = event.getCamera().getPosition();
        Matrix4f savedProj = new Matrix4f(RenderSystem.getProjectionMatrix());
        VertexSorting savedSorting = RenderSystem.getVertexSorting();
        boolean wasDepth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean wasBlend = GL11.glIsEnabled(GL11.GL_BLEND);

        try {
            // Widen far clip plane using live FOV/aspect from event.getProjectionMatrix() so sprint/Prototype FOV punches stay locked.
            Matrix4f liveProj = event.getProjectionMatrix();
            float m11 = Math.max(0.01F, liveProj.m11());
            float m00 = Math.max(0.01F, liveProj.m00());
            float fovRad = (float) (2.0 * Math.atan(1.0 / m11));
            float aspect = m11 / m00;
            Matrix4f wideProj = new Matrix4f().setPerspective(fovRad, aspect, 4.0F, Math.max(maxDist + 320.0F, 2048.0F));
            RenderSystem.setProjectionMatrix(wideProj, savedSorting);

            // Vertices are stored in grid-local coordinates (0..width/depth); subtract camera in double precision to avoid float32 jitter in Los Angeles (~1.3e7).
            Matrix4f modelView = new Matrix4f(event.getModelViewMatrix());
            modelView.translate((float) (grid.originX() - cam.x), (float) -cam.y, (float) (grid.originZ() - cam.z));

            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            RenderSystem.disableCull();
            RenderSystem.setShader(GameRenderer::getPositionColorShader);

            staticBuffer.bind();
            staticBuffer.drawWithShader(modelView, wideProj, GameRenderer.getPositionColorShader());
            VertexBuffer.unbind();
        } finally {
            // Clear depth after AFTER_SKY massing so closer skyscrapers occlude farther ones,
            // while all real loaded chunks/trees/entities render cleanly in front with zero Z-fighting.
            RenderSystem.depthMask(true);
            RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
            RenderSystem.enableCull();
            RenderSystem.setProjectionMatrix(savedProj, savedSorting);
            if (wasDepth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            if (wasBlend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
        }
    }

    private static void rebuildMesh(ClientLevel level, CityMassingData.Grid grid, int pcx, int pcz,
                                    int renderDist, int maxDist, boolean night, boolean livingLights,
                                    TheaterSkylinePayload skyline, int yShift) {
        if (staticBuffer != null) {
            try { staticBuffer.close(); } catch (Throwable ignored) {}
            staticBuffer = null;
        }
        lastQuadCount = 0;

        double playerX = (pcx << 4) + 8.0;
        double playerZ = (pcz << 4) + 8.0;
        float minBlockDist = Math.max(72.0F, renderDist * 16.0F - 8.0F);
        double maxBlockDistSq = (double) maxDist * maxDist;
        float fogR = night ? 0.06F : 0.66F;
        float fogG = night ? 0.09F : 0.77F;
        float fogB = night ? 0.14F : 0.92F;
        if (skyline != null && skyline.crisisStage() >= 4) {
            fogR = Mth.lerp(0.45F, fogR, 0.34F);
            fogG = Mth.lerp(0.45F, fogG, 0.11F);
            fogB = Mth.lerp(0.45F, fogB, 0.12F);
        }

        BufferBuilder builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        int quads = 0;
        int cell = grid.cellSize();

        for (int gz = 0; gz < grid.gridD(); gz++) {
            int wz = grid.worldZ(gz);
            double dz = (wz + cell * 0.5) - playerZ;
            for (int gx = 0; gx < grid.gridW(); gx++) {
                int idx = gz * grid.gridW() + gx;
                int hOff = grid.heightOffset(idx);
                if (hOff <= 2) continue;

                int wx = grid.worldX(gx);
                double dx = (wx + cell * 0.5) - playerX;
                double d2 = dx * dx + dz * dz;
                if (d2 > maxBlockDistSq) continue;

                // Strictly mask out real loaded chunks so massing never overlaps or Z-fights real blocks.
                if (level.getChunkSource().hasChunk(wx >> 4, wz >> 4)) continue;

                float dist = (float) Math.sqrt(d2);
                float nearFade = Mth.clamp((dist - (minBlockDist - 12.0F)) / 42.0F, 0.0F, 1.0F);
                float farFade = 1.0F - Mth.clamp((dist - maxDist * 0.72F) / (maxDist * 0.28F), 0.0F, 1.0F);
                float alpha = nearFade * farFade * 0.94F;
                if (alpha <= 0.04F) continue;

                int districtId = grid.districtId(idx);
                int dState = skyline == null ? TheaterSkylinePayload.DISTRICT_GREEN : skyline.districtState(districtId);
                boolean darkZone = dState == TheaterSkylinePayload.DISTRICT_BLACKOUT
                        || dState == TheaterSkylinePayload.DISTRICT_RED
                        || dState == TheaterSkylinePayload.DISTRICT_CONTESTED;

                float baseShade = grid.shade(idx) / 255.0F;
                float lightScale = night ? (darkZone ? 0.18F : 0.34F) : (darkZone ? 0.64F : 0.94F);
                float r = baseShade * lightScale;
                float g = baseShade * lightScale * (grid.isNaval(idx) ? 1.02F : 1.00F);
                float b = baseShade * lightScale * (grid.isNaval(idx) ? 1.08F : 1.05F);

                if (dState == TheaterSkylinePayload.DISTRICT_RED) {
                    r = Math.min(1.0F, r + 0.09F);
                    g *= 0.78F;
                    b *= 0.78F;
                }

                float fogMix = Mth.clamp((dist - minBlockDist * 0.85F) / Math.max(140.0F, maxDist * 0.78F), 0.18F, 0.82F);
                r = Mth.lerp(fogMix, r, fogR);
                g = Mth.lerp(fogMix, g, fogG);
                b = Mth.lerp(fogMix, b, fogB);

                float y0 = grid.baseY() + yShift - 1.0F;
                float y1 = grid.baseY() + yShift + hOff;
                // Store vertices in grid-local coordinates (0..width/depth) to keep full float32 precision at high world coordinates.
                float x0 = gx * cell, x1 = x0 + cell;
                float z0 = gz * cell, z1 = z0 + cell;

                int topCol = argb(alpha, Math.min(1.0F, r * 1.12F), Math.min(1.0F, g * 1.12F), Math.min(1.0F, b * 1.12F));
                int sideX = argb(alpha, r * 0.92F, g * 0.92F, b * 0.95F);
                int sideZ = argb(alpha, r * 0.82F, g * 0.84F, b * 0.88F);

                // Top face + 4 crisp facade walls
                quad(builder, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, topCol);
                quad(builder, x0, y0, z0, x1, y0, z0, x1, y1, z0, x0, y1, z0, sideZ);
                quad(builder, x1, y0, z1, x0, y0, z1, x0, y1, z1, x1, y1, z1, sideZ);
                quad(builder, x0, y0, z1, x0, y0, z0, x0, y1, z0, x0, y1, z1, sideX);
                quad(builder, x1, y0, z0, x1, y0, z1, x1, y1, z1, x1, y1, z0, sideX);
                quads += 5;

                // Living War Skyline procedural night lights / blackout fires / aviation beacons
                if (livingLights) {
                    int hash = (gx * 73856093) ^ (gz * 19349663);
                    if (night && !darkZone && grid.hasCommercialLights(idx) && hOff >= 24 && (hash & 3) != 0) {
                        boolean warm = (hash & 4) == 0;
                        int winCol = argb(alpha * (1.0F - fogMix * 0.55F),
                                warm ? 0.98F : 0.62F, warm ? 0.82F : 0.88F, warm ? 0.48F : 0.98F);
                        float bandY = y0 + hOff * (0.45F + ((hash >>> 3) & 3) * 0.11F);
                        float bandH = Math.min(3.0F, hOff * 0.08F);
                        quad(builder, x0 - 0.05F, bandY, z0 - 0.05F, x1 + 0.05F, bandY, z0 - 0.05F,
                                x1 + 0.05F, bandY + bandH, z0 - 0.05F, x0 - 0.05F, bandY + bandH, z0 - 0.05F, winCol);
                        quad(builder, x1 + 0.05F, bandY, z1 + 0.05F, x0 - 0.05F, bandY, z1 + 0.05F,
                                x0 - 0.05F, bandY + bandH, z1 + 0.05F, x1 + 0.05F, bandY + bandH, z1 + 0.05F, winCol);
                        quads += 2;
                    } else if (darkZone && hOff >= 18 && (hash & 7) == 0) {
                        // Fire floors or crimson biomass glow inside blackout / red districts
                        boolean bio = dState == TheaterSkylinePayload.DISTRICT_RED;
                        int fireCol = argb(alpha * 0.90F, bio ? 0.92F : 1.0F, bio ? 0.18F : 0.46F, bio ? 0.22F : 0.10F);
                        float fy = y0 + hOff * 0.62F;
                        quad(builder, x0 - 0.08F, fy, z0 - 0.08F, x1 + 0.08F, fy, z0 - 0.08F,
                                x1 + 0.08F, fy + 3.2F, z0 - 0.08F, x0 - 0.08F, fy + 3.2F, z0 - 0.08F, fireCol);
                        quads++;
                    }
                    if (night && grid.hasBeacon(idx) && (gx & 3) == 0 && (gz & 3) == 0 && (!darkZone || grid.isNaval(idx))) {
                        int beaconCol = argb(alpha, 1.0F, 0.18F, 0.16F);
                        float cx = (x0 + x1) * 0.5F, cz = (z0 + z1) * 0.5F;
                        quad(builder, cx - 0.9F, y1 + 0.6F, cz, cx + 0.9F, y1 + 0.6F, cz,
                                cx + 0.9F, y1 + 2.4F, cz, cx - 0.9F, y1 + 2.4F, cz, beaconCol);
                        quads++;
                    }
                }
            }
        }

        if (quads == 0) return;
        MeshData mesh = builder.build();
        if (mesh == null) return;
        staticBuffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
        staticBuffer.bind();
        staticBuffer.upload(mesh);
        VertexBuffer.unbind();
        lastQuadCount = quads;
    }

    private static void quad(BufferBuilder b,
                             float x0, float y0, float z0,
                             float x1, float y1, float z1,
                             float x2, float y2, float z2,
                             float x3, float y3, float z3,
                             int argb) {
        b.addVertex(x0, y0, z0).setColor(argb);
        b.addVertex(x1, y1, z1).setColor(argb);
        b.addVertex(x2, y2, z2).setColor(argb);
        b.addVertex(x3, y3, z3).setColor(argb);
    }

    private static int argb(float a, float r, float g, float b) {
        int ia = Math.clamp(Math.round(a * 255.0F), 0, 255);
        int ir = Math.clamp(Math.round(r * 255.0F), 0, 255);
        int ig = Math.clamp(Math.round(g * 255.0F), 0, 255);
        int ib = Math.clamp(Math.round(b * 255.0F), 0, 255);
        return (ia << 24) | (ir << 16) | (ig << 8) | ib;
    }
}
