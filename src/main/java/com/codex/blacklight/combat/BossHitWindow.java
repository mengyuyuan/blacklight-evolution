package com.codex.blacklight.combat;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Local to one attack. Claim at confirmed contact, before calling a mod's
 * hurt method. Rejection must not authorize another attempt next frame. */
final class BossHitWindow {
    private Map<UUID, Integer> attempts;

    boolean claim(UUID victim) {
        return claim(victim, -1);
    }

    boolean claim(UUID victim, int pulse) {
        if (attempts == null) attempts = new HashMap<>();
        Integer previous = attempts.get(victim);
        if (previous != null && pulse <= previous) return false;
        attempts.put(victim, pulse);
        return true;
    }

    void nextSwing() {
        if (attempts != null) attempts.clear();
    }
}
