package com.codex.blacklight.combat;

/** Two immediate inputs for a quick switch, then one expensive validation per two ticks.
 * Excess input replaces the previous intent. The client only settles the latest request ID. */
final class LockRequestBuffer<T> {
    private static final int COST = 2, CAPACITY = COST * 2;
    private int credits = CAPACITY;
    private long updated = Long.MIN_VALUE;
    private T latest;

    T submit(long now, T intent) {
        latest = intent;
        return poll(now);
    }

    T poll(long now) {
        if (latest == null) return null;
        if (updated == Long.MIN_VALUE || now < updated || now - updated >= CAPACITY) {
            credits = CAPACITY;
        } else {
            credits = Math.min(CAPACITY, credits + (int) (now - updated));
        }
        updated = now;
        if (credits < COST) return null;
        credits -= COST;
        T result = latest;
        latest = null;
        return result;
    }

    void cancel() {
        // Clearing a lock cannot be used to reset the validation budget.
        latest = null;
    }
}
