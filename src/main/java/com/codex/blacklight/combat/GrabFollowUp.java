package com.codex.blacklight.combat;

/** One intentional E, optionally followed by one fresh use press. Owned by the outgoing scene. */
final class GrabFollowUp<T> {
    static final int WINDOW = 18;
    static final int DIRECT_WINDOW = 42;
    private T target;
    private long expires;
    private boolean confirmed;

    record Press<T>(T target, boolean confirm) {}

    static boolean inWindow(int elapsed, int mobile, int finished) {
        int buffer = mobile < Integer.MAX_VALUE ? DIRECT_WINDOW : WINDOW;
        return elapsed >= 0 && elapsed >= Math.min(mobile, finished) - buffer;
    }

    void offer(T next, long now) {
        if (next != target || !pending(now)) confirmed = false;
        target = next;
        // Floor contact can hold the source clock for up to ten additional ticks.
        expires = now + DIRECT_WINDOW + 10;
    }

    boolean pending(long now) {
        return target != null && now <= expires;
    }

    boolean confirm(long now) {
        if(!pending(now) || confirmed)return false;
        confirmed = true;
        return true;
    }

    Press<T> take(long now) {
        var press = pending(now) ? new Press<>(target, confirmed) : null;
        target = null;
        confirmed = false;
        return press;
    }
}
