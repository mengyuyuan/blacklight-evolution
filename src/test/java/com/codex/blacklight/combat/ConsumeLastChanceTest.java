package com.codex.blacklight.combat;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ConsumeLastChanceTest {
    @Test
    void smartHybridBalancesConsumeGuardAndInstantSlaughter() {
        // Boss, Tab-locked, and Quill-marked targets always stagger at 1 HP on first lethal hit (even Devastator).
        assertTrue(ConsumeLastChance.shouldGuardForConsume(true, false, false, false, false, true));
        assertTrue(ConsumeLastChance.shouldGuardForConsume(false, false, true, false, false, true));
        assertTrue(ConsumeLastChance.shouldGuardForConsume(false, false, false, true, false, true));

        // New species staggers at 1 HP for normal hits so players never miss a new gene.
        assertTrue(ConsumeLastChance.shouldGuardForConsume(false, true, false, false, false, false));

        // Already-captured species with healthy player (>= 70% HP) slaughters cleanly in one hit.
        assertFalse(ConsumeLastChance.shouldGuardForConsume(false, false, false, false, false, false));

        // Injured player (< 70% HP) keeps 1-HP stagger even on captured species for a quick heal meal.
        assertTrue(ConsumeLastChance.shouldGuardForConsume(false, false, false, false, true, false));

        // Devastator ultimates slice straight through non-boss, non-locked, non-quill targets.
        assertFalse(ConsumeLastChance.shouldGuardForConsume(false, true, false, false, true, true));
    }
}
