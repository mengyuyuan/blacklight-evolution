package com.codex.blacklight.client.camera;

import com.codex.blacklight.client.audio.SkySoundscape;
import net.minecraft.client.multiplayer.ClientLevel;
import com.codex.blacklight.client.renderer.CosmicOpeningRenderer;
import com.codex.blacklight.client.screen.OpeningChoiceScreen;
import com.codex.blacklight.mixin.client.PrototypeCameraAccess;
import com.codex.blacklight.network.ApexPayloads;
import java.util.List;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import org.lwjgl.glfw.GLFW;

/** Only the skippable introduction takes the camera. Live sky changes use the player's own view. */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class OpeningAwakeningCamera {
    public enum Phase {
        IDLE,
        ACT0_SOLAR_OVERVIEW,
        ACT1_COSMIC_SUN,
        ACT2_COSMIC_MOON,
        ACT3_COSMIC_EARTH,
        ACT4_WORLD_DESCENT,
        ACT5_CHOICE
    }

    private static final int HANDOFF = CosmicOpeningTimeline.DESCENT_END_TICKS - 5;
    private static ClientLevel origin;

    private static Phase phase = Phase.IDLE;
    private static int ticks;
    private static int prevTicks;
    private static CameraType previousCamera;
    private static List<String> detectedMods = List.of();
    private static Vec3 camPos = Vec3.ZERO;
    private static float camYaw;
    private static float camPitch;
    private static float camRoll;
    private static float camFov = 68.0F;

    private OpeningAwakeningCamera() {}

    public static boolean active() {
        var mc = Minecraft.getInstance();
        return phase != Phase.IDLE && mc.level != null && mc.player != null && mc.player.isAlive();
    }

    public static boolean hidesGameplayHud() {
        return active() && isCosmicOrDescent();
    }

    public static Phase phase() { return phase; }

    public static void begin(ApexPayloads.ApexIntroTriggerPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        if (mc.screen instanceof com.codex.blacklight.client.screen.OpeningChoiceScreen) {
            mc.setScreen(null);
        }
        SkySoundscape.stopOpening();
        origin = mc.level;
        detectedMods = payload.detectedParasiteMods();
        if (previousCamera == null) previousCamera = mc.options.getCameraType();
        mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
        phase = Phase.ACT0_SOLAR_OVERVIEW;
        ticks = 0;
        prevTicks = 0;
        updatePose(0.0F);
        SkySoundscape.opening(0);
    }

    public static void beginSkyCrescendo() {
        // Wait for the authoritative burst. Other players may have already activated this world.
        release();
    }

    public static void finishDeferred() {
        release();
    }

    public static void skipToChoice() {
        if (!isCosmicOrDescent()) return;
        SkySoundscape.stopOpening();
        restorePreviousCameraType();
        phase = Phase.ACT5_CHOICE;
        ticks = CosmicOpeningTimeline.DESCENT_END_TICKS;
        prevTicks = ticks;
        Minecraft mc = Minecraft.getInstance();
        if (!(mc.screen instanceof OpeningChoiceScreen)) {
            mc.setScreen(new OpeningChoiceScreen(detectedMods));
        }
    }

    public static void clearClientState() {
        release();
    }

    private static boolean isCosmicOrDescent() {
        return phase == Phase.ACT0_SOLAR_OVERVIEW
                || phase == Phase.ACT1_COSMIC_SUN
                || phase == Phase.ACT2_COSMIC_MOON
                || phase == Phase.ACT3_COSMIC_EARTH
                || phase == Phase.ACT4_WORLD_DESCENT;
    }

    private static void restorePreviousCameraType() {
        Minecraft mc = Minecraft.getInstance();
        if (previousCamera != null && mc.options != null) {
            mc.options.setCameraType(previousCamera);
        }
        previousCamera = null;
    }

    private static void release() {
        SkySoundscape.stopOpening();
        restorePreviousCameraType();
        origin = null;
        phase = Phase.IDLE;
        ticks = 0;
        prevTicks = 0;
        detectedMods = List.of();
        camPos = Vec3.ZERO;
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (phase == Phase.IDLE) return;
        if (mc.player == null || mc.level == null || mc.level != origin || !mc.player.isAlive()) {
            release();
            return;
        }
        if (mc.isPaused() && phase != Phase.ACT5_CHOICE) return;

        if (phase != Phase.ACT5_CHOICE) {
            prevTicks = ticks++;
            SkySoundscape.opening(ticks);
            switch (ticks) {
                case CosmicOpeningTimeline.OVERVIEW_END_TICKS -> phase = Phase.ACT1_COSMIC_SUN;
                case CosmicOpeningTimeline.SUN_END_TICKS -> phase = Phase.ACT2_COSMIC_MOON;
                case CosmicOpeningTimeline.MOON_END_TICKS -> phase = Phase.ACT3_COSMIC_EARTH;
                case CosmicOpeningTimeline.EARTH_END_TICKS -> phase = Phase.ACT4_WORLD_DESCENT;
                case HANDOFF -> restorePreviousCameraType();
                case CosmicOpeningTimeline.DESCENT_END_TICKS -> skipToChoice();
            }
        } else if (!(mc.screen instanceof OpeningChoiceScreen)) {
            mc.setScreen(new OpeningChoiceScreen(detectedMods));
        }
    }

    @SubscribeEvent
    public static void onKey(InputEvent.Key event) {
        if (!isCosmicOrDescent()) return;
        if (Minecraft.getInstance().screen != null) return;
        if (event.getAction() != GLFW.GLFW_PRESS) return;
        int key = event.getKey();
        if (key == GLFW.GLFW_KEY_SPACE || key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_ESCAPE) {
            skipToChoice();
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void hideVanillaHud(RenderGuiOverlayEvent.Pre event) {
        if (!hidesGameplayHud()) return;
        if (!event.getOverlay().id().equals(VanillaGuiOverlay.CHAT_PANEL.id())) {
            event.setCanceled(true);
        }
    }

    public static boolean update() {
        return active() && isCosmicOrDescent() && ticks < HANDOFF;
    }

    private static void updatePose(float partial) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        float pTick = Mth.clamp(partial, 0.0F, 1.0F);
        float t = Mth.lerp(pTick, prevTicks, ticks);
        Vec3 eye = mc.player.getEyePosition(pTick);
        float playerYaw = mc.player.getViewYRot(pTick);
        float playerPitch = mc.player.getViewXRot(pTick);
        float configuredFov = mc.options != null ? mc.options.fov().get() : 70.0F;

        Vec3 targetPos = computeTargetPlayerCamPos(mc, eye, pTick);
        if (previousCamera == CameraType.THIRD_PERSON_FRONT) {
            playerYaw += 180;
            playerPitch = -playerPitch;
        }

        Vec3 skyProbe = eye.add(0.0, 46.0, 0.0);
        var upHit = mc.level.clip(new ClipContext(eye, skyProbe, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, mc.player));
        double headroom = upHit.getType() == HitResult.Type.MISS ? 46.0 : upHit.getLocation().y - eye.y;
        double startHeight = Mth.clamp(headroom - 1.6, 0.0, 44.0);

        Vec3 lookHoriz = Vec3.directionFromRotation(0.0F, playerYaw);
        Vec3 startPos;
        float startPitch;
        float startFov;
        if (startHeight >= 8.0 && !mc.player.isInWater()) {
            Vec3 rawStart = eye.subtract(lookHoriz.scale(8.5)).add(0.0, startHeight, 0.0);
            startPos = clipSafe(mc, eye, rawStart, 0.55);
            startPitch = 74.0F;
            startFov = 92.0F;
        } else {
            // A roof, low tunnel or fluid: reveal the existing view through the cloud instead.
            startPos = targetPos;
            startPitch = playerPitch;
            startFov = configuredFov;
        }

        if (phase == Phase.ACT0_SOLAR_OVERVIEW
                || phase == Phase.ACT1_COSMIC_SUN
                || phase == Phase.ACT2_COSMIC_MOON
                || phase == Phase.ACT3_COSMIC_EARTH) {
            camPos = startPos;
            camYaw = playerYaw;
            camPitch = startPitch;
            camRoll = 0.0F;
            camFov = startFov;
            return;
        }

        if (phase == Phase.ACT4_WORLD_DESCENT) {
            float rawP = Mth.clamp(
                    (t - CosmicOpeningTimeline.EARTH_END_TICKS)
                            / (float) (HANDOFF - CosmicOpeningTimeline.EARTH_END_TICKS),
                    0.0F, 1.0F);
            float ease = 1.0F - (1.0F - rawP) * (1.0F - rawP);

            Vec3 desired = startPos.lerp(targetPos, ease);
            if (rawP < 0.90F) {
                desired = clipSafe(mc, eye, desired, 0.45);
            }
            camPos = desired;

            camYaw = playerYaw;
            camPitch = Mth.lerp(ease, startPitch, playerPitch);
            camRoll = 0.0F;
            camFov = Mth.lerp(ease, startFov, configuredFov);
            return;
        }
    }

    public static boolean detachPlayer() {
        if (previousCamera != CameraType.FIRST_PERSON) return true;
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && camPos.distanceToSqr(mc.player.getEyePosition()) > 0.8;
    }

    private static Vec3 computeTargetPlayerCamPos(Minecraft mc, Vec3 eye, float partial) {
        CameraType targetMode = previousCamera != null ? previousCamera : CameraType.FIRST_PERSON;
        if (targetMode == CameraType.FIRST_PERSON) {
            return eye;
        }
        Vec3 look = mc.player.getViewVector(partial);
        Vec3 dir = targetMode == CameraType.THIRD_PERSON_FRONT ? look : look.scale(-1.0);
        return clipSafe(mc, eye, eye.add(dir.scale(4.0)), 0.35);
    }

    private static Vec3 clipSafe(Minecraft mc, Vec3 origin, Vec3 desired, double pullBack) {
        var hit = mc.level.clip(new ClipContext(origin, desired, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, mc.player));
        if (hit.getType() != HitResult.Type.MISS) {
            Vec3 back = origin.subtract(desired);
            if (back.lengthSqr() > 1.0e-6) {
                return hit.getLocation().add(back.normalize().scale(Math.min(pullBack, hit.getLocation().distanceTo(origin))));
            }
            return hit.getLocation();
        }
        return desired;
    }

    public static void apply(Camera camera, float partial) {
        if (!update()) return;
        updatePose(partial);
        var access = (PrototypeCameraAccess) camera;
        access.blacklight$setPosition(camPos);
        access.blacklight$setRotation(camYaw, camPitch);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void angles(ViewportEvent.ComputeCameraAngles event) {
        if (!update()) return;
        event.setYaw(camYaw);
        event.setPitch(camPitch);
        event.setRoll(camRoll);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void fov(ViewportEvent.ComputeFov event) {
        if (update() && event.usedConfiguredFov()) {
            event.setFOV(camFov);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void renderOverlay(RenderGuiEvent.Post event) {
        if (!hidesGameplayHud()) return;
        Minecraft mc = Minecraft.getInstance();
        int w = mc.getWindow().getGuiScaledWidth();
        int h = mc.getWindow().getGuiScaledHeight();
        GuiGraphics g = event.getGuiGraphics();

        float partial = event.getPartialTick();
        float t = Mth.lerp(partial, prevTicks, ticks);

        CosmicOpeningTimeline.Frame cosmicFrame = CosmicOpeningTimeline.evaluate(t);
        CosmicOpeningRenderer.render(g, mc.getWindow().getWidth(), mc.getWindow().getHeight(), w, h, cosmicFrame);

        float opacity = 1.0F - CosmicOpeningTimeline.smoothstep(224, 246, t);
        int alpha = Math.round(255 * opacity);
        if (alpha < 5) return;
        int barH = Math.max(19, h / 10);
        int color = (alpha << 24) | 0x050610;
        g.fill(0, 0, w, barH, color);
        g.fill(0, h - barH, w, h, color);
        renderCosmicHudTelemetry(mc, g, w, h, barH, cosmicFrame, alpha);
    }

    private static void renderCosmicHudTelemetry(Minecraft mc, GuiGraphics g, int w, int h, int barH,
                                                 CosmicOpeningTimeline.Frame frame, int alpha) {
        Component statusLine = switch (frame.stage()) {
            case SOLAR_OVERVIEW -> Component.translatable("hud.blacklight.apex.cosmic_solar");
            case SUN_WRAP -> frame.ticks() < CosmicOpeningTimeline.METEOR_IMPACT_TICKS
                    ? Component.translatable("hud.blacklight.apex.cosmic_meteor")
                    : Component.translatable("hud.blacklight.apex.cosmic_sun");
            case MOON_WRAP -> Component.translatable("hud.blacklight.apex.cosmic_moon");
            case EARTH_WRAP -> Component.translatable("hud.blacklight.apex.cosmic_earth");
            case WORLD_DESCENT -> Component.translatable("hud.blacklight.apex.cosmic_descent");
        };

        int ink = alpha << 24;
        int center = (barH - mc.font.lineHeight) / 2;
        Component skip = Component.translatable("hud.blacklight.apex.skip_hint");
        g.drawString(mc.font, skip, w - mc.font.width(skip) - 10, center, ink | 0xA4ACBD, false);
        // Progress and shot changes remain legible even at GUI scale 4.
        for (int i = 0; i < 6; i++) {
            int shot = frame.stage() == CosmicOpeningTimeline.Stage.SOLAR_OVERVIEW ? 0
                    : frame.ticks() < CosmicOpeningTimeline.METEOR_IMPACT_TICKS ? 1 : frame.stage().ordinal() + 1;
            int x = 10 + 11 * i;
            g.fill(x, barH / 2 - 1, x + 8, barH / 2 + 1, ink | (i == shot ? 0xF16E4D : i < shot ? 0xBAAC9E : 0x373545));
        }
        float scale = Math.min(1.0F, (w - 16.0F) / Math.max(1, mc.font.width(statusLine)));
        g.pose().pushPose();
        g.pose().translate(w * 0.5F, h - barH * 0.5F, 0);
        g.pose().scale(scale, scale, 1);
        g.drawString(mc.font, statusLine, -mc.font.width(statusLine) / 2, -mc.font.lineHeight / 2, ink | 0xFFF4E8, false);
        g.pose().popPose();
    }
}
