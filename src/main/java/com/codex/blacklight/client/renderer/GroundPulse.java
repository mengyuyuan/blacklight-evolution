package com.codex.blacklight.client.renderer;

/** One travelling wave in blocks per game tick, sampled at fractional render time. */
final class GroundPulse {
    private GroundPulse() {}

    static double speed(double strength) {
        return .8 + .35 * Math.max(0, Math.min(1, strength));
    }

    static double reveal(double front, double from, double to) {
        return Math.max(0, Math.min(1, (front - from) / Math.max(1e-6, to - from)));
    }

    // Leave a low contact patch under the fist. The displaced ring carries the mass.
    static double liftScale(double distance, double radius) {
        double t = Math.min(1, distance / Math.min(1.55, radius * .60));
        return .10 + .85 * t * t * (3 - 2 * t);
    }

    static double heat(double elapsed) {
        if (elapsed < 0 || elapsed >= 5) return 0;
        double cool = 1 - elapsed / 5;
        return cool * cool;
    }

    // Thin the outer region before looking up blocks or clipping against terrain.
    // Deterministic local coordinates keep the pattern stable across render passes.
    static boolean sample(int x, int z, double distance, double radius, int budget) {
        if (distance <= 1.5 || Math.PI * radius * radius <= budget) return true;
        int h = x * 0x1f1f1f1f ^ z * 0x5b56c4e9;
        h = (h ^ (h >>> 16)) * 0x7feb352d;
        h ^= h >>> 15;
        return (h & 65535) / 65536.0 < (budget - 8) / (Math.PI * radius * radius - 7);
    }
}
