package com.codex.blacklight.client.camera;

import com.codex.blacklight.client.BlacklightUi;
import com.codex.blacklight.client.renderer.CosmicOpeningRenderer;
import com.codex.blacklight.client.screen.OpeningChoiceScreen;
import com.codex.blacklight.mixin.client.PrototypeCameraAccess;
import com.codex.blacklight.network.ApexPayloads;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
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

/**
 * Director's Cut voxel solar-system opening cutscene:
 * Solar System Overview -> Boiling Sunspots & Incoming Coalescing Meteorite -> Impact Eclipse ->
 * Lunar Shatter & Wrap -> 3D Voxel Earth & Plasma Re-entry -> Smooth descent back to player perspective.
 */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class OpeningAwakeningCamera {
    public enum Phase {
        IDLE,
        ACT0_SOLAR_OVERVIEW,
        ACT1_COSMIC_SUN,
        ACT2_COSMIC_MOON,
        ACT3_COSMIC_EARTH,
        ACT4_WORLD_DESCENT,
        ACT5_CHOICE,
        ACT6_SKY_CRESCENDO
    }

    private static final int ACT6_TICKS = 80;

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
        detectedMods = payload.detectedParasiteMods();
        if (previousCamera == null) previousCamera = mc.options.getCameraType();
        mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
        phase = Phase.ACT0_SOLAR_OVERVIEW;
        ticks = 0;
        prevTicks = 0;
        updatePose(0.0F);
        mc.level.playLocalSound(mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                SoundEvents.SCULK_CATALYST_BLOOM, SoundSource.AMBIENT, 0.78F, 0.55F, false);
    }

    public static void beginSkyCrescendo() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            release();
            return;
        }
        if (previousCamera == null) previousCamera = mc.options.getCameraType();
        mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
        phase = Phase.ACT6_SKY_CRESCENDO;
        ticks = 0;
        prevTicks = 0;
        mc.level.playLocalSound(mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                SoundEvents.WITHER_SPAWN, SoundSource.AMBIENT, 0.55F, 0.55F, false);
        mc.level.playLocalSound(mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                SoundEvents.SCULK_SHRIEKER_SHRIEK, SoundSource.AMBIENT, 0.45F, 0.55F, false);
    }

    public static void finishDeferred() {
        release();
    }

    public static void skipToChoice() {
        if (!isCosmicOrDescent()) return;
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
            if (mc.player != null && com.codex.blacklight.mode.PrototypeModeSystem.isActive(mc.player)) {
                if (mc.options.getCameraType() != CameraType.THIRD_PERSON_BACK) {
                    mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                }
                PrototypeModeCamera.adoptActive(previousCamera);
            } else if (mc.options.getCameraType() != previousCamera) {
                mc.options.setCameraType(previousCamera);
            }
        }
    }

    private static void release() {
        Minecraft mc = Minecraft.getInstance();
        if (previousCamera != null && mc.options != null) {
            if (mc.player != null && com.codex.blacklight.mode.PrototypeModeSystem.isActive(mc.player)) {
                mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                PrototypeModeCamera.adoptActive(previousCamera);
            } else {
                mc.options.setCameraType(previousCamera);
            }
        }
        previousCamera = null;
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
        if (mc.player == null || mc.level == null || !mc.player.isAlive()) {
            release();
            return;
        }
        if (mc.isPaused() && phase != Phase.ACT5_CHOICE) return;

        prevTicks = ticks;
        ticks++;

        double px = mc.player.getX();
        double py = mc.player.getY();
        double pz = mc.player.getZ();

        if ((phase == Phase.ACT4_WORLD_DESCENT || phase == Phase.ACT6_SKY_CRESCENDO) && ticks % 2 == 0) {
            var r = mc.level.random;
            mc.level.addParticle(ParticleTypes.CRIMSON_SPORE,
                    px + (r.nextDouble() - 0.5) * 5.0,
                    py + 0.5 + r.nextDouble() * 3.0,
                    pz + (r.nextDouble() - 0.5) * 5.0,
                    0.0, 0.045, 0.0);
        }

        if (phase == Phase.ACT0_SOLAR_OVERVIEW) {
            if (ticks >= CosmicOpeningTimeline.OVERVIEW_END_TICKS) {
                phase = Phase.ACT1_COSMIC_SUN;
                mc.level.playLocalSound(px, py, pz, SoundEvents.SCULK_CATALYST_BLOOM, SoundSource.AMBIENT, 0.72F, 0.65F, false);
                mc.level.playLocalSound(px, py, pz, SoundEvents.ELYTRA_FLYING, SoundSource.AMBIENT, 0.45F, 0.68F, false);
                mc.level.playLocalSound(px, py, pz, SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.AMBIENT, 0.35F, 0.90F, false);
            }
        } else if (phase == Phase.ACT1_COSMIC_SUN) {
            if (ticks == CosmicOpeningTimeline.METEOR_IMPACT_TICKS) {
                mc.level.playLocalSound(px, py, pz, SoundEvents.GENERIC_EXPLODE, SoundSource.AMBIENT, 0.68F, 0.48F, false);
                mc.level.playLocalSound(px, py, pz, SoundEvents.WARDEN_SONIC_BOOM, SoundSource.AMBIENT, 0.52F, 0.58F, false);
                mc.level.playLocalSound(px, py, pz, SoundEvents.WITHER_SPAWN, SoundSource.AMBIENT, 0.44F, 0.55F, false);
            }
            if (ticks >= CosmicOpeningTimeline.SUN_END_TICKS) {
                phase = Phase.ACT2_COSMIC_MOON;
                mc.level.playLocalSound(px, py, pz, SoundEvents.ENDERMAN_TELEPORT, SoundSource.AMBIENT, 0.52F, 0.55F, false);
                mc.level.playLocalSound(px, py, pz, SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.AMBIENT, 0.38F, 1.10F, false);
            }
        } else if (phase == Phase.ACT2_COSMIC_MOON) {
            if (ticks == CosmicOpeningTimeline.MOON_IMPACT_TICKS) {
                mc.level.playLocalSound(px, py, pz, SoundEvents.GENERIC_EXPLODE, SoundSource.AMBIENT, 0.55F, 0.72F, false);
                mc.level.playLocalSound(px, py, pz, SoundEvents.WARDEN_HEARTBEAT, SoundSource.AMBIENT, 0.80F, 0.74F, false);
            }
            if (ticks >= CosmicOpeningTimeline.MOON_END_TICKS) {
                phase = Phase.ACT3_COSMIC_EARTH;
                mc.level.playLocalSound(px, py, pz, SoundEvents.SCULK_SHRIEKER_SHRIEK, SoundSource.AMBIENT, 0.44F, 0.62F, false);
                mc.level.playLocalSound(px, py, pz, SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.AMBIENT, 0.42F, 1.25F, false);
            }
        } else if (phase == Phase.ACT3_COSMIC_EARTH) {
            if (ticks == 164) {
                mc.level.playLocalSound(px, py, pz, SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.AMBIENT, 0.58F, 1.45F, false);
            } else if (ticks == 178) {
                mc.level.playLocalSound(px, py, pz, SoundEvents.ELYTRA_FLYING, SoundSource.AMBIENT, 0.68F, 0.75F, false);
            }
            if (ticks >= CosmicOpeningTimeline.EARTH_END_TICKS) {
                phase = Phase.ACT4_WORLD_DESCENT;
                mc.level.playLocalSound(px, py, pz, SoundEvents.GENERIC_EXPLODE, SoundSource.AMBIENT, 0.38F, 0.52F, false);
                mc.level.playLocalSound(px, py, pz, SoundEvents.WARDEN_SONIC_BOOM, SoundSource.AMBIENT, 0.48F, 0.62F, false);
            }
        } else if (phase == Phase.ACT4_WORLD_DESCENT) {
            if (ticks == 206 || ticks == 212 || ticks == 218) {
                double ringR = ticks == 206 ? 1.5 : (ticks == 212 ? 2.9 : 4.3);
                spawnGroundArrivalShockwave(mc, px, py + 0.15, pz, ringR);
            }
            if (ticks >= CosmicOpeningTimeline.DESCENT_END_TICKS - 5) {
                restorePreviousCameraType();
            }
            if (ticks >= CosmicOpeningTimeline.DESCENT_END_TICKS) {
                phase = Phase.ACT5_CHOICE;
                mc.level.playLocalSound(px, py, pz, SoundEvents.BEACON_ACTIVATE, SoundSource.AMBIENT, 0.52F, 0.78F, false);
                if (!(mc.screen instanceof OpeningChoiceScreen)) {
                    mc.setScreen(new OpeningChoiceScreen(detectedMods));
                }
            }
        } else if (phase == Phase.ACT5_CHOICE) {
            if (!(mc.screen instanceof OpeningChoiceScreen)) {
                mc.setScreen(new OpeningChoiceScreen(detectedMods));
            }
        } else if (phase == Phase.ACT6_SKY_CRESCENDO && ticks >= ACT6_TICKS) {
            release();
        }
    }

    private static void spawnGroundArrivalShockwave(Minecraft mc, double cx, double cy, double cz, double radius) {
        if (mc.level == null) return;
        int count = 20;
        for (int i = 0; i < count; i++) {
            double ang = (i / (double) count) * Mth.TWO_PI;
            double vx = Math.cos(ang) * 0.18;
            double vz = Math.sin(ang) * 0.18;
            mc.level.addParticle(ParticleTypes.CRIMSON_SPORE,
                    cx + Math.cos(ang) * radius, cy, cz + Math.sin(ang) * radius, vx, 0.08, vz);
            if ((i & 1) == 0) {
                mc.level.addParticle(ParticleTypes.ASH,
                        cx + Math.cos(ang) * radius * 0.85, cy + 0.15, cz + Math.sin(ang) * radius * 0.85,
                        vx * 1.1, 0.05, vz * 1.1);
            }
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
        return active();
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

        Vec3 skyProbe = eye.add(0.0, 46.0, 0.0);
        var upHit = mc.level.clip(new ClipContext(eye, skyProbe, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, mc.player));
        double headroom = upHit.getType() == HitResult.Type.MISS ? 46.0 : upHit.getLocation().y - eye.y;
        double startHeight = Mth.clamp(headroom - 1.6, 0.0, 44.0);

        Vec3 lookHoriz = Vec3.directionFromRotation(0.0F, playerYaw);
        Vec3 startPos;
        float startPitch;
        float startFov;
        if (startHeight >= 8.0) {
            Vec3 rawStart = eye.subtract(lookHoriz.scale(8.5)).add(0.0, startHeight, 0.0);
            startPos = clipSafe(mc, eye, rawStart, 0.55);
            startPitch = 74.0F;
            startFov = 92.0F;
        } else {
            Vec3 rawStart = eye.subtract(lookHoriz.scale(5.5)).add(0.0, Math.min(2.2, Math.max(0.6, startHeight)), 0.0);
            startPos = clipSafe(mc, eye, rawStart, 0.45);
            startPitch = Mth.clamp(playerPitch + 18.0F, -75.0F, 78.0F);
            startFov = Math.min(82.0F, configuredFov + 12.0F);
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
                            / (float) (CosmicOpeningTimeline.DESCENT_END_TICKS - CosmicOpeningTimeline.EARTH_END_TICKS),
                    0.0F, 1.0F);
            float ease = 1.0F - (float) Math.pow(1.0F - rawP, 3.0);

            Vec3 desired = startPos.lerp(targetPos, ease);
            if (rawP < 0.90F) {
                desired = clipSafe(mc, eye, desired, 0.45);
            }
            camPos = desired;

            Vec3 toEye = eye.subtract(startPos);
            float startYaw = (float) (Math.toDegrees(Math.atan2(toEye.z, toEye.x)) - 90.0);
            camYaw = Mth.rotLerp(ease, startYaw, playerYaw);
            camPitch = Mth.lerp(ease, startPitch, playerPitch);
            float shake = (1.0F - ease) * 1.35F;
            camRoll = Mth.sin(t * 1.9F) * shake;
            camFov = Mth.lerp(ease, startFov, configuredFov);
            return;
        }

        if (phase == Phase.ACT5_CHOICE) {
            camPos = targetPos;
            camYaw = playerYaw;
            camPitch = playerPitch;
            camRoll = 0.0F;
            camFov = configuredFov;
            return;
        }

        // ACT6_SKY_CRESCENDO
        float p = Mth.clamp(t / ACT6_TICKS, 0.0F, 1.0F);
        float ease = 1.0F - (float) Math.pow(1.0F - p, 3.0);
        double baseYaw = Math.toRadians(mc.player.getYRot() + 180.0F);
        double angle = baseYaw + 1.25 + ease * 0.45;
        double dist = Mth.lerp(ease, 4.2, 5.1);
        double heightOffset = Mth.lerp(ease, -0.2, -0.85);
        Vec3 focus = eye.add(0.0, 0.15, 0.0);
        Vec3 desired = focus.add(Math.cos(angle) * dist, heightOffset, Math.sin(angle) * dist);
        camPos = clipSafe(mc, focus, desired, 0.45);

        Vec3 dir = focus.subtract(camPos);
        camYaw = (float) (Math.toDegrees(Math.atan2(dir.z, dir.x)) - 90.0);
        float basePitch = (float) -Math.toDegrees(Math.atan2(dir.y, Math.max(0.001, dir.horizontalDistance())));
        camPitch = Mth.clamp(basePitch + Mth.lerp(ease, 0.0F, -54.0F), -84.0F, 80.0F);
        camRoll = Mth.sin(t * 1.7F) * ((1.0F - p) * 0.85F);
        camFov = Mth.lerp(ease, 63.0F, 74.0F);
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
                return hit.getLocation().add(back.normalize().scale(pullBack));
            }
            return hit.getLocation();
        }
        return desired;
    }

    public static void apply(Camera camera, float partial) {
        if (!active()) return;
        updatePose(partial);
        var access = (PrototypeCameraAccess) camera;
        access.blacklight$setPosition(camPos);
        access.blacklight$setRotation(camYaw, camPitch);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void angles(ViewportEvent.ComputeCameraAngles event) {
        if (!active()) return;
        event.setYaw(camYaw);
        event.setPitch(camPitch);
        event.setRoll(camRoll);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void fov(ViewportEvent.ComputeFov event) {
        if (active() && event.usedConfiguredFov()) {
            event.setFOV(camFov);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void renderOverlay(RenderGuiEvent.Post event) {
        if (!active()) return;
        Minecraft mc = Minecraft.getInstance();
        int w = mc.getWindow().getGuiScaledWidth();
        int h = mc.getWindow().getGuiScaledHeight();
        GuiGraphics g = event.getGuiGraphics();

        float partial = event.getPartialTick();
        float t = Mth.lerp(partial, prevTicks, ticks);

        CosmicOpeningTimeline.Frame cosmicFrame = null;
        if (isCosmicOrDescent()) {
            cosmicFrame = CosmicOpeningTimeline.evaluate(t);
            CosmicOpeningRenderer.render(
                    g,
                    mc.getWindow().getWidth(),
                    mc.getWindow().getHeight(),
                    w, h,
                    cosmicFrame);
        }

        int targetBar = Math.max(18, h / 9);
        float barAlpha;
        if (phase == Phase.ACT6_SKY_CRESCENDO) {
            barAlpha = Mth.clamp(1.0F - (t - (ACT6_TICKS - 18.0F)) / 18.0F, 0.0F, 1.0F);
        } else if (phase == Phase.ACT4_WORLD_DESCENT) {
            barAlpha = Mth.clamp(1.0F - (t - (CosmicOpeningTimeline.DESCENT_END_TICKS - 16.0F)) / 16.0F, 0.35F, 1.0F);
        } else if (phase == Phase.ACT5_CHOICE) {
            barAlpha = 0.35F;
        } else {
            barAlpha = Mth.clamp(t / 10.0F, 0.0F, 1.0F);
        }
        int barH = Math.round(targetBar * barAlpha);
        if (barH > 0) {
            g.fill(0, 0, w, barH, 0xF007060A);
            g.fill(0, h - barH, w, h, 0xF007060A);
            g.fill(0, barH, w, barH + 1, 0x88B5282C);
            g.fill(0, h - barH - 1, w, h - barH, 0x88B5282C);
        }

        float pulse = 0.5F + 0.5F * Mth.sin(t * 0.16F);
        int vigAlpha = Math.round((phase == Phase.ACT6_SKY_CRESCENDO ? 72 : 34) * (0.65F + 0.35F * pulse));
        int vigColor = (vigAlpha << 24) | 0x6E1014;
        g.fillGradient(0, barH, w, barH + 24, vigColor, 0x006E1014);
        g.fillGradient(0, h - barH - 24, w, h - barH, 0x006E1014, vigColor);

        if (cosmicFrame != null) {
            renderCosmicHudTelemetry(mc, g, w, h, barH, cosmicFrame);
        } else if (phase == Phase.ACT6_SKY_CRESCENDO) {
            Component title = Component.translatable("hud.blacklight.apex.banner_title");
            Component sub = Component.translatable("hud.blacklight.apex.banner_stage");
            float fade = Mth.clamp(t / 14.0F, 0.0F, 1.0F)
                    * Mth.clamp((ACT6_TICKS - t) / 18.0F, 0.0F, 1.0F);
            int a = Math.round(fade * 255.0F);
            if (a > 8) {
                int cy = h / 4;
                g.drawCenteredString(mc.font, title, w / 2, cy, (a << 24) | 0xF25C58);
                g.drawCenteredString(mc.font, sub, w / 2, cy + 14, (a << 24) | 0xEFE6DE);
            }
        }
    }

    private static void renderCosmicHudTelemetry(Minecraft mc, GuiGraphics g, int w, int h, int barH,
                                                 CosmicOpeningTimeline.Frame frame) {
        Component statusLine = switch (frame.stage()) {
            case SOLAR_OVERVIEW -> Component.translatable("hud.blacklight.apex.cosmic_solar");
            case SUN_WRAP -> frame.ticks() < CosmicOpeningTimeline.METEOR_IMPACT_TICKS
                    ? Component.translatable("hud.blacklight.apex.cosmic_meteor")
                    : Component.translatable("hud.blacklight.apex.cosmic_sun");
            case MOON_WRAP -> Component.translatable("hud.blacklight.apex.cosmic_moon");
            case EARTH_WRAP -> Component.translatable("hud.blacklight.apex.cosmic_earth");
            case WORLD_DESCENT -> Component.translatable("hud.blacklight.apex.cosmic_descent");
        };

        int tx = 18;
        int ty = Math.max(barH + 10, h - barH - 40);
        g.drawString(mc.font, statusLine, tx, ty, BlacklightUi.TEXT, true);

        if (!detectedMods.isEmpty() && frame.stage() != CosmicOpeningTimeline.Stage.WORLD_DESCENT) {
            Component modAlert = Component.translatable("hud.blacklight.apex.boot_2_mods", String.join(", ", detectedMods));
            g.drawString(mc.font, modAlert, tx, ty + 12, BlacklightUi.RED, true);
        } else {
            Component boot = frame.stage() == CosmicOpeningTimeline.Stage.SOLAR_OVERVIEW
                    || frame.stage() == CosmicOpeningTimeline.Stage.SUN_WRAP
                    ? Component.translatable("hud.blacklight.apex.boot_1")
                    : Component.translatable("hud.blacklight.apex.boot_3");
            g.drawString(mc.font, boot, tx, ty + 12, BlacklightUi.GOLD, true);
        }

        String altLabel;
        if (frame.altitudeKm() >= 1_000_000_000.0) {
            altLabel = String.format(Locale.ROOT, "SYS // DIST: %.2fB KM", frame.altitudeKm() / 1_000_000_000.0);
        } else if (frame.altitudeKm() >= 1_000_000.0) {
            altLabel = String.format(Locale.ROOT, "ORBIT // DIST: %.1fM KM", frame.altitudeKm() / 1_000_000.0);
        } else if (frame.altitudeKm() >= 1_000.0) {
            altLabel = String.format(Locale.ROOT, "ORBIT // DIST: %.0f KM", frame.altitudeKm());
        } else {
            altLabel = String.format(Locale.ROOT, "RE-ENTRY // ALT: %.0f KM", frame.altitudeKm());
        }
        g.drawString(mc.font, altLabel, 18, Math.max(6, barH - 12), 0xCCEFE6DE, true);

        // Prototype-style tactical callout badge near top-right below letterbox bar
        String badge = switch (frame.stage()) {
            case SOLAR_OVERVIEW -> "SYS // SOL-01";
            case SUN_WRAP -> frame.ticks() < CosmicOpeningTimeline.METEOR_IMPACT_TICKS
                    ? "ALERT // METEOR IMPACT"
                    : "SOL // ECLIPSE CORONA";
            case MOON_WRAP -> "LUNA // BREACHED";
            case EARTH_WRAP -> "TERRA // DX-1118 LOCK";
            case WORLD_DESCENT -> "SYNC // HOST VIEW";
        };
        int bw = mc.font.width(badge);
        int bx = w - bw - 22;
        int by = barH + 10;
        g.fill(bx - 6, by - 3, bx + bw + 6, by + 11, 0x9012080B);
        g.fill(bx - 6, by - 3, bx + bw + 6, by - 2, 0xCCF25C58);
        g.fill(bx - 6, by - 3, bx - 5, by + 11, 0xCCF25C58);
        g.drawString(mc.font, badge, bx, by, 0xFFF25C58, true);

        Component skip = Component.translatable("hud.blacklight.apex.skip_hint");
        int sw = mc.font.width(skip);
        g.drawString(mc.font, skip, w - sw - 18, Math.max(6, barH - 12), 0xCCB8B2AF, true);
    }
}
