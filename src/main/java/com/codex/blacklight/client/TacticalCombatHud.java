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

    public record RowSplit(int row1Count, int row1Width, int row2Width, boolean twoRow) {}

    private TacticalCombatHud() {}

    private record Chip(String keyCap, String action, String text, int color, boolean alertChip) {}

    /** Compact label used only when a 2-row strip still overflows narrow viewports (e.g. 7 EN chips at 640x360). */
    public static String compactChipText(String keyCap, String action, boolean alertChip) {
        if (alertChip) return "⇧!";
        String safeKey = keyCap == null ? "" : keyCap;
        String safeAction = action == null ? "" : action;
        int max = safeAction.chars().anyMatch(ch -> ch > 127) ? 2 : 3;
        String clipped = safeAction.length() > max ? safeAction.substring(0, max) : safeAction;
        return safeKey + "·" + clipped;
    }

    /** Pure chip row-packing helper so narrow viewports wrap overflow chips onto row 2 instead of silently dropping them. */
    public static RowSplit packChips(int[] chipWidths, int badgeW, int innerMax, int preferredSplitIndex) {
        if (chipWidths.length == 0) return new RowSplit(0, badgeW, 0, false);
        int singleChipsW = measureWidths(chipWidths, 0, chipWidths.length);
        if (badgeW + singleChipsW <= innerMax) {
            return new RowSplit(chipWidths.length, badgeW + singleChipsW, 0, false);
        }
        if (preferredSplitIndex > 0 && preferredSplitIndex < chipWidths.length) {
            int prefRow1 = badgeW + measureWidths(chipWidths, 0, preferredSplitIndex);
            int prefRow2 = measureWidths(chipWidths, preferredSplitIndex, chipWidths.length);
            if (prefRow1 <= innerMax && prefRow2 <= innerMax) {
                return new RowSplit(preferredSplitIndex, prefRow1, prefRow2, true);
            }
        }
        int used = badgeW;
        int split = 0;
        for (int i = 0; i < chipWidths.length; i++) {
            int step = chipWidths[i] + (split > 0 ? 3 : 0);
            if (split == 0 || used + step <= innerMax) {
                used += step;
                split++;
            } else {
                break;
            }
        }
        int r1w = badgeW + measureWidths(chipWidths, 0, split);
        int r2w = measureWidths(chipWidths, split, chipWidths.length);
        return new RowSplit(split, r1w, r2w, split < chipWidths.length);
    }

    private static int measureWidths(int[] widths, int from, int to) {
        int total = 0;
        for (int i = from; i < to; i++) {
            total += widths[i];
            if (i + 1 < to) total += 3;
        }
        return total;
    }

    /** Pure geometry computation so layout tests can verify zero overlap across 960x540, 1280x720 and 2560x1600. */
    public static Bounds layout(int guiWidth, int guiHeight, boolean hasSwarm, boolean officer, boolean hasAlert) {
        return layout(guiWidth, guiHeight, hasSwarm, officer, hasAlert, 0, hasSwarm && officer && (guiWidth / 2 - 130) < 210);
    }

    /** Content-fitted layout that shrinks cleanly to the rendered chips while honoring all HUD safety clearances. */
    public static Bounds layout(int guiWidth, int guiHeight, boolean hasSwarm, boolean officer, boolean hasAlert, int contentWidth) {
        return layout(guiWidth, guiHeight, hasSwarm, officer, hasAlert, contentWidth, hasSwarm && officer && (guiWidth / 2 - 130) < 210);
    }

    public static Bounds layout(int guiWidth, int guiHeight, boolean hasSwarm, boolean officer, boolean hasAlert, int contentWidth, boolean twoRow) {
        // Reserve clearance for both vanilla hotbar (w/2-91) and offhand slot (w/2-120..w/2-98).
        int hotbarLeft = guiWidth / 2 - 122;
        int leftDockRoom = hotbarLeft - 8;
        int maxDesired = (hasSwarm && officer) ? 236 : hasSwarm ? 194 : 162;
        if (hasAlert) maxDesired += 14;
        int desired = contentWidth > 0 ? Math.max(48, contentWidth) : maxDesired;
        int height = twoRow ? 28 : 22;
        if (leftDockRoom >= 124 && guiHeight >= 150) {
            int w = Math.min(desired, leftDockRoom);
            int y = guiHeight - height - 8;
            return new Bounds(6, y, w, height, false);
        }
        // Compact viewports dock top-left below centered boss bars (y=0..26) and clear of top-right zone/keybind HUD.
        int topRoom = Math.max(48, guiWidth - 164);
        int w = Math.min(desired, topRoom);
        return new Bounds(6, 28, w, twoRow ? 26 : 16, true);
    }

    @SubscribeEvent
    public static void render(RenderGuiEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.options.hideGui || mc.screen != null
                || mc.player.isSpectator() || mc.player.isPassenger() || ClientSwarmCommands.tactical() || TacticalCameraController.active()) return;
        SwarmStatePayload state = ClientSwarmCommands.lastState();
        boolean hasSwarm = state != null && state.active() && (!state.members().isEmpty() || state.tier() >= 1);
        boolean officer = CommandAccess.wearingOfficer(mc.player);
        boolean inCrisis = CrisisDistrict.lab(mc.level.dimension());
        int zone = DistrictZoneHud.currentZone();
        boolean hasAlert = zone >= 1 || !ClientSwarmCommands.responders(mc.player.tickCount).isEmpty();
        if (!hasSwarm && !officer && !inCrisis) return;

        var g = event.getGuiGraphics();
        var font = mc.font;
        int leftDockRoom = g.guiWidth() / 2 - 130;
        int availWidth = (leftDockRoom >= 124 && g.guiHeight() >= 150) ? leftDockRoom : Math.max(48, g.guiWidth() - 164);

        String badge = null;
        var swarmChips = new java.util.ArrayList<Chip>();
        var officerChips = new java.util.ArrayList<Chip>();
        if (hasSwarm) {
            int group = Math.clamp(ClientSwarmCommands.group, 1, 4);
            int squadCount = 0;
            for (var m : state.members()) if (m.group() == group) squadCount++;
            badge = "S" + group + "·" + squadCount;
            swarmChips.add(makeChip(key(ClientSwarmCommands.COMMAND_WHEEL), Component.translatable("hud.blacklight.tac_wheel").getString(), 0xFFFFB27A));
            swarmChips.add(makeChip(key(ClientSwarmCommands.FOCUS), Component.translatable("hud.blacklight.tac_focus").getString(), 0xFFFF9686));
            swarmChips.add(makeChip(key(ClientSwarmCommands.RECALL), Component.translatable("hud.blacklight.tac_recall").getString(), 0xFF9BE8CC));
            if (state.tier() >= 1) {
                swarmChips.add(makeChip(key(ClientSwarmCommands.NEXT_SQUAD), Component.translatable("hud.blacklight.tac_next").getString(), 0xFFF0C782));
            }
            swarmChips.add(makeChip(key(ClientSwarmCommands.PANEL), Component.translatable("hud.blacklight.tac_mind").getString(), 0xFFE9A8AC));
        }
        if (officer) {
            officerChips.add(makeChip(key(ClientSwarmCommands.ARMY), Component.translatable("hud.blacklight.tac_army").getString(), 0xFFF0C778));
            officerChips.add(makeChip(key(ClientSwarmCommands.ATLAS), Component.translatable("hud.blacklight.tac_atlas").getString(), 0xFF8BE0E6));
            if (inCrisis && hasAlert) {
                officerChips.add(makeAlertChip("⇧" + key(ClientSwarmCommands.ATLAS), Component.translatable("hud.blacklight.tac_alert").getString(), 0xFFFF8F7A));
            }
        } else if (!hasSwarm && inCrisis) {
            swarmChips.add(makeChip(key(ClientSwarmCommands.ATLAS), Component.translatable("hud.blacklight.tac_atlas").getString(), 0xFF8BE0E6));
            swarmChips.add(makeChip(key(ClientSwarmCommands.PANEL), Component.translatable("hud.blacklight.tac_mind").getString(), 0xFFF0A298));
        }

        int pad = 6 + (hasAlert ? 8 : 4);
        int badgeW = badge != null ? font.width(badge) + 10 : 0;
        var combined = new java.util.ArrayList<Chip>(swarmChips.size() + officerChips.size());
        combined.addAll(swarmChips);
        combined.addAll(officerChips);
        int[] widths = new int[combined.size()];
        for (int i = 0; i < combined.size(); i++) widths[i] = font.width(combined.get(i).text()) + 3;
        int innerMax = Math.max(24, availWidth - pad);
        var split = packChips(widths, badgeW, innerMax, hasSwarm && officer ? swarmChips.size() : 0);
        if (split.row1Width() > innerMax || split.row2Width() > innerMax) {
            for (int i = 0; i < combined.size(); i++) {
                var c = combined.get(i);
                String compact = compactChipText(c.keyCap(), c.action(), c.alertChip());
                combined.set(i, new Chip(c.keyCap(), c.action(), compact, c.color(), c.alertChip()));
                widths[i] = font.width(compact) + 3;
            }
            split = packChips(widths, badgeW, innerMax, hasSwarm && officer ? swarmChips.size() : 0);
        }
        boolean twoRow = split.twoRow();

        var row1 = combined.subList(0, split.row1Count());
        var row2 = combined.subList(split.row1Count(), combined.size());
        int contentWidth = pad + Math.max(split.row1Width(), split.row2Width());
        var box = layout(g.guiWidth(), g.guiHeight(), hasSwarm, officer, hasAlert, contentWidth, twoRow);
        int x = box.x(), y = box.y(), w = box.w(), h = box.h();
        if (box.topAnchor() && PrototypeHealthHud.active()) {
            int belowUtil = UtilityPowerControls.hudBottom() + 4;
            if (belowUtil + h <= g.guiHeight() - 46) {
                y = Math.max(y, belowUtil);
            } else {
                return;
            }
        }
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
        int cy = y + (h > 23 ? 3 : h <= 17 ? 4 : 6);
        int maxRight = x + w - (hasAlert ? 8 : 4);
        if (badge != null) {
            int bw = font.width(badge) + 6;
            g.fill(cx, cy - 1, cx + bw, cy + 10, 0xEE2B161E);
            g.fill(cx, cy - 1, cx + bw, cy, accent);
            g.drawString(font, badge, cx + 3, cy + 1, 0xFFFFEFE2, false);
            cx += bw + 4;
        }
        for (var c : row1) cx = drawChip(g, font, cx, cy, maxRight, c);
        if (!row2.isEmpty()) {
            int ox = x + 6;
            int oy = y + (h <= 26 ? 14 : 15);
            for (var c : row2) ox = drawChip(g, font, ox, oy, maxRight, c);
        }
    }

    private static Chip makeChip(String keyCap, String action, int color) {
        return new Chip(keyCap, action, "[" + keyCap + "] " + action, color, false);
    }

    private static Chip makeAlertChip(String keyCap, String action, int color) {
        return new Chip(keyCap, action, "[" + keyCap + "] " + action, color, true);
    }

    private static String key(net.minecraft.client.KeyMapping mapping) {
        String s = mapping.getTranslatedKeyMessage().getString();
        return s.length() > 3 ? s.substring(0, 3) : s;
    }

    private static int drawChip(GuiGraphics g, net.minecraft.client.gui.Font font, int x, int y, int maxRight, Chip chip) {
        int tw = font.width(chip.text());
        if (x + tw + 3 > maxRight) return x;
        g.fill(x, y - 1, x + tw + 3, y + 9, 0xAA1F2A2E);
        g.drawString(font, chip.text(), x + 2, y, chip.color(), false);
        return x + tw + 6;
    }
}
