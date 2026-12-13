package com.codex.blacklight.infection;

import net.minecraftforge.common.ForgeConfigSpec;

/** Loaded once per server config event. No config object reads in entity or HUD hot paths. */
public final class EvolutionTuning {
    private EvolutionTuning() {}
    private record Row(String name, String keys, double[] defaults) {}
    private static final Row[] ROWS = {
        new Row("inheritance", "health attack armor toughness regen traits competitionHealth", new double[]{0.05, 0.03, 0.02, 0.02, 0.03, 0.03, 0.25}),
        new Row("perPoint", "strength constitution agility burst defense tenacity regeneration metabolism perception reflex adaptation potential", new double[]{0.2, 2, 0.003, 0.005, 0.1, 0.005, 0.05, 0.005, 0.2, 0.003, 0.005, 0.005}),
        new Row("age", "growth maturity proliferation ancient super catastrophe eternal cycle", new double[]{6000, 12000, 24000, 48000, 144000, 480000, 1440000, 1440000}),
        new Row("stageHealth", "growth maturity proliferation ancient super catastrophe eternal cycle", new double[]{0.15, 0.3, 0.6, 1, 2, 4, 8, 0.5}),
        new Row("stageAttack", "growth maturity proliferation ancient super catastrophe eternal cycle", new double[]{0.1, 0.2, 0.35, 0.5, 1, 2, 4, 0.25}),
        new Row("balanced", "health attack speed cadence armor healing cost", new double[]{1, 1, 1, 1, 2, 1, 1}),
        new Row("swift", "health attack speed cadence armor healing cost", new double[]{0.8, 0.9, 1.45, 1.35, 0, 0.9, 1.2}),
        new Row("heavy", "health attack speed cadence armor healing cost", new double[]{1.6, 1.4, 0.75, 0.8, 8, 1.2, 1.6}),
        new Row("massStrength", "half normal twice five ten", new double[]{0.7, 1, 1.5, 2.5, 4}),
        new Row("massResistance", "half normal twice five ten", new double[]{0.5, 1, 2, 5, 10}),
        new Row("massCost", "half normal twice five ten", new double[]{0.6, 1, 1.8, 4, 8}),
        new Row("qualityWeight", "damaged common fine excellent perfect ancient mutated", new double[]{15, 55, 20, 7, 2.5, 0.45, 0.05}),
        new Row("qualityPower", "damaged common fine excellent perfect ancient mutated", new double[]{0.6, 1, 1.3, 1.7, 2.2, 3.5, 5}),
        new Row("threat", "D C B A S SS SSS", new double[]{100, 500, 2000, 10000, 50000, 250000, 1000000}),
        new Row("organs", "pointsPerUnit mutatedRepairSeconds", new double[]{10, 5})
    };
    private static double[][] defaults() {
        return java.util.Arrays.stream(ROWS).map(Row::defaults).toArray(double[][]::new);
    }
    private static volatile double[][] current = defaults();
    private static ForgeConfigSpec.DoubleValue[][] entries;

    public static void define(ForgeConfigSpec.Builder builder) {
        builder.comment("Permanent inheritance uses unscaled donor values. Per-point entries are additive. Age values use growth ticks.").push("evolution");
        entries = new ForgeConfigSpec.DoubleValue[ROWS.length][];
        for (int i = 0; i < ROWS.length; i++) {
            Row row = ROWS[i];
            builder.push(row.name);
            String[] keys = row.keys.split(" ");
            entries[i] = new ForgeConfigSpec.DoubleValue[keys.length];
            for (int j = 0; j < keys.length; j++) {
                boolean positive = i == 2 || i == 13 || i >= 5 && i <= 7 && j != 4 || i >= 8 && i <= 10 || i == 12;
                entries[i][j] = builder.defineInRange(keys[j], row.defaults[j],
                        positive ? (i == 2 ? 1 : .000001) : 0, i == 2 || i == 13 ? 1e15 : 1e6);
            }
            builder.pop();
        }
        builder.pop();
    }

    public static void reload() {
        double[][] next = defaults();
        for (int i = 0; i < next.length; i++) {
            var values = new double[entries[i].length];
            boolean valid = true;
            for (int j = 0; j < values.length; j++) {
                values[j] = entries[i][j].get();
                if (i == 2) values[j] = Math.floor(values[j]);
                if (!Double.isFinite(values[j]) || (i == 13 || i == 2 && j < 7)
                        && j > 0 && values[j] <= values[j - 1]) valid = false;
            }
            if (valid) next[i] = values;
        }
        OrganQuality.configure(next[11], next[12]);
        current = next;
    }

    static double trait(int index) { return current[1][index]; }
    static double rate(int index) { return current[0][index]; }
    static double points() { return current[14][0]; }
    static double mutationSeconds() { return current[14][1]; }
    static int tier(double score) { return ThreatRating.tier(score, current[13]); }
    static int stage(long age) {
        var ticks = current[2];
        int i = 0;
        while (i < 7 && age >= ticks[i]) i++;
        return i;
    }
    static double ageBonus(long age, boolean health) {
        int stage = stage(age);
        if (stage == 0) return 0;
        var table = current;
        var row = table[health ? 3 : 4];
        long cycles = stage == 7 ? (age - (long)table[2][6]) / (long)table[2][7] : 0;
        return row[stage - 1] + cycles * row[7];
    }
    static double branch(int branch, int column) {
        if (branch < 0 || branch > 2) return column == 4 ? 0 : 1;
        return current[5 + branch][column];
    }
    private static final double[] VOLUMES = {.5, 1, 2, 5, 10};
    static double mass(double volume, int column) {
        var row = current[8 + column];
        if (!Double.isFinite(volume) || volume <= 0) return row[1];
        int i = 1;
        while (i < 4 && volume > VOLUMES[i]) i++;
        double t = (Math.min(10, Math.max(.5, volume)) - VOLUMES[i - 1]) / (VOLUMES[i] - VOLUMES[i - 1]);
        return Math.max(.000001, row[i - 1] + t * (row[i] - row[i - 1]));
    }
}
