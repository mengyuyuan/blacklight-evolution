package com.codex.blacklight.client;

import com.codex.blacklight.city.CityTravel;
import com.codex.blacklight.city.LosAngelesMap;
import com.codex.blacklight.config.BattlefieldVisualConfig;
import com.codex.blacklight.network.TheaterSkylinePayload;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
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
import net.neoforged.neoforge.event.level.ChunkEvent;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL32;

/**
 * Original offline-baked City Massing LOD skyline renderer for Futian and Los Angeles.
 * Renders crisp architectural silhouettes ONLY outside loaded real chunks into an isolated
 * offscreen depth-enabled TextureTarget, then composites color onto the active framebuffer
 * without clearing or touching the main scene depth attachment.
 */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class CityMassingRenderer {
    private static VertexBuffer staticBuffer;
    private static TextureTarget massingTarget;
    private static int targetWidth = -1;
    private static int targetHeight = -1;
    private static boolean meshBuilt;
    private static int builtChunkX = Integer.MIN_VALUE;
    private static int builtChunkZ = Integer.MIN_VALUE;
    private static int builtRenderDist = -1;
    private static int builtMaxDist = -1;
    private static int builtSkylineRev = -1;
    private static int builtChunkMaskRev = -1;
    private static int chunkMaskRevision;
    private static boolean builtNight;
    private static boolean builtLivingLights;
    private static String builtDim = "";
    private static int lastQuadCount;
    private static int buildCount;
    private static int uploadCount;

    static {
        BattlefieldVisualConfig.addChangeListener(CityMassingRenderer::onConfigChanged);
    }

    private CityMassingRenderer() {}

    public static int lastQuadCount() { return lastQuadCount; }
    public static boolean hasAllocatedBuffer() { return staticBuffer != null; }
    public static boolean hasAllocatedRenderTarget() { return massingTarget != null; }
    public static boolean isMeshBuilt() { return meshBuilt; }
    public static int buildCount() { return buildCount; }
    public static int uploadCount() { return uploadCount; }
    public static int chunkMaskRevision() { return chunkMaskRevision; }
    public static void resetMetricsForTest() { buildCount = 0; uploadCount = 0; }
    /** Pure day/night classifier for ClientLevel.getSkyDarken (1.0 = noon daylight, ~0.2 = midnight). */
    public static boolean isNightSkyDarken(float skyDarken) { return skyDarken < 0.55F; }

    /** Pure rebuild predicate: caches built-but-empty skylines until chunk mask or effective visual inputs change. */
    public static boolean needsMeshRebuild(boolean built,
                                           String dimKey, String prevDim,
                                           int pcx, int prevPcx, int pcz, int prevPcz,
                                           int renderDist, int prevRenderDist,
                                           int maxDist, int prevMaxDist,
                                           int visualRev, int prevVisualRev,
                                           int chunkRev, int prevChunkRev,
                                           boolean night, boolean prevNight,
                                           boolean livingLights, boolean prevLivingLights) {
        return !built
                || !dimKey.equals(prevDim)
                || Math.abs(pcx - prevPcx) >= 2
                || Math.abs(pcz - prevPcz) >= 2
                || renderDist != prevRenderDist
                || maxDist != prevMaxDist
                || visualRev != prevVisualRev
                || chunkRev != prevChunkRev
                || night != prevNight
                || livingLights != prevLivingLights;
    }

    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load event) {
        if (event.getLevel().isClientSide()) chunkMaskRevision++;
    }

    @SubscribeEvent
    public static void onChunkUnload(ChunkEvent.Unload event) {
        if (event.getLevel().isClientSide()) chunkMaskRevision++;
    }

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
        meshBuilt = false;
        builtChunkX = Integer.MIN_VALUE;
        builtChunkZ = Integer.MIN_VALUE;
        builtSkylineRev = -1;
        builtChunkMaskRev = -1;
    }

    /** Immediately frees GPU VertexBuffer and isolated TextureTarget memory so disabled users pay zero VRAM cost. */
    public static void releaseGpuResources() {
        if (staticBuffer != null) {
            try { staticBuffer.close(); } catch (Throwable ignored) {}
            staticBuffer = null;
        }
        if (massingTarget != null) {
            try { massingTarget.destroyBuffers(); } catch (Throwable ignored) {}
            massingTarget = null;
        }
        targetWidth = -1;
        targetHeight = -1;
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

    /** Pure headless-safe path selector: vanilla/Sodium uses AFTER_SKY isolated FBO; active Iris/Oculus shaderpacks render directly at AFTER_ENTITIES. */
    public static boolean usesDirectShaderPackPath(boolean shaderPackActive) {
        return shaderPackActive;
    }

    /** Runtime stage selector corresponding to {@link #usesDirectShaderPackPath(boolean)}. */
    public static RenderLevelStageEvent.Stage renderStage(boolean shaderPackActive) {
        return usesDirectShaderPackPath(shaderPackActive)
                ? RenderLevelStageEvent.Stage.AFTER_ENTITIES
                : RenderLevelStageEvent.Stage.AFTER_SKY;
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        boolean shaderPack = ShaderPackCompat.active();
        if (event.getStage() != renderStage(shaderPack)) return;
        if (ShaderPackCompat.isShadowPass()) return;
        if (!isActiveNow()) {
            if (staticBuffer != null || massingTarget != null) releaseGpuResources();
            return;
        }
        var mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null) {
            if (staticBuffer != null || massingTarget != null) releaseGpuResources();
            return;
        }

        var dimLoc = level.dimension().location();
        int px = mc.player.getBlockX(), pz = mc.player.getBlockZ();
        boolean futian = CityMassingData.isFutianArea(dimLoc, px, pz);
        boolean worldLa = !futian && CityMassingData.isLosAngelesArea(dimLoc, px, pz);
        if (!futian && !worldLa) {
            if (staticBuffer != null || massingTarget != null) releaseGpuResources();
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
        int skylineRev = CityMassingData.districtColorRevision();
        int curChunkRev = chunkMaskRevision;
        String dimKey = level.dimension().location().toString();

        boolean needsRebuild = needsMeshRebuild(
                meshBuilt, dimKey, builtDim,
                pcx, builtChunkX, pcz, builtChunkZ,
                renderDist, builtRenderDist,
                maxDist, builtMaxDist,
                skylineRev, builtSkylineRev,
                curChunkRev, builtChunkMaskRev,
                night, builtNight,
                livingLights, builtLivingLights);

        if (needsRebuild) {
            rebuildMesh(level, grid, pcx, pcz, renderDist, maxDist, night, livingLights,
                    CityMassingData.skyline(), 0);
            meshBuilt = true;
            builtDim = dimKey;
            builtChunkX = pcx;
            builtChunkZ = pcz;
            builtRenderDist = renderDist;
            builtMaxDist = maxDist;
            builtSkylineRev = skylineRev;
            builtChunkMaskRev = curChunkRev;
            builtNight = night;
            builtLivingLights = livingLights;
        }
        if (shaderPack && massingTarget != null) {
            try { massingTarget.destroyBuffers(); } catch (Throwable ignored) {}
            massingTarget = null;
            targetWidth = -1;
            targetHeight = -1;
        }
        if (staticBuffer == null || lastQuadCount == 0) return;

        var cam = event.getCamera().getPosition();
        if (shaderPack) {
            // Active Iris/Oculus shaderpacks route custom FBO blits at AFTER_SKY out of the deferred G-buffer.
            // Render the back-to-front sorted skyline directly into the live G-buffer at AFTER_ENTITIES
            // with GL_DEPTH_CLAMP + GL_LEQUAL + depthMask(false) so real terrain occludes proxy towers
            // naturally while towers beyond far clamp to 1.0 over open sky with zero depth writes.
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
                Matrix4f modelView = new Matrix4f(event.getModelViewMatrix());
                modelView.translate((float) (grid.originX() - cam.x), (float) -cam.y, (float) (grid.originZ() - cam.z));
                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
                RenderSystem.enableDepthTest();
                RenderSystem.depthMask(false);
                RenderSystem.depthFunc(GL11.GL_LEQUAL);
                RenderSystem.disableCull();
                GL11.glEnable(GL32.GL_DEPTH_CLAMP);
                RenderSystem.setShader(GameRenderer::getPositionColorShader);
                RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
                staticBuffer.bind();
                staticBuffer.drawWithShader(modelView, event.getProjectionMatrix(), GameRenderer.getPositionColorShader());
            } finally {
                VertexBuffer.unbind();
                if (wasDepthClamp) GL11.glEnable(GL32.GL_DEPTH_CLAMP); else GL11.glDisable(GL32.GL_DEPTH_CLAMP);
                RenderSystem.depthMask(wasDepthMask);
                RenderSystem.depthFunc(prevDepthFunc);
                if (wasCull) RenderSystem.enableCull(); else RenderSystem.disableCull();
                RenderSystem.blendFuncSeparate(prevBlendSrcRgb, prevBlendDstRgb, prevBlendSrcAlpha, prevBlendDstAlpha);
                if (wasDepth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
                if (wasBlend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
                if (prevShader != null) RenderSystem.setShader(() -> prevShader);
                RenderSystem.setShaderColor(prevShaderColor[0], prevShaderColor[1], prevShaderColor[2], prevShaderColor[3]);
            }
            return;
        }

        int prevDrawFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int prevReadFbo = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int[] prevViewport = new int[4];
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, prevViewport);
        int fboW = prevViewport[2] > 0 ? prevViewport[2] : mc.getMainRenderTarget().width;
        int fboH = prevViewport[3] > 0 ? prevViewport[3] : mc.getMainRenderTarget().height;
        if (fboW <= 0 || fboH <= 0) return;

        Matrix4f savedProj = new Matrix4f(RenderSystem.getProjectionMatrix());
        VertexSorting savedSorting = RenderSystem.getVertexSorting();
        boolean wasDepth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean wasBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean wasCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        boolean wasDepthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        int prevDepthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
        int prevBlendSrcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        int prevBlendDstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int prevBlendSrcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        int prevBlendDstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        var prevShader = RenderSystem.getShader();
        float[] prevShaderColor = RenderSystem.getShaderColor().clone();
        int prevShaderTex0 = RenderSystem.getShaderTexture(0);

        try {
            if (massingTarget == null || targetWidth != fboW || targetHeight != fboH) {
                if (massingTarget != null) {
                    try { massingTarget.destroyBuffers(); } catch (Throwable ignored) {}
                }
                massingTarget = new TextureTarget(fboW, fboH, true, Minecraft.ON_OSX);
                targetWidth = fboW;
                targetHeight = fboH;
            }

            // Pass 1: Render proxy skyline into the isolated TextureTarget using its private depth attachment
            // so nearby skyscrapers occlude farther ones without touching the main scene's depth buffer.
            // Force depthMask(true) BEFORE clear() because OpenGL masks glClear(GL_DEPTH_BUFFER_BIT) by GL_DEPTH_WRITEMASK.
            RenderSystem.depthMask(true);
            massingTarget.setClearColor(0.0F, 0.0F, 0.0F, 0.0F);
            massingTarget.clear(Minecraft.ON_OSX);
            massingTarget.bindWrite(true);

            Matrix4f liveProj = event.getProjectionMatrix();
            float m11 = Math.max(0.01F, liveProj.m11());
            float m00 = Math.max(0.01F, liveProj.m00());
            float fovRad = (float) (2.0 * Math.atan(1.0 / m11));
            float aspect = m11 / m00;
            Matrix4f wideProj = new Matrix4f().setPerspective(fovRad, aspect, 4.0F, Math.max(maxDist + 320.0F, 2048.0F));
            RenderSystem.setProjectionMatrix(wideProj, savedSorting);

            Matrix4f modelView = new Matrix4f(event.getModelViewMatrix());
            modelView.translate((float) (grid.originX() - cam.x), (float) -cam.y, (float) (grid.originZ() - cam.z));

            RenderSystem.enableBlend();
            RenderSystem.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.disableCull();
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);

            staticBuffer.bind();
            try {
                staticBuffer.drawWithShader(modelView, wideProj, GameRenderer.getPositionColorShader());
            } finally {
                VertexBuffer.unbind();
            }

            // Pass 2: Composite the isolated premultiplied skyline color texture onto the caller's FBO
            // with depth test/writes OFF so the caller's depth attachment stays completely untouched.
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDrawFbo);
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevReadFbo);
            GlStateManager._viewport(prevViewport[0], prevViewport[1], prevViewport[2], prevViewport[3]);

            var mvStack = RenderSystem.getModelViewStack();
            mvStack.pushMatrix();
            try {
                mvStack.identity();
                RenderSystem.applyModelViewMatrix();
                RenderSystem.setProjectionMatrix(new Matrix4f().identity(), VertexSorting.ORTHOGRAPHIC_Z);
                RenderSystem.disableDepthTest();
                RenderSystem.depthMask(false);
                RenderSystem.disableCull();
                RenderSystem.enableBlend();
                RenderSystem.blendFuncSeparate(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
                RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
                RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
                RenderSystem.setShaderTexture(0, massingTarget.getColorTextureId());

                BufferBuilder blit = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
                blit.addVertex(-1.0F, -1.0F, 0.0F).setUv(0.0F, 0.0F).setColor(255, 255, 255, 255);
                blit.addVertex(1.0F, -1.0F, 0.0F).setUv(1.0F, 0.0F).setColor(255, 255, 255, 255);
                blit.addVertex(1.0F, 1.0F, 0.0F).setUv(1.0F, 1.0F).setColor(255, 255, 255, 255);
                blit.addVertex(-1.0F, 1.0F, 0.0F).setUv(0.0F, 1.0F).setColor(255, 255, 255, 255);
                MeshData quadMesh = blit.build();
                if (quadMesh != null) {
                    BufferUploader.drawWithShader(quadMesh);
                }
            } finally {
                mvStack.popMatrix();
                RenderSystem.applyModelViewMatrix();
            }
        } finally {
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDrawFbo);
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevReadFbo);
            GlStateManager._viewport(prevViewport[0], prevViewport[1], prevViewport[2], prevViewport[3]);
            RenderSystem.setProjectionMatrix(savedProj, savedSorting);
            RenderSystem.depthMask(wasDepthMask);
            RenderSystem.depthFunc(prevDepthFunc);
            if (wasCull) RenderSystem.enableCull(); else RenderSystem.disableCull();
            RenderSystem.blendFuncSeparate(prevBlendSrcRgb, prevBlendDstRgb, prevBlendSrcAlpha, prevBlendDstAlpha);
            if (wasDepth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            if (wasBlend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
            if (prevShader != null) RenderSystem.setShader(() -> prevShader);
            RenderSystem.setShaderColor(prevShaderColor[0], prevShaderColor[1], prevShaderColor[2], prevShaderColor[3]);
            RenderSystem.setShaderTexture(0, prevShaderTex0);
        }
    }

    private static void rebuildMesh(ClientLevel level, CityMassingData.Grid grid, int pcx, int pcz,
                                    int renderDist, int maxDist, boolean night, boolean livingLights,
                                    TheaterSkylinePayload skyline, int yShift) {
        buildCount++;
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
        int gridW = grid.gridW();

        // Collect surviving cells and sort strictly back-to-front by horizontal distance squared from (playerX, playerZ)
        // so both translucent vanilla blending and depthMask(false) shaderpack rendering layer far towers behind near towers.
        long[] visibleKeys = new long[grid.count()];
        int visibleCount = 0;
        for (int gz = 0; gz < grid.gridD(); gz++) {
            int wz = grid.worldZ(gz);
            double dz = (wz + cell * 0.5) - playerZ;
            for (int gx = 0; gx < gridW; gx++) {
                int idx = gz * gridW + gx;
                if (grid.heightOffset(idx) <= 2) continue;
                int wx = grid.worldX(gx);
                double dx = (wx + cell * 0.5) - playerX;
                double d2 = dx * dx + dz * dz;
                if (d2 > maxBlockDistSq) continue;
                // Strictly mask out real loaded chunks so massing never overlaps or Z-fights real blocks.
                if (level.getChunkSource().hasChunk(wx >> 4, wz >> 4)) continue;
                long distKey = Math.min(0x7FFFFFFFL, Math.round(d2));
                visibleKeys[visibleCount++] = (distKey << 32) | (idx & 0xFFFFFFFFL);
            }
        }
        java.util.Arrays.sort(visibleKeys, 0, visibleCount);

        for (int k = visibleCount - 1; k >= 0; k--) {
            int idx = (int) visibleKeys[k];
            int gz = idx / gridW;
            int gx = idx - gz * gridW;
            int hOff = grid.heightOffset(idx);
            int wx = grid.worldX(gx);
            int wz = grid.worldZ(gz);
            double dx = (wx + cell * 0.5) - playerX;
            double dz = (wz + cell * 0.5) - playerZ;
            double d2 = dx * dx + dz * dz;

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

            // Emit BOTH far faces (farZ, farX) before BOTH near faces (nearZ, nearX) so oblique towers never suffer
            // back-face alpha overdraw when depthMask(false) under active Iris shaderpacks, followed by top roof & lights.
            if (dz >= 0.0) {
                quad(builder, x1, y0, z1, x0, y0, z1, x0, y1, z1, x1, y1, z1, sideZ); // far Z
            } else {
                quad(builder, x0, y0, z0, x1, y0, z0, x1, y1, z0, x0, y1, z0, sideZ); // far Z
            }
            if (dx >= 0.0) {
                quad(builder, x1, y0, z0, x1, y0, z1, x1, y1, z1, x1, y1, z0, sideX); // far X
            } else {
                quad(builder, x0, y0, z1, x0, y0, z0, x0, y1, z0, x0, y1, z1, sideX); // far X
            }
            if (dz >= 0.0) {
                quad(builder, x0, y0, z0, x1, y0, z0, x1, y1, z0, x0, y1, z0, sideZ); // near Z
            } else {
                quad(builder, x1, y0, z1, x0, y0, z1, x0, y1, z1, x1, y1, z1, sideZ); // near Z
            }
            if (dx >= 0.0) {
                quad(builder, x0, y0, z1, x0, y0, z0, x0, y1, z0, x0, y1, z1, sideX); // near X
            } else {
                quad(builder, x1, y0, z0, x1, y0, z1, x1, y1, z1, x1, y1, z0, sideX); // near X
            }
            quad(builder, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, topCol);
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

        if (quads == 0) {
            var empty = builder.build();
            if (empty != null) empty.close();
            return;
        }
        MeshData mesh = builder.build();
        if (mesh == null) return;
        staticBuffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
        staticBuffer.bind();
        staticBuffer.upload(mesh);
        VertexBuffer.unbind();
        uploadCount++;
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
