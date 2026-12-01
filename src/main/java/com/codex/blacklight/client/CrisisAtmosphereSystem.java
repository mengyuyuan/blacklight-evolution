package com.codex.blacklight.client;

import com.codex.blacklight.BlacklightNeoMod;
import com.codex.blacklight.city.FutianDistricts;
import com.codex.blacklight.client.camera.ClientDevastatorCamera;
import com.codex.blacklight.client.camera.GoddessExecutionCamera;
import com.codex.blacklight.config.BattlefieldVisualConfig;
import com.codex.blacklight.network.TheaterSkylinePayload;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.power.UtilityPowerSystem;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.lwjgl.opengl.GL11;

/**
 * Native lightweight Red/Yellow/Green crisis dynamic atmosphere (sky/fog tint + optional PostChain grade).
 * - Zero external shader dependency (preserves Alex Mercer's native biomass Core Shaders).
 * - Always routes PostChain through ShaderPackCompat.afterLevel() when Iris is active.
 * - Auto-yields to Thermal Vision, Infected Vision, Devastator camera, and Goddess Execution camera.
 * - Releases PostChain + TextureTarget VRAM immediately when toggled OFF.
 */
@EventBusSubscriber(modid = BlacklightNeoMod.MOD_ID, value = Dist.CLIENT)
public final class CrisisAtmosphereSystem {
    private static final ResourceLocation EFFECT = ResourceLocation.fromNamespaceAndPath(
            BlacklightNeoMod.MOD_ID, "shaders/post/crisis_atmosphere.json");

    public record MoodProfile(float fogR, float fogG, float fogB, float fogMix,
                              float tintR, float tintG, float tintB, float desat, float postWeight) {}

    private static PostChain chain;
    private static RenderTarget savedDepth;
    private static int width = -1, height = -1;
    private static boolean failed;
    private static float smoothedRed, smoothedYellow;
    private static net.minecraft.client.multiplayer.ClientLevel lastLevel;

    static {
        BattlefieldVisualConfig.addChangeListener(CrisisAtmosphereSystem::onConfigChanged);
    }

    private CrisisAtmosphereSystem() {}

    public static boolean hasAllocatedChain() { return chain != null || savedDepth != null; }

    public static void onConfigChanged() {
        var mc = Minecraft.getInstance();
        if (mc != null) {
            mc.execute(() -> {
                if (!postGradeEnabled()) releaseGpuResources();
            });
        }
    }

    public static void releaseGpuResources() {
        boolean destroyed = chain != null || savedDepth != null;
        if (chain != null) {
            try { chain.close(); } catch (Throwable ignored) {}
            chain = null;
        }
        if (savedDepth != null) {
            try { savedDepth.destroyBuffers(); } catch (Throwable ignored) {}
            savedDepth = null;
        }
        width = height = -1;
        if (destroyed && Minecraft.getInstance() != null && Minecraft.getInstance().getMainRenderTarget() != null) {
            Minecraft.getInstance().getMainRenderTarget().bindWrite(false);
        }
    }

    /** Pure deterministic crisis mood calculation for both live rendering and offline unit testing. */
    public static MoodProfile computeMood(int crisisStage, int districtState, int zoneHudLevel) {
        int effective = Math.max(zoneHudLevel,
                districtState == TheaterSkylinePayload.DISTRICT_RED ? 2
                        : districtState == TheaterSkylinePayload.DISTRICT_CONTESTED ? 2
                        : districtState == TheaterSkylinePayload.DISTRICT_BLACKOUT ? 2
                        : districtState == TheaterSkylinePayload.DISTRICT_YELLOW ? 1 : 0);
        if (effective >= 2 || crisisStage >= 4) {
            float weight = effective >= 2 ? 0.85F : 0.55F;
            return new MoodProfile(0.36F, 0.11F, 0.12F, 0.42F * weight,
                    1.12F, 0.84F, 0.82F, 0.28F, weight);
        }
        if (effective == 1 || crisisStage >= 2) {
            return new MoodProfile(0.56F, 0.46F, 0.34F, 0.26F,
                    1.05F, 0.96F, 0.86F, 0.14F, 0.48F);
        }
        return new MoodProfile(0.55F, 0.60F, 0.66F, 0.0F, 1.0F, 1.0F, 1.0F, 0.0F, 0.0F);
    }

