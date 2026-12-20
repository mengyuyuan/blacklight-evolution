package com.codex.blacklight.client;

/** Resolve a tap only after excluding a wheel hold. Never turn a cancelled implant into a disguise. */
final class DisguisePress {
    enum Tap { NONE, DISGUISE, IMPLANT }
    private Tap tap = Tap.NONE;
    private int ticks;

    void begin(boolean implant) {
        ticks = 0;
        tap = implant ? Tap.IMPLANT : Tap.DISGUISE;
    }

    void cancel() { tap = Tap.NONE; }
    boolean pending() { return tap != Tap.NONE; }

    boolean tick(boolean valid) {
        if (!valid) cancel();
        if (!pending() || ++ticks < 7) return false;
        cancel();
        return true;
    }

    Tap release(boolean valid, boolean sneaking) {
        Tap result = tap;
        cancel();
        if (!valid || (result == Tap.IMPLANT && !sneaking)) return Tap.NONE;
        return result;
    }
}
