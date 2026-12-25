package com.codex.blacklight.power;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DuelGuardTest {
    @Test void anExactBreakUsesDurabilityPrecisionButNeverSwallowsTheNextPoint() {
        double tinyExcess = (double)(6F * .3F) * 5F;
        assertTrue(tinyExcess>9);
        assertEquals(0, DuelGuard.overflow(tinyExcess,9,1));
        assertEquals(0, DuelGuard.shieldLeft(tinyExcess,9,1));
        assertEquals(0, DuelGuard.shieldLeft(9-1.e-8,9,1));
        assertTrue(DuelGuard.shieldLeft(Math.nextDown(9F),9,1)>0);
        assertTrue(DuelGuard.overflow(Math.nextUp(9F),9,1)>0);
        assertEquals(4.50000036, DuelGuard.overflow(tinyExcess,4.5,1),1e-6);
        assertEquals(0, DuelGuard.overflow(12.0000001,18,1.5));
        assertEquals(2, DuelGuard.overflow(14,18,1.5));
    }
    @Test void committedHeavyStrikesBreakEarlier() {
        assertEquals(1, DuelGuard.pressure(true, false, 4, 1.65));
        assertEquals(1, DuelGuard.pressure(false, false, 55, 1.65));
        assertEquals(1, DuelGuard.pressure(true, true, 40, 1));
        assertEquals(1.65, DuelGuard.pressure(true, true, 40, 1.65), 1e-6);
        assertTrue(DuelGuard.pressure(false, true, 30, 1.65) < 1.65);
    }
    @Test void guardStrainDoesNotMultiplyOverflow() {
        assertEquals(0, DuelGuard.overflow(30, 60, 2));
        assertEquals(5, DuelGuard.overflow(35, 60, 2));
        assertEquals(35, DuelGuard.overflow(35, 0, 2));
        assertEquals(5, DuelGuard.overflow(35, 30, 1));
    }
    @Test void capUsesPreScaleHealthAndNeverBuffsWeakHits() {
        assertEquals(4.4F, DuelGuard.cap(800, 20, .22), .0001F);
        assertEquals(1, DuelGuard.cap(1, 20, .22));
        assertEquals(800, DuelGuard.cap(800, 20, 0));
        assertEquals(0, DuelGuard.cap(Double.NaN, 20, .22));
    }
}
