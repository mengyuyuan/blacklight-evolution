package com.codex.blacklight.movement;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SprintViewTest {
    @Test void keyAndDoubleTapUseTheSameHeldIntentEvenIfTheSprintFlagChanges() {
        boolean key = SprintIntent.resolve(true, true, true, false, false);
        boolean tap = SprintIntent.resolve(false, true, false, false, true);
        assertTrue(SprintView.groundedRun(true, key, 0, false));
        assertTrue(SprintView.groundedRun(true, tap, 0, false));
        boolean held = SprintIntent.resolve(false, true, true, tap, false);
        assertTrue(SprintView.groundedRun(true, held, 0, false));
        assertFalse(SprintView.groundedRun(false, held, 0, false));
    }

    @Test void shortStepsKeepTheCameraButWalkingJumpingAndWallRunsDoNot() {
        assertTrue(SprintView.groundedRun(true, true, 2, false));
        assertFalse(SprintView.groundedRun(true, true, 3, false));
        assertFalse(SprintView.groundedRun(true, false, 0, false));
        assertFalse(SprintView.groundedRun(true, true, 0, true));
    }

    @Test void fovCueIsBoundedAndCanBeDisabled() {
        assertEquals(0, SprintView.extraDegrees(1, 0));
        assertEquals(0, SprintView.extraDegrees(0, .16));
        assertEquals(3.84, SprintView.extraDegrees(1, .16), .001);
        assertEquals(6, SprintView.extraDegrees(1, .5));
        assertEquals(0, SprintView.extraDegrees(Float.NaN, .5));
    }
}
