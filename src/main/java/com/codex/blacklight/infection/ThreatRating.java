package com.codex.blacklight.infection;

/**
 * Display-only estimate in unscaled combat units. A standard ten-point hit
 * makes armour comparable across targets, independently of the observer's kit.
 */
public final class ThreatRating {
    private static final double[] FLOORS = {0, 100, 500, 2_000, 10_000, 50_000, 250_000, 1_000_000};
    private static final double SECONDS = 6;
    private ThreatRating() {}

    public static double[] defaults() { return FLOORS.clone(); }

    public static double score(double hp, double attack, double attacksPerSecond,
                               double armor, double toughness, double regen, double speed, double control) {
        hp = positive(hp);
        if (hp == 0) return 0;
        armor = positive(armor);
        double penetration = 10 / (2 + positive(toughness) / 4);
        double protection = Math.min(20, Math.max(.2 * armor, armor - penetration)) / 25;
        // Count at most one extra health bar of recovery in a six-second duel.
        double effective = (hp + Math.min(hp, SECONDS * positive(regen))) / (1 - protection);
        double damage = positive(attack) * positive(attacksPerSecond) * SECONDS;
        // A balanced attacker can exploit its full damage window. Split the
        // square roots so high-level hosts do not overflow in the product.
        double balanced = Math.sqrt(effective) * Math.sqrt(damage);
        double mobility = .8 + .2 * Math.min(2, positive(speed) / .25);
        double disruption = 1 + .35 * Math.min(1, positive(control));
        double result = (effective + damage + 1.25 * balanced) * mobility * disruption;
        return Double.isFinite(result) ? result : Double.MAX_VALUE;
    }

    private static double positive(double value) {
        return Double.isFinite(value) && value > 0 ? value : 0;
    }

    public static int tier(double score) { return tier(score, FLOORS); }

    /** Ordered floors E..SSS or D..SSS. A partially corrupt table is never mixed with defaults. */
    public static int tier(double score, double[] floors) {
        if (floors != FLOORS && !ordered(floors)) floors = FLOORS;
        int offset = FLOORS.length - floors.length;
        for (int i = floors.length - 1; i >= 0; i--) {
            if (score >= floors[i]) return i + offset;
        }
        return 0;
    }

    private static boolean ordered(double[] floors) {
        if (floors == null || (floors.length != 7 && floors.length != 8)) return false;
        if (floors.length == 8 && floors[0] != 0) return false;
        double last = 0;
        for (int i = floors.length - 7; i < floors.length; i++) {
            if (!Double.isFinite(floors[i]) || floors[i] <= last) return false;
            last = floors[i];
        }
        return true;
    }
}
