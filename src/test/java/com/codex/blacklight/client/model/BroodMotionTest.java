package com.codex.blacklight.client.model;

import com.codex.blacklight.entity.BioHorrorRules;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BroodMotionTest {
    @Test void wildAndPlayerCastsMatchTheActualReleaseTick() {
        for (int action : new int[]{BioHorrorRules.ACTION_PRIMARY, BioHorrorRules.ACTION_SPECIAL}) {
            float release = action == BioHorrorRules.ACTION_PRIMARY ? 13 : 14;
            assertEquals(0, BroodMotion.castTime(action, release, false));
            assertEquals(0, BroodMotion.castTime(action, 0, true));
            assertEquals(-3, BroodMotion.castTime(action, release - 3, false));
            assertEquals(1, BroodMotion.pulse(-3, -12, -3, .25f));
            assertEquals(0, BroodMotion.pulse(12, .5f, 3.6f, 10.5f));
        }
    }

    @Test void onlyNativeSwingsCloseTheMandibles() {
        assertEquals(.32f, BroodMotion.bite(.32f, true, false, 0, false));
        assertEquals(0, BroodMotion.bite(.32f, false, false, 0, false));
        assertEquals(0, BroodMotion.bite(.32f, true, true, 2, false));
        assertEquals(0, BroodMotion.bite(.32f, true, false, 2, true));
        assertEquals(.32f, BroodMotion.bite(.32f, true, true, 16, false));
        assertEquals(0, BroodMotion.pulse(1, .31f, .62f, 1));
    }

    @Test void latePlayerPacketStillShowsTheReleaseOnceAndConvergesWithoutReplayingOldCasts() {
        var motion = new BroodMotion.Motion();
        int pod = BioHorrorRules.ACTION_PRIMARY, burst = BioHorrorRules.ACTION_SPECIAL;
        assertEquals(3.75f, motion.castAge(pod, 10, 3.75f, false));
        assertEquals(.55f, motion.castAge(pod, 41, 3.75f, true), .001f);
        assertEquals(.55f, motion.castAge(pod, 41, 3.75f, true), .001f);
        float last = .55f;
        for (int i = 1; i <= 27; i++) {
            float age = 3.75f + .25f*i;
            float visual = motion.castAge(pod, 41, age, true);
            assertTrue(visual > last && visual <= age);
            last = visual;
        }
        assertEquals(10.5f, last);
        assertEquals(.55f, motion.castAge(pod, 72, 2, true), .001f);
        assertEquals(.55f, motion.castAge(burst, 73, 5, true), .001f);
        assertEquals(9, motion.castAge(pod, 87, 9, true));
        assertEquals(0, motion.castAge(pod, 102, 0, true));
    }
}
