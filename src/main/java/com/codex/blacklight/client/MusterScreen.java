package com.codex.blacklight.client;

import com.codex.blacklight.network.SwarmCampaignStatePayload;
import java.util.UUID;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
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
        return computePresetCounts(preset, totalBudget, null);
    }

    /**
     * Species-stock-aware brood allocator: clamps every specialist against its real server-synced inventory
     * ({@code speciesCaps}) and gracefully spills excess weight into remaining available stock (common/other)
     * so every preset draft passes {@code SandboxMuster.send()} atomically with {@code sent > 0}.
     */
    public static int[] computePresetCounts(Preset preset, int totalBudget, int[] speciesCaps) {
        int[] out = new int[IDS.length];
        if (preset == null || totalBudget <= 0) return out;
        int[] caps = new int[IDS.length];
        if (speciesCaps != null && speciesCaps.length == IDS.length) {
            for (int i = 0; i < IDS.length; i++) caps[i] = Math.clamp(speciesCaps[i], 0, totalBudget);
        } else {
            java.util.Arrays.fill(caps, totalBudget);
        }
        int remaining = totalBudget;
        for (int i = 1; i < IDS.length && remaining > 0; i++) {
            int want = (int) ((long) totalBudget * preset.weights[i] / 100L);
            int grant = Math.min(remaining, Math.min(want, caps[i]));
            out[i] = grant;
            remaining -= grant;
        }
        if (remaining > 0) {
            int commonGrant = Math.min(remaining, caps[0]);
            out[0] = commonGrant;
            remaining -= commonGrant;
        }
        // If common stock was exhausted before hitting totalBudget, spill into any remaining specialist stock
        for (int i = 1; i < IDS.length && remaining > 0; i++) {
            int room = Math.max(0, caps[i] - out[i]);
            int extra = Math.min(remaining, room);
            out[i] += extra;
            remaining -= extra;
        }
        return out;
    }

    /** Pure per-species available inventory resolver synchronized with server {@code HordeBrood.ready[9]}. */
    public static int[] computeSpeciesCaps(SwarmCampaignStatePayload.Horde horde) {
        int budget = computeMaxBudget(horde);
        int[] caps = new int[IDS.length];
        if (horde != null && horde.broodReady() != null && horde.broodReady().size() == IDS.length - 1) {
            int specSum = 0;
            for (int k = 0; k < IDS.length - 1; k++) {
                int avail = Math.clamp(horde.broodReady().get(k), 0, Math.max(0, budget - specSum));
                caps[1 + k] = avail;
                specSum += avail;
            }
            caps[0] = Math.max(0, budget - specSum);
        } else {
            java.util.Arrays.fill(caps, budget);
        }
        return caps;
    }

    /** Pure budget-capped slider clamp guaranteeing total allocated troops never exceed ready reserve. */
    public static int clampSliderValue(int desired, int otherAllocated, int budget) {
        int maxAllowed = Math.max(0, Math.max(0, budget) - Math.max(0, otherAllocated));
        return Math.clamp(desired, 0, maxAllowed);
    }

    /** Pure reserve budget resolver: 0 when ready==0, exact ready up to 1,000,000 when present, 200 offline preview fallback. */
    public static int computeMaxBudget(SwarmCampaignStatePayload.Horde horde) {
        if (horde == null) return 200;
        return Math.clamp(horde.ready(), 0, 1_000_000);
    }

    /**
     * Maps a [0, 1] track ratio in the unified [0..budget] coordinate frame onto snapped counts in [0..maxSlot],
     * guaranteeing the thumb tracks 1:1 directly beneath the mouse cursor regardless of otherAllocated.
     */
    public static int sliderCountFromRatio(double ratio, int maxSlot, int budget) {
        if (maxSlot <= 0 || budget <= 0) return 0;
        double clamped = Mth.clamp(ratio, 0.0, 1.0);
        if (clamped <= 0.005) return 0;
        double rawBudgetUnits = clamped * budget;
        if (rawBudgetUnits >= maxSlot * 0.99 || clamped >= 0.995) return maxSlot;
        int raw = (int) Math.round(rawBudgetUnits);
        int step = budget >= 10_000 ? 100 : budget >= 1000 ? 25 : budget >= 400 ? 10 : budget >= 100 ? 5 : 1;
        if (step <= 1) return Math.clamp(raw, 0, maxSlot);
        int snapped = ((raw + step / 2) / step) * step;
        return Math.clamp(snapped, 0, maxSlot);
    }

    public record LayoutMetrics(int panelW, int panelH, int x, int y, int headerH, int summaryY,
                                int presetY, int rowsTop, int rowStep, int sliderH, int footerY) {}

    /** Pure responsive vertical & horizontal layout ensuring Back/Send stay on-screen even at 320x180. */
    public static LayoutMetrics computeLayout(int screenW, int screenH) {
        int panelW = Math.min(548, Math.max(260, screenW - 14));
        int panelH = Math.min(220, Math.max(156, screenH - 8));
        int x = Math.max(0, (screenW - panelW) / 2);
        int y = Math.max(2, (screenH - panelH) / 2);
        boolean compact = panelH < 196;
        int headerH = compact ? 18 : 24;
        int summaryY = y + headerH + 2;
        int presetY = summaryY + 14;
        int rowsTop = presetY + (compact ? 17 : 22);
        int footerH = compact ? 20 : 24;
        int footerY = y + panelH - footerH;
        int availRows = Math.max(70, footerY - 5 - rowsTop);
        int rowStep = Math.max(14, Math.min(22, availRows / 5));
        int sliderH = Math.max(12, Math.min(17, rowStep - 3));
        return new LayoutMetrics(panelW, panelH, x, y, headerH, summaryY, presetY, rowsTop, rowStep, sliderH, footerY);
    }

    /** Compact formatter for the right-side controllable max cap column next to every slider. */
    public static String formatCapLabel(int maxSlot, int budget, boolean compact) {
        int cap = Math.max(0, maxSlot);
        if (compact) {
            if (cap >= 100_000) return "/" + (cap / 1000) + "k";
            if (cap >= 10_000) return "/" + String.format(java.util.Locale.ROOT, "%.1fk", cap / 1000.0);
            return "/" + cap;
        }
        return "/" + String.format(java.util.Locale.ROOT, "%,d", cap);
    }

    private static final String[] IDS={"common_infected","blacklight_stalker","blacklight_spitter","spine_beast","blacklight_brute","lurker","choir_arbiter","reclaimer","relay_host","trail_seer"};
    private static final int[] ROW_ACCENTS={0xffb8c2bb,0xfff0a48b,0xff9cd49b,0xffd7b982,0xffe88578,0xff9cbce8,0xffd49ce8,0xff7fd4b8,0xff8cb3f2,0xffe8cf7a};
    private final Screen parent;
    private final UUID post;
    private final SwarmCampaignStatePayload.Horde horde;
    private final int[] counts = new int[IDS.length];
    private final int[] speciesCaps = new int[IDS.length];
    private final TroopSlider[] sliders = new TroopSlider[IDS.length];
    private Button sendButton;
    private LayoutMetrics layout;
    private int colW, labelW, sliderW, capW;

    MusterScreen(Screen parent, UUID post) { this(parent, post, null); }
    MusterScreen(Screen parent, UUID post, SwarmCampaignStatePayload.Horde horde) {
        super(Component.translatable("desk.blacklight.draft"));
        this.parent = parent;
        this.post = post;
        this.horde = horde;
        System.arraycopy(computeSpeciesCaps(horde), 0, this.speciesCaps, 0, IDS.length);
    }

    private int maxBudget() { return computeMaxBudget(horde); }

    private int slotMax(int idx) {
        return Math.min(Math.max(0, maxBudget() - otherAllocated(idx)), Math.max(0, speciesCaps[idx]));
    }

    private int otherAllocated(int excludeIndex) {
        int sum = 0;
        for (int i = 0; i < counts.length; i++) {
            if (i != excludeIndex) sum += Math.max(0, counts[i]);
        }
        return sum;
    }

    private void setSlotCount(int idx, int desired) {
        counts[idx] = Math.clamp(desired, 0, slotMax(idx));
        syncSendActive();
    }

    private void applyPreset(Preset preset) {
        int[] draft = computePresetCounts(preset, maxBudget(), speciesCaps);
        System.arraycopy(draft, 0, counts, 0, Math.min(draft.length, counts.length));
        syncSendActive();
    }

    private void clearDraft() {
        java.util.Arrays.fill(counts, 0);
        syncSendActive();
    }

    private void syncSendActive() {
        if (sendButton != null) {
            int drafted = draftedTotal();
            sendButton.active = drafted > 0 && (horde == null || drafted <= horde.ready());
        }
    }

    @Override protected void init() {
        layout = computeLayout(width, height);
        int x = layout.x(), panelW = layout.panelW();
        colW = (panelW - 28) / 2;
        labelW = Math.min(76, Math.max(50, colW * 30 / 100));
        capW = colW >= 185 ? Math.min(54, Math.max(38, colW * 22 / 100)) : 0;
        sliderW = Math.max(48, colW - labelW - capW - (capW > 0 ? 12 : 10));

        var presets = Preset.values();
        int presetGap = 4;
        int clearW = Math.min(46, Math.max(34, panelW / 10));
        int presetW = (panelW - 20 - clearW - presetGap * presets.length) / presets.length;
        int presetH = layout.panelH() < 196 ? 14 : 16;
        for (int p = 0; p < presets.length; p++) {
            Preset preset = presets[p];
            var btn = SwarmHudVisuals.button(Component.translatable("desk.blacklight.preset." + preset.key),
                    b -> applyPreset(preset), "");
            btn.setX(x + 10 + p * (presetW + presetGap));
            btn.setY(layout.presetY());
            btn.setWidth(presetW);
            btn.setHeight(presetH);
            addRenderableWidget(btn);
        }
        var clearBtn = SwarmHudVisuals.button(Component.translatable("desk.blacklight.preset.clear"),
                b -> clearDraft(), "");
        clearBtn.setX(x + panelW - 10 - clearW);
        clearBtn.setY(layout.presetY());
        clearBtn.setWidth(clearW);
        clearBtn.setHeight(presetH);
        addRenderableWidget(clearBtn);

        for (int i = 0; i < IDS.length; i++) {
            int col = i / 5, row = i % 5;
            int cellX = x + 10 + col * (colW + 8);
            int ry = layout.rowsTop() + layout.rowStep() * row;
            counts[i] = Math.clamp(counts[i], 0, slotMax(i));
            var label = Component.translatable("entity.blacklight." + IDS[i]);
            sliders[i] = new TroopSlider(i, cellX + labelW + 6, ry + 1, sliderW, layout.sliderH(), label);
            addRenderableWidget(sliders[i]);
        }

        int btnH = layout.panelH() < 196 ? 16 : 18;
        int backW = Math.min(84, panelW / 4), sendW = Math.min(186, panelW - backW - 32);
        var back = SwarmHudVisuals.button(Component.translatable("gui.back"), b -> onClose(), "");
        back.setX(x + 12);
        back.setY(layout.footerY());
        back.setWidth(backW);
        back.setHeight(btnH);
        addRenderableWidget(back);

        sendButton = SwarmHudVisuals.button(Component.translatable("desk.blacklight.draft_send"), b -> {
            if (draftedTotal() <= 0 || post == null || minecraft == null || minecraft.player == null || minecraft.player.connection == null) return;
            var cmd = new StringBuilder("blacklightcity crisis muster ").append(post);
            for (int c : counts) cmd.append(' ').append(Math.max(0, c));
            minecraft.player.connection.sendCommand(cmd.toString());
            onClose();
        }, "attack");
        sendButton.setX(x + panelW - sendW - 12);
        sendButton.setY(layout.footerY());
        sendButton.setWidth(sendW);
        sendButton.setHeight(btnH);
        SwarmHudVisuals.style(sendButton, true, null, 0, -1);
        addRenderableWidget(sendButton);
        syncSendActive();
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
                    slider.nudge(scrollY > 0 ? 1 : -1, hasShiftDown(), hasControlDown());
                    return true;
                }
            }
        }
        return super.mouseScrolled(mx, my, scrollX, scrollY);
    }

    @Override public void render(GuiGraphics g, int mx, int my, float dt) {
        int x = layout.x(), y = layout.y(), panelW = layout.panelW(), panelH = layout.panelH();
        int right = x + panelW, bottom = y + panelH, accent = 0xffff705e;
        g.fill(0, 0, width, height, 0x780c080d);
        g.fill(x + 2, y + 2, right - 2, bottom - 2, 0xef150c12);
        g.fill(x + 2, y + 2, right - 2, y + layout.headerH(), 0xf43a1521);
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

        int iconSize = layout.headerH() < 22 ? 12 : 18;
        CommandArt.PROTOTYPE.draw(g, x + 9, y + (layout.headerH() - iconSize) / 2 + 1, iconSize, accent);
        CommandDesk.clipped(g, font, title.getString(), x + 14 + iconSize, y + (layout.headerH() - 8) / 2 + 1, panelW - 28 - iconSize, 0xfffff0e4);

        int drafted = draftedTotal();
        int ready = horde == null ? -1 : horde.ready();
        int budget = maxBudget();
        boolean over = ready >= 0 && drafted > ready;
        int sumY = layout.summaryY();
        g.fill(x + 10, sumY, right - 10, sumY + 12, 0xe624141d);
        var summary = ready >= 0
                ? Component.translatable("desk.blacklight.draft_summary_cap", drafted, budget, Math.max(0, budget - drafted))
                : Component.translatable("desk.blacklight.draft_selected", drafted);
        String sumStr = summary.getString();
        String hintStr = Component.translatable("desk.blacklight.draft_slider_hint").getString();
        int hintW = font.width(hintStr);
        int sumRoom = panelW - 28;
        boolean showHint = (sumRoom - font.width(sumStr) - 10) >= hintW;
        CommandDesk.clipped(g, font, sumStr, x + 14, sumY + 2, showHint ? (sumRoom - hintW - 8) : sumRoom, over ? 0xffff6e63 : 0xffe9c79b);
        if (showHint) {
            g.drawString(font, hintStr, right - 14 - hintW, sumY + 2, 0xffa68a91, false);
        }

        // Stacked visual budget utilization bar right under the summary header
        int barL = x + 10, barR = right - 10, barW = barR - barL;
        g.fill(barL, sumY + 12, barR, sumY + 14, 0xff2b1720);
        int cursor = barL;
        if (budget > 0) {
            for (int i = 0; i < counts.length; i++) {
                if (counts[i] <= 0) continue;
                int seg = Math.max(1, (int) Math.round((double) counts[i] * barW / budget));
                int next = Math.min(barR, cursor + seg);
                g.fill(cursor, sumY + 12, next, sumY + 14, ROW_ACCENTS[i]);
                cursor = next;
            }
        }

        int rowH = layout.sliderH() + 2;
        for (int i = 0; i < IDS.length; i++) {
            int col = i / 5, row = i % 5;
            int cellX = x + 10 + col * (colW + 8);
            int ry = layout.rowsTop() + row * layout.rowStep();
            g.fill(cellX, ry, cellX + colW, ry + rowH, (row % 2 == 0) ? 0xa421151d : 0x80191017);
            g.fill(cellX, ry, cellX + 2, ry + rowH, ROW_ACCENTS[i]);
            CommandDesk.clipped(g, font, Component.translatable("entity.blacklight." + IDS[i]).getString(),
                    cellX + 6, ry + Math.max(2, (rowH - 8) / 2), labelW - 4, counts[i] > 0 ? 0xfffff3eb : 0xffc7b0b5);
            if (capW > 0) {
                int maxSlot = slotMax(i);
                int capX = cellX + labelW + 6 + sliderW + 3;
                String capTxt = formatCapLabel(maxSlot, budget, capW < 46);
                if (font.width(capTxt) > capW - 2) {
                    capTxt = formatCapLabel(maxSlot, budget, true);
                }
                int capCol = maxSlot <= 0 ? 0xff7e6068 : (counts[i] >= maxSlot && counts[i] > 0) ? 0xfff5c97a : 0xffb8a0a8;
                CommandDesk.clipped(g, font, capTxt, capX, ry + Math.max(2, (rowH - 8) / 2), capW - 2, capCol);
            }
        }
        g.hLine(x + 10, right - 10, layout.footerY() - 4, 0xff59373f);
        syncSendActive();
        super.render(g, mx, my, dt);
    }

    public final class TroopSlider extends AbstractWidget {
        private final int idx;
        private boolean dragging;

        TroopSlider(int idx, int sx, int sy, int sw, int sh, Component narration) {
            super(sx, sy, sw, sh, narration);
            this.idx = idx;
        }

        private void applyMouseX(double mx) {
            int maxSlot = slotMax(idx);
            int scaleDenom = Math.max(1, speciesCaps[idx]);
            double ratio = (mx - (getX() + 3)) / Math.max(1.0, width - 6.0);
            int next = sliderCountFromRatio(ratio, maxSlot, scaleDenom);
            setSlotCount(idx, next);
        }

        void nudge(int dir, boolean fast, boolean fine) {
            int cap = Math.max(1, speciesCaps[idx]);
            int step = fine ? 1 : fast ? Math.max(10, cap / 20) : (cap >= 400 ? 10 : cap >= 100 ? 5 : 1);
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
            boolean fast = (mods & GLFW.GLFW_MOD_SHIFT) != 0 || hasShiftDown();
            boolean fine = (mods & GLFW.GLFW_MOD_CONTROL) != 0 || hasControlDown();
            if (key == GLFW.GLFW_KEY_LEFT) {
                nudge(-1, fast, fine);
                return true;
            }
            if (key == GLFW.GLFW_KEY_RIGHT) {
                nudge(1, fast, fine);
                return true;
            }
            if (key == GLFW.GLFW_KEY_HOME) {
                setSlotCount(idx, 0);
                return true;
            }
            return super.keyPressed(key, scan, mods);
        }

        @Override protected void renderWidget(GuiGraphics g, int mx, int my, float partial) {
            int sx = getX(), sy = getY(), sw = getWidth(), sh = getHeight();
            int accent = ROW_ACCENTS[idx];
            int budget = maxBudget();
            int cur = Math.max(0, counts[idx]);
            int maxSlot = slotMax(idx);
            int cap = Math.max(1, speciesCaps[idx]);
            boolean hot = isHoveredOrFocused() || dragging;

            // Track shell
            g.fill(sx, sy, sx + sw, sy + sh, hot ? 0xff281620 : 0xff1b0f17);
            g.renderOutline(sx, sy, sw, sh, hot ? accent : 0xff4c2f39);

            // Available remaining budget backdrop in each species' true [0..speciesCap] scale
            int availW = speciesCaps[idx] <= 0 ? 0 : (int) Math.round((double) Math.min(cap, maxSlot) * (sw - 4) / cap);
            if (availW > 0) {
                g.fill(sx + 2, sy + 2, sx + 2 + availW, sy + sh - 2, 0x38ffffff);
            }

            // Filled allocation bar
            int fillW = speciesCaps[idx] <= 0 ? 0 : (int) Math.round((double) Math.min(cap, cur) * (sw - 4) / cap);
            if (fillW > 0) {
                int fillCol = (0xcc << 24) | (accent & 0x00ffffff);
                g.fill(sx + 2, sy + 2, sx + 2 + fillW, sy + sh - 2, fillCol);
                g.hLine(sx + 2, sx + 1 + fillW, sy + 2, 0xffeef6ff);
            }

            // Crisp thumb knob marker tracking 1:1 with cursor
            int knobX = sx + 2 + Math.clamp(fillW, 0, Math.max(0, sw - 5));
            g.fill(knobX, sy + 1, knobX + 3, sy + sh - 1, cur > 0 || hot ? 0xfffff4ec : 0xff8d7279);

            // Crisp count + percentage readout strictly clipped inside track width
            String fullReadout = cur > 0 && budget >= 20
                    ? cur + " (" + Math.max(1, (int) Math.round(cur * 100.0 / budget)) + "%)"
                    : Integer.toString(cur);
            String readout = font.width(fullReadout) <= sw - 6 ? fullReadout : Integer.toString(cur);
            if (font.width(readout) > sw - 6) {
                readout = font.plainSubstrByWidth(readout, Math.max(6, sw - 6));
            }
            int rw = font.width(readout);
            int tx = Math.max(sx + 3, sx + sw - rw - 4);
            int ty = sy + Math.max(1, (sh - 8) / 2);
            g.drawString(font, readout, tx + 1, ty + 1, 0xcc0c0609, false);
            g.drawString(font, readout, tx, ty, cur > 0 ? 0xfffff8f0 : 0xffb8a0a6, false);
        }

        @Override protected void updateWidgetNarration(NarrationElementOutput narration) {
            defaultButtonNarrationText(narration);
        }
    }
}