    private static boolean skyFogEnabled() {
        return BattlefieldVisualConfig.isLoaded()
                && BattlefieldVisualConfig.PRESET.get() != BattlefieldVisualConfig.QualityPreset.OFF
                && BattlefieldVisualConfig.ATMOSPHERE_SKY_FOG.get();
    }

    private static boolean postGradeEnabled() {
        return BattlefieldVisualConfig.isLoaded()
                && BattlefieldVisualConfig.PRESET.get() != BattlefieldVisualConfig.QualityPreset.OFF
                && BattlefieldVisualConfig.ATMOSPHERE_POST_GRADE.get()
                && BattlefieldVisualConfig.ATMOSPHERE_POST_STRENGTH.get() > 0.01D;
    }

    /** Auto-yield to special Prototype visions and cinematic cameras to prevent color-stacking clashes. */
    public static boolean shouldYieldToSpecialView(Minecraft mc) {
        if (mc == null || mc.player == null) return true;
        if (UtilityPowerSystem.active(mc.player, PowerForm.THERMAL_VISION)
                || UtilityPowerSystem.active(mc.player, PowerForm.INFECTED_VISION)) return true;
        var devCam = ClientDevastatorCamera.statistics();
        var devPost = com.codex.blacklight.client.camera.ClientDevastatorPostEffect.statistics();
        return devCam.flying() || devPost.burst() > 0.01F || devPost.flight() > 0.01F
                || com.codex.blacklight.client.camera.HydraCinematicCamera.active()
                || GoddessExecutionCamera.active();
    }

