package com.codex.blacklight.combat;

/** Per capture, so an empty right-click cannot block a new grab or its confirmation. */
final class GrabInputTiming {
    private long confirmedAt = -1;
    private long signalledStart = -1;

    boolean confirm(int stage, long now) {
        if (!ConsumeVisual.acquiring(stage) && !ConsumeVisual.holding(stage)) return false;
        if (confirmedAt >= 0 && now >= confirmedAt && now - confirmedAt < 4) return false;
        confirmedAt = now;
        return true;
    }

    /** Both release and the player tick may observe the same threshold crossing. */
    boolean signalFull(long started, long now) {
        if (started < 0 || started == signalledStart || now - started < ConsumeSystem.THROW_CHARGE_TICKS) return false;
        signalledStart = started;
        return true;
    }
}
