package com.codex.blacklight.movement;

/** Forgiving optional sprint-key shortcut; the dedicated dodge key triggers on press. */
public final class SprintTap {
    private static final int MAX_TAP = 10;
    private int heldTicks;

    public boolean update(boolean down, boolean eligible) {
        if (down) {
            // Losing the ground during a vault invalidates the whole press.
            // Landing while still holding sprint is not another key press.
            heldTicks = eligible ? Math.min(MAX_TAP + 1, heldTicks + 1) : MAX_TAP + 1;
            return false;
        }
        boolean tap = eligible && heldTicks > 0 && heldTicks <= MAX_TAP;
        heldTicks = 0;
        return tap;
    }

    public void reset(){heldTicks=0;}
}
