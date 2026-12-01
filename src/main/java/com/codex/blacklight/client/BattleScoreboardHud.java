package com.codex.blacklight.client;

import com.codex.blacklight.entity.BlacklightHive;
import com.codex.blacklight.entity.BlackwatchHelicopter;
import com.codex.blacklight.entity.MilitaryAttackUav;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.entity.MilitaryUav;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.military.MilitaryFaction;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

/**
 * Toggleable top "Battle Scoreboard" HUD ("斗蛐蛐" live Army/Blackwatch vs Infected Swarm telemetry).
 * Scans entitiesForRendering() once every 5 client ticks (zero per-frame allocations).
 */
public final class BattleScoreboardHud {
    private static boolean enabled = true;
    private static long lastSampleTick = Long.MIN_VALUE;
    private static int armyInfantry, blackwatchInfantry, vehiclesAlive, airAssetsAlive;
    private static int infectedAlive, hivesAlive;

    private BattleScoreboardHud() {}

    public static boolean isEnabled() { return enabled; }
    public static void setEnabled(boolean value) { enabled = value; }
    public static void toggle() { enabled = !enabled; }

    public static int militaryTotal() { return armyInfantry + blackwatchInfantry; }
    public static int infectedTotal() { return infectedAlive; }

    /** Pure headless-testable tug-of-war military share ratio in [0.05, 0.95]. */
    public static float militaryShare(int militaryPower, int infectedPower) {
        int total = Math.max(0, militaryPower) + Math.max(0, infectedPower);
        if (total == 0) return 0.5F;
        return Math.clamp((float) militaryPower / (float) total, 0.05F, 0.95F);
    }

    public static void refreshIfNeeded(Minecraft mc) {
        if (mc == null || mc.level == null) return;
        long now = mc.level.getGameTime();
        if (lastSampleTick != Long.MIN_VALUE && now >= lastSampleTick && now - lastSampleTick < 5L) return;
        lastSampleTick = now;

        int army = 0, watch = 0, veh = 0, air = 0, inf = 0, hives = 0;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e == null || e.isRemoved()) continue;
            if (e instanceof MilitarySoldier s && s.isAlive()) {
                if (BlacklightInfectionSystem.isInfected(s)) {
                    inf++;
                } else if (s.faction() == MilitaryFaction.BLACKWATCH) {
                    watch++;
                } else {
                    army++;
                }
            } else if (e instanceof MilitaryVehicle v && v.health() > 0) {
                veh++;
            } else if (e instanceof BlackwatchHelicopter h && h.health() > 0) {
                air++;
            } else if ((e instanceof MilitaryUav || e instanceof MilitaryAttackUav) && e.isAlive()) {
                air++;
            } else if (e instanceof BlacklightHive h && h.isAlive()) {
                hives++;
                inf++;
            } else if (e instanceof LivingEntity living && living.isAlive()
                    && !(living instanceof net.minecraft.world.entity.player.Player)
                    && BlacklightInfectionSystem.isInfected(living)) {
                inf++;
            }
        }
        armyInfantry = army;
        blackwatchInfantry = watch;
        vehiclesAlive = veh;
        airAssetsAlive = air;
        infectedAlive = inf;
        hivesAlive = hives;
    }

    public static void render(GuiGraphics g, Font font, int screenWidth, int topY, String modeBadge) {
        if (!enabled) return;
        Minecraft mc = Minecraft.getInstance();
        refreshIfNeeded(mc);

        int barW = Math.min(350, screenWidth - 24);
        int x0 = (screenWidth - barW) / 2;
        int h = 30;
        g.fill(x0, topY, x0 + barW, topY + h, 0xCC0D1318);
        g.renderOutline(x0, topY, barW, h, 0xCC3E5A64);

        int milCount = armyInfantry + blackwatchInfantry;
        int milPower = milCount + vehiclesAlive * 5 + airAssetsAlive * 4;
        int infPower = infectedAlive + hivesAlive * 8;
        float share = militaryShare(milPower, infPower);

        String leftText = Component.translatable("hud.blacklight.scoreboard.military",
                milCount, vehiclesAlive + airAssetsAlive).getString();
        String rightText = Component.translatable("hud.blacklight.scoreboard.infected",
                infectedAlive, hivesAlive).getString();
        int fps = mc.getFps();
        String centerTag = (modeBadge != null && !modeBadge.isEmpty() ? modeBadge + " · " : "") + fps + " FPS";

        g.drawString(font, leftText, x0 + 6, topY + 4, 0xFF8BE5C4, false);
        int rw = font.width(rightText);
        g.drawString(font, rightText, x0 + barW - rw - 6, topY + 4, 0xFFFF867C, false);
        int cw = font.width(centerTag);
        if (x0 + 6 + font.width(leftText) + 6 < (screenWidth - cw) / 2
                && (screenWidth + cw) / 2 + 6 < x0 + barW - rw - 6) {
            g.drawString(font, centerTag, (screenWidth - cw) / 2, topY + 4, 0xFFE2D7B8, false);
        }

        // Tug-of-war battlefield balance meter
        int meterX = x0 + 6;
        int meterY = topY + 18;
        int meterW = barW - 12;
        int split = Math.clamp(Math.round(meterW * share), 4, meterW - 4);
        g.fill(meterX, meterY, meterX + split, meterY + 6, 0xFF3DA68B);
        g.fill(meterX + split, meterY, meterX + meterW, meterY + 6, 0xFFC83E46);
        g.fill(meterX + split - 1, meterY - 1, meterX + split + 1, meterY + 7, 0xFFF2E9D0);
    }
}
