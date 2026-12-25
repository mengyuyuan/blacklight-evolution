package com.codex.blacklight.power;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class DeathProtectionTest {
    @Test void aCancelledDeathRequiresRealHealthEvenWithFractionalDamage() {
        assertTrue(DeathProtection.positiveHealth(0.025F));
        assertTrue(DeathProtection.positiveHealth(25F));
        for (float invalid : new float[]{0F, -0F, -0.025F, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY}) {
            assertFalse(DeathProtection.positiveHealth(invalid));
        }
    }
}
