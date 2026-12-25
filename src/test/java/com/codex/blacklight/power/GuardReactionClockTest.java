package com.codex.blacklight.power;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GuardReactionClockTest {
    @Test void theFirstVisibleTickSurvivesClientSkewAndWorldTimeCorrections() {
        for (int skew : new int[]{-5, -2, -1, 0, 1, 2}) {
            var clock = new GuardReactionClock.Stamp();
            assertEquals(.25F, clock.sample(50, skew, 200, .25F, 7));
            assertEquals(.75F, clock.sample(50, 3, 200, .75F, 12));
            assertEquals(1.25F, clock.sample(50, -1, 201, .25F, 16));
            assertEquals(7, clock.yaw);
            assertEquals(6, clock.sample(50, 10, 206, 0, 30));
            assertEquals(19, clock.sample(50, 1, 219, 0, 35));
        }
    }

    @Test void staleUpdatesCannotRearmTheSameHitOrReplaceTheNewShoulder() {
        var clock = new GuardReactionClock.Stamp();
        assertEquals(16, clock.sample(85, 16, 150, 0, 3));
        assertEquals(0, clock.sample(101, -1, 150, 0, -70));
        assertEquals(18, clock.sample(85, 16, 151, 0, 90));
        assertEquals(1, clock.sample(101, 0, 151, 0, -30));
        assertEquals(-70, clock.yaw);
        assertEquals(18, clock.sample(101, 1, 0, 0, -15));
    }

    @Test void glancingBlowsCanFlashWithoutResettingTheParry() {
        var counter = new GuardReactionClock.Stamp();
        var guard = new GuardReactionClock.Stamp();
        assertEquals(0, counter.sample(108, 0, 91, 0, 0));
        assertEquals(0, guard.sample(108, 0, 91, 0, 0));
        assertEquals(0, guard.sample(110, -1, 93, 0, 18));
        assertEquals(2, counter.sample(108, 1, 93, 0, 18));
        assertFalse(ParryPulse.interrupted(108,110,true,false));
        assertTrue(ParryPulse.interrupted(108,110,true,true));
    }

    @Test void theFirstHitchCannotEraseOrIndefinitelyExtendTheCatch() {
        var clock = new GuardReactionClock.Stamp();
        assertEquals(0, clock.sample(2234,-2,300,0,0));
        assertEquals(2, clock.sample(2234,5,307,0,0));
        assertEquals(2.75F, clock.sample(2234,5,307,.75F,0));
        assertEquals(7, clock.sample(2234,10,312,0,0));
        assertEquals(18, clock.sample(2234,21,323,0,0));
        assertEquals(0, clock.sample(2260,0,325,0,0));
        assertEquals(15, clock.sample(2260,15,340,0,0));
    }

    @Test void aDirectRearHitCommitsToOneWrist() {
        assertTrue(GuardReactionClock.rightCatches(0));
        assertTrue(GuardReactionClock.rightCatches(-.11F));
        assertFalse(GuardReactionClock.rightCatches(-.12F));
    }
}
