package com.codex.blacklight.city;

/** A short-lived eyewitness account. There is no persistent bounty or global wanted level. */
final class ContactReport {
    private int score;
    private long seen = -1, next;

    int remaining(long now) {
        if (seen < 0 || now < seen) return 0;
        long elapsed = Math.max(0, now-seen-160);
        return (int)Math.max(0, score - elapsed/14);
    }

    int tier(long now) {
        int value = remaining(now);
        return value >= 80 ? 3 : value >= 50 ? 2 : value >= 25 ? 1 : 0;
    }

    boolean observe(long now, boolean casualty, boolean officer) {
        // One report for a burst or a multi-target hit. Do not reset decay on every pellet.
        if (seen >= 0 && now >= seen && now-seen < 8) return false;
        score = Math.min(100, remaining(now) + (casualty ? 22 : 10) + (officer ? 6 : 0));
        seen = now;
        return true;
    }

    boolean ready(long now) { return now >= next && tier(now) > 0; }

    void answered(long now) {
        score = Math.max(0, remaining(now) - 28);
        seen = now;
        next = now + 1200;
    }

    static boolean heavy(int tier, int slot, int count) {
        return slot == 0 || tier >= 2 && count >= 3 && slot == 1;
    }
}
