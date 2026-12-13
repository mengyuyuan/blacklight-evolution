package com.codex.blacklight.client;

import com.codex.blacklight.combat.ConsumeSystem;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.infection.EvolutionLedger;
import com.codex.blacklight.infection.EvolutionTraits;
import com.codex.blacklight.infection.EvolutionView;
import com.codex.blacklight.infection.NativeInfection;
import com.codex.blacklight.infection.NativeTissue;
import com.codex.blacklight.infection.TissueAdaptationState;
import com.codex.blacklight.infection.TissueCore;
import com.codex.blacklight.infection.TissueGrowth;
import com.codex.blacklight.infection.TissueMetabolism;
import com.codex.blacklight.infection.TissueNiche;
import com.codex.blacklight.infection.TissueRemodeling;
import com.codex.blacklight.power.AssimilationSystem;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.power.UtilityPowerSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Mob;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Reads a single locked host's server projection. No scoring or packet requests from the HUD. */
final class TargetThreatHud {
    private static final String[] GRADES = {"E","D","C","B","A","S","SS","SSS"};
    private static final int[] INK = {0xFFB6C5BF,0xFF91E6B9,0xFF85CBFF,0xFFCEA8FF,
            0xFFFFCC73,0xFFFFA365,0xFFFF8064,0xFFFF546E};
    private static final String[] AXES = {"strength","constitution","agility","burst","defense","tenacity",
            "regeneration","metabolism","perception","reflex","adaptation","potential"};
    private record Note(String text, int color) {}
    private TargetThreatHud() {}

    static boolean render(GuiGraphics g, Minecraft mc, Mob mob, String label, String distance) {
        BlacklightInfectedHost host = mob instanceof BlacklightInfectedHost h ? h : null;
        if (host == null && !NativeInfection.active(mob)) return false;
        EvolutionView view = EvolutionLedger.view(mob);
        boolean details = mc.screen == null && ClientClawEvents.targetInfoKey().isDown();
        TissueCore core = host == null ? NativeTissue.knownCore(mob) : host.knownNativeTissueCore();
        if (view == null) {
            // Until the first rating has arrived the standard lock remains
            // usable and the original tissue readout still works on hold.
            if (details) {
                var legacy = notes(mc, mob, host, null);
                if (core != null && host != null && AssimilationSystem.tissue(host)) {
                    legacy.add(new Note(text("organ", tr("upgrade.blacklight." + core.id)), BlacklightUi.GOLD));
                }
                int y = g.guiHeight() - 68;
                for (var line : legacy) {
                    if (y < g.guiHeight() - 91 && y >= g.guiHeight() - 122) y = g.guiHeight() - 126;
                    TargetLockHud.panel(g, line.text(), g.guiWidth() / 2, y, line.color());
                    y -= 14;
                }
            }
            return false;
        }
        List<Note> notes = details ? notes(mc, mob, host, view) : List.of();
        int ceiling = PrototypeHealthHud.utilityTop();
        if (details) {
            if (UtilityPowerSystem.active(mc.player, PowerForm.SHIELD)) ceiling += 23;
            else if (UtilityPowerSystem.active(mc.player, PowerForm.ARMOR)) ceiling += 14;
            if (UtilityPowerSystem.active(mc.player, PowerForm.THERMAL_VISION)
                    || UtilityPowerSystem.active(mc.player, PowerForm.INFECTED_VISION)) ceiling += 14;
        }
        var panel = ThreatPanelLayout.place(g.guiWidth(), g.guiHeight(), details, notes.size(), ceiling);
        PrototypeHealthHud.reserve(panel.left(), panel.top(), panel.right(), panel.bottom());
        var pose = g.pose();
        pose.pushPose();
        try {
            pose.translate(panel.left(), panel.top(), 0);
            pose.scale(panel.scale(), panel.scale(), 1);
            int w = panel.width(), stage = Math.max(0, Math.min(7, view.stage()));
            int tier = Math.max(0, Math.min(GRADES.length - 1, view.tier()));
            int color = INK[tier];
            g.fillGradient(0, 0, w, panel.height(), 0xEE23252C, 0xE5101116);
            g.fill(0, 0, 2, panel.height(), color);
            pair(g, mc.font, 7, 5, w - 6, label, distance, BlacklightUi.TEXT, BlacklightUi.MUTED);
            String progress = text("stage." + stage) + " " + (stage + 1) + "/8";
            String score = text("score", ThreatPanelLayout.score(view.score()));
            String strength = GRADES[tier] + " " + text("tier." + tier) + "  " + score;
            if (mc.font.width(strength) * .8F + mc.font.width(progress) > w - 20) {
                strength = GRADES[tier] + "  " + score;
            }
            pair(g, mc.font, 7, 17, w - 6, strength, progress, color, BlacklightUi.TEXT);
            int quality = Math.max(0, Math.min(6, view.quality()));
            String organ = text("organ", core == null ? text("unknown") : tr("upgrade.blacklight." + core.id));
            String grade = text("quality." + quality);
            pair(g, mc.font, 7, 29, w - 6, organ, grade, 0xFFDAD5CE, BlacklightUi.GOLD);
            for (int n = 0; n < 8; n++) {
                int x = 7 + n * (w - 11) / 8;
                g.fill(x, 40, 5 + (n + 1) * (w - 11) / 8, 42, n <= stage ? color : 0xFF44454D);
            }
            if (details) {
                traits(g, mc.font, panel, view.traits());
                if (!panel.split() && !notes.isEmpty()) {
                    int y = ThreatPanelLayout.HEADER + ThreatPanelLayout.STATS;
                    g.fill(7, y - 3, w - 6, y - 2, BlacklightUi.LINE);
                    drawNotes(g, mc.font, notes, w, y);
                }
            } else {
                var key = ClientClawEvents.targetInfoKey();
                String hint = key.isUnbound() ? text("unbound") : text("hold", key.getTranslatedKeyMessage().getString());
                fit(g, mc.font, hint, 7, 45, w - 13, BlacklightUi.MUTED);
            }
        } finally {
            pose.popPose();
        }
        var side = panel.notesCard(g.guiWidth(), notes.size());
        if (side != null) {
            PrototypeHealthHud.reserve(side.left(), side.top(), side.right(), side.bottom());
            pose.pushPose();
            try {
                pose.translate(side.left(), side.top(), 0);
                pose.scale(side.scale(), side.scale(), 1);
                g.fillGradient(0, 0, side.width(), side.height(), 0xEE23252C, 0xE5101116);
                drawNotes(g, mc.font, notes, side.width(), 5);
            } finally {
                pose.popPose();
            }
        }
        return true;
    }

