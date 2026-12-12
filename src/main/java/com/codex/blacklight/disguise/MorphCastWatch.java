package com.codex.blacklight.disguise;

/**
 * A started goal or animation is a wind-up. Only a world effect confirms the cast.
 * Retire the watch before invoking a replacement, including reentrant effects.
 */
final class MorphCastWatch {
    enum Decision { WAIT, CONFIRMED, CANCELLED, FALLBACK }
    private final int deadline;
    private int elapsed;
    private boolean retired;

    MorphCastWatch(int budget) {
        deadline = Math.max(12, Math.min(85, budget));
    }

    Decision check(boolean authorized, boolean effect, boolean running, boolean started, boolean advance) {
        if (retired) return Decision.CANCELLED;
        if (advance) elapsed++;
        Decision result;
        if (!authorized) result = Decision.CANCELLED;
        else if (effect) result = Decision.CONFIRMED;
        else if (!started || elapsed >= deadline || (!running && elapsed >= 16)) result = Decision.FALLBACK;
        else result = Decision.WAIT;
        if (result != Decision.WAIT) retired = true;
        return result;
    }
}
