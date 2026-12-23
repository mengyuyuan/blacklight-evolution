package com.codex.blacklight.movement;

/** Five-second opt-in sample. Stores counters only, never positions or key codes. */
public final class RunDiagnostics {
    public static final int LENGTH = 100;
    private int ticks, requested, lostFlag, blockedInput, stalled, external, bobSuppressed;
    private double sum, maximum;

    public boolean sample(boolean intent, boolean forwardInput, boolean vanillaSprint,
                          boolean grounded, boolean otherView, boolean steady, double speed) {
        if (ticks >= LENGTH) return true;
        ticks++;
        if (otherView) external++;
        if (intent) {
            requested++;
            if (!forwardInput) blockedInput++;
            if (!vanillaSprint) lostFlag++;
            if (steady) bobSuppressed++;
            if (Double.isFinite(speed)) {
                if (grounded && speed < .05) stalled++;
                sum += speed;
                maximum = Math.max(maximum, speed);
            }
        }
        return ticks == LENGTH;
    }

    public int ticks() { return ticks; }
    public int requested() { return requested; }
    public int lostFlag() { return lostFlag; }
    public int blockedInput() { return blockedInput; }
    public int stalled() { return stalled; }
    public int external() { return external; }
    public int bobSuppressed() { return bobSuppressed; }
    public double meanSpeed() { return sum / Math.max(1, requested); }
    public double maxSpeed() { return maximum; }
}
