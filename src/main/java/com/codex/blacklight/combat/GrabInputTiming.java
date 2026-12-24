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

    /** The lift settles at frame 30/78. Wait through the blade thrust or
     * whip extension, and never cut a reel-in short while the body is away. */
    static boolean gripClosed(com.codex.blacklight.power.PowerForm form, int ticks, double gapSquared) {
        int contact = switch (form) {
            case BLADE -> 13;
            case WHIPFIST -> 20;
            default -> 10;
        };
        return ticks >= contact && gapSquared <= .30 * .30;
    }

    /** Both release and the player tick may observe the same threshold crossing. */
    boolean signalFull(long started, long now) {
        if (started < 0 || started == signalledStart || now - started < ConsumeSystem.THROW_CHARGE_TICKS) return false;
        signalledStart = started;
        return true;
    }
}
