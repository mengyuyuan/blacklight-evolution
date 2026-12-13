package com.codex.blacklight.infection;

import org.junit.jupiter.api.Test;
import static com.codex.blacklight.infection.ThreatRating.*;
import static org.junit.jupiter.api.Assertions.*;

class ThreatRatingTest {
    @Test void exactFloorsPromoteAndThePreviousRepresentableValueDoesNot() {
        double[] limits = {0, 100, 500, 2_000, 10_000, 50_000, 250_000, 1_000_000};
        assertArrayEquals(limits, defaults());
        for (int i = 0; i < limits.length; i++) {
            assertEquals(i, tier(limits[i]));
            assertEquals(Math.max(0, i - 1), tier(Math.nextDown(limits[i])));
        }
        assertEquals(7, tier(Double.MAX_VALUE));
        assertEquals(0, tier(Double.NaN));
        assertEquals(0, tier(-100));
    }

    @Test void thresholdsAreServerOwnedAndMalformedTablesFallBackTogether() {
        double[] table = {0, 10, 20, 30, 40, 50, 60, 70};
        double[] shortTable = java.util.Arrays.copyOfRange(table, 1, 8);
        for (int i = 0; i < table.length; i++) {
            assertEquals(i, tier(table[i], table));
            assertEquals(i, tier(table[i], shortTable));
        }
        table[6] = table[5]; shortTable[6] = Double.NaN;
        assertEquals(0, tier(70, table));
        assertEquals(0, tier(70, shortTable));
        assertEquals(1, tier(100, null));
        assertEquals(1, tier(100, new double[]{3}));
        defaults()[1] = 42;
        assertEquals(0, tier(42));
    }

    @Test void damageUsesAttackRateAndRegenerationCannotExceedOneExtraBar() {
        assertEquals(97.5, score(30, 5, 1, 0, 0, 0, .25, 0), 1e-8);
        assertEquals(97.5, score(30, 2.5, 2, 0, 0, 0, .25, 0), 1e-8);
        assertEquals(60, score(30, 0, 2, 0, 0, 1000, .25, 0), 1e-8);
        assertEquals(20 / .8, score(20, 0, 1, 10, 0, 0, .25, 0), 1e-8);
        assertEquals(100, score(20, 0, 1, 1000, 0, 0, .25, 0), 1e-8);
    }

    @Test void eachAxisContributesWithoutIntroducingPlayerState() {
        double base = score(30, 4, 1, 8, 0, 0, .25, 0);
        assertTrue(score(40, 4, 1, 8, 0, 0, .25, 0) > base);
        assertTrue(score(30, 6, 1, 8, 0, 0, .25, 0) > base);
        assertTrue(score(30, 4, 2, 8, 0, 0, .25, 0) > base);
        assertTrue(score(30, 4, 1, 9, 0, 0, .25, 0) > base);
        assertTrue(score(30, 4, 1, 8, 3, 0, .25, 0) > base);
        assertTrue(score(30, 4, 1, 8, 0, .2, .25, 0) > base);
        assertEquals(1.2 * base, score(30, 4, 1, 8, 0, 0, .8, 0), 1e-8);
        assertEquals(1.35 * base, score(30, 4, 1, 8, 0, 0, .25, 2), 1e-8);
        assertEquals(0, score(-1, 4, 1, 8, 0, 0, .25, 0));
        assertEquals(30, score(30, Double.NaN, 1, -2, 0, Double.NEGATIVE_INFINITY, .25, -1));
        assertTrue(Double.isFinite(score(Double.MAX_VALUE, 1e200, 1e200, 10, 0, 1, .25, 1)));
    }
}