    private static void drawNotes(GuiGraphics g, Font font, List<Note> notes, int width, int top) {
        for (var line : notes) {
            fit(g, font, line.text(), 7, top, width - 13, line.color());
            top += ThreatPanelLayout.ROW;
        }
    }

    private static void traits(GuiGraphics g, Font font, ThreatPanelLayout panel, EvolutionTraits t) {
        int w = panel.width();
        double[] values = {t.strength(), t.constitution(), t.agility(), t.burst(), t.defense(), t.tenacity(),
                t.regeneration(), t.metabolism(), t.perception(), t.reflex(), t.adaptation(), t.potential()};
        g.fill(w / 2, panel.traitTop(0), w / 2 + 1, panel.traitTop(11) + 9, BlacklightUi.LINE);
        for (int i = 0; i < AXES.length; i++) {
            int left = (i & 1) * (w / 2);
            int top = panel.traitTop(i);
            pair(g, font, left + 7, top, left + w / 2 - 6, text(AXES[i]),
                    ThreatPanelLayout.value(values[i]), BlacklightUi.MUTED, BlacklightUi.TEXT);
        }
    }

    private static void pair(GuiGraphics g, Font font, int left, int y, int right, String title, String data,
                             int labelColor, int valueColor) {
        int split = Math.max(left + 20, right - font.width(data));
        fit(g, font, title, left, y, split - left - 6, labelColor);
        fit(g, font, data, split, y, right - split, valueColor);
    }

    private static void fit(GuiGraphics g, Font font, String line, int x, int y, int room, int color) {
        int width = font.width(line);
        if (width <= room) {
            g.drawString(font, line, x, y, color, false);
            return;
        }
        // Preserve the right-aligned number even on resource packs with wider type.
        float scale = Math.max(.79F, room / (float)width);
        var pose = g.pose();
        pose.pushPose();
        try {
            pose.translate(x, y + 1, 0);
            pose.scale(scale, scale, 1);
            g.drawString(font, BlacklightUi.fit(font, line, (int)(room / scale)), 0, 0, color, false);
        } finally {
            pose.popPose();
        }
    }

