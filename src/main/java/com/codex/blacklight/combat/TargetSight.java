package com.codex.blacklight.combat;

/** Tracks only how long the chosen identity can survive a broken line of sight.
 * It never makes a hidden contact valid for aiming or damage. */
public final class TargetSight {
    private static final int ORDINARY_TICKS = 8;
    private static final int AIRCRAFT_TICKS = 10;
    private long hiddenSince = Long.MIN_VALUE;

    public boolean retain(boolean visible, boolean aircraft, long gameTime) {
        if (visible) {
            reset();
            return true;
        }
        if (hiddenSince == Long.MIN_VALUE || gameTime < hiddenSince) hiddenSince = gameTime;
        return gameTime - hiddenSince < (aircraft ? AIRCRAFT_TICKS : ORDINARY_TICKS);
    }

    public boolean obscured() { return hiddenSince != Long.MIN_VALUE; }
    public void reset() { hiddenSince = Long.MIN_VALUE; }
}
