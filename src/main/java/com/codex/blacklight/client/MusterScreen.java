package com.codex.blacklight.client;

import com.codex.blacklight.network.SwarmCampaignStatePayload;
import java.util.UUID;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;

/** One interactive horizontal slider per actual inventory type; the server rechecks the complete draft atomically. */
public final class MusterScreen extends LiveCommandScreen {
    public enum Preset {
        SPEED_FLOOD("speed_flood", new int[]{75, 18, 0, 0, 0, 5, 0, 0, 0, 2}),
        SIEGE_BREAKER("siege_breaker", new int[]{45, 0, 5, 20, 25, 0, 5, 0, 0, 0}),
        SPORE_SUPPRESS("spore_suppress", new int[]{45, 0, 25, 0, 0, 0, 5, 15, 10, 0}),
        BALANCED_MAIN("balanced_main", new int[]{60, 10, 8, 7, 7, 3, 2, 1, 1, 1});
        public final String key;
        final int[] weights;
        Preset(String key, int[] weights) { this.key = key; this.weights = weights; }
    }

    /** Pure brood composition allocator guaranteeing exact total conservation across all 10 unit types. */
    public static int[] computePresetCounts(Preset preset, int totalBudget) {
        int[] out = new int[IDS.length];
        if (preset == null || totalBudget <= 0) return out;
        int sum = 0;
        for (int i = 1; i < IDS.length; i++) {
            out[i] = (int) ((long) totalBudget * preset.weights[i] / 100L);
            sum += out[i];
        }
        out[0] = Math.max(0, totalBudget - sum);
        return out;
    }

    /** Pure budget-capped slider clamp guaranteeing total allocated troops never exceed ready reserve. */
    public static int clampSliderValue(int desired, int otherAllocated, int budget) {
        int maxAllowed = Math.max(0, Math.max(0, budget) - Math.max(0, otherAllocated));
        return Math.clamp(desired, 0, maxAllowed);
    }

    /** Maps a [0, 1] slider drag ratio onto snapped integer unit counts within [0, maxSlot]. */
    public static int sliderCountFromRatio(double ratio, int maxSlot, int budget) {
        if (maxSlot <= 0) return 0;
        double clamped = Mth.clamp(ratio, 0.0, 1.0);
        if (clamped <= 0.005) return 0;
        if (clamped >= 0.995) return maxSlot;
        int raw = (int) Math.round(clamped * maxSlot);
        int step = budget >= 1000 ? 25 : budget >= 400 ? 10 : budget >= 100 ? 5 : 1;
        if (step <= 1) return Math.clamp(raw, 0, maxSlot);
        int snapped = ((raw + step / 2) / step) * step;
        return Math.clamp(snapped, 0, maxSlot);
    }

    private static final String[] IDS={"common_infected","blacklight_stalker","blacklight_spitter","spine_beast","blacklight_brute","lurker","choir_arbiter","reclaimer","relay_host","trail_seer"};
    private static final int[] ROW_ACCENTS={0xffb8c2bb,0xfff0a48b,0xff9cd49b,0xffd7b982,0xffe88578,0xff9cbce8,0xffd49ce8,0xff7fd4b8,0xff8cb3f2,0xffe8cf7a};
    private final Screen parent;
    private final UUID post;
    private final SwarmCampaignStatePayload.Horde horde;
    private final int[] counts = new int[IDS.length];
    private final TroopSlider[] sliders = new TroopSlider[IDS.length];
    private int x, y, panelW, panelH, colW, labelW, sliderW;

    MusterScreen(Screen parent, UUID post) { this(parent, post, null); }
    MusterScreen(Screen parent, UUID post, SwarmCampaignStatePayload.Horde horde) {
        super(Component.translatable("desk.blacklight.draft"));
        this.parent = parent;
        this.post = post;
        this.horde = horde;
    }

    private int maxBudget() {
        return horde != null && horde.ready() > 0 ? Math.min(horde.ready(), 2000) : 200;
    }