    private static List<Note> notes(Minecraft mc, Mob mob, BlacklightInfectedHost host, EvolutionView view) {
        var lines = new ArrayList<Note>(7);
        var data = host == null ? NativeTissue.snapshot(mob) : null;
        long age = host == null ? data.getLong("Age") : host.tissueAge();
        int reserve = host == null ? NativeTissue.nutrition(mob) : host.tissueNutrition();
        var digest = host == null ? data.getCompound("Digestion") : host.digestiveVisual();
        String generation = view == null ? text("legacy", TissueGrowth.generation(age))
                : text("generation", TissueGrowth.generation(age), view.meals());
        lines.add(new Note(generation, 0xFFE3B3A9));
        if (host != null && AssimilationSystem.tissue(host)) {
            // The age-gated research sample and the intrinsic organ grade are independent.
            int sample = TissueCore.quality(age);
            String rank = sample == 0 ? tr("hud.blacklight.organ_developing") : tr("hud.blacklight.organ_quality", sample);
            boolean intact = sample >= 2 && host.tissueCoreFracture() < 1;
            String condition = ConsumeSystem.healthReady(mc.player, host) ? "ready" : intact ? "armored" : "weaken";
            lines.add(new Note(text("sample", rank, tr("hud.blacklight.organ_" + condition)), BlacklightUi.GOLD));
        }
        lines.add(new Note(text("reserve", reserve, TissueMetabolism.MAX_RESERVE,
                ThreatPanelLayout.value(view!=null ? view.phaseFood() : TissueMetabolism.phaseFood(age))), BlacklightUi.MUTED));
        if (digest.getInt("Queued") > 0 || digest.getInt("Fat") > 0) {
            lines.add(new Note(tr("hud.blacklight.digestive_reserves", digest.getInt("Queued"), digest.getInt("Fat")), BlacklightUi.MUTED));
        }
        var niche = TissueNiche.status(host == null ? data.getInt("NicheStatus") : host.tissueNiche());
        if (niche != null) {
            String path = tr("hud.blacklight.niche." + lower(niche.path().name()));
            String organ = tr("upgrade.blacklight." + niche.core().id);
            String progress = tr("hud.blacklight.niche." + lower(niche.phase().name()), niche.percent());
            int tone = switch (niche.phase()) {
                case HUNGRY, IMMATURE, WAITING, INTEGRATING -> 0xFFFAC180;
                case FORMING -> 0xFFFF958E;
                case ACTIVE -> 0xFF8FE4C5;
                default -> 0xFFBED5EB;
            };
            lines.add(new Note(tr("hud.blacklight.niche.line", path, organ, progress), tone));
        }
        var state = TissueRemodeling.state(mob);
        if (state.active()) {
            var status = new ArrayList<String>(4);
            float fraction = state.progress(mob.level().getGameTime(), 0);
            if (fraction < 1) status.add(remodel("molt") + " " + (int)(100 * fraction) + "%");
            if (state.elite()) status.add(remodel("elite"));
            if (state.armored()) status.add(remodel("armor"));
            if (!status.isEmpty()) lines.add(new Note(String.join(" · ", status), state.elite() ? BlacklightUi.GOLD : 0xFFE2A0A9));
            status.clear();
            if (!state.donor().isEmpty()) {
                String id = state.donor();
                String donor = Component.translatableWithFallback("entity." + id.replace(':','.'), id.substring(id.indexOf(':') + 1)).getString();
                status.add(donor + " → " + remodel(state.trait().name()));
            }
            if (state.habitat() != TissueAdaptationState.Habitat.NONE) status.add(remodel(state.habitat().name()));
            if (!status.isEmpty()) lines.add(new Note(String.join(" · ", status), 0xFFE2A0A9));
        }
        return lines;
    }

    private static String lower(String id) { return id.toLowerCase(Locale.ROOT); }
    private static String remodel(String name) { return tr("hud.blacklight.remodel." + lower(name)); }
    private static String text(String name, Object... args) { return tr("hud.blacklight.threat." + name, args); }
    private static String tr(String key, Object... args) { return Component.translatable(key, args).getString(); }
}
