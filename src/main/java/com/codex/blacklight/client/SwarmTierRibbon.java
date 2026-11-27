package com.codex.blacklight.client;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import static com.codex.blacklight.client.CommandDesk.clipped;

/**
 * Compact 3-tier Swarm Will progression ribbon showing Prototype command evolution:
 * Tier 0 (Escort: 3 pts / 24m) -> Tier 1 (Squad: Assimilation II, 10 pts / 48m) -> Tier 2 (Tactical: Infinite Evolution, 72 pts / 96m + Overhead + Mega-Horde).
 */
public final class SwarmTierRibbon {
    public static final int TIER_COUNT = 3;
    public static final int HEIGHT = 17;

    public enum State { LOCKED, UNLOCKED, ACTIVE }

    public record Slot(int tier, int x, int y, int w, int h, State state) {
        public boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private SwarmTierRibbon() {}

    /** Pure tier-state classifier for headless tests and UI styling. */
    public static State stateFor(int slotTier, int currentTier, boolean active) {
        if (!active) return State.LOCKED;
        int clamped = Math.clamp(currentTier, 0, TIER_COUNT - 1);
        if (slotTier == clamped) return State.ACTIVE;
        return slotTier < clamped ? State.UNLOCKED : State.LOCKED;
    }

    /** Compute non-overlapping horizontal geometry for all 3 progression pills inside [x, x+w). */
    public static List<Slot> computeSlots(int x, int y, int w, int h, int currentTier, boolean active) {
        int gap = 3;
        int avail = Math.max(30, w - gap * (TIER_COUNT - 1));
        int cellW = avail / TIER_COUNT;
        var out = new ArrayList<Slot>(TIER_COUNT);
        int cursor = x;
        for (int t = 0; t < TIER_COUNT; t++) {
            int cw = t == TIER_COUNT - 1 ? Math.max(10, (x + w) - cursor) : cellW;
            out.add(new Slot(t, cursor, y, cw, h, stateFor(t, currentTier, active)));
            cursor += cw + gap;
        }
        return out;
    }

    public static String shortKey(int tier) {
        return "screen.blacklight.swarm.ribbon_t" + Math.clamp(tier, 0, TIER_COUNT - 1);
    }

    public static String tipKey(int tier) {
        return "screen.blacklight.swarm.ribbon_tip_t" + Math.clamp(tier, 0, TIER_COUNT - 1);
    }

    /** Draw full 3-tier progression bar and return hover tooltip lines (or empty list if not hovered). */
    public static List<Component> drawRibbon(GuiGraphics g, Font font, int x, int y, int w, int currentTier, boolean active, int mx, int my) {
        var slots = computeSlots(x, y, w, HEIGHT, currentTier, active);
        List<Component> hoverTip = List.of();
        for (var s : slots) {
            boolean hover = s.contains(mx, my);
            int bg = switch (s.state()) {
                case ACTIVE -> hover ? 0xff7a2232 : 0xff621a28;
                case UNLOCKED -> hover ? 0xff46232c : 0xff361b23;
                case LOCKED -> hover ? 0xff272026 : 0xff1e181e;
            };
            int border = switch (s.state()) {
                case ACTIVE -> 0xffe85d58;
                case UNLOCKED -> 0xff8d4650;
                case LOCKED -> 0xff473b44;
            };
            int ink = switch (s.state()) {
                case ACTIVE -> 0xffffe5ce;
                case UNLOCKED -> 0xffd9a7a4;
                case LOCKED -> 0xff7d6d76;
            };
            g.fill(s.x(), s.y(), s.x() + s.w(), s.y() + s.h(), bg);
            g.renderOutline(s.x(), s.y(), s.w(), s.h(), border);
            if (s.state() == State.ACTIVE) {
                g.fill(s.x() + 1, s.y() + 1, s.x() + 3, s.y() + s.h() - 1, 0xffff8872);
            } else if (s.state() == State.UNLOCKED) {
                g.fill(s.x() + 1, s.y() + 1, s.x() + 3, s.y() + s.h() - 1, 0xff52c484);
            }
            String text = Component.translatable(shortKey(s.tier())).getString();
            clipped(g, font, text, s.x() + 6, s.y() + 4, s.w() - 9, ink);
            if (hover) {
                hoverTip = List.of(
                        Component.translatable("screen.blacklight.swarm.tier_" + s.tier()),
                        Component.translatable(tipKey(s.tier())),
                        Component.translatable(s.state() == State.LOCKED
                                ? "screen.blacklight.swarm.ribbon_locked"
                                : s.state() == State.ACTIVE
                                ? "screen.blacklight.swarm.ribbon_current"
                                : "screen.blacklight.swarm.ribbon_owned")
                );
            }
        }
        return hoverTip;
    }

    /** Compact 3-pip tier indicator (I / II / III) for tight HUD headers like SwarmCommandScreen. */
    public static void drawCompactPips(GuiGraphics g, Font font, int rightX, int y, int currentTier, boolean active) {
        String[] roman = {"I", "II", "III"};
        int pipW = 14, gap = 2;
        int startX = rightX - (pipW * TIER_COUNT + gap * (TIER_COUNT - 1));
        for (int t = 0; t < TIER_COUNT; t++) {
            int px = startX + t * (pipW + gap);
            State st = stateFor(t, currentTier, active);
            int bg = st == State.ACTIVE ? 0xff7a2232 : st == State.UNLOCKED ? 0xff3f222a : 0xff1d181e;
            int border = st == State.ACTIVE ? 0xffe85d58 : st == State.UNLOCKED ? 0xff7b414b : 0xff40363e;
            int ink = st == State.ACTIVE ? 0xffffe5ce : st == State.UNLOCKED ? 0xffcfa09d : 0xff6e6168;
            g.fill(px, y, px + pipW, y + 10, bg);
            g.renderOutline(px, y, pipW, 10, border);
            int tw = font.width(roman[t]);
            g.drawString(font, roman[t], px + (pipW - tw) / 2, y + 1, ink, false);
        }
    }
}
