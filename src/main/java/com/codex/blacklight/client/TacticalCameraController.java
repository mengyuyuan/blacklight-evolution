package com.codex.blacklight.client;

import com.codex.blacklight.entity.EncounterMob;
import com.codex.blacklight.entity.MilitaryAttackUav;
import com.codex.blacklight.entity.MilitaryUav;
import com.codex.blacklight.mixin.client.PrototypeCameraAccess;
import com.codex.blacklight.network.DroneReconPayload;
import com.codex.blacklight.network.DroneStatePayload;
import com.codex.blacklight.network.FlyerProjectionPayload;
import com.codex.blacklight.network.FlyerProjectionStatePayload;
import com.codex.blacklight.network.TacticalModeOpenPayload;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import org.lwjgl.glfw.GLFW;

/**
 * Unified R12 Tactical & Aerial Camera Controller plugged at top priority into PrototypeChaseCameraMixin.
 * Always preserves mc.getCameraEntity() == mc.player so zero client rendering or HUD systems break,
 * while freezing physical player WASD input and delivering render-frame smooth damped motion across:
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

    // Free city-crossing director drone state
    private static Vec3 directorPos = Vec3.ZERO;
    private static Vec3 directorVel = Vec3.ZERO;
    private static float directorYaw, directorPitch = 24.0F;
    private static float directorSpeedMul = 1.25F;
    private static boolean directorCleanCinema;

    // Render-frame smooth camera state
    private static Vec3 smoothPos = null;
    private static float smoothYaw, smoothPitch;
    private static long lastFrameNanos;
    private static double lastMouseX = Double.NaN, lastMouseY = Double.NaN;
    private static boolean prevLmbDown, prevRmbDown;

    private TacticalCameraController() {}

    public static Mode mode() { return mode; }

    /** True when ANY R12 camera mode overrides the player's first-person view. */
    public static boolean active() {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return false;
        if (mode == Mode.MILITARY_RTS) return mc.screen instanceof MilitaryRtsScreen;
        return mode != Mode.NONE;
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
        // Minecraft yaw: 0=S, 90=W, 180=N, 270=E
        String[] dirs = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};
        int idx = Math.floorMod((int) Math.round(norm / 45.0F), 8);
        return dirs[idx];
    }

    public static void enterMilitaryRts() {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        exitNonRtsServerSessions();
        mode = Mode.MILITARY_RTS;
        smoothPos = null;
        mc.setScreen(new MilitaryRtsScreen(mc.player.getYRot()));
    }

    public static void requestFlyerProjection() {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        if (mode == Mode.FLYER_PROJECTION) {
            exitToFirstPerson();
            return;
        }
        exitNonRtsServerSessions();
        if (mc.screen != null) mc.setScreen(null);
        flyerCamYaw = mc.player.getYRot();
        flyerCamPitch = 20.0F;
        FlyerProjectionPayload.sendStart();
    }

    public static void requestMilitaryDronePod() {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        if (mode == Mode.MILITARY_DRONE) {
            exitToFirstPerson();
            return;
        }
        exitNonRtsServerSessions();
        if (mc.screen != null) mc.setScreen(null);
        droneGimbalYaw = mc.player.getYRot();
        droneGimbalPitch = 42.0F;
        DroneReconPayload.sendLaunchPod();
    }

    public static void enterDirectorDrone() {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        exitNonRtsServerSessions();
        if (mc.screen != null) mc.setScreen(null);
        mode = Mode.DIRECTOR_DRONE;
        directorPos = mc.player.getEyePosition().add(0.0, 14.0, 0.0);
        directorVel = Vec3.ZERO;
        directorYaw = mc.player.getYRot();
        directorPitch = 22.0F;
        directorCleanCinema = false;
        smoothPos = directorPos;
        smoothYaw = directorYaw;
        smoothPitch = directorPitch;
        mc.player.displayClientMessage(Component.translatable("message.blacklight.rts.director_entered"), true);
    }

    public static void exitToFirstPerson() {
        exitNonRtsServerSessions();
        mode = Mode.NONE;
        smoothPos = null;
        lastMouseX = lastMouseY = Double.NaN;
        var mc = Minecraft.getInstance();
        if (mc.screen instanceof MilitaryRtsScreen) {
            mc.setScreen(null);
        }
    }

    private static void exitNonRtsServerSessions() {
        if (mode == Mode.FLYER_PROJECTION) {
            FlyerProjectionPayload.sendStop();
            flyerEntityId = -1;
        } else if (mode == Mode.MILITARY_DRONE) {
            DroneReconPayload.sendStop();
            droneEntityId = -1;
        }
    }

    public static void acceptFlyerState(FlyerProjectionStatePayload payload) {
        if (!payload.active()) {
            if (mode == Mode.FLYER_PROJECTION) {
                mode = Mode.NONE;
                smoothPos = null;
            }
            flyerEntityId = -1;
            return;
        }
        mode = Mode.FLYER_PROJECTION;
        flyerEntityId = payload.flyerEntityId();
        flyerHealth = payload.health();
        flyerMaxHealth = payload.maxHealth();
        var mc = Minecraft.getInstance();
        if (mc.screen != null) mc.setScreen(null);
    }

    public static void acceptDroneState(DroneStatePayload payload) {
        if (!payload.active()) {
            if (mode == Mode.MILITARY_DRONE) {
                mode = Mode.NONE;
                smoothPos = null;
            }
            droneEntityId = -1;
            return;
        }
        mode = Mode.MILITARY_DRONE;
        droneEntityId = payload.droneEntityId();
        droneAmmo = payload.ammo();
        droneArmed = payload.armedUcav();
        var mc = Minecraft.getInstance();
        if (mc.screen != null) mc.setScreen(null);
    }

    public static void acceptOpenMode(TacticalModeOpenPayload payload) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        switch (payload.mode()) {
            case "military" -> enterMilitaryRts();
            case "swarm" -> {
                exitToFirstPerson();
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
            Vec3 pivot = rts.pivot(partial);
            float dist = rts.distance();
            desiredYaw = rts.orbitYaw(partial);
            float zoomRatio = Mth.clamp((dist - 10.0F) / 82.0F, 0.0F, 1.0F);
            desiredPitch = 52.0F + zoomRatio * 24.0F;
            Vec3 back = Vec3.directionFromRotation(desiredPitch, desiredYaw).scale(-dist);
            desiredPos = pivot.add(back);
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

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (lastLevel != mc.level) {
            mode = Mode.NONE;
            flyerEntityId = droneEntityId = -1;
            smoothPos = null;
            lastMouseX = lastMouseY = Double.NaN;
            lastLevel = mc.level;
        }
        if (mc.level == null || mc.player == null) return;
        if (mode == Mode.MILITARY_RTS && !(mc.screen instanceof MilitaryRtsScreen)) {
            mode = Mode.NONE;
            smoothPos = null;
            return;
        }
        if (mode == Mode.NONE || mode == Mode.MILITARY_RTS || mc.screen != null) return;

        long win = mc.getWindow().getWindow();
        if (InputConstants.isKeyDown(win, GLFW.GLFW_KEY_ESCAPE)) {
            exitToFirstPerson();
            return;
        }

        // Update mouse-look rotation for Flyer / Drone / Director modes without rotating player body
        double mx = mc.mouseHandler.xpos();
        double my = mc.mouseHandler.ypos();
        if (!Double.isNaN(lastMouseX) && mc.mouseHandler.isMouseGrabbed()) {
            double sens = mc.options.sensitivity().get() * 0.6 + 0.2;
            double scale = sens * sens * sens * 1.15;
            float dYaw = (float) ((mx - lastMouseX) * scale);
            float dPitch = (float) ((my - lastMouseY) * scale);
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

        boolean fwd = InputConstants.isKeyDown(win, GLFW.GLFW_KEY_W) || InputConstants.isKeyDown(win, GLFW.GLFW_KEY_UP);
        boolean back = InputConstants.isKeyDown(win, GLFW.GLFW_KEY_S) || InputConstants.isKeyDown(win, GLFW.GLFW_KEY_DOWN);
        boolean left = InputConstants.isKeyDown(win, GLFW.GLFW_KEY_A) || InputConstants.isKeyDown(win, GLFW.GLFW_KEY_LEFT);
        boolean right = InputConstants.isKeyDown(win, GLFW.GLFW_KEY_D) || InputConstants.isKeyDown(win, GLFW.GLFW_KEY_RIGHT);
        boolean up = InputConstants.isKeyDown(win, GLFW.GLFW_KEY_SPACE);
        boolean down = InputConstants.isKeyDown(win, GLFW.GLFW_KEY_LEFT_SHIFT);
        float fVal = (fwd ? 1.0F : 0.0F) - (back ? 1.0F : 0.0F);
        float sVal = (left ? 1.0F : 0.0F) - (right ? 1.0F : 0.0F);
        float vVal = (up ? 1.0F : 0.0F) - (down ? 1.0F : 0.0F);

        boolean lmb = GLFW.glfwGetMouseButton(win, GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
        boolean rmb = GLFW.glfwGetMouseButton(win, GLFW.GLFW_MOUSE_BUTTON_RIGHT) == GLFW.GLFW_PRESS;
        boolean lmbEdge = lmb && !prevLmbDown;
        boolean rmbEdge = rmb && !prevRmbDown;
        prevLmbDown = lmb;
        prevRmbDown = rmb;

        if (mode == Mode.FLYER_PROJECTION) {
            FlyerProjectionPayload.sendSteer(flyerCamYaw, flyerCamPitch, fVal, sVal, vVal);
            if (lmbEdge || rmbEdge) {
                Vec3 camPos = mc.gameRenderer.getMainCamera().getPosition();
                Vec3 look = Vec3.directionFromRotation(flyerCamPitch, flyerCamYaw);
                var aimed = ClientSwarmCommands.aim(mc, camPos, look, 140.0);
                if (lmbEdge && (aimed.entity() >= 0 || aimed.ground() != null)) {
                    FlyerProjectionPayload.sendAerialOrder("mark_attack", aimed.entity(), aimed.ground());
                } else if (rmbEdge && aimed.ground() != null) {
                    FlyerProjectionPayload.sendAerialOrder("mark_move", -1, aimed.ground());
                }
            }
        } else if (mode == Mode.MILITARY_DRONE) {
            if (lmbEdge) {
                Vec3 camPos = mc.gameRenderer.getMainCamera().getPosition();
                Vec3 look = Vec3.directionFromRotation(droneGimbalPitch, droneGimbalYaw);
                var aimed = ClientSwarmCommands.aim(mc, camPos, look, 175.0);
                if (aimed.entity() >= 0 || aimed.ground() != null) {
                    DroneReconPayload.sendLaserDesignate(droneStrikeMode, aimed.entity(), aimed.ground());
                }
            }
        } else if (mode == Mode.DIRECTOR_DRONE) {
            double rad = Math.toRadians(directorYaw);
            Vec3 look3d = Vec3.directionFromRotation(directorPitch, directorYaw);
            Vec3 rightVec = new Vec3(-Math.cos(rad), 0.0, -Math.sin(rad));
            Vec3 targetVel = look3d.scale(fVal).add(rightVec.scale(-sVal)).add(0.0, vVal * 0.85, 0.0);
            if (targetVel.lengthSqr() > 1e-4) {
                targetVel = targetVel.normalize().scale(0.85 * directorSpeedMul);
            }
            directorVel = directorVel.lerp(targetVel, 0.28);
            Vec3 candidate = directorPos.add(directorVel);
            BlockPos bp = BlockPos.containing(candidate);
            if (mc.level.hasChunkAt(bp) && mc.level.getWorldBorder().isWithinBounds(bp)
                    && candidate.y > mc.level.getMinBuildHeight() + 4 && candidate.y < mc.level.getMaxBuildHeight() - 4) {
                directorPos = candidate;
            } else {
                directorVel = Vec3.ZERO;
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
            else if (key == GLFW.GLFW_KEY_C) droneFlirTint = !droneFlirTint;
            else if (key == GLFW.GLFW_KEY_G) enterDirectorDrone();
        } else if (mode == Mode.DIRECTOR_DRONE) {
            if (key == GLFW.GLFW_KEY_H) directorCleanCinema = !directorCleanCinema;
            else if (key == GLFW.GLFW_KEY_O) enterMilitaryRts();
            else if (key == GLFW.GLFW_KEY_G) requestMilitaryDronePod();
        }
    }

    @SubscribeEvent
    public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
        if (mode != Mode.DIRECTOR_DRONE) return;
        var mc = Minecraft.getInstance();
        if (mc.screen != null) return;
        directorSpeedMul = Mth.clamp(directorSpeedMul + (float) event.getScrollDeltaY() * 0.25F, 0.35F, 4.0F);
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        if (active()) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onHideVanillaHud(RenderGuiLayerEvent.Pre event) {
        if (!active() || mode == Mode.MILITARY_RTS) return;
        var layer = event.getName();
        if (layer.equals(VanillaGuiLayers.HOTBAR)
                || layer.equals(VanillaGuiLayers.EXPERIENCE_BAR)
                || layer.equals(VanillaGuiLayers.EXPERIENCE_LEVEL)
                || layer.equals(VanillaGuiLayers.SELECTED_ITEM_NAME)
                || layer.equals(VanillaGuiLayers.PLAYER_HEALTH)
                || layer.equals(VanillaGuiLayers.FOOD_LEVEL)
                || layer.equals(VanillaGuiLayers.ARMOR_LEVEL)
                || layer.equals(VanillaGuiLayers.CROSSHAIR)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onRenderOverlay(RenderGuiLayerEvent.Post event) {
        if (!event.getName().equals(VanillaGuiLayers.CHAT)) return;
        if (!active() || mode == Mode.MILITARY_RTS) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.screen != null) return;
        GuiGraphics g = event.getGuiGraphics();
        int w = mc.getWindow().getGuiScaledWidth();
        int h = mc.getWindow().getGuiScaledHeight();

        if (mode == Mode.FLYER_PROJECTION) {
            renderFlyerProjectionHud(g, mc, w, h);
        } else if (mode == Mode.MILITARY_DRONE) {
            renderMilitaryDroneHud(g, mc, w, h);
        } else if (mode == Mode.DIRECTOR_DRONE) {
            renderDirectorDroneHud(g, mc, w, h);
        }
    }

    private static void renderFlyerProjectionHud(GuiGraphics g, Minecraft mc, int w, int h) {
        var font = mc.font;
        // Subtle crimson neural frame corners
        int c = 0xCCDC383F;
        g.fill(8, 8, 36, 10, c); g.fill(8, 8, 10, 36, c);
        g.fill(w - 36, 8, w - 8, 10, c); g.fill(w - 10, 8, w - 8, 36, c);
        g.fill(8, h - 10, 36, h - 8, c); g.fill(8, h - 36, 10, h - 8, c);
        g.fill(w - 36, h - 10, w - 8, h - 8, c); g.fill(w - 10, h - 36, w - 8, h - 8, c);

        // Center crimson aerial targeting reticle
        int cx = w / 2, cy = h / 2;
        g.hLine(cx - 12, cx - 4, cy, 0xE6FF686B);
        g.hLine(cx + 4, cx + 12, cy, 0xE6FF686B);
        g.vLine(cx, cy - 12, cy - 4, 0xE6FF686B);
        g.vLine(cx, cy + 4, cy + 12, 0xE6FF686B);
        g.fill(cx - 1, cy - 1, cx + 1, cy + 1, 0xFFFFD8A8);

        Entity flyer = mc.level.getEntity(flyerEntityId);
        int alt = flyer != null ? (int) Math.round(flyer.getY()) : (int) Math.round(mc.player.getY() + 12);
        BattleScoreboardHud.render(g, font, w, 10, Component.translatable("hud.blacklight.rts.mode_flyer").getString());

        // Bottom neural link bar
        int bw = Math.min(430, w - 24);
        int bx = (w - bw) / 2;
        int by = h - 34;
        g.fill(bx, by, bx + bw, by + 24, 0xCC1E0E12);
        g.renderOutline(bx, by, bw, 24, 0xCCD6444B);
        String line1 = Component.translatable("hud.blacklight.rts.flyer_status",
                Math.round(flyerHealth), Math.max(1, Math.round(flyerMaxHealth)), alt, cardinalHeading(flyerCamYaw)).getString();
        String line2 = Component.translatable("hud.blacklight.rts.flyer_controls").getString();
        g.drawCenteredString(font, line1, w / 2, by + 3, 0xFFFFB2A8);
        g.drawCenteredString(font, line2, w / 2, by + 13, 0xFFE6D5D0);
    }

    private static void renderMilitaryDroneHud(GuiGraphics g, Minecraft mc, int w, int h) {
        var font = mc.font;
        if (droneFlirTint) {
            g.fill(0, 0, w, h, 0x24123626);
        }
        int lineCol = 0xCC6AE8A2;
        // Electro-optical gimbal framing box
        int pad = 22;
        g.hLine(pad, pad + 34, pad, lineCol); g.vLine(pad, pad, pad + 34, lineCol);
        g.hLine(w - pad - 34, w - pad, pad, lineCol); g.vLine(w - pad, pad, pad + 34, lineCol);
        g.hLine(pad, pad + 34, h - pad, lineCol); g.vLine(pad, h - pad - 34, h - pad, lineCol);
        g.hLine(w - pad - 34, w - pad, h - pad, lineCol); g.vLine(w - pad, h - pad - 34, h - pad, lineCol);

        // Center laser designator crosshair & live rangefinder
        int cx = w / 2, cy = h / 2;
        g.hLine(cx - 24, cx - 7, cy, lineCol);
        g.hLine(cx + 7, cx + 24, cy, lineCol);
        g.vLine(cx, cy - 20, cy - 7, lineCol);
        g.vLine(cx, cy + 7, cy + 20, lineCol);
        g.renderOutline(cx - 8, cy - 8, 16, 16, 0xAA8BF5B8);

        Vec3 camPos = mc.gameRenderer.getMainCamera().getPosition();
        Vec3 look = Vec3.directionFromRotation(droneGimbalPitch, droneGimbalYaw);
        var aimed = ClientSwarmCommands.aim(mc, camPos, look, 175.0);
        int rng = 0;
        String lockStr = "GROUND";
        if (aimed.entity() >= 0 && mc.level.getEntity(aimed.entity()) != null) {
            Entity tgt = mc.level.getEntity(aimed.entity());
            rng = (int) Math.round(camPos.distanceTo(tgt.position()));
            lockStr = tgt.getDisplayName().getString();
            g.renderOutline(cx - 12, cy - 12, 24, 24, 0xFFFF6860);
        } else if (aimed.ground() != null) {
            rng = (int) Math.round(camPos.distanceTo(aimed.ground().getCenter()));
            lockStr = aimed.ground().getX() + "," + aimed.ground().getZ();
        }
        g.drawString(font, "RNG " + rng + "m  ·  " + lockStr, cx + 16, cy - 4, 0xFF9AF5C0, false);

        Entity drone = mc.level.getEntity(droneEntityId);
        int alt = drone != null ? (int) Math.round(drone.getY()) : (int) Math.round(camPos.y);
        String callsign = droneArmed ? "MQ-9 REAPER" : "RQ-7 SHADOW";
        BattleScoreboardHud.render(g, font, w, 10, callsign + " · " + cardinalHeading(droneGimbalYaw) + " · ALT " + alt + "m");

        // Bottom strike package selector bar
        String[] modes = {
                Component.translatable("hud.blacklight.rts.strike_artillery").getString(),
                Component.translatable("hud.blacklight.rts.strike_a10").getString(),
                Component.translatable("hud.blacklight.rts.strike_f35").getString(),
                Component.translatable("hud.blacklight.rts.strike_naval").getString()
        };
        int bw = Math.min(470, w - 28);
        int bx = (w - bw) / 2;
        int by = h - 42;
        g.fill(bx, by, bx + bw, by + 32, 0xCC0A1814);
        g.renderOutline(bx, by, bw, 32, lineCol);
        int slotW = bw / 4;
        for (int i = 0; i < 4; i++) {
            int sx = bx + i * slotW;
            boolean sel = i == droneStrikeMode;
            if (sel) g.fill(sx + 2, by + 2, sx + slotW - 2, by + 16, 0xAA2A7858);
            g.drawCenteredString(font, "[" + (i + 1) + "] " + modes[i], sx + slotW / 2, by + 5, sel ? 0xFFFFFFFF : 0xFF96CBB0);
        }
        String hint = Component.translatable("hud.blacklight.rts.drone_controls", droneFlirTint ? "FLIR" : "EO").getString();
        g.drawCenteredString(font, hint, w / 2, by + 20, 0xFFB8E8CE);
    }

    private static void renderDirectorDroneHud(GuiGraphics g, Minecraft mc, int w, int h) {
        if (directorCleanCinema) return;
        var font = mc.font;
        BattleScoreboardHud.render(g, font, w, 10,
                Component.translatable("hud.blacklight.rts.mode_director").getString());
        String info = Component.translatable("hud.blacklight.rts.director_controls",
                String.format(java.util.Locale.ROOT, "%.1fx", directorSpeedMul),
                (int) Math.round(directorPos.x), (int) Math.round(directorPos.y), (int) Math.round(directorPos.z)).getString();
        int tw = font.width(info) + 16;
        int tx = (w - tw) / 2;
        int ty = h - 24;
        g.fill(tx, ty, tx + tw, ty + 16, 0xB80E141B);
        g.renderOutline(tx, ty, tw, 16, 0xAA688FA0);
        g.drawCenteredString(font, info, w / 2, ty + 4, 0xFFE4EEF2);
    }
}
