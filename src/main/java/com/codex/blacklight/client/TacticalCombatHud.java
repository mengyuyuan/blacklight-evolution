package com.codex.blacklight.client;

import com.codex.blacklight.city.CommandAccess;
import com.codex.blacklight.city.CrisisDistrict;
import com.codex.blacklight.network.SwarmStatePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

/** Low-occlusion live combat HUD bar: keeps squad commands, officer desks and crisis alerts one glance away. */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class TacticalCombatHud {
    public record Bounds(int x, int y, int w, int h, boolean topAnchor) {
        public boolean overlaps(int x0, int y0, int x1, int y1) {
            return x < x1 && x + w > x0 && y < y1 && y + h > y0;
        }
    }

    private TacticalCombatHud() {}

    /** Pure geometry computation so layout tests can verify zero overlap across 960x540, 1280x720 and 2560x1600. */
    public static Bounds layout(int guiWidth, int guiHeight, boolean hasSwarm, boolean officer, boolean hasAlert) {
        // Reserve clearance for both vanilla hotbar (w/2-91) and offhand slot (w/2-120..w/2-98).
        int hotbarLeft = guiWidth / 2 - 122;
        int leftDockRoom = hotbarLeft - 8;
        int desired = (hasSwarm && officer) ? 236 : hasSwarm ? 194 : 162;
        if (hasAlert) desired += 14;
        int height = (hasSwarm && officer && leftDockRoom < 210) ? 28 : 22;
        if (leftDockRoom >= 124 && guiHeight >= 150) {
            int w = Math.min(desired, leftDockRoom);
            int y = guiHeight - height - 8;
            return new Bounds(6, y, w, height, false);
        }
        // Compact viewports dock top-left below centered boss bars (y=0..26) and clear of top-right zone HUD.
        int w = Math.min(desired, Math.max(96, guiWidth - 150));
        return new Bounds(6, 28, w, 18, true);
    }

    @SubscribeEvent
    public static void render(RenderGuiEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.options.hideGui || mc.screen != null
                || mc.player.isSpectator() || ClientSwarmCommands.tactical()) return;
        SwarmStatePayload state = ClientSwarmCommands.lastState();
        boolean hasSwarm = state != null && state.active() && (!state.members().isEmpty() || state.tier() >= 1);
        boolean officer = CommandAccess.wearingOfficer(mc.player);
        boolean inCrisis = CrisisDistrict.lab(mc.level.dimension());
        int zone = DistrictZoneHud.currentZone();
        boolean hasAlert = zone >= 1 || !ClientSwarmCommands.responders(mc.player.tickCount).isEmpty();
        if (!hasSwarm && !officer && !inCrisis) return;

        var g = event.getGuiGraphics();
        var font = mc.font;
        var box = layout(g.guiWidth(), g.guiHeight(), hasSwarm, officer, hasAlert);
        int x = box.x(), y = box.y(), w = box.w(), h = box.h();
        PrototypeHealthHud.reserve(x - 2, y - 2, x + w + 2, y + h + 2);

        int accent = officer && !hasSwarm ? 0xFFEBC074 : hasSwarm ? SwarmHudVisuals.groupColor(ClientSwarmCommands.group) : 0xFF7FD5CE;
        g.fill(x, y, x + w, y + h, 0xCC12171B);
        g.fill(x, y, x + 2, y + h, accent);
        g.hLine(x, x + w - 1, y, 0x9937484C);
        g.hLine(x, x + w - 1, y + h - 1, 0x99253034);
        if (hasAlert) {
            int pulse = ((mc.level.getGameTime() / 8L) & 1L) == 0 ? (zone == 2 ? 0xFFF26860 : 0xFFF2C26B) : 0x996B3A38;
            g.fill(x + w - 5, y + 3, x + w - 2, y + h - 3, pulse);
        }

        int cx = x + 6;
        int cy = y + (h > 23 ? 3 : 6);
        int maxRight = x + w - (hasAlert ? 8 : 4);

        if (hasSwarm) {
            int group = Math.clamp(ClientSwarmCommands.group, 1, 4);
            int squadCount = 0;
            for (var m : state.members()) if (m.group() == group) squadCount++;
            String badge = "S" + group + "·" + squadCount;
            int bw = font.width(badge) + 6;
            g.fill(cx, cy - 1, cx + bw, cy + 10, 0xEE2B161E);
            g.fill(cx, cy - 1, cx + bw, cy, accent);
            g.drawString(font, badge, cx + 3, cy + 1, 0xFFFFEFE2, false);
            cx += bw + 4;

            cx = chip(g, font, cx, cy, maxRight, key(ClientSwarmCommands.FOCUS), Component.translatable("hud.blacklight.tac_focus").getString(), 0xFFFF9686);
            cx = chip(g, font, cx, cy, maxRight, key(ClientSwarmCommands.RECALL), Component.translatable("hud.blacklight.tac_recall").getString(), 0xFF9BE8CC);
            if (state.tier() >= 1) {
                cx = chip(g, font, cx, cy, maxRight, key(ClientSwarmCommands.NEXT_SQUAD), Component.translatable("hud.blacklight.tac_next").getString(), 0xFFF0C782);
            }
            cx = chip(g, font, cx, cy, maxRight, key(ClientSwarmCommands.PANEL), Component.translatable("hud.blacklight.tac_mind").getString(), 0xFFE9A8AC);
        }

        if (officer) {
            int oy = hasSwarm && h > 23 ? y + 15 : cy;
            int ox = hasSwarm && h > 23 ? x + 6 : cx;
            ox = chip(g, font, ox, oy, maxRight, key(ClientSwarmCommands.ARMY), Component.translatable("hud.blacklight.tac_army").getString(), 0xFFF0C778);
            ox = chip(g, font, ox, oy, maxRight, key(ClientSwarmCommands.ATLAS), Component.translatable("hud.blacklight.tac_atlas").getString(), 0xFF8BE0E6);
            if (inCrisis && hasAlert) {
                chip(g, font, ox, oy, maxRight, "⇧" + key(ClientSwarmCommands.ATLAS), Component.translatable("hud.blacklight.tac_alert").getString(), 0xFFFF8F7A);
            }
        } else if (!hasSwarm && inCrisis) {
            cx = chip(g, font, cx, cy, maxRight, key(ClientSwarmCommands.ATLAS), Component.translatable("hud.blacklight.tac_atlas").getString(), 0xFF8BE0E6);
            chip(g, font, cx, cy, maxRight, key(ClientSwarmCommands.PANEL), Component.translatable("hud.blacklight.tac_mind").getString(), 0xFFF0A298);
        }
    }

    private static String key(net.minecraft.client.KeyMapping mapping) {
        String s = mapping.getTranslatedKeyMessage().getString();
        return s.length() > 3 ? s.substring(0, 3) : s;
    }

    private static int chip(GuiGraphics g, net.minecraft.client.gui.Font font, int x, int y, int maxRight, String keyCap, String action, int color) {
        String text = "[" + keyCap + "]" + action;
        int tw = font.width(text);
        if (x + tw + 4 > maxRight) return x;
        g.fill(x, y - 1, x + tw + 3, y + 9, 0xAA1F2A2E);
        g.drawString(font, text, x + 2, y, color, false);
        return x + tw + 6;
    }
}
