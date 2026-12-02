package com.codex.blacklight.client;

import com.codex.blacklight.city.CommandAccess;
import com.codex.blacklight.mixin.client.PrototypeCameraAccess;
import com.codex.blacklight.mode.PrototypeModeSystem;
import com.codex.blacklight.network.DroneReconPayload;
import com.codex.blacklight.network.DroneStatePayload;
import com.codex.blacklight.network.FlyerProjectionPayload;
import com.codex.blacklight.network.FlyerProjectionStatePayload;
import com.codex.blacklight.network.TacticalModeOpenPayload;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Camera;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import org.lwjgl.glfw.GLFW;

/**
 * Unified R12 Tactical & Aerial Camera Controller plugged at top priority into PrototypeChaseCameraMixin.
 * Always preserves mc.getCameraEntity() == mc.player so zero client rendering or HUD systems break,
 * while strictly isolating player movement/attack/use/hotbar/ability inputs and delivering render-frame
 * smooth damped motion across:
 *  - MILITARY_RTS (Military Commander 3D RTS overhead)
 *  - FLYER_PROJECTION (Prototype consciousness projection into a soaring Flyer)
 *  - MILITARY_DRONE (RQ-7 / MQ-9 optical pod with FLIR HUD & live Laser Designator)
 *  - DIRECTOR_DRONE (Free city-crossing cinematic drone camera for watching & filming battles)
 */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class TacticalCameraController {
    public enum Mode { NONE, MILITARY_RTS, FLYER_PROJECTION, MILITARY_DRONE, DIRECTOR_DRONE }

    private static Mode mode = Mode.NONE;
    private static Object lastLevel;
    private static Object lastPlayer;

    // Handshake flags: prevent 0.5s health/status heartbeats from slamming open screens shut
    private static boolean awaitingFlyerStart;
    private static boolean awaitingDroneStart;

    // Locked player body orientation during aerial modes so gimbal movement doesn't spin the body
    private static boolean playerLookLocked;
    private static float lockedPlayerYaw, lockedPlayerPitch;

    // Flyer projection state
    private static int flyerEntityId = -1;
    private static float flyerHealth, flyerMaxHealth;
    private static float flyerCamYaw, flyerCamPitch = 22.0F;

    // Military drone pod state
    private static int droneEntityId = -1;
    private static int droneAmmo;
    private static boolean droneArmed;
    private static float droneGimbalYaw, droneGimbalPitch = 42.0F;
    private static int droneStrikeMode = DroneReconPayload.STRIKE_ARTILLERY;
    private static boolean droneFlirTint = true;
    private static int droneZoomStep = 0; // 0 = 1x, 1 = 2x, 2 = 4x optical zoom
    private static float droneZoomFovMul = 1.0F;
    private static long droneZoomLastNanos;
    private static long droneImpactTick = -1L;
    private static long droneFlashUntilTick = -1L;
    private static int droneImpactMode = -1;

    // Cached 5Hz drone rangefinder aim so renderMilitaryDroneHud never runs 175m raycasts at 144Hz
    private static int cachedDroneRange;
    private static String cachedDroneTarget = "";
    private static boolean cachedDroneEntityLock;
    private static long cachedDroneAimTick = -1L;

    // Free city-crossing director drone state
    private static Vec3 directorPos = Vec3.ZERO;
    private static Vec3 directorVel = Vec3.ZERO;
    private static float directorYaw, directorPitch = 24.0F;
    private static float directorSpeedMul = 1.25F;
    private static boolean directorCleanCinema;

    // Render-frame smooth camera state (shared for R12 + Swarm RTS)
    private static Vec3 smoothPos = null;
    private static float smoothYaw, smoothPitch;
    private static long lastFrameNanos;
    private static Vec3 milSmoothPivot = null;
    private static float milSmoothYaw, milSmoothPitch, milSmoothDist;
    private static Vec3 swarmSmoothPivot = null;
    private static float swarmSmoothYaw, swarmSmoothPitch, swarmSmoothDist;
    private static long swarmLastNanos;
    private static double lastMouseX = Double.NaN, lastMouseY = Double.NaN;

    private TacticalCameraController() {}

    public static Mode mode() { return mode; }
    public static boolean isDirectorCleanCinema() { return directorCleanCinema; }

    /** Pure headless-testable ETA in ticks for Drone optical pod laser-designated ordnance countdown display. */
    public static int droneStrikeEtaTicks(int strikeMode) {
        return DroneReconPayload.strikeEtaTicks(strikeMode);
    }

    /** Pure headless-testable top Y for Drone optical badges guaranteeing zero overlap with BattleScoreboardHud at 480p..4K. */
    public static int droneBadgeTopY(int guiW, boolean scoreboardEnabled, int leftBadgeW, int rightBadgeW) {
        int pad = 20;
        int leftEnd = pad + 4 + leftBadgeW + 8;
        int rightStart = guiW - pad - 4 - rightBadgeW - 8;
        if (scoreboardEnabled && rightStart - leftEnd < 340) {
            return 44; // Sit cleanly below full-width BattleScoreboardHud (y = 10..40) on narrow / 1080p GUI-scale-3 viewports
        }
        return pad + 4;
    }

    private static void resetDroneHudState() {
        droneImpactTick = -1L;
        droneFlashUntilTick = -1L;
        droneImpactMode = -1;
        droneZoomStep = 0;
        droneZoomFovMul = 1.0F;
        droneZoomLastNanos = 0L;
        cachedDroneRange = 0;
        cachedDroneTarget = "";
        cachedDroneEntityLock = false;
        cachedDroneAimTick = -1L;
    }

    /** True when ANY R12 camera mode overrides the player's first-person view. */
    public static boolean active() {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return false;
        if (mode == Mode.MILITARY_RTS) return mc.screen instanceof MilitaryRtsScreen;
        return mode != Mode.NONE;
    }

    /** True when an aerial screenless R12 mode (Flyer / Drone / Director) owns live mouse/keyboard input. */
    public static boolean ownsLiveInput() {
        return active() && mode != Mode.MILITARY_RTS;
    }

    /** True when physical player WASD/Jump/Sneak must be frozen (all R12 modes + Swarm RTS overhead). */
    public static boolean shouldFreezePlayerInput() {
        return active() || ClientSwarmCommands.tactical();
    }

    /** Pure headless-testable exponential render-frame smoothing factor. */
    public static float smoothFactor(double dtSec, double sharpness) {
        if (!Double.isFinite(dtSec) || dtSec <= 0.0) return 1.0F;
        return (float) Mth.clamp(1.0 - Math.exp(-Math.min(0.25, dtSec) * Math.max(1.0, sharpness)), 0.02, 1.0);
    }

    /** Pure headless-testable azimuth compass cardinal label. */
    public static String cardinalHeading(float yawDeg) {
        float norm = Math.floorMod(Math.round(yawDeg), 360);
        String[] dirs = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};
        int idx = Math.floorMod((int) Math.round(norm / 45.0F), 8);
        return dirs[idx];
    }

    /** Pure client-side Military RTS authorization preview (matches server MilitaryRtsServer.canCommandMilitaryRts). */
    public static boolean canMilitaryRtsClient(Minecraft mc) {
        if (mc == null || mc.player == null) return false;
        return CommandAccess.wearingOfficer(mc.player) || (mc.player.isCreative() && mc.player.hasPermissions(2));
    }

    /** Pure client-side Director Drone authorization preview. */
    public static boolean canDirectorClient(Minecraft mc) {
        if (mc == null || mc.player == null) return false;
        return mc.player.isCreative() || mc.player.isSpectator() || mc.player.hasPermissions(2);
    }

    private static void lockPlayerLook(Minecraft mc) {
        if (mc != null && mc.player != null) {
            lockedPlayerYaw = mc.player.getYRot();
            lockedPlayerPitch = mc.player.getXRot();
            playerLookLocked = true;
        }
    }

    public static void enterMilitaryRts() {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !ClientSwarmCommands.canCommand(mc)) return;
        if (!canMilitaryRtsClient(mc)) {
            mc.player.displayClientMessage(Component.translatable("message.blacklight.rts.military_auth_required"), true);
            return;
        }
        exitNonRtsServerSessions();
        mode = Mode.MILITARY_RTS;
        playerLookLocked = false;
        smoothPos = null;
        milSmoothPivot = null;
        lastFrameNanos = 0L;
        mc.setScreen(new MilitaryRtsScreen(mc.player.getYRot()));
    }

    public static void requestFlyerProjection() {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !ClientSwarmCommands.canCommand(mc)) return;
        if (mode == Mode.FLYER_PROJECTION) {
            exitToFirstPerson();
            return;
        }
        if (!PrototypeModeSystem.isActive(mc.player) && !mc.player.isCreative()) {
            mc.player.displayClientMessage(Component.translatable("message.blacklight.rts.prototype_required"), true);
            return;
        }
        exitNonRtsServerSessions();
        if (mc.screen != null) mc.setScreen(null);
        flyerCamYaw = mc.player.getYRot();
        flyerCamPitch = 20.0F;
        awaitingFlyerStart = true;
        FlyerProjectionPayload.sendStart();
    }

    public static void requestMilitaryDronePod() {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !ClientSwarmCommands.canCommand(mc)) return;
        if (mode == Mode.MILITARY_DRONE) {
            exitToFirstPerson();
            return;
        }
        if (!canMilitaryRtsClient(mc)) {
            mc.player.displayClientMessage(Component.translatable("message.blacklight.rts.military_auth_required"), true);
            return;
        }
        exitNonRtsServerSessions();
        if (mc.screen != null) mc.setScreen(null);
        droneGimbalYaw = mc.player.getYRot();
        droneGimbalPitch = 42.0F;
        awaitingDroneStart = true;
        DroneReconPayload.sendLaunchPod();
    }

    public static void enterDirectorDrone() {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.player.isPassenger()) return;
        if (!canDirectorClient(mc)) {
            mc.player.displayClientMessage(Component.translatable("message.blacklight.rts.director_auth_required"), true);
            return;
        }
        exitNonRtsServerSessions();
        if (mc.screen != null) mc.setScreen(null);
        mode = Mode.DIRECTOR_DRONE;
        lockPlayerLook(mc);
        double spawnY = Mth.clamp(mc.player.getEyePosition().y + 14.0,
                mc.level.getMinBuildHeight() + 6.0, mc.level.getMaxBuildHeight() - 6.0);
        directorPos = new Vec3(mc.player.getX(), spawnY, mc.player.getZ());
        directorVel = Vec3.ZERO;
        directorYaw = mc.player.getYRot();
        directorPitch = 22.0F;
        directorCleanCinema = false;
        smoothPos = directorPos;
        smoothYaw = directorYaw;
        smoothPitch = directorPitch;
        lastFrameNanos = 0L;
        lastMouseX = lastMouseY = Double.NaN;
        mc.player.displayClientMessage(Component.translatable("message.blacklight.rts.director_entered"), true);
    }

    public static void exitToFirstPerson() {
        exitNonRtsServerSessions();
        mode = Mode.NONE;
        awaitingFlyerStart = false;
        awaitingDroneStart = false;
        playerLookLocked = false;
        resetDroneHudState();
        smoothPos = null;
        milSmoothPivot = null;
        lastFrameNanos = 0L;
        lastMouseX = lastMouseY = Double.NaN;
        var mc = Minecraft.getInstance();
        if (mc.screen instanceof MilitaryRtsScreen) {
            mc.setScreen(null);
        }
    }

    public static void resetSwarmCameraSmoothing() {
        swarmSmoothPivot = null;
        swarmLastNanos = 0L;
    }

    /** Render-frame smooth camera placement shared with SwarmCommandScreen overhead RTS. */
    public static void placeSwarmCamera(Camera camera, Vec3 desiredPivot, float desiredYaw, float desiredPitch, float desiredDist) {
        long nowNanos = System.nanoTime();
        double dt = swarmLastNanos == 0L ? 0.016 : (nowNanos - swarmLastNanos) * 1e-9;
        swarmLastNanos = nowNanos;
        float alpha = smoothFactor(dt, 14.0);
        if (swarmSmoothPivot == null || swarmSmoothPivot.distanceToSqr(desiredPivot) > 120.0 * 120.0) {
            swarmSmoothPivot = desiredPivot;
            swarmSmoothYaw = desiredYaw;
            swarmSmoothPitch = desiredPitch;
            swarmSmoothDist = desiredDist;
        } else {
            swarmSmoothPivot = swarmSmoothPivot.lerp(desiredPivot, alpha);
            swarmSmoothYaw = Mth.rotLerp(alpha, swarmSmoothYaw, desiredYaw);
            swarmSmoothPitch = Mth.lerp(alpha, swarmSmoothPitch, desiredPitch);
            swarmSmoothDist = Mth.lerp(alpha, swarmSmoothDist, desiredDist);
        }
        var access = (PrototypeCameraAccess) camera;
        access.blacklight$setPosition(swarmSmoothPivot);
        access.blacklight$setRotation(swarmSmoothYaw, swarmSmoothPitch, 0.0F);
        access.blacklight$move(-access.blacklight$getMaxZoom(swarmSmoothDist), 0.0F, 0.0F);
    }

    private static void exitNonRtsServerSessions() {
        if (mode == Mode.FLYER_PROJECTION || awaitingFlyerStart) {
            FlyerProjectionPayload.sendStop();
            flyerEntityId = -1;
            awaitingFlyerStart = false;
        }
        if (mode == Mode.MILITARY_DRONE || awaitingDroneStart) {
            DroneReconPayload.sendStop();
            droneEntityId = -1;
            awaitingDroneStart = false;
            resetDroneHudState();
        }
    }

    public static void acceptFlyerState(FlyerProjectionStatePayload payload) {
        if (!payload.active()) {
            awaitingFlyerStart = false;
            if (mode == Mode.FLYER_PROJECTION) {
                mode = Mode.NONE;
                playerLookLocked = false;
                smoothPos = null;
            }
            flyerEntityId = -1;
            return;
        }
        if (mode == Mode.FLYER_PROJECTION) {
            // Regular 0.5s heartbeat: ONLY refresh health/entityId — NEVER close Chat, Pause, or Bestiary!
            flyerEntityId = payload.flyerEntityId();
            flyerHealth = payload.health();
            flyerMaxHealth = payload.maxHealth();
            return;
        }
        if (!awaitingFlyerStart) return;
        awaitingFlyerStart = false;
        mode = Mode.FLYER_PROJECTION;
        flyerEntityId = payload.flyerEntityId();
        flyerHealth = payload.health();
        flyerMaxHealth = payload.maxHealth();
        lastMouseX = lastMouseY = Double.NaN;
        smoothPos = null;
        lastFrameNanos = 0L;
        var mc = Minecraft.getInstance();
        lockPlayerLook(mc);
        if (mc.screen != null) mc.setScreen(null);
    }

    public static void acceptDroneState(DroneStatePayload payload) {
        if (!payload.active()) {
            awaitingDroneStart = false;
            if (mode == Mode.MILITARY_DRONE) {
                mode = Mode.NONE;
                playerLookLocked = false;
                smoothPos = null;
            }
            droneEntityId = -1;
            resetDroneHudState();
            return;
        }
        if (mode == Mode.MILITARY_DRONE) {
            droneEntityId = payload.droneEntityId();
            droneAmmo = payload.ammo();
            droneArmed = payload.armedUcav();
            if (payload.strikeEtaTicks() > 0 && payload.strikeMode() >= 0) {
                var mc = Minecraft.getInstance();
                if (mc.level != null) {
                    long now = mc.level.getGameTime();
                    droneImpactMode = payload.strikeMode();
                    droneImpactTick = now + payload.strikeEtaTicks();
                    droneFlashUntilTick = droneImpactTick + 14L;
                }
            }
            return;
        }
        if (!awaitingDroneStart) return;
        awaitingDroneStart = false;
        mode = Mode.MILITARY_DRONE;
        resetDroneHudState();
        droneEntityId = payload.droneEntityId();
        droneAmmo = payload.ammo();
        droneArmed = payload.armedUcav();
        lastMouseX = lastMouseY = Double.NaN;
        smoothPos = null;
        lastFrameNanos = 0L;
        var mc = Minecraft.getInstance();
        lockPlayerLook(mc);
        if (mc.screen != null) mc.setScreen(null);
    }

    public static void acceptOpenMode(TacticalModeOpenPayload payload) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        switch (payload.mode()) {
            case "military" -> enterMilitaryRts();
            case "swarm" -> {
                exitToFirstPerson();
                if (!ClientSwarmCommands.canCommand(mc)) return;
                var cam = mc.gameRenderer.getMainCamera();
                var captured = ClientSwarmCommands.aim(mc, cam.getPosition(), Vec3.directionFromRotation(cam.getXRot(), cam.getYRot()), 64);
                var screen = new SwarmCommandScreen(captured, null, false);
                screen.openDirectlyOverhead();
                mc.setScreen(screen);
            }
            case "flyer" -> requestFlyerProjection();
            case "drone" -> requestMilitaryDronePod();
            case "director" -> enterDirectorDrone();
            case "bestiary" -> {
                exitToFirstPerson();
                mc.setScreen(new FieldBestiaryScreen());
            }
            case "exit" -> exitToFirstPerson();
            default -> {}
        }
    }

    /** Highest-priority camera placement called from PrototypeChaseCameraMixin. */
    public static void placeCamera(Camera camera, float partial) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        long nowNanos = System.nanoTime();
        double dt = lastFrameNanos == 0L ? 0.016 : (nowNanos - lastFrameNanos) * 1e-9;
        lastFrameNanos = nowNanos;
        float alpha = smoothFactor(dt, 14.0);

        Vec3 desiredPos;
        float desiredYaw;
        float desiredPitch;

        if (mode == Mode.MILITARY_RTS && mc.screen instanceof MilitaryRtsScreen rts) {
            Vec3 desiredPivot = rts.pivot(partial);
            float desiredDist = rts.distance();
            desiredYaw = rts.orbitYaw(partial);
            desiredPitch = rts.pitch(partial);
            if (milSmoothPivot == null || milSmoothPivot.distanceToSqr(desiredPivot) > 120.0 * 120.0) {
                milSmoothPivot = desiredPivot;
                milSmoothYaw = desiredYaw;
                milSmoothPitch = desiredPitch;
                milSmoothDist = desiredDist;
            } else {
                milSmoothPivot = milSmoothPivot.lerp(desiredPivot, alpha);
                milSmoothYaw = Mth.rotLerp(alpha, milSmoothYaw, desiredYaw);
                milSmoothPitch = Mth.lerp(alpha, milSmoothPitch, desiredPitch);
                milSmoothDist = Mth.lerp(alpha, milSmoothDist, desiredDist);
            }
            var access = (PrototypeCameraAccess) camera;
            access.blacklight$setPosition(milSmoothPivot);
            access.blacklight$setRotation(milSmoothYaw, milSmoothPitch, 0.0F);
            access.blacklight$move(-access.blacklight$getMaxZoom(milSmoothDist), 0.0F, 0.0F);
            return;
        } else if (mode == Mode.FLYER_PROJECTION) {
            Entity flyer = mc.level.getEntity(flyerEntityId);
            Vec3 hostPos = flyer != null && flyer.isAlive()
                    ? flyer.getPosition(partial).add(0.0, 1.6, 0.0)
                    : mc.player.getPosition(partial).add(0.0, 12.0, 0.0);
            desiredYaw = flyerCamYaw;
            desiredPitch = flyerCamPitch;
            Vec3 back = Vec3.directionFromRotation(desiredPitch, desiredYaw).scale(-7.5);
            desiredPos = hostPos.add(back).add(0.0, 1.8, 0.0);
        } else if (mode == Mode.MILITARY_DRONE) {
            Entity drone = mc.level.getEntity(droneEntityId);
            desiredPos = drone != null && drone.isAlive()
                    ? drone.getPosition(partial).add(0.0, -0.65, 0.0)
                    : mc.player.getPosition(partial).add(0.0, 32.0, 0.0);
            desiredYaw = droneGimbalYaw;
            desiredPitch = droneGimbalPitch;
        } else if (mode == Mode.DIRECTOR_DRONE) {
            desiredPos = directorPos.add(directorVel.scale(partial));
            desiredYaw = directorYaw;
            desiredPitch = directorPitch;
        } else {
            return;
        }

        if (smoothPos == null || smoothPos.distanceToSqr(desiredPos) > 120.0 * 120.0) {
            smoothPos = desiredPos;
            smoothYaw = desiredYaw;
            smoothPitch = desiredPitch;
        } else {
            smoothPos = smoothPos.lerp(desiredPos, alpha);
            smoothYaw = Mth.rotLerp(alpha, smoothYaw, desiredYaw);
            smoothPitch = Mth.lerp(alpha, smoothPitch, desiredPitch);
        }

        var access = (PrototypeCameraAccess) camera;
        access.blacklight$setPosition(smoothPos);
        access.blacklight$setRotation(smoothYaw, smoothPitch, 0.0F);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        mode = Mode.NONE;
        awaitingFlyerStart = awaitingDroneStart = playerLookLocked = false;
        flyerEntityId = droneEntityId = -1;
        resetDroneHudState();
        smoothPos = null;
        milSmoothPivot = null;
        resetSwarmCameraSmoothing();
        MilitaryRtsScreen.clearPersistedState();
        lastLevel = lastPlayer = null;
        lastMouseX = lastMouseY = Double.NaN;
    }

    /** Clean Esc exit: intercept PauseScreen opening ONLY while window is active (so Alt-Tab pauses normally!). */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onScreenOpening(ScreenEvent.Opening event) {
        var mc = Minecraft.getInstance();
        if (ownsLiveInput() && mc.isWindowActive() && event.getNewScreen() instanceof PauseScreen) {
            event.setCanceled(true);
            exitToFirstPerson();
        }
    }

    /** Block vanilla punch / attack / use / pick-block during live screenless aerial modes. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        if (ownsLiveInput()) {
            event.setCanceled(true);
            event.setSwingHand(false);
        }
    }

    /** Route LMB/RMB cleanly in Flyer & Drone modes while cancelling vanilla mouse actions. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onMouseButton(InputEvent.MouseButton.Pre event) {
        if (!ownsLiveInput()) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.screen != null || !mc.isWindowActive()) return;
        int btn = event.getButton();
        if (btn == GLFW.GLFW_MOUSE_BUTTON_LEFT || btn == GLFW.GLFW_MOUSE_BUTTON_RIGHT || btn == GLFW.GLFW_MOUSE_BUTTON_MIDDLE) {
            event.setCanceled(true);
            if (event.getAction() != GLFW.GLFW_PRESS || !mc.mouseHandler.isMouseGrabbed()) return;
            if (mode == Mode.FLYER_PROJECTION) {
                Vec3 camPos = mc.gameRenderer.getMainCamera().getPosition();
                var lv = mc.gameRenderer.getMainCamera().getLookVector();
                Vec3 look = new Vec3(lv.x(), lv.y(), lv.z());
                var aimed = ClientSwarmCommands.aim(mc, camPos, look, 140.0);
                if (btn == GLFW.GLFW_MOUSE_BUTTON_LEFT && (aimed.entity() >= 0 || aimed.ground() != null)) {
                    FlyerProjectionPayload.sendAerialOrder("mark_attack", aimed.entity(), aimed.ground());
                } else if (btn == GLFW.GLFW_MOUSE_BUTTON_RIGHT && aimed.ground() != null) {
                    FlyerProjectionPayload.sendAerialOrder("mark_move", -1, aimed.ground());
                }
            } else if (mode == Mode.MILITARY_DRONE && btn == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                Vec3 camPos = mc.gameRenderer.getMainCamera().getPosition();
                var lv = mc.gameRenderer.getMainCamera().getLookVector();
                Vec3 look = new Vec3(lv.x(), lv.y(), lv.z());
                var aimed = ClientSwarmCommands.aim(mc, camPos, look, 175.0);
                if (aimed.entity() >= 0 || aimed.ground() != null) {
                    DroneReconPayload.sendLaserDesignate(droneStrikeMode, aimed.entity(), aimed.ground());
                }
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void freezePlayerMovement(MovementInputUpdateEvent event) {
        if (!shouldFreezePlayerInput()) return;
        var input = event.getInput();
        input.forwardImpulse = 0.0F;
        input.leftImpulse = 0.0F;
        input.up = input.down = input.left = input.right = false;
        input.jumping = false;
        input.shiftKeyDown = false;
        event.getEntity().setSprinting(false);
    }

    private static void enforceLockedPlayerLook(Minecraft mc) {
        if (!playerLookLocked || mc == null || mc.player == null) return;
        mc.player.setYRot(lockedPlayerYaw);
        mc.player.setXRot(lockedPlayerPitch);
        mc.player.yRotO = lockedPlayerYaw;
        mc.player.xRotO = lockedPlayerPitch;
        mc.player.yHeadRot = lockedPlayerYaw;
        mc.player.yHeadRotO = lockedPlayerYaw;
    }

    private static void drainVanillaLiveKeys(Minecraft mc) {
        for (KeyMapping km : mc.options.keyHotbarSlots) {
            while (km.consumeClick()) {}
        }
        while (mc.options.keyAttack.consumeClick()) {}
        while (mc.options.keyUse.consumeClick()) {}
        while (mc.options.keyPickItem.consumeClick()) {}
        while (mc.options.keySwapOffhand.consumeClick()) {}
        while (mc.options.keyDrop.consumeClick()) {}
        while (mc.options.keyInventory.consumeClick()) {}
        while (mc.options.keyTogglePerspective.consumeClick()) {}
        mc.options.keyPlayerList.setDown(false);
    }

    /** Drain vanilla keybinds & lock player look BEFORE Minecraft.handleKeybinds() runs in tick! */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onClientTickPre(ClientTickEvent.Pre event) {
        if (!ownsLiveInput()) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        enforceLockedPlayerLook(mc);
        if (mc.screen == null) {
            drainVanillaLiveKeys(mc);
        }
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (!ClientSwarmCommands.tactical()) {
            resetSwarmCameraSmoothing();
        }
        if (lastLevel != mc.level || lastPlayer != mc.player) {
            if (lastLevel != mc.level) {
                MilitaryRtsScreen.clearPersistedState();
                milSmoothPivot = null;
            }
            if (mode != Mode.NONE || awaitingFlyerStart || awaitingDroneStart) {
                if (mc.getConnection() != null) exitNonRtsServerSessions();
                mode = Mode.NONE;
                awaitingFlyerStart = awaitingDroneStart = playerLookLocked = false;
                flyerEntityId = droneEntityId = -1;
                resetDroneHudState();
                smoothPos = null;
            }
            lastMouseX = lastMouseY = Double.NaN;
            lastLevel = mc.level;
            lastPlayer = mc.player;
        }
        if (mc.level == null || mc.player == null) return;
        if ((!mc.player.isAlive() || mc.player.isPassenger()
                || (mode == Mode.DIRECTOR_DRONE && !canDirectorClient(mc))) && mode != Mode.NONE) {
            exitToFirstPerson();
            return;
        }
        if (mode == Mode.MILITARY_RTS && !(mc.screen instanceof MilitaryRtsScreen)) {
            mode = Mode.NONE;
            smoothPos = null;
            return;
        }
        if (mode == Mode.NONE || mode == Mode.MILITARY_RTS) return;

        // Keep player body look locked while operating aerial camera
        enforceLockedPlayerLook(mc);
        drainVanillaLiveKeys(mc);

        // If chat / menu / alt-tab is active, reset mouse baseline and idle steering cleanly
        if (mc.screen != null || !mc.mouseHandler.isMouseGrabbed() || !mc.isWindowActive()) {
            lastMouseX = lastMouseY = Double.NaN;
            if (mode == Mode.FLYER_PROJECTION) {
                FlyerProjectionPayload.sendSteer(flyerCamYaw, flyerCamPitch, 0.0F, 0.0F, 0.0F);
            } else if (mode == Mode.DIRECTOR_DRONE) {
                directorVel = directorVel.scale(0.5);
            }
            return;
        }

        // Update mouse-look rotation for Flyer / Drone / Director modes (respects invertYMouse!) without rotating player body
        double mx = mc.mouseHandler.xpos();
        double my = mc.mouseHandler.ypos();
        if (!Double.isNaN(lastMouseX)) {
            double sens = mc.options.sensitivity().get() * 0.6 + 0.2;
            double scale = sens * sens * sens * 1.15;
            float dYaw = (float) ((mx - lastMouseX) * scale);
            float ySign = mc.options.invertYMouse().get() ? -1.0F : 1.0F;
            float dPitch = (float) ((my - lastMouseY) * scale) * ySign;
            if (mode == Mode.FLYER_PROJECTION) {
                flyerCamYaw = Mth.wrapDegrees(flyerCamYaw + dYaw);
                flyerCamPitch = Mth.clamp(flyerCamPitch + dPitch, -45.0F, 72.0F);
            } else if (mode == Mode.MILITARY_DRONE) {
                droneGimbalYaw = Mth.wrapDegrees(droneGimbalYaw + dYaw);
                droneGimbalPitch = Mth.clamp(droneGimbalPitch + dPitch, -10.0F, 88.0F);
            } else if (mode == Mode.DIRECTOR_DRONE) {
                directorYaw = Mth.wrapDegrees(directorYaw + dYaw);
                directorPitch = Mth.clamp(directorPitch + dPitch, -80.0F, 85.0F);
            }
        }
        lastMouseX = mx;
        lastMouseY = my;

        long win = mc.getWindow().getWindow();
        boolean fwd = InputConstants.isKeyDown(win, GLFW.GLFW_KEY_W) || InputConstants.isKeyDown(win, GLFW.GLFW_KEY_UP);
        boolean back = InputConstants.isKeyDown(win, GLFW.GLFW_KEY_S) || InputConstants.isKeyDown(win, GLFW.GLFW_KEY_DOWN);
        boolean left = InputConstants.isKeyDown(win, GLFW.GLFW_KEY_A) || InputConstants.isKeyDown(win, GLFW.GLFW_KEY_LEFT);
        boolean right = InputConstants.isKeyDown(win, GLFW.GLFW_KEY_D) || InputConstants.isKeyDown(win, GLFW.GLFW_KEY_RIGHT);
        boolean up = InputConstants.isKeyDown(win, GLFW.GLFW_KEY_SPACE);
        boolean down = InputConstants.isKeyDown(win, GLFW.GLFW_KEY_LEFT_SHIFT);
        float fVal = (fwd ? 1.0F : 0.0F) - (back ? 1.0F : 0.0F);
        float sVal = (left ? 1.0F : 0.0F) - (right ? 1.0F : 0.0F);
        float vVal = (up ? 1.0F : 0.0F) - (down ? 1.0F : 0.0F);

        if (mode == Mode.FLYER_PROJECTION) {
            FlyerProjectionPayload.sendSteer(flyerCamYaw, flyerCamPitch, fVal, sVal, vVal);
        } else if (mode == Mode.DIRECTOR_DRONE) {
            double rad = Math.toRadians(directorYaw);
            Vec3 look3d = Vec3.directionFromRotation(directorPitch, directorYaw);
            Vec3 leftVec = new Vec3(Math.cos(rad), 0.0, Math.sin(rad));
            Vec3 targetVel = look3d.scale(fVal).add(leftVec.scale(sVal)).add(0.0, vVal * 0.85, 0.0);
            if (targetVel.lengthSqr() > 1e-4) {
                targetVel = targetVel.normalize().scale(0.85 * directorSpeedMul);
            }
            directorVel = directorVel.lerp(targetVel, 0.28);
            double minY = mc.level.getMinBuildHeight() + 4.5;
            double maxY = mc.level.getMaxBuildHeight() - 4.5;
            double nx = directorPos.x + directorVel.x;
            double ny = Mth.clamp(directorPos.y + directorVel.y, minY, maxY);
            double nz = directorPos.z + directorVel.z;
            BlockPos bpX = BlockPos.containing(nx, ny, directorPos.z);
            if (!mc.level.hasChunkAt(bpX) || !mc.level.getWorldBorder().isWithinBounds(bpX)) {
                nx = directorPos.x;
                directorVel = new Vec3(0.0, directorVel.y, directorVel.z);
            }
            BlockPos bpZ = BlockPos.containing(nx, ny, nz);
            if (!mc.level.hasChunkAt(bpZ) || !mc.level.getWorldBorder().isWithinBounds(bpZ)) {
                nz = directorPos.z;
                directorVel = new Vec3(directorVel.x, directorVel.y, 0.0);
            }
            directorPos = new Vec3(nx, ny, nz);
        }
        if (mode == Mode.MILITARY_DRONE && (mc.level.getGameTime() - cachedDroneAimTick >= 4L || cachedDroneAimTick > mc.level.getGameTime())) {
            cachedDroneAimTick = mc.level.getGameTime();
            Vec3 camPos = mc.gameRenderer.getMainCamera().getPosition();
            var lv = mc.gameRenderer.getMainCamera().getLookVector();
            var aimed = ClientSwarmCommands.aim(mc, camPos, new Vec3(lv.x(), lv.y(), lv.z()), 175.0);
            cachedDroneEntityLock = false;
            cachedDroneRange = 0;
            cachedDroneTarget = Component.translatable("hud.blacklight.rts.drone_ground").getString();
            if (aimed.entity() >= 0 && mc.level.getEntity(aimed.entity()) != null) {
                Entity tgt = mc.level.getEntity(aimed.entity());
                cachedDroneRange = (int) Math.round(camPos.distanceTo(tgt.position()));
                cachedDroneTarget = tgt.getDisplayName().getString();
                cachedDroneEntityLock = true;
            } else if (aimed.ground() != null) {
                cachedDroneRange = (int) Math.round(camPos.distanceTo(aimed.ground().getCenter()));
                cachedDroneTarget = aimed.ground().getX() + "," + aimed.ground().getZ();
            }
        }
    }

    @SubscribeEvent
    public static void onKeyInput(InputEvent.Key event) {
        if (event.getAction() != GLFW.GLFW_PRESS) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.screen != null) return;
        if (mode == Mode.NONE || mode == Mode.MILITARY_RTS) return;

        int key = event.getKey();
        if (key == GLFW.GLFW_KEY_TAB) {
            BattleScoreboardHud.toggle();
            return;
        }
        if (mode == Mode.FLYER_PROJECTION && key == GLFW.GLFW_KEY_R) {
            FlyerProjectionPayload.sendAerialOrder("recall_swarm", -1, null);
            return;
        }
        if (mode == Mode.MILITARY_DRONE) {
            if (key == GLFW.GLFW_KEY_1) droneStrikeMode = DroneReconPayload.STRIKE_ARTILLERY;
            else if (key == GLFW.GLFW_KEY_2) droneStrikeMode = DroneReconPayload.STRIKE_A10;
            else if (key == GLFW.GLFW_KEY_3) droneStrikeMode = DroneReconPayload.STRIKE_F35;
            else if (key == GLFW.GLFW_KEY_4) droneStrikeMode = DroneReconPayload.STRIKE_NAVAL;
            else if (key == GLFW.GLFW_KEY_5) droneStrikeMode = DroneReconPayload.STRIKE_AIRDROP;
            else if (key == GLFW.GLFW_KEY_6) droneStrikeMode = DroneReconPayload.STRIKE_THERMOBARIC;
            else if (key == GLFW.GLFW_KEY_C) droneFlirTint = !droneFlirTint;
            else if (key == GLFW.GLFW_KEY_G) enterDirectorDrone();
        } else if (mode == Mode.DIRECTOR_DRONE) {
            if (key == GLFW.GLFW_KEY_H) directorCleanCinema = !directorCleanCinema;
            else if (key == GLFW.GLFW_KEY_O) enterMilitaryRts();
            else if (key == GLFW.GLFW_KEY_G) requestMilitaryDronePod();
        }
    }

    public static float droneZoomMultiplier(int step) {
        return switch (Math.clamp(step, 0, 2)) {
            case 1 -> 0.56F;
            case 2 -> 0.30F;
            default -> 1.0F;
        };
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
        if (!ownsLiveInput()) return;
        var mc = Minecraft.getInstance();
        if (mc.screen != null) return;
        double delta = event.getScrollDeltaY();
        if (mode == Mode.DIRECTOR_DRONE) {
            directorSpeedMul = Mth.clamp(directorSpeedMul + (float) delta * 0.25F, 0.35F, 4.0F);
        } else if (mode == Mode.MILITARY_DRONE && Math.abs(delta) > 0.01) {
            droneZoomStep = Math.clamp(droneZoomStep + (delta > 0 ? 1 : -1), 0, 2);
        }
        // Always cancel mouse wheel in screenless aerial modes so hotbar slot never rotates
        event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onComputeFov(ViewportEvent.ComputeFov event) {
        if (!event.usedConfiguredFov()) return;
        if (mode == Mode.MILITARY_DRONE && active()) {
            long nowNanos = System.nanoTime();
            double dt = droneZoomLastNanos == 0L ? 0.016 : (nowNanos - droneZoomLastNanos) * 1e-9;
            droneZoomLastNanos = nowNanos;
            float target = droneZoomMultiplier(droneZoomStep);
            droneZoomFovMul = Mth.lerp(smoothFactor(dt, 14.0), droneZoomFovMul, target);
            event.setFOV(event.getFOV() * droneZoomFovMul);
        } else {
            droneZoomFovMul = 1.0F;
            droneZoomLastNanos = 0L;
        }
    }

    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        if (active()) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onHideVanillaHud(RenderGuiLayerEvent.Pre event) {
        var mc = Minecraft.getInstance();
        boolean modalUi = mc.screen instanceof FieldBestiaryScreen || mc.screen instanceof FieldDeskScreen;
        boolean wheelUi = mc.screen instanceof SwarmWheelScreen;
        boolean rtsOrWheel = mc.screen instanceof MilitaryRtsScreen || wheelUi;
        boolean fullUi = modalUi || mc.screen instanceof MilitaryRtsScreen;
        if (!active() && !fullUi && !rtsOrWheel) return;
        var layer = event.getName();
        if (rtsOrWheel && layer.equals(VanillaGuiLayers.OVERLAY_MESSAGE)) {
            event.setCanceled(true);
            return;
        }
        if (wheelUi && (layer.equals(VanillaGuiLayers.HOTBAR)
                || layer.equals(VanillaGuiLayers.EXPERIENCE_BAR)
                || layer.equals(VanillaGuiLayers.EXPERIENCE_LEVEL)
                || layer.equals(VanillaGuiLayers.SELECTED_ITEM_NAME)
                || layer.equals(VanillaGuiLayers.PLAYER_HEALTH)
                || layer.equals(VanillaGuiLayers.FOOD_LEVEL)
                || layer.equals(VanillaGuiLayers.ARMOR_LEVEL)
                || layer.equals(VanillaGuiLayers.VEHICLE_HEALTH)
                || layer.equals(VanillaGuiLayers.AIR_LEVEL))) {
            event.setCanceled(true);
            return;
        }
        if (!active() && !fullUi) return;
        if (layer.equals(VanillaGuiLayers.HOTBAR)
                || layer.equals(VanillaGuiLayers.EXPERIENCE_BAR)
                || layer.equals(VanillaGuiLayers.EXPERIENCE_LEVEL)
                || layer.equals(VanillaGuiLayers.SELECTED_ITEM_NAME)
                || layer.equals(VanillaGuiLayers.PLAYER_HEALTH)
                || layer.equals(VanillaGuiLayers.FOOD_LEVEL)
                || layer.equals(VanillaGuiLayers.ARMOR_LEVEL)
                || layer.equals(VanillaGuiLayers.CROSSHAIR)
                || layer.equals(VanillaGuiLayers.EFFECTS)
                || (modalUi && layer.equals(VanillaGuiLayers.OVERLAY_MESSAGE))) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onRenderOverlay(RenderGuiLayerEvent.Post event) {
        if (!active() || mode == Mode.MILITARY_RTS) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.screen != null || mc.options.hideGui) return;
        GuiGraphics g = event.getGuiGraphics();
        int w = mc.getWindow().getGuiScaledWidth();
        int h = mc.getWindow().getGuiScaledHeight();

        // Render FLIR green thermal wash BEFORE Chat/Actionbar (on CAMERA_OVERLAYS) so messages stay razor-crisp!
        if (event.getName().equals(VanillaGuiLayers.CAMERA_OVERLAYS)) {
            if (mode == Mode.MILITARY_DRONE && droneFlirTint) {
                g.fill(0, 0, w, h, 0x420D3422);
                for (int sy = 0; sy < h; sy += 4) {
                    g.fill(0, sy, w, sy + 1, 0x1A04160E);
                }
                int vig = Math.max(8, Math.min(20, w / 36));
                g.fill(0, 0, w, vig, 0x3604100A);
                g.fill(0, h - vig, w, h, 0x3604100A);
                g.fill(0, vig, vig, h - vig, 0x2C04100A);
                g.fill(w - vig, vig, w, h - vig, 0x2C04100A);
            }
            return;
        }
        if (!event.getName().equals(VanillaGuiLayers.CHAT)) return;

        if (mode == Mode.FLYER_PROJECTION) {
            renderFlyerProjectionHud(g, mc, w, h);
        } else if (mode == Mode.MILITARY_DRONE) {
            renderMilitaryDroneHud(g, mc, w, h);
        } else if (mode == Mode.DIRECTOR_DRONE) {
            renderDirectorDroneHud(g, mc, w, h);
        }
    }

    private static String fit(net.minecraft.client.gui.Font font, String text, int maxW) {
        if (maxW <= 8) return "";
        if (font.width(text) <= maxW) return text;
        int ell = font.width("…");
        return font.plainSubstrByWidth(text, Math.max(4, maxW - ell)) + "…";
    }

    private static void renderFlyerProjectionHud(GuiGraphics g, Minecraft mc, int w, int h) {
        var font = mc.font;
        int c = 0xCCDC383F;
        g.fill(8, 8, 36, 10, c); g.fill(8, 8, 10, 36, c);
        g.fill(w - 36, 8, w - 8, 10, c); g.fill(w - 10, 8, w - 8, 36, c);
        g.fill(8, h - 10, 36, h - 8, c); g.fill(8, h - 36, 10, h - 8, c);
        g.fill(w - 36, h - 10, w - 8, h - 8, c); g.fill(w - 10, h - 36, w - 8, h - 8, c);

        int cx = w / 2, cy = h / 2;
        g.hLine(cx - 12, cx - 4, cy, 0xE6FF686B);
        g.hLine(cx + 4, cx + 12, cy, 0xE6FF686B);
        g.vLine(cx, cy - 12, cy - 4, 0xE6FF686B);
        g.vLine(cx, cy + 4, cy + 12, 0xE6FF686B);
        g.fill(cx - 1, cy - 1, cx + 1, cy + 1, 0xFFFFD8A8);

        Entity flyer = mc.level.getEntity(flyerEntityId);
        int alt = flyer != null ? (int) Math.round(flyer.getY()) : (int) Math.round(mc.player.getY() + 12);
        BattleScoreboardHud.render(g, font, w, 10, Component.translatable("hud.blacklight.rts.mode_flyer").getString());

        int bw = Math.min(540, w - 16);
        int bx = (w - bw) / 2;
        int by = h - 34;
        g.fill(bx, by, bx + bw, by + 24, 0xCC1E0E12);
        g.renderOutline(bx, by, bw, 24, 0xCCD6444B);
        String line1 = fit(font, Component.translatable("hud.blacklight.rts.flyer_status",
                Math.round(flyerHealth), Math.max(1, Math.round(flyerMaxHealth)), alt, cardinalHeading(flyerCamYaw)).getString(), bw - 12);
        String line2 = fit(font, Component.translatable("hud.blacklight.rts.flyer_controls").getString(), bw - 12);
        g.drawCenteredString(font, line1, w / 2, by + 3, 0xFFFFB2A8);
        g.drawCenteredString(font, line2, w / 2, by + 13, 0xFFE6D5D0);
    }

    private static void renderMilitaryDroneHud(GuiGraphics g, Minecraft mc, int w, int h) {
        var font = mc.font;
        long now = mc.level.getGameTime();
        int lineCol = droneFlirTint ? 0xDD6AE8A2 : 0xCCD2E8F0;
        int pad = 20;
        g.hLine(pad, pad + 34, pad, lineCol); g.vLine(pad, pad, pad + 34, lineCol);
        g.hLine(w - pad - 34, w - pad, pad, lineCol); g.vLine(w - pad, pad, pad + 34, lineCol);
        g.hLine(pad, pad + 34, h - pad, lineCol); g.vLine(pad, h - pad - 34, h - pad, lineCol);
        g.hLine(w - pad - 34, w - pad, h - pad, lineCol); g.vLine(w - pad, h - pad - 34, h - pad, lineCol);

        // Optical sensor badge (top-left) + independent Drone callsign/ALT/MSL telemetry (top-right, zero overlap with BattleScoreboardHud!)
        String zoomTag = droneZoomStep == 2 ? "4×" : (droneZoomStep == 1 ? "2×" : "1×");
        String opticsBadge = (droneFlirTint ? "FLIR // IR " : "EO // DAY ") + zoomTag;
        int obW = font.width(opticsBadge) + 10;

        Vec3 camPos = mc.gameRenderer.getMainCamera().getPosition();
        Entity drone = mc.level.getEntity(droneEntityId);
        int alt = drone != null ? (int) Math.round(drone.getY()) : (int) Math.round(camPos.y);
        String callsign = Component.translatable(droneArmed ? "hud.blacklight.rts.drone_callsign_mq9" : "hud.blacklight.rts.drone_callsign_rq7").getString();
        String altTag = Component.translatable("hud.blacklight.rts.drone_alt", alt).getString();
        String rightBadge = droneArmed ? callsign + " · " + altTag + " · MSL " + droneAmmo : callsign + " · " + altTag;
        int rbW = font.width(rightBadge) + 10;
        int badgeY = droneBadgeTopY(w, BattleScoreboardHud.isEnabled(), obW, rbW);

        g.fill(pad + 4, badgeY, pad + 4 + obW, badgeY + 12, 0xC0081612);
        g.renderOutline(pad + 4, badgeY, obW, 12, lineCol);
        g.drawString(font, opticsBadge, pad + 9, badgeY + 2, droneFlirTint ? 0xFF7CF5B4 : 0xFFE2F2FA, false);

        if (w - pad - 4 - rbW > pad + 10 + obW) {
            int rbx = w - pad - 4 - rbW;
            g.fill(rbx, badgeY, rbx + rbW, badgeY + 12, 0xC0081612);
            g.renderOutline(rbx, badgeY, rbW, 12, lineCol);
            g.drawString(font, rightBadge, rbx + 5, badgeY + 2, 0xFFB8F8D4, false);
        }

        int cx = w / 2, cy = h / 2;
        g.hLine(cx - 24, cx - 7, cy, lineCol);
        g.hLine(cx + 7, cx + 24, cy, lineCol);
        g.vLine(cx, cy - 20, cy - 7, lineCol);
        g.vLine(cx, cy + 7, cy + 20, lineCol);
        g.renderOutline(cx - 8, cy - 8, 16, 16, droneFlirTint ? 0xBB8BF5B8 : 0xBBD8ECF4);

        // Live laser-strike impact countdown & detonation flash banner
        if (droneImpactTick > 0L) {
            if (now < droneImpactTick) {
                double remSec = (droneImpactTick - now) / 20.0;
                String etaKey = droneImpactMode == DroneReconPayload.STRIKE_AIRDROP
                        ? "hud.blacklight.rts.drone_drop_eta"
                        : droneImpactMode == DroneReconPayload.STRIKE_THERMOBARIC
                                ? "hud.blacklight.rts.drone_moab_eta"
                                : "hud.blacklight.rts.drone_impact_eta";
                String etaTxt = Component.translatable(etaKey, String.format(java.util.Locale.ROOT, "%.1f", remSec)).getString();
                int ew = font.width(etaTxt) + 12;
                int ex = cx - ew / 2;
                int ey = cy + 24;
                boolean pulse = ((now / 3L) & 1L) == 0;
                int col = droneImpactMode == DroneReconPayload.STRIKE_AIRDROP ? 0xFF68F0A8
                        : droneImpactMode == DroneReconPayload.STRIKE_THERMOBARIC ? (pulse ? 0xFFFF4626 : 0xFFFFB240)
                        : (pulse ? 0xFFFF9A56 : 0xFFFFD07A);
                g.fill(ex, ey, ex + ew, ey + 13, 0xCC121814);
                g.renderOutline(ex, ey, ew, 13, col);
                g.drawCenteredString(font, etaTxt, cx, ey + 3, col);
            } else if (now <= droneFlashUntilTick) {
                if (now - droneImpactTick <= 3L) {
                    int flashAlpha = (int) ((4L - (now - droneImpactTick)) * (droneImpactMode == DroneReconPayload.STRIKE_THERMOBARIC ? 34L : 24L));
                    int flashRgb = droneImpactMode == DroneReconPayload.STRIKE_AIRDROP ? 0x48E898
                            : droneImpactMode == DroneReconPayload.STRIKE_THERMOBARIC ? 0xFF6E24 : 0xFFD890;
                    g.fill(0, 0, w, h, (flashAlpha << 24) | flashRgb);
                }
                String hitKey = droneImpactMode == DroneReconPayload.STRIKE_AIRDROP
                        ? "hud.blacklight.rts.drone_drop_done"
                        : droneImpactMode == DroneReconPayload.STRIKE_THERMOBARIC
                                ? "hud.blacklight.rts.drone_moab_done"
                                : "hud.blacklight.rts.drone_impact_hit";
                String hitTxt = Component.translatable(hitKey).getString();
                int hw = font.width(hitTxt) + 12;
                g.fill(cx - hw / 2, cy + 24, cx + hw / 2, cy + 37, 0xCC1A140E);
                g.renderOutline(cx - hw / 2, cy + 24, hw, 13, 0xFFFFD878);
                g.drawCenteredString(font, hitTxt, cx, cy + 27, 0xFFFFE69A);
            } else {
                droneImpactTick = -1L;
                droneImpactMode = -1;
            }
        }

        if (cachedDroneEntityLock) {
            g.renderOutline(cx - 12, cy - 12, 24, 24, 0xFFFF6860);
        }
        String lockStr = cachedDroneTarget.isEmpty() ? Component.translatable("hud.blacklight.rts.drone_ground").getString() : cachedDroneTarget;
        String rngLine = fit(font, Component.translatable("hud.blacklight.rts.drone_rng", cachedDroneRange, lockStr).getString(), Math.max(60, w / 2 - 28));
        int rngW = font.width(rngLine);
        g.fill(cx + 13, cy - 6, cx + 19 + rngW, cy + 6, 0xB8091511);
        g.renderOutline(cx + 13, cy - 6, rngW + 6, 12, 0x8848A878);
        g.drawString(font, rngLine, cx + 16, cy - 4, 0xFFB0FFD0, false);

        if (badgeY == pad + 4) {
            BattleScoreboardHud.renderInBounds(g, font, pad + 12 + obW, w - pad - 12 - rbW, 10, callsign + " · " + altTag);
        } else {
            BattleScoreboardHud.render(g, font, w, 10, callsign + " · " + altTag);
        }

        String[] modes = {
                Component.translatable("hud.blacklight.rts.strike_artillery").getString(),
                Component.translatable("hud.blacklight.rts.strike_a10").getString(),
                Component.translatable("hud.blacklight.rts.strike_f35").getString(),
                Component.translatable("hud.blacklight.rts.strike_naval").getString(),
                Component.translatable("hud.blacklight.rts.strike_airdrop").getString(),
                Component.translatable("hud.blacklight.rts.strike_moab").getString()
        };
        int bw = Math.min(600, w - 16);
        int bx = (w - bw) / 2;
        int by = h - 42;
        g.fill(bx, by, bx + bw, by + 32, 0xCC0A1814);
        g.renderOutline(bx, by, bw, 32, lineCol);
        int slotW = Math.max(16, bw / 6);
        for (int i = 0; i < 6; i++) {
            int sx = bx + i * slotW;
            boolean sel = i == droneStrikeMode;
            if (sel) {
                int selBg = i == 4 ? 0xAA1F7A52 : (i == 5 ? 0xAA8A3018 : 0xAA2A7858);
                g.fill(sx + 2, by + 2, sx + slotW - 2, by + 16, selBg);
            }
            String label = fit(font, "[" + (i + 1) + "] " + modes[i], slotW - 5);
            g.drawCenteredString(font, label, sx + slotW / 2, by + 5, sel ? 0xFFFFFFFF : 0xFF96CBB0);
        }
        String hint = fit(font, Component.translatable("hud.blacklight.rts.drone_controls", droneFlirTint ? "FLIR" : "EO").getString(), bw - 12);
        g.drawCenteredString(font, hint, w / 2, by + 20, 0xFFB8E8CE);
    }

    private static void renderDirectorDroneHud(GuiGraphics g, Minecraft mc, int w, int h) {
        if (directorCleanCinema) return;
        var font = mc.font;
        BattleScoreboardHud.render(g, font, w, 10,
                Component.translatable("hud.blacklight.rts.mode_director").getString());
        String rawInfo = Component.translatable("hud.blacklight.rts.director_controls",
                String.format(java.util.Locale.ROOT, "%.1fx", directorSpeedMul),
                (int) Math.round(directorPos.x), (int) Math.round(directorPos.y), (int) Math.round(directorPos.z)).getString();
        int maxW = Math.max(80, w - 16);
        String info = fit(font, rawInfo, maxW - 14);
        int tw = Math.min(maxW, font.width(info) + 16);
        int tx = (w - tw) / 2;
        int ty = h - 24;
        g.fill(tx, ty, tx + tw, ty + 16, 0xB80E141B);
        g.renderOutline(tx, ty, tw, 16, 0xAA688FA0);
        g.drawCenteredString(font, info, w / 2, ty + 4, 0xFFE4EEF2);
    }
}
