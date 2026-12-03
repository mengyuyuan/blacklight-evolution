package com.codex.blacklight.client;

import com.codex.blacklight.config.BattlefieldVisualConfig;
import com.codex.blacklight.config.BattlefieldVisualConfig.DhPolicy;
import com.codex.blacklight.config.BattlefieldVisualConfig.MassingMode;
import com.codex.blacklight.config.BattlefieldVisualConfig.QualityPreset;
import com.mojang.brigadier.CommandDispatcher;
import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

/**
 * Full player-customizable client graphics & distant-battlefield settings screen.
 * Accessible from NeoForge Mods -> Config AND live in-game via /blacklightvisuals.
 * Every toggle applies immediately without restarting and releases GPU buffers when OFF.
 */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class BattlefieldVisualSettingsScreen extends Screen {
    private final Screen parent;
    private final List<Row> rows = new ArrayList<>();
    private final List<PresetBtn> presetButtons = new ArrayList<>();
    private boolean dirtySlider;
    private int scroll;
    private int maxScroll;

    private record Row(AbstractWidget widget, int baseY) {}
    private record PresetBtn(QualityPreset preset, Button button) {}

    public BattlefieldVisualSettingsScreen(Screen parent) {
        super(Component.translatable("screen.blacklight.visuals.title"));
        this.parent = parent;
    }

    @SubscribeEvent
    public static void registerClientCommand(RegisterClientCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> d = event.getDispatcher();
        d.register(Commands.literal("blacklightvisuals").executes(ctx -> {
            var mc = Minecraft.getInstance();
            // Queue asynchronously on next tick with parent=null so Done/ESC closes cleanly instead of reopening ChatScreen.
            mc.tell(() -> mc.setScreen(new BattlefieldVisualSettingsScreen(null)));
            return 1;
        }));
    }

    private void refreshPresetLabels() {
        var cur = BattlefieldVisualConfig.isLoaded() ? BattlefieldVisualConfig.PRESET.get() : QualityPreset.BALANCED;
        for (var pb : presetButtons) {
            var base = Component.translatable("screen.blacklight.visuals.preset." + pb.preset().name().toLowerCase(java.util.Locale.ROOT));
            pb.button().setMessage(pb.preset() == cur ? Component.literal("▶ ").append(base) : base);
        }
    }

    @Override protected void init() {
        rows.clear();
        presetButtons.clear();
        if (!BattlefieldVisualConfig.isLoaded()) {
            addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
                    .bounds(width / 2 - 50, height / 2 + 12, 100, 20).build());
            return;
        }
        int panelW = Math.min(440, width - 24);
        int left = (width - panelW) / 2;

        // Top preset strip: OFF / MINIMAL / BALANCED / HIGH / CINEMATIC
        QualityPreset[] presets = {QualityPreset.OFF, QualityPreset.MINIMAL, QualityPreset.BALANCED, QualityPreset.HIGH, QualityPreset.CINEMATIC};
        int pw = (panelW - (presets.length - 1) * 4) / presets.length;
        for (int i = 0; i < presets.length; i++) {
            QualityPreset p = presets[i];
            var btn = Button.builder(Component.translatable("screen.blacklight.visuals.preset." + p.name().toLowerCase(java.util.Locale.ROOT)),
                    b -> { dirtySlider = false; BattlefieldVisualConfig.applyPreset(p); rebuildWidgets(); })
                    .bounds(left + i * (pw + 4), 28, pw, 18)
                    .tooltip(Tooltip.create(Component.translatable("screen.blacklight.visuals.preset_tip")))
                    .build();
            presetButtons.add(new PresetBtn(p, btn));
            addRenderableWidget(btn);
        }
        refreshPresetLabels();

        int listTop = 56;
        int colW = (panelW - 8) / 2;
        int y = listTop;
        int rowStep = 24;

        // Row 1: City Massing LOD Mode + Distance
        addRow(Button.builder(massingLabel(), b -> {
            var vals = MassingMode.values();
            var next = vals[(BattlefieldVisualConfig.MASSING_MODE.get().ordinal() + 1) % vals.length];
            BattlefieldVisualConfig.MASSING_MODE.set(next);
            BattlefieldVisualConfig.markCustomAndSave();
            refreshPresetLabels();
            b.setMessage(massingLabel());
        }).bounds(left, y, colW, 20)
                .tooltip(Tooltip.create(Component.translatable("screen.blacklight.visuals.massing_tip"))).build(), y);
        addRow(new IntSlider(left + colW + 8, y, colW, "screen.blacklight.visuals.massing_dist",
                256, 1600, BattlefieldVisualConfig.MASSING_DISTANCE.get(), v -> {
            BattlefieldVisualConfig.MASSING_DISTANCE.set(v);
            dirtySlider = true;
            BattlefieldVisualConfig.markCustom(false);
            refreshPresetLabels();
        }, this::flushSliderSave), y);
        y += rowStep;

        // Row 2: Living Skyline Lights + DH Policy
        addRow(boolButton(left, y, colW, "screen.blacklight.visuals.living_lights",
                "screen.blacklight.visuals.living_lights_tip", BattlefieldVisualConfig.LIVING_SKYLINE_LIGHTS), y);
        addRow(Button.builder(dhLabel(), b -> {
            var vals = DhPolicy.values();
            var next = vals[(BattlefieldVisualConfig.DH_POLICY.get().ordinal() + 1) % vals.length];
            BattlefieldVisualConfig.DH_POLICY.set(next);
            BattlefieldVisualConfig.markCustomAndSave();
            refreshPresetLabels();
            b.setMessage(dhLabel());
        }).bounds(left + colW + 8, y, colW, 20)
                .tooltip(Tooltip.create(Component.translatable("screen.blacklight.visuals.dh_tip"))).build(), y);
        y += rowStep;

        // Row 3: Tier 3 Macro War Master + Smoke/Spore
        addRow(boolButton(left, y, colW, "screen.blacklight.visuals.skyline_war",
                "screen.blacklight.visuals.skyline_war_tip", BattlefieldVisualConfig.SKYLINE_WAR_ENABLED), y);
        addRow(boolButton(left + colW + 8, y, colW, "screen.blacklight.visuals.smoke_spore",
                "screen.blacklight.visuals.smoke_spore_tip", BattlefieldVisualConfig.SKYLINE_SMOKE_SPORE), y);
        y += rowStep;

        // Row 4: Tracers & Searchlights + Distant Audio Toggle
        addRow(boolButton(left, y, colW, "screen.blacklight.visuals.tracers_lights",
                "screen.blacklight.visuals.tracers_lights_tip", BattlefieldVisualConfig.SKYLINE_TRACERS_LIGHTS), y);
        addRow(boolButton(left + colW + 8, y, colW, "screen.blacklight.visuals.distant_audio",
                "screen.blacklight.visuals.distant_audio_tip", BattlefieldVisualConfig.DISTANT_AUDIO_ENABLED), y);
        y += rowStep;

        // Row 5: Distant Audio Volume + Tier 1 Crowd Proxy Toggle
        addRow(new PercentSlider(left, y, colW, "screen.blacklight.visuals.audio_vol",
                BattlefieldVisualConfig.DISTANT_AUDIO_VOLUME.get(), v -> {
            BattlefieldVisualConfig.DISTANT_AUDIO_VOLUME.set(v);
            dirtySlider = true;
            BattlefieldVisualConfig.markCustom(false);
            refreshPresetLabels();
        }, this::flushSliderSave), y);
        addRow(boolButton(left + colW + 8, y, colW, "screen.blacklight.visuals.crowd_proxy",
                "screen.blacklight.visuals.crowd_proxy_tip", BattlefieldVisualConfig.CROWD_PROXY_ENABLED), y);
        y += rowStep;

        // Row 6: Tier 1 Crowd Proxy Cap + Tier 2 Far Billboard Toggle
        addRow(new IntSlider(left, y, colW, "screen.blacklight.visuals.crowd_cap",
                0, 2500, BattlefieldVisualConfig.CROWD_PROXY_CAP.get(), v -> {
            BattlefieldVisualConfig.CROWD_PROXY_CAP.set(v);
            dirtySlider = true;
            BattlefieldVisualConfig.markCustom(false);
            refreshPresetLabels();
        }, this::flushSliderSave), y);
        addRow(boolButton(left + colW + 8, y, colW, "screen.blacklight.visuals.far_billboard",
                "screen.blacklight.visuals.far_billboard_tip", BattlefieldVisualConfig.FAR_BILLBOARD_ENABLED), y);
        y += rowStep;

        // Row 7: Crisis Sky/Fog Tint + PostChain Toggle
        addRow(boolButton(left, y, colW, "screen.blacklight.visuals.sky_fog",
                "screen.blacklight.visuals.sky_fog_tip", BattlefieldVisualConfig.ATMOSPHERE_SKY_FOG), y);
        addRow(boolButton(left + colW + 8, y, colW, "screen.blacklight.visuals.post_grade",
                "screen.blacklight.visuals.post_grade_tip", BattlefieldVisualConfig.ATMOSPHERE_POST_GRADE), y);
        y += rowStep;

        // Row 8: PostChain Strength Slider
        addRow(new PercentSlider(left, y, panelW, "screen.blacklight.visuals.post_strength",
                BattlefieldVisualConfig.ATMOSPHERE_POST_STRENGTH.get(), v -> {
            BattlefieldVisualConfig.ATMOSPHERE_POST_STRENGTH.set(v);
            dirtySlider = true;
            BattlefieldVisualConfig.markCustom(false);
            refreshPresetLabels();
        }, this::flushSliderSave), y);
        y += rowStep;

        // Row 9: Resident Evil 5-Scale Fortress Mega-Siege GPU Horde Engine Toggle + Silhouette Cap Slider (0..20,000)
        addRow(boolButton(left, y, colW, "screen.blacklight.visuals.mega_siege",
                "screen.blacklight.visuals.mega_siege_tip", BattlefieldVisualConfig.MEGA_SIEGE_ENABLED), y);
        addRow(new IntSlider(left + colW + 8, y, colW, "screen.blacklight.visuals.mega_siege_cap",
                0, 20000, BattlefieldVisualConfig.MEGA_SIEGE_CAP.get(), v -> {
            BattlefieldVisualConfig.MEGA_SIEGE_CAP.set(v);
            dirtySlider = true;
            BattlefieldVisualConfig.markCustom(false);
            refreshPresetLabels();
        }, this::flushSliderSave), y);
        y += rowStep;

        int viewHeight = Math.max(40, height - 34 - listTop);
        maxScroll = Math.max(0, (y - listTop) - viewHeight);
        scroll = Math.clamp(scroll, 0, maxScroll);
        applyScroll();

        // Bottom bar: Reset to Balanced + Done
        int bw = Math.min(140, (panelW - 8) / 2);
        addRenderableWidget(Button.builder(Component.translatable("controls.reset"), b -> {
            BattlefieldVisualConfig.applyPreset(QualityPreset.BALANCED);
            rebuildWidgets();
        }).bounds(width / 2 - bw - 4, height - 26, bw, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
                .bounds(width / 2 + 4, height - 26, bw, 20).build());
    }

    private void addRow(AbstractWidget widget, int baseY) {
        addRenderableWidget(widget);
        rows.add(new Row(widget, baseY));
    }

    private void applyScroll() {
        int listTop = 54, listBottom = height - 32;
        for (var row : rows) {
            int ny = row.baseY() - scroll;
            row.widget().setY(ny);
            row.widget().visible = ny >= listTop - 2 && ny + row.widget().getHeight() <= listBottom + 2;
        }
    }

    private Button boolButton(int x, int y, int w, String labelKey, String tipKey,
                              net.neoforged.neoforge.common.ModConfigSpec.BooleanValue value) {
        return Button.builder(boolText(labelKey, value.get()), b -> {
            boolean next = !value.get();
            value.set(next);
            BattlefieldVisualConfig.markCustomAndSave();
            refreshPresetLabels();
            b.setMessage(boolText(labelKey, next));
        }).bounds(x, y, w, 20).tooltip(Tooltip.create(Component.translatable(tipKey))).build();
    }

    private void flushSliderSave() {
        if (dirtySlider) {
            dirtySlider = false;
            BattlefieldVisualConfig.saveIfLoaded();
        }
    }

    private static Component boolText(String key, boolean on) {
        return Component.translatable(key).append(": ")
                .append(Component.translatable(on ? "options.on" : "options.off"));
    }

    private static Component massingLabel() {
        String m = BattlefieldVisualConfig.MASSING_MODE.get().name().toLowerCase(java.util.Locale.ROOT);
        return Component.translatable("screen.blacklight.visuals.massing_mode").append(": ")
                .append(Component.translatable("screen.blacklight.visuals.massing." + m));
    }

    private static Component dhLabel() {
        String p = BattlefieldVisualConfig.DH_POLICY.get().name().toLowerCase(java.util.Locale.ROOT);
        return Component.translatable("screen.blacklight.visuals.dh_policy").append(": ")
                .append(Component.translatable("screen.blacklight.visuals.dh." + p));
    }

    @Override public boolean mouseScrolled(double mx, double my, double h, double v) {
        if (maxScroll > 0 && v != 0) {
            scroll = Math.clamp(scroll - (int) Math.round(v * 18.0), 0, maxScroll);
            applyScroll();
            return true;
        }
        return super.mouseScrolled(mx, my, h, v);
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void onClose() {
        flushSliderSave();
        if (minecraft != null) minecraft.setScreen(parent);
    }

    @Override public void renderBackground(GuiGraphics g, int x, int y, float partial) {}

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        g.fillGradient(0, 0, width, height, 0xB80E1216, 0xD2090B0E);
        QualityPreset activePreset = BattlefieldVisualConfig.isLoaded() ? BattlefieldVisualConfig.PRESET.get() : QualityPreset.BALANCED;
        Component presetComp = Component.translatable("screen.blacklight.visuals.preset." + activePreset.name().toLowerCase(java.util.Locale.ROOT));
        Component irisComp = Component.translatable(ShaderPackCompat.active()
                ? "screen.blacklight.visuals.status_iris_on" : "screen.blacklight.visuals.status_iris_off");
        Component dhComp = Component.translatable(DistantHorizonsCompat.installed()
                ? "screen.blacklight.visuals.status_dh_on" : "screen.blacklight.visuals.status_dh_off");
        g.drawCenteredString(font, title, width / 2, 7, 0xFFFFE5D0);
        g.drawCenteredString(font, Component.translatable("screen.blacklight.visuals.status_bar", presetComp, irisComp, dhComp),
                width / 2, 17, 0xFF9BE8CC);
        super.render(g, mouseX, mouseY, partial);
    }

    private static final class PercentSlider extends AbstractSliderButton {
        private final String key;
        private final DoubleConsumer onChange;
        private final Runnable onCommit;
        private long lastPct;
        PercentSlider(int x, int y, int w, String key, double initial, DoubleConsumer onChange, Runnable onCommit) {
            super(x, y, w, 20, Component.empty(), Math.clamp(initial, 0.0, 1.0));
            this.key = key;
            this.onChange = onChange;
            this.onCommit = onCommit;
            this.lastPct = Math.round(value * 100.0);
            updateMessage();
        }
        @Override protected void updateMessage() {
            setMessage(Component.translatable(key).append(": " + Math.round(value * 100.0) + "%"));
        }
        @Override protected void applyValue() {
            long pct = Math.round(value * 100.0);
            if (pct != lastPct) {
                lastPct = pct;
                onChange.accept(pct / 100.0);
            }
        }
        @Override public void onRelease(double mx, double my) {
            super.onRelease(mx, my);
            onCommit.run();
        }
    }

    private static final class IntSlider extends AbstractSliderButton {
        private final String key;
        private final int min, max;
        private final java.util.function.IntConsumer onChange;
        private final Runnable onCommit;
        private int lastVal;
        IntSlider(int x, int y, int w, String key, int min, int max, int initial,
                  java.util.function.IntConsumer onChange, Runnable onCommit) {
            super(x, y, w, 20, Component.empty(), (Math.clamp(initial, min, max) - min) / (double) Math.max(1, max - min));
            this.key = key;
            this.min = min;
            this.max = max;
            this.onChange = onChange;
            this.onCommit = onCommit;
            this.lastVal = current();
            updateMessage();
        }
        private int current() { return min + (int) Math.round(value * (max - min)); }
        @Override protected void updateMessage() {
            setMessage(Component.translatable(key).append(": " + current()));
        }
        @Override protected void applyValue() {
            int cur = current();
            if (cur != lastVal) {
                lastVal = cur;
                onChange.accept(cur);
            }
        }
        @Override public void onRelease(double mx, double my) {
            super.onRelease(mx, my);
            onCommit.run();
        }
    }
}