    private static MoodProfile currentMood(Minecraft mc) {
        var skyline = CityMassingData.skyline();
        int stage = skyline == null ? 0 : skyline.crisisStage();
        int dState = TheaterSkylinePayload.DISTRICT_GREEN;
        if (skyline != null && mc.player != null
                && CityMassingData.isFutianArea(mc.level.dimension().location(), mc.player.getBlockX(), mc.player.getBlockZ())) {
            var d = FutianDistricts.at(mc.player.getBlockX(), mc.player.getBlockZ());
            if (d != null) dState = skyline.districtState(d.id());
        }
        return computeMood(stage, dState, DistrictZoneHud.currentZone());
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            if (hasAllocatedChain()) releaseGpuResources();
            smoothedRed = smoothedYellow = 0.0F;
            lastLevel = null;
            return;
        }
        if (mc.level != lastLevel) {
            if (hasAllocatedChain()) releaseGpuResources();
            smoothedRed = smoothedYellow = 0.0F;
            failed = false;
            lastLevel = mc.level;
        }
        boolean skyOn = skyFogEnabled();
        boolean postOn = postGradeEnabled();
        if (!postOn && hasAllocatedChain()) {
            releaseGpuResources();
        }
        if (!skyOn && !postOn) {
            smoothedRed = smoothedYellow = 0.0F;
            return;
        }
        var mood = currentMood(mc);
        float targetRed = mood.tintR() > 1.06F ? mood.postWeight() : 0.0F;
        float targetYellow = (mood.tintR() > 1.01F && mood.tintR() <= 1.06F) ? mood.postWeight() : 0.0F;
        smoothedRed += (targetRed - smoothedRed) * 0.06F;
        smoothedYellow += (targetYellow - smoothedYellow) * 0.06F;
        // Close-range (<32m) ambient ash/crimson-spore fallout bridging macro crisis mood seamlessly to street level.
        if (skyOn && !mc.isPaused() && BattlefieldVisualConfig.smokeSporeActive()
                && (mc.level.getGameTime() % 3 == 0) && Math.max(smoothedRed, smoothedYellow) > 0.25F) {
            var rng = mc.level.random;
            boolean redZone = smoothedRed >= smoothedYellow;
            int count = redZone ? 3 : 2;
            for (int k = 0; k < count; k++) {
                double px = mc.player.getX() + (rng.nextDouble() - 0.5) * 32.0;
                double py = mc.player.getY() + 1.5 + rng.nextDouble() * 11.0;
                double pz = mc.player.getZ() + (rng.nextDouble() - 0.5) * 32.0;
                var particle = redZone && k == 0
                        ? net.minecraft.core.particles.ParticleTypes.CRIMSON_SPORE
                        : net.minecraft.core.particles.ParticleTypes.ASH;
                mc.level.addParticle(particle, px, py, pz, 0.02, -0.015, 0.015);
            }
        }
    }

    @SubscribeEvent
    public static void onFogColor(ViewportEvent.ComputeFogColor event) {
        if (!skyFogEnabled()) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || shouldYieldToSpecialView(mc)) return;
        var mood = currentMood(mc);
        float mix = mood.fogMix() * Math.max(smoothedRed, smoothedYellow);
        if (mix <= 0.01F) return;
        event.setRed(Mth.lerp(mix, event.getRed(), mood.fogR()));
        event.setGreen(Mth.lerp(mix, event.getGreen(), mood.fogG()));
        event.setBlue(Mth.lerp(mix, event.getBlue(), mood.fogB()));
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            ShaderPackCompat.afterLevel(() -> applyPostGrade(event));
        }
    }

    private static void applyPostGrade(RenderLevelStageEvent event) {
        if (failed || !postGradeEnabled()) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || shouldYieldToSpecialView(mc)) return;

        var mood = currentMood(mc);
        float activeFactor = Math.max(smoothedRed, smoothedYellow);
        float strength = (float) (activeFactor * BattlefieldVisualConfig.ATMOSPHERE_POST_STRENGTH.get());
        if (strength < 0.015F) return;

        var main = mc.getMainRenderTarget();
        if (GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER_BINDING) != main.frameBufferId) return;

        boolean copied = false;
        boolean wasBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean wasDepth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean wasDepthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        int prevDepthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
        var prevShader = RenderSystem.getShader();
        int prevTex0 = RenderSystem.getShaderTexture(0);
        float[] prevCol = RenderSystem.getShaderColor().clone();
        try {
            if (chain == null) {
                chain = new PostChain(mc.getTextureManager(), mc.getResourceManager(), main, EFFECT);
                width = height = -1;
            }
            if (width != main.width || height != main.height) {
                width = main.width;
                height = main.height;
                chain.resize(width, height);
                if (savedDepth != null) savedDepth.destroyBuffers();
                savedDepth = new TextureTarget(width, height, true, Minecraft.ON_OSX);
            }
            mc.renderBuffers().bufferSource().endBatch();
            savedDepth.copyDepthFrom(main);
            copied = true;

            chain.setUniform("Strength", strength);
            chain.setUniform("TintR", mood.tintR());
            chain.setUniform("TintG", mood.tintG());
            chain.setUniform("TintB", mood.tintB());
            chain.setUniform("Desat", mood.desat());

            RenderSystem.disableBlend();
            RenderSystem.disableDepthTest();
            RenderSystem.resetTextureMatrix();
            chain.process(event.getPartialTick().getGameTimeDeltaPartialTick(false));
        } catch (Exception ex) {
            failed = true;
            BlacklightNeoMod.LOGGER.error("Crisis atmosphere PostChain unavailable; reload resources to retry", ex);
        } finally {
            if (copied && savedDepth != null) main.copyDepthFrom(savedDepth);
            RenderSystem.depthMask(wasDepthMask);
            RenderSystem.depthFunc(prevDepthFunc);
            if (wasDepth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            if (wasBlend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
            if (prevShader != null) RenderSystem.setShader(() -> prevShader);
            RenderSystem.setShaderTexture(0, prevTex0);
            RenderSystem.setShaderColor(prevCol[0], prevCol[1], prevCol[2], prevCol[3]);
            main.bindWrite(false);
            if (failed) releaseGpuResources();
        }
    }

    @EventBusSubscriber(modid = BlacklightNeoMod.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class ReloadEvents {
        @SubscribeEvent
        public static void onReload(RegisterClientReloadListenersEvent event) {
            event.registerReloadListener((net.minecraft.server.packs.resources.ResourceManagerReloadListener) manager ->
                    Minecraft.getInstance().execute(() -> {
                        releaseGpuResources();
                        CityMassingRenderer.releaseGpuResources();
                        failed = false;
                    }));
        }
    }
}
