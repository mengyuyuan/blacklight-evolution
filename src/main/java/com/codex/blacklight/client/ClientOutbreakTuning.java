package com.codex.blacklight.client;

import com.codex.blacklight.infection.OutbreakData;
import java.util.Locale;
import net.minecraft.network.chat.Component;

/** Client-side cache of server-authoritative outbreak tuning multipliers (0%..500%). */
public final class ClientOutbreakTuning {
    private static volatile int spawnRatePercent = OutbreakData.DEFAULT_RATE_PERCENT;
    private static volatile int infectionChancePercent = OutbreakData.DEFAULT_RATE_PERCENT;
    private static volatile int infectionSpeedPercent = OutbreakData.DEFAULT_RATE_PERCENT;

    private ClientOutbreakTuning() {}

    public static int spawnRatePercent() { return spawnRatePercent; }
    public static int infectionChancePercent() { return infectionChancePercent; }
    public static int infectionSpeedPercent() { return infectionSpeedPercent; }

    public static void accept(int spawn, int chance, int speed) {
        spawnRatePercent = clamp(spawn);
        infectionChancePercent = clamp(chance);
        infectionSpeedPercent = clamp(speed);
    }

    public static void clearClientState() {
        spawnRatePercent = OutbreakData.DEFAULT_RATE_PERCENT;
        infectionChancePercent = OutbreakData.DEFAULT_RATE_PERCENT;
        infectionSpeedPercent = OutbreakData.DEFAULT_RATE_PERCENT;
    }

    public static int clamp(int value) {
        return Math.max(OutbreakData.MIN_RATE_PERCENT, Math.min(OutbreakData.MAX_RATE_PERCENT, value));
    }

    public static Component formatMultiplier(int percent) {
        int p = clamp(percent);
        if (p <= 0) return Component.translatable("setting.blacklight.multiplier_off");
        return Component.literal(String.format(Locale.ROOT, "%.1fx", p / 100.0D));
    }

    public static Component summaryText() {
        return Component.translatable(
                "setting.blacklight.outbreak_tuning.row",
                shortMultiplier(spawnRatePercent),
                shortMultiplier(infectionChancePercent),
                shortMultiplier(infectionSpeedPercent));
    }

    private static String shortMultiplier(int percent) {
        return String.format(Locale.ROOT, "%.1fx", clamp(percent) / 100.0D);
    }
}
