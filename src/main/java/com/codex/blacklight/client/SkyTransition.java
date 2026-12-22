package com.codex.blacklight.client;

/**
 * The server sends Burst then WorldSync. Only a rising edge of Burst starts a shot.
 * A plain WorldSync is a snapshot, including on join, dimension changes and admin resets.
 * No client-side progression clock or world data writes.
 */
public final class SkyTransition {
    public static final int TICKS = 80;
    private float from;
    private int target;
    private int elapsed = TICKS;
    private boolean activation;

    public int target() { return target; }
    public int remaining() { return TICKS - elapsed; }
    public boolean activating() { return activation && elapsed < TICKS; }

    public void snap(int stage) {
        from = target = stage;
        elapsed = TICKS;
        activation = false;
    }

    public void sync(int stage) {
        if (stage != target) snap(stage);
    }

    public boolean burst(int stage, boolean initial) {
        if (stage <= target) {
            sync(stage);
            return false;
        }
        from = level(0);
        target = stage;
        elapsed = 0;
        activation = initial;
        return true;
    }

    public void tick() {
        if (elapsed < TICKS && ++elapsed == TICKS) snap(target);
    }

    public float progress(float partial) {
        if (elapsed >= TICKS) return 0;
        float dt = Float.isFinite(partial) ? Math.max(0, Math.min(1, partial)) : 0;
        return (elapsed + dt) / TICKS;
    }

    public float level(float partial) {
        if (elapsed >= TICKS) return target;
        float t = Math.min(1, progress(partial) * (activation ? 1.5F : 1.18F));
        return from + (target - from) * t * t * (3 - 2 * t);
    }
}
