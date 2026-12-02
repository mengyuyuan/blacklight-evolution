package com.codex.blacklight.client;

import com.codex.blacklight.city.CommandAccess;
import com.codex.blacklight.city.CrisisDistrict;
import com.codex.blacklight.combat.ConsumeVisual;
import com.codex.blacklight.config.GunplayClientConfig;
import com.codex.blacklight.config.PassiveHudConfig;
import com.codex.blacklight.entity.BlackwatchHelicopter;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.firearms.FirearmItem;
import com.codex.blacklight.mode.PrototypeModeSystem;
import com.codex.blacklight.registry.ModAttachments;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import org.lwjgl.glfw.GLFW;

/**
 * GTA-style dynamic contextual keybind helper HUD.
 * Automatically detects the player's current mode (Helicopter, Armored Vehicle, MQ-9 Drone, Flyer Projection,
 * Director Cam, Carrying Target, Firearm, Prototype, Military Officer, or Survivor) and renders only the
 * immediately relevant live-bound controls in a clean, non-overlapping right-side panel. Toggle anytime with F9.
 */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class ContextualKeybindHud {
    public static final KeyMapping TOGGLE_KEY = new KeyMapping(
            "key.blacklight.keybind_hints",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_F9,
            "key.categories.blacklight");

    public enum ContextMode {
        NONE,
        HELICOPTER,
        MILITARY_VEHICLE,
        CIVILIAN_VEHICLE,
        MILITARY_DRONE,
        FLYER_PROJECTION,
        DIRECTOR_DRONE,
        PROTOTYPE_CARRYING,
        FIREARM,
        PROTOTYPE,
        OFFICER,
        GENERAL
    }

    public record HintRow(String keyCap, String actionLabel, int keyColor) {}

    public record Bounds(int x, int y, int w, int h) {
        public boolean overlaps(int x0, int y0, int x1, int y1) {
            return x < x1 && x + w > x0 && y < y1 && y + h > y0;
        }
    }

    private ContextualKeybindHud() {}

    @SubscribeEvent
    public static void registerKeys(RegisterKeyMappingsEvent event) {
        event.register(TOGGLE_KEY);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        while (TOGGLE_KEY.consumeClick()) {
            if (mc.player == null || mc.screen != null || !PassiveHudConfig.SPEC.isLoaded()) continue;
            boolean next = !PassiveHudConfig.SHOW_KEYBIND_HINTS.get();
            PassiveHudConfig.SHOW_KEYBIND_HINTS.set(next);
            PassiveHudConfig.SPEC.save();
            mc.player.displayClientMessage(Component.translatable(
                    next ? "message.blacklight.hints_shown" : "message.blacklight.hints_hidden",
                    keyLabel("key.blacklight.keybind_hints")), true);
        }
    }

    /** Pure headless-testable context resolver ranking active modes by immediate player interaction priority. */
    public static ContextMode resolveContext(
            TacticalCameraController.Mode cameraMode,
            boolean cleanCinema,
            boolean ridingHelicopter,
            boolean ridingVehicle,
            boolean holdingFirearm,
            boolean prototypeActive,
            boolean carryingTarget,
            boolean officer,
            boolean infected,
            boolean inCity) {
        if (cameraMode == TacticalCameraController.Mode.DIRECTOR_DRONE) {
            return cleanCinema ? ContextMode.NONE : ContextMode.DIRECTOR_DRONE;
        }
        if (cameraMode == TacticalCameraController.Mode.MILITARY_DRONE) return ContextMode.MILITARY_DRONE;
        if (cameraMode == TacticalCameraController.Mode.FLYER_PROJECTION) return ContextMode.FLYER_PROJECTION;
        if (cameraMode == TacticalCameraController.Mode.MILITARY_RTS) return ContextMode.NONE;
        if (ridingHelicopter) return ContextMode.HELICOPTER;
        if (ridingVehicle) return ContextMode.MILITARY_VEHICLE;
        if (prototypeActive && carryingTarget) return ContextMode.PROTOTYPE_CARRYING;
        if (holdingFirearm) return ContextMode.FIREARM;
        if (prototypeActive) return ContextMode.PROTOTYPE;
        if (officer) return ContextMode.OFFICER;
        if (infected || inCity) return ContextMode.GENERAL;
        return ContextMode.NONE;
    }

    /**
     * Pure headless-testable layout solver guaranteeing zero overlap with vanilla hotbar, DistrictZoneHud,
     * FirearmHud, compact VehicleHud, top-right DisguiseControls, and aerial bottom bars across 480p..4K.
     */
    public static Bounds layout(
            int guiW,
            int guiH,
            int panelW,
            int panelH,
            boolean zoneHudVisible,
            boolean firearmHudVisible,
            boolean compactVehicleHudVisible,
            boolean aerialMode) {
        int clampedW = Math.min(Math.max(40, panelW), Math.max(40, guiW - 12));
        int x = Math.max(6, guiW - clampedW - 6);
        int bottomLimit = guiH - 6;
        if (aerialMode) {
            // Sit cleanly above Drone / Flyer / Director bottom control bar (y = h - 42 .. h - 8)
            bottomLimit = guiH - 48;
        } else {
            if (zoneHudVisible) bottomLimit = Math.min(bottomLimit, guiH - 58);
            if (firearmHudVisible) bottomLimit = Math.min(bottomLimit, guiH - 90);
            if (compactVehicleHudVisible) bottomLimit = Math.min(bottomLimit, guiH - 108);
            // If bottomLimit sits beside hotbar, verify hotbar right edge clearance
            if (bottomLimit > guiH - 46 && x < guiW / 2 + 102) {
                bottomLimit = Math.min(bottomLimit, guiH - 48);
            }
        }
        int topMin = guiH < 210 ? 24 : 40;
        int maxAvailH = Math.max(16, bottomLimit - topMin);
        int clampedH = Math.min(Math.max(16, panelH), Math.min(Math.max(16, guiH - 54), maxAvailH));
        int y = Math.max(topMin, bottomLimit - clampedH);
        return new Bounds(x, y, clampedW, clampedH);
    }

    @SubscribeEvent
    public static void render(RenderGuiEvent.Post event) {
        if (!PassiveHudConfig.SPEC.isLoaded() || !PassiveHudConfig.SHOW_KEYBIND_HINTS.get()) return;
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.options.hideGui || mc.screen != null || mc.player.isSpectator()) {
            return;
        }
        var p = mc.player;
        var camMode = TacticalCameraController.mode();
        boolean ridingHeli = p.getVehicle() instanceof BlackwatchHelicopter;
        boolean ridingVeh = p.getVehicle() instanceof MilitaryVehicle;
        boolean ridingCiv = p.getVehicle() instanceof com.codex.blacklight.entity.CivilianVehicle;
        boolean holdingGun = !p.isPassenger() && (p.getMainHandItem().getItem() instanceof FirearmItem
                || p.getOffhandItem().getItem() instanceof FirearmItem);
        var state = p.getData(ModAttachments.PLAYER_STATE);
        boolean infected = state.isInfected();
        boolean proto = PrototypeModeSystem.isActive(p);
        boolean carrying = proto && ConsumeVisual.carrying(p.getData(ModAttachments.GRAB_STAGE));
        boolean officer = CommandAccess.wearingOfficer(p);
        boolean inCity = CrisisDistrict.lab(mc.level.dimension())
                || com.codex.blacklight.city.CityTravel.isCity(mc.level.dimension());

        ContextMode ctx = resolveContext(
                camMode,
                TacticalCameraController.isDirectorCleanCinema(),
                ridingHeli,
                ridingVeh,
                holdingGun,
                proto,
                carrying,
                officer,
                infected,
                inCity);
        if (ridingCiv && camMode == TacticalCameraController.Mode.NONE) {
            ctx = ContextMode.CIVILIAN_VEHICLE;
        }
        if (ctx == ContextMode.NONE) return;

        List<HintRow> rows = buildRows(mc, ctx, officer, infected, inCity);
        if (rows.isEmpty()) return;

        var g = event.getGuiGraphics();
        var font = mc.font;
        int guiW = g.guiWidth();
        int guiH = g.guiHeight();
        // Short MILITARY_DRONE viewports (guiH < 234) already print controls in the bottom bar; skip right card to clear center reticle range box.
        if (camMode == TacticalCameraController.Mode.MILITARY_DRONE && guiH < 234) return;

        boolean zoneVisible = DistrictZoneHud.currentZone() >= 0 && PassiveHudConfig.SPEC.isLoaded()
                && PassiveHudConfig.SHOW_ZONE.get() && !TacticalCameraController.active();
        boolean firearmVisible = holdingGun && !TacticalCameraController.active();
        boolean compactVehVisible = (ridingVeh && (!GunplayClientConfig.SPEC.isLoaded()
                || GunplayClientConfig.COMPACT_VEHICLE_HUD.get())
                && !ClientClawEvents.targetInfoKey().isDown())
                || ridingCiv;
        boolean aerial = camMode == TacticalCameraController.Mode.MILITARY_DRONE
                || camMode == TacticalCameraController.Mode.FLYER_PROJECTION
                || camMode == TacticalCameraController.Mode.DIRECTOR_DRONE;

        boolean compact = guiW < 540 || guiH < 300;
        int rowH = 11;
        int maxRows = compact ? Math.min(4, rows.size()) : Math.min(6, rows.size());
        Bounds probe = layout(guiW, guiH, 120, 14 + maxRows * rowH + 3, zoneVisible, firearmVisible, compactVehVisible, aerial);
        int fitRows = Math.min(maxRows, (probe.h() - 17) / rowH);
        if (fitRows < 1) return;
        maxRows = fitRows;
        if (rows.size() > maxRows) {
            // Preserve the final escape / dismount row when trimming
            var trimmed = new ArrayList<HintRow>(maxRows);
            for (int i = 0; i < maxRows - 1; i++) trimmed.add(rows.get(i));
            trimmed.add(rows.get(rows.size() - 1));
            rows = trimmed;
        }

        String header = Component.translatable("hud.blacklight.ctx." + ctx.name().toLowerCase(java.util.Locale.ROOT)).getString();
        String hideTag = "[" + shortKey(keyLabel("key.blacklight.keybind_hints")) + "]";
        int headerW = font.width(header) + font.width(hideTag) + 18;
        int maxKeyW = 16;
        int maxActW = 24;
        for (int i = 0; i < maxRows; i++) {
            var r = rows.get(i);
            maxKeyW = Math.max(maxKeyW, font.width(r.keyCap()) + 6);
            maxActW = Math.max(maxActW, font.width(r.actionLabel()));
        }
        int maxAllowedW = compact ? Math.min(148, guiW / 2 - 12) : Math.min(176, guiW / 3);
        int panelW = Math.min(maxAllowedW, Math.max(headerW, maxKeyW + maxActW + 18));
        int panelH = 14 + maxRows * rowH + 3;

        Bounds box = layout(guiW, guiH, panelW, panelH, zoneVisible, firearmVisible, compactVehVisible, aerial);
        int x = box.x(), y = box.y(), w = box.w(), h = box.h();
        PrototypeHealthHud.reserve(x - 2, y - 2, x + w + 2, y + h + 2);

        int accent = accentColor(ctx);
        g.fill(x, y, x + w, y + h, 0xBF0B1116);
        g.fill(x, y, x + 2, y + h, accent);
        g.hLine(x, x + w - 1, y, 0x883A4E58);
        g.hLine(x, x + w - 1, y + h - 1, 0x8824323A);
        g.fill(x + 2, y + 1, x + w - 1, y + 12, 0x6616222B);

        int tagW = font.width(hideTag);
        String clippedHeader = fit(font, header, Math.max(20, w - tagW - 14));
        g.drawString(font, clippedHeader, x + 6, y + 3, accent, false);
        g.drawString(font, hideTag, x + w - tagW - 4, y + 3, 0x998DA4B0, false);

        int ry = y + 15;
        int capColW = Math.min(maxKeyW + 2, Math.max(24, w * 3 / 7));
        int actMaxW = Math.max(18, w - capColW - 14);
        for (int i = 0; i < maxRows; i++) {
            var r = rows.get(i);
            String cap = fit(font, r.keyCap(), capColW - 2);
            int cw = font.width(cap) + 4;
            g.fill(x + 6, ry - 1, x + 6 + cw, ry + 8, 0xCC1C2A32);
            g.renderOutline(x + 6, ry - 1, cw, 9, (r.keyColor() & 0x00FFFFFF) | 0x88000000);
            g.drawString(font, cap, x + 8, ry, r.keyColor(), false);
            String act = fit(font, r.actionLabel(), actMaxW);
            g.drawString(font, act, x + 6 + capColW + 3, ry, 0xFFE6EFF4, false);
            ry += rowH;
        }
    }

    private static List<HintRow> buildRows(Minecraft mc, ContextMode ctx, boolean officer, boolean infected, boolean inCity) {
        var rows = new ArrayList<HintRow>(6);
        switch (ctx) {
            case HELICOPTER -> {
                rows.add(row(shortKey(keyLabel("key.forward")) + "/" + shortKey(keyLabel("key.back")), "hud.blacklight.ctx_act.heli_fly", 0xFF8BE8C8));
                rows.add(row(shortKey(keyLabel("key.jump")) + "/" + shortKey(keyLabel("key.sprint")), "hud.blacklight.ctx_act.heli_alt", 0xFF8BE8C8));
                rows.add(row("LMB/RMB", "hud.blacklight.ctx_act.veh_fire", 0xFFFFB270));
                rows.add(row(shortKey(keyLabel("key.blacklight.vehicle_next_ammo")), "hud.blacklight.ctx_act.veh_ammo", 0xFFFFD882));
                rows.add(row(shortKey(keyLabel("key.blacklight.vehicle_next_seat")) + "/" + shortKey(keyLabel("key.sneak")), "hud.blacklight.ctx_act.veh_seat_exit", 0xFFC0D4DC));
            }
            case MILITARY_VEHICLE -> {
                boolean driver = true;
                boolean gunner = true;
                if (mc.player != null && mc.player.getVehicle() instanceof MilitaryVehicle v) {
                    String seatId = v.seatOf(mc.player.getUUID());
                    var occ = v.getPassengers().stream().map(e -> v.seatOf(e.getUUID()))
                            .filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.toSet());
                    var si = new VehicleControls.SeatInput(v.definition(), seatId, occ);
                    driver = si.driver();
                    gunner = si.weaponOperator();
                }
                if (driver) {
                    rows.add(row("WASD", "hud.blacklight.ctx_act.veh_drive", 0xFF8BE8C8));
                    rows.add(row(shortKey(keyLabel("key.jump")), "hud.blacklight.ctx_act.veh_brake", 0xFF9ED8E8));
                }
                if (gunner) {
                    rows.add(row("LMB/RMB", "hud.blacklight.ctx_act.veh_fire", 0xFFFFB270));
                    rows.add(row(shortKey(keyLabel("key.blacklight.vehicle_next_ammo")), "hud.blacklight.ctx_act.veh_ammo", 0xFFFFD882));
                }
                rows.add(row(shortKey(keyLabel("key.blacklight.vehicle_next_seat")), "hud.blacklight.ctx_act.veh_seat", 0xFFC0D4DC));
                rows.add(row(shortKey(keyLabel("key.sneak")), "hud.blacklight.ctx_act.veh_exit", 0xFFFF9A8A));
            }
            case CIVILIAN_VEHICLE -> {
                boolean civDriver = mc.player != null
                        && mc.player.getVehicle() instanceof com.codex.blacklight.entity.CivilianVehicle cv
                        && cv.driver() == mc.player;
                if (civDriver) {
                    rows.add(row("WASD", "hud.blacklight.ctx_act.veh_drive", 0xFF8BE8C8));
                    rows.add(row(shortKey(keyLabel("key.jump")), "hud.blacklight.ctx_act.civ_drift", 0xFF9ED8E8));
                    rows.add(row(shortKey(keyLabel("key.blacklight.vehicle_horn")) + "/LMB", "hud.blacklight.ctx_act.civ_horn", 0xFFFFD882));
                }
                rows.add(row(shortKey(keyLabel("key.sneak")), "hud.blacklight.ctx_act.veh_exit", 0xFFFF9A8A));
            }
            case MILITARY_DRONE -> {
                rows.add(row("1-6", "hud.blacklight.ctx_act.drone_ordnance", 0xFF7AE8A8));
                rows.add(row("LMB", "hud.blacklight.ctx_act.drone_laser", 0xFFFF8878));
                rows.add(row("C", "hud.blacklight.ctx_act.drone_flir", 0xFF70F0D8));
                rows.add(row("G", "hud.blacklight.ctx_act.drone_director", 0xFFAAD4F0));
                rows.add(row("Esc", "hud.blacklight.ctx_act.return_body", 0xFFFFD882));
            }
            case FLYER_PROJECTION -> {
                rows.add(row("WASD", "hud.blacklight.ctx_act.flyer_steer", 0xFFFFA89E));
                rows.add(row("LMB", "hud.blacklight.ctx_act.flyer_attack", 0xFFFF6E68));
                rows.add(row("RMB", "hud.blacklight.ctx_act.flyer_move", 0xFFFFC082));
                rows.add(row("R", "hud.blacklight.ctx_act.flyer_recall", 0xFF9BE8CC));
                rows.add(row("Esc", "hud.blacklight.ctx_act.return_body", 0xFFFFD882));
            }
            case DIRECTOR_DRONE -> {
                rows.add(row("WASD", "hud.blacklight.ctx_act.director_fly", 0xFF9CE0F5));
                rows.add(row("Wheel", "hud.blacklight.ctx_act.director_speed", 0xFFB8DCE8));
                rows.add(row("H", "hud.blacklight.ctx_act.director_clean", 0xFFFFD882));
                rows.add(row("O / G", "hud.blacklight.ctx_act.director_switch", 0xFF8BE8B8));
                rows.add(row("Esc", "hud.blacklight.ctx_act.return_body", 0xFFFFA090));
            }
            case PROTOTYPE_CARRYING -> {
                rows.add(row("LMB", "hud.blacklight.ctx_act.carry_throw", 0xFFFF9678));
                rows.add(row("RMB", "hud.blacklight.ctx_act.carry_consume", 0xFFFF5E66));
                rows.add(row(shortKey(keyLabel("key.blacklight.disguise")), "hud.blacklight.ctx_act.carry_implant", 0xFFE698F5));
            }
            case FIREARM -> {
                rows.add(row("LMB/RMB", "hud.blacklight.ctx_act.gun_fire_aim", 0xFFFFC278));
                rows.add(row(shortKey(keyLabel("key.blacklight.firearm_reload")), "hud.blacklight.ctx_act.gun_reload", 0xFF8BE8B8));
                if (officer) {
                    rows.add(row(shortKey(keyLabel("key.blacklight.military_rts")), "hud.blacklight.ctx_act.mil_rts", 0xFFF0C778));
                    rows.add(row(shortKey(keyLabel("key.blacklight.drone_pod")), "hud.blacklight.ctx_act.drone_open", 0xFF7CE8A8));
                }
                rows.add(row(shortKey(keyLabel("key.blacklight.field_bestiary")), "hud.blacklight.ctx_act.bestiary", 0xFF9CD8F0));
            }
            case PROTOTYPE -> {
                rows.add(row(shortKey(keyLabel("key.blacklight.toggle_claws")) + "/" + shortKey(keyLabel("key.blacklight.cycle_form")),
                        "hud.blacklight.ctx_act.proto_power", 0xFFFF7A72));
                rows.add(row(shortKey(keyLabel("key.blacklight.grab")), "hud.blacklight.ctx_act.proto_grab", 0xFFFFA87A));
                rows.add(row(shortKey(keyLabel("key.blacklight.disguise")), "hud.blacklight.ctx_act.proto_disguise", 0xFFD8B8F8));
                rows.add(row(shortKey(keyLabel("key.blacklight.defense")) + "/" + shortKey(keyLabel("key.blacklight.senses")),
                        "hud.blacklight.ctx_act.proto_util", 0xFF9CE0F0));
                rows.add(row(shortKey(keyLabel("key.blacklight.flyer_projection")) + "/" + shortKey(keyLabel("key.blacklight.swarm_command")),
                        "hud.blacklight.ctx_act.proto_swarm", 0xFFF2A498));
                rows.add(row(shortKey(keyLabel("key.blacklight.upgrades")), "hud.blacklight.ctx_act.proto_upgrade", 0xFFFFD882));
            }
            case OFFICER -> {
                rows.add(row(shortKey(keyLabel("key.blacklight.military_rts")), "hud.blacklight.ctx_act.mil_rts", 0xFFF0C778));
                rows.add(row(shortKey(keyLabel("key.blacklight.drone_pod")), "hud.blacklight.ctx_act.drone_open", 0xFF7CE8A8));
                rows.add(row(shortKey(keyLabel("key.blacklight.army_desk")), "hud.blacklight.ctx_act.army_desk", 0xFFE8C882));
                rows.add(row(shortKey(keyLabel("key.blacklight.city_atlas")), "hud.blacklight.ctx_act.city_atlas", 0xFF8BE0E6));
                rows.add(row(shortKey(keyLabel("key.blacklight.field_bestiary")), "hud.blacklight.ctx_act.bestiary", 0xFF9CD8F0));
            }
            case GENERAL -> {
                if (infected) {
                    rows.add(row(shortKey(keyLabel("key.blacklight.prototype_mode")), "hud.blacklight.ctx_act.proto_toggle", 0xFFFF7A72));
                }
                if (inCity) {
                    rows.add(row(shortKey(keyLabel("key.blacklight.city_atlas")), "hud.blacklight.ctx_act.city_atlas", 0xFF8BE0E6));
                }
                rows.add(row(shortKey(keyLabel("key.blacklight.field_bestiary")), "hud.blacklight.ctx_act.bestiary", 0xFF9CD8F0));
            }
            default -> {}
        }
        return rows;
    }

    private static HintRow row(String keyCap, String actionKey, int color) {
        return new HintRow(keyCap, Component.translatable(actionKey).getString(), color);
    }

    private static int accentColor(ContextMode ctx) {
        return switch (ctx) {
            case PROTOTYPE, PROTOTYPE_CARRYING, FLYER_PROJECTION -> 0xFFE8565E;
            case MILITARY_DRONE -> 0xFF68E8A2;
            case DIRECTOR_DRONE -> 0xFF7CCCE8;
            case HELICOPTER, MILITARY_VEHICLE, CIVILIAN_VEHICLE, OFFICER, FIREARM -> 0xFFF0C46C;
            default -> 0xFF82D6D8;
        };
    }

    private static String keyLabel(String name) {
        return SkillBindings.label(name).getString();
    }

    /** Pure CJK- and English-safe keycap normalizer (never slices "左Shift" into "左Shif"). */
    public static String shortKey(String raw) {
        if (raw == null || raw.isBlank()) return "?";
        String s = raw.trim();
        if (s.equalsIgnoreCase("Left Shift") || s.equalsIgnoreCase("左Shift") || s.equalsIgnoreCase("左 Shift")) return "LShift";
        if (s.equalsIgnoreCase("Right Shift") || s.equalsIgnoreCase("右Shift") || s.equalsIgnoreCase("右 Shift")) return "RShift";
        if (s.equalsIgnoreCase("Left Control") || s.equalsIgnoreCase("左Ctrl") || s.equalsIgnoreCase("左 Control") || s.equalsIgnoreCase("左Control")) return "LCtrl";
        if (s.equalsIgnoreCase("Right Control") || s.equalsIgnoreCase("右Ctrl") || s.equalsIgnoreCase("右 Control") || s.equalsIgnoreCase("右Control")) return "RCtrl";
        if (s.equalsIgnoreCase("Left Alt") || s.equalsIgnoreCase("左Alt") || s.equalsIgnoreCase("左 Alt")) return "LAlt";
        if (s.equalsIgnoreCase("Right Alt") || s.equalsIgnoreCase("右Alt") || s.equalsIgnoreCase("右 Alt")) return "RAlt";
        if (s.equalsIgnoreCase("Space") || s.equals("空格") || s.equals("空格键")) return "Spc";
        if (s.equalsIgnoreCase("Escape")) return "Esc";
        if (s.equalsIgnoreCase("Back Space") || s.equalsIgnoreCase("Backspace") || s.equals("退格")) return "Bksp";
        if (s.equalsIgnoreCase("Caps Lock")) return "Caps";
        if (s.equalsIgnoreCase("Left Button") || s.equals("鼠标左键") || s.equals("左键")) return "LMB";
        if (s.equalsIgnoreCase("Right Button") || s.equals("鼠标右键") || s.equals("右键")) return "RMB";
        if (s.equalsIgnoreCase("Middle Button") || s.equals("鼠标中键") || s.equals("中键")) return "MMB";
        if (s.length() > 6) return s.substring(0, 6);
        return s;
    }

    private static String fit(net.minecraft.client.gui.Font font, String text, int maxW) {
        if (maxW <= 8) return "";
        if (font.width(text) <= maxW) return text;
        int ell = font.width("…");
        return font.plainSubstrByWidth(text, Math.max(4, maxW - ell)) + "…";
    }
}