    private int otherAllocated(int excludeIndex) {
        int sum = 0;
        for (int i = 0; i < counts.length; i++) {
            if (i != excludeIndex) sum += Math.max(0, counts[i]);
        }
        return sum;
    }

    private void setSlotCount(int idx, int desired) {
        counts[idx] = clampSliderValue(desired, otherAllocated(idx), maxBudget());
    }

    private void applyPreset(Preset preset) {
        int[] draft = computePresetCounts(preset, maxBudget());
        System.arraycopy(draft, 0, counts, 0, Math.min(draft.length, counts.length));
    }

    private void clearDraft() {
        java.util.Arrays.fill(counts, 0);
    }

    @Override protected void init() {
        panelW = Math.min(480, width - 16);
        panelH = 216;
        x = (width - panelW) / 2;
        y = Math.max(4, (height - panelH) / 2);
        colW = (panelW - 28) / 2;
        labelW = Math.min(82, Math.max(62, colW * 36 / 100));
        sliderW = Math.max(60, colW - labelW - 10);

        var presets = Preset.values();
        int presetGap = 4;
        int clearW = 46;
        int presetW = (panelW - 20 - clearW - presetGap * presets.length) / presets.length;
        for (int p = 0; p < presets.length; p++) {
            Preset preset = presets[p];
            var btn = SwarmHudVisuals.button(Component.translatable("desk.blacklight.preset." + preset.key),
                    b -> applyPreset(preset), "");
            btn.setX(x + 10 + p * (presetW + presetGap));
            btn.setY(y + 44);
            btn.setWidth(presetW);
            btn.setHeight(16);
            addRenderableWidget(btn);
        }
        var clearBtn = SwarmHudVisuals.button(Component.translatable("desk.blacklight.preset.clear"),
                b -> clearDraft(), "");
        clearBtn.setX(x + panelW - 10 - clearW);
        clearBtn.setY(y + 44);
        clearBtn.setWidth(clearW);
        clearBtn.setHeight(16);
        addRenderableWidget(clearBtn);

        for (int i = 0; i < IDS.length; i++) {
            int col = i / 5, row = i % 5;
            int cellX = x + 10 + col * (colW + 8);
            int ry = y + 66 + 22 * row;
            counts[i] = clampSliderValue(counts[i], otherAllocated(i), maxBudget());
            var label = Component.translatable("entity.blacklight." + IDS[i]);
            sliders[i] = new TroopSlider(i, cellX + labelW + 6, ry + 1, sliderW, 17, label);
            addRenderableWidget(sliders[i]);
        }

        int backW = 84, sendW = Math.min(186, panelW - backW - 32);
        var back = SwarmHudVisuals.button(Component.translatable("gui.back"), b -> onClose(), "");
        back.setX(x + 12);
        back.setY(y + panelH - 24);
        back.setWidth(backW);
        back.setHeight(18);
        addRenderableWidget(back);

        var send = SwarmHudVisuals.button(Component.translatable("desk.blacklight.draft_send"), b -> {
            var cmd = new StringBuilder("blacklightcity crisis muster ").append(post);
            for (int c : counts) cmd.append(' ').append(Math.max(0, c));
            minecraft.player.connection.sendCommand(cmd.toString());
            onClose();
        }, "attack");
        send.setX(x + panelW - sendW - 12);
        send.setY(y + panelH - 24);
        send.setWidth(sendW);
        send.setHeight(18);
        SwarmHudVisuals.style(send, true, null, 0, -1);
        addRenderableWidget(send);
    }

    private int draftedTotal() {
        int sum = 0;
        for (int c : counts) sum = Math.min(1_000_000, sum + Math.max(0, c));
        return sum;
    }

    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void renderBackground(GuiGraphics g, int mx, int my, float partial) {}

