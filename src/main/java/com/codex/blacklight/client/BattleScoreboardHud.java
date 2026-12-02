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
@net.neoforged.fml.common.EventBusSubscriber(modid = "blacklight", value = net.neoforged.api.distmarker.Dist.CLIENT)
public final class BattleScoreboardHud {
    private static boolean enabled = true;
    private static long lastSampleTick = Long.MIN_VALUE;
    private static Object lastLevel;
    private static int armyInfantry, blackwatchInfantry, vehiclesAlive, airAssetsAlive;
    private static int infectedAlive, hivesAlive;

    private BattleScoreboardHud() {}

    public static void reset() {
        lastSampleTick = Long.MIN_VALUE;
        lastLevel = null;
        armyInfantry = blackwatchInfantry = vehiclesAlive = airAssetsAlive = infectedAlive = hivesAlive = 0;
    }

    @net.neoforged.bus.api.SubscribeEvent
    public static void onLogout(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) {
        reset();
    }

    public static boolean isEnabled() { return enabled; }
    public static void setEnabled(boolean value) { enabled = value; }
    public static void toggle() { enabled = !enabled; }

    public static int militaryTotal() { return armyInfantry + blackwatchInfantry; }
    public static int infectedTotal() { return infectedAlive; }

    /** Pure headless-testable tug-of-war military share ratio (0 when zero military, 1 when zero infected, [0.05..0.95] when both sides active). */
    public static float militaryShare(int militaryPower, int infectedPower) {
        int mil = Math.max(0, militaryPower);
        int inf = Math.max(0, infectedPower);
        int total = mil + inf;
        if (total == 0) return 0.5F;
        if (inf == 0) return 1.0F;
        if (mil == 0) return 0.0F;
        return Math.clamp((float) mil / (float) total, 0.05F, 0.95F);
    }

    public static void refreshIfNeeded(Minecraft mc) {
        if (mc == null || mc.level == null) {
            if (lastLevel != null) reset();
            return;
        }
        if (lastLevel != mc.level) {
            reset();
            lastLevel = mc.level;
        }
        long now = mc.level.getGameTime();
        if (lastSampleTick != Long.MIN_VALUE && now >= lastSampleTick && now - lastSampleTick < 5L) return;
        lastSampleTick = now;

        int army = 0, watch = 0, veh = 0, air = 0, inf = 0, hives = 0;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e == null || e.isRemoved()) continue;
            if (e instanceof MilitarySoldier s && s.isAlive() && !s.isTrafficCrew()) {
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
        renderInBounds(g, font, 12, screenWidth - 12, topY, modeBadge);
    }

    /** Renders centered within [minX, maxX]; gracefully compacts or hides if available width < 168px (zero overlap at GUI scale 3!). */
    public static void renderInBounds(GuiGraphics g, Font font, int minX, int maxX, int topY, String modeBadge) {
        if (!enabled) return;
        int avail = maxX - minX;
        if (avail < 168) return;
        Minecraft mc = Minecraft.getInstance();
        refreshIfNeeded(mc);

        int barW = Math.min(480, avail);
        int x0 = minX + (avail - barW) / 2;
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

        int halfAvail = Math.max(24, (barW - 18) / 2);
        if (font.width(leftText) > halfAvail) leftText = font.plainSubstrByWidth(leftText, halfAvail);
        if (font.width(rightText) > halfAvail) rightText = font.plainSubstrByWidth(rightText, halfAvail);
        int lw = font.width(leftText);
        int rw = font.width(rightText);

        g.drawString(font, leftText, x0 + 6, topY + 4, 0xFF8BE5C4, false);
        g.drawString(font, rightText, x0 + barW - rw - 6, topY + 4, 0xFFFF867C, false);
        int cw = font.width(centerTag);
        int centerX = x0 + (barW - cw) / 2;
        if (x0 + 6 + lw + 6 < centerX && centerX + cw + 6 < x0 + barW - rw - 6) {
            g.drawString(font, centerTag, centerX, topY + 4, 0xFFE2D7B8, false);
        }

        // Tug-of-war battlefield balance meter
        int meterX = x0 + 6;
        int meterY = topY + 18;
        int meterW = barW - 12;
        if (share >= 0.999F) {
            g.fill(meterX, meterY, meterX + meterW, meterY + 6, 0xFF3DA68B);
        } else if (share <= 0.001F) {
            g.fill(meterX, meterY, meterX + meterW, meterY + 6, 0xFFC83E46);
        } else {
            int split = Math.clamp(Math.round(meterW * share), 4, meterW - 4);
            g.fill(meterX, meterY, meterX + split, meterY + 6, 0xFF3DA68B);
            g.fill(meterX + split, meterY, meterX + meterW, meterY + 6, 0xFFC83E46);
            g.fill(meterX + split - 1, meterY - 1, meterX + split + 1, meterY + 7, 0xFFF2E9D0);
        }
    }
}