    @Override public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        if (scrollY != 0) {
            for (var slider : sliders) {
                if (slider != null && slider.isMouseOver(mx, my)) {
                    slider.nudge(scrollY > 0 ? 1 : -1, hasShiftDown());
                    return true;
                }
            }
        }
        return super.mouseScrolled(mx, my, scrollX, scrollY);
    }

    @Override public void render(GuiGraphics g, int mx, int my, float dt) {
        int right = x + panelW, bottom = y + panelH, accent = 0xffff705e;
        g.fill(0, 0, width, height, 0x780c080d);
        g.fill(x + 2, y + 2, right - 2, bottom - 2, 0xef150c12);
        g.fill(x + 2, y + 2, right - 2, y + 26, 0xf43a1521);
        g.fill(x + 2, y + 2, right - 2, y + 4, accent);
        g.fill(x + 2, y + 4, x + 4, bottom - 2, accent);
        int notch = 12;
        g.hLine(x, x + notch, y, accent);
        g.vLine(x, y, y + notch, accent);
        g.hLine(right - notch, right - 1, y, accent);
        g.vLine(right - 1, y, y + notch, accent);
        g.hLine(x, x + notch, bottom - 1, 0xff7a4b52);
        g.vLine(x, bottom - notch, bottom - 1, 0xff7a4b52);
        g.hLine(right - notch, right - 1, bottom - 1, 0xff7a4b52);
        g.vLine(right - 1, bottom - notch, bottom - 1, 0xff7a4b52);

        CommandArt.PROTOTYPE.draw(g, x + 9, y + 5, 18, accent);
        CommandDesk.clipped(g, font, title.getString(), x + 31, y + 10, panelW - 44, 0xfffff0e4);

        int drafted = draftedTotal();
        int ready = horde == null ? -1 : horde.ready();
        int budget = maxBudget();
        boolean over = ready >= 0 && drafted > ready;
        g.fill(x + 10, y + 28, right - 10, y + 41, 0xe624141d);
        var summary = ready >= 0
                ? Component.translatable("desk.blacklight.draft_summary", drafted, ready)
                : Component.translatable("desk.blacklight.draft_selected", drafted);
        String hintStr = Component.translatable("desk.blacklight.draft_slider_hint").getString();
        int hintW = font.width(hintStr);
        int sumMaxW = Math.max(96, panelW - 36 - hintW);
        CommandDesk.clipped(g, font, summary.getString(), x + 14, y + 31, sumMaxW, over ? 0xffff6e63 : 0xffe9c79b);
        if (panelW - 36 - sumMaxW >= 60) {
            g.drawString(font, hintStr, right - 14 - hintW, y + 31, 0xffa68a91, false);
        }

        // Stacked visual budget utilization bar right under the summary header
        int barL = x + 10, barR = right - 10, barW = barR - barL;
        g.fill(barL, y + 41, barR, y + 43, 0xff2b1720);
        int cursor = barL;
        if (budget > 0) {
            for (int i = 0; i < counts.length; i++) {
                if (counts[i] <= 0) continue;
                int seg = Math.max(1, (int) Math.round((double) counts[i] * barW / budget));
                int next = Math.min(barR, cursor + seg);
                g.fill(cursor, y + 41, next, y + 43, ROW_ACCENTS[i]);
                cursor = next;
            }
        }

        for (int i = 0; i < IDS.length; i++) {
            int col = i / 5, row = i % 5;
            int cellX = x + 10 + col * (colW + 8);
            int ry = y + 66 + row * 22;
            g.fill(cellX, ry, cellX + colW, ry + 19, (row % 2 == 0) ? 0xa421151d : 0x80191017);
            g.fill(cellX, ry, cellX + 2, ry + 19, ROW_ACCENTS[i]);
            CommandDesk.clipped(g, font, Component.translatable("entity.blacklight." + IDS[i]).getString(),
                    cellX + 6, ry + 6, labelW - 4, counts[i] > 0 ? 0xfffff3eb : 0xffc7b0b5);
        }
        g.hLine(x + 10, right - 10, bottom - 29, 0xff59373f);
        super.render(g, mx, my, dt);
    }

    private final class TroopSlider extends AbstractWidget {
        private final int idx;
        private boolean dragging;

        TroopSlider(int idx, int sx, int sy, int sw, int sh, Component narration) {
            super(sx, sy, sw, sh, narration);
            this.idx = idx;
        }

        private void applyMouseX(double mx) {
            int budget = maxBudget();
            int maxSlot = Math.max(0, budget - otherAllocated(idx));
            double ratio = (mx - (getX() + 3)) / Math.max(1.0, width - 6.0);
            int next = sliderCountFromRatio(ratio, maxSlot, budget);
            setSlotCount(idx, next);
        }

        void nudge(int dir, boolean fast) {
            int budget = maxBudget();
            int step = fast ? Math.max(25, budget / 20) : (budget >= 400 ? 10 : budget >= 100 ? 5 : 1);
            setSlotCount(idx, counts[idx] + dir * step);
        }

        @Override public void onClick(double mx, double my, int button) {
            if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                dragging = true;
                applyMouseX(mx);
            }
        }

        @Override protected void onDrag(double mx, double my, double dx, double dy) {
            if (dragging) applyMouseX(mx);
        }

        @Override public void onRelease(double mx, double my) {
            dragging = false;
        }

        @Override public boolean keyPressed(int key, int scan, int mods) {
            if (key == GLFW.GLFW_KEY_LEFT) {
                nudge(-1, hasShiftDown());
                return true;
            }
            if (key == GLFW.GLFW_KEY_RIGHT) {
                nudge(1, hasShiftDown());
                return true;
            }
            return super.keyPressed(key, scan, mods);
        }

        @Override protected void renderWidget(GuiGraphics g, int mx, int my, float partial) {
            int sx = getX(), sy = getY(), sw = getWidth(), sh = getHeight();
            int accent = ROW_ACCENTS[idx];
            int budget = Math.max(1, maxBudget());
            int cur = Math.max(0, counts[idx]);
            int maxSlot = Math.max(0, budget - otherAllocated(idx));
            boolean hot = isHoveredOrFocused() || dragging;

            // Track shell
            g.fill(sx, sy, sx + sw, sy + sh, hot ? 0xff281620 : 0xff1b0f17);
            g.renderOutline(sx, sy, sw, sh, hot ? accent : 0xff4c2f39);

            // Available remaining budget backdrop (subtle indicator of how far this slider can stretch)
            int availW = (int) Math.round((double) Math.min(budget, maxSlot) * (sw - 4) / budget);
            if (availW > 0) {
                g.fill(sx + 2, sy + 2, sx + 2 + availW, sy + sh - 2, 0x38ffffff);
            }

            // Filled allocation bar
            int fillW = (int) Math.round((double) Math.min(budget, cur) * (sw - 4) / budget);
            if (fillW > 0) {
                int fillCol = (0xcc << 24) | (accent & 0x00ffffff);
                g.fill(sx + 2, sy + 2, sx + 2 + fillW, sy + sh - 2, fillCol);
                g.hLine(sx + 2, sx + 1 + fillW, sy + 2, 0xffeef6ff);
            }

            // Crisp thumb knob marker
            int knobX = sx + 2 + Math.clamp(fillW, 0, Math.max(0, sw - 5));
            g.fill(knobX, sy + 1, knobX + 3, sy + sh - 1, cur > 0 || hot ? 0xfffff4ec : 0xff8d7279);

            // Crisp count + percentage readout inside right side of slider
            String readout = cur > 0 && budget >= 20
                    ? cur + " (" + Math.max(1, (int) Math.round(cur * 100.0 / budget)) + "%)"
                    : Integer.toString(cur);
            int rw = font.width(readout);
            int tx = sx + sw - rw - 4;
            int ty = sy + (sh - 8) / 2;
            g.drawString(font, readout, tx + 1, ty + 1, 0xcc0c0609, false);
            g.drawString(font, readout, tx, ty, cur > 0 ? 0xfffff8f0 : 0xffb8a0a6, false);
        }

        @Override protected void updateWidgetNarration(NarrationElementOutput narration) {
            defaultButtonNarrationText(narration);
        }
    }
}
