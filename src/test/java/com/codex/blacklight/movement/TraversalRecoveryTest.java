package com.codex.blacklight.movement;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class TraversalRecoveryTest {
    private static LandingImpact.Strength land(MovementState movement, double ground) {
        var sample = movement.observeLanding(true, 0, ground);
        var impact = LandingImpact.profile(sample.fallDistance(), sample.downwardSpeed());
        movement.beginLandingRecovery(impact.strength());
        assertEquals(LandingImpact.Observation.NONE, movement.observeLanding(true, 0, ground));
        return impact.strength();
    }

    @Test void longBrakingSegmentCancelsAnEarlierPeak() {
        var state = new MovementState();
        state.observeLanding(false, 0, 100);
        for (int i = 1; i <= 20; i++)
            state.observeLanding(false, -.2 - .06 * i, 100 - .17 * i - .03 * i * i);
        for (int i = 1; i <= 39; i++) state.observeLanding(false, -.2, 84 - .2 * i);
        assertEquals(LandingImpact.Strength.NONE, land(state, 76));
        assertEquals(0, state.landingRecoveryTicks());
    }

    @Test void oneAirborneCollisionSampleStillPreservesTheRealImpact() {
        var state = new MovementState();
        state.observeLanding(false, 0, 100);
        state.observeLanding(false, -1.4, 77.4);
        state.observeLanding(false, 0, 76);
        assertEquals(LandingImpact.Strength.DEVASTATING, land(state, 76));
        assertEquals(6, state.landingRecoveryTicks());
    }

    @Test void onlyFreeFallAfterGlideReleaseContributesHeight() {
        for (int distance : new int[]{1, 12, 24}) {
            var state = new MovementState();
            state.observeLanding(false, 0, 120);
            state.observeLanding(false, -1.4, 100);
            state.observeGlide(100, -.085);
            assertEquals(.085, state.peakFallSpeed(), 1e-6);
            state.observeLanding(false, -.16, 90);
            state.observeGlide(90, -.085);
            if (distance > 1) state.observeLanding(false, -1.3, 91 - distance);
            assertEquals(distance == 1 ? LandingImpact.Strength.NONE : distance == 12
                    ? LandingImpact.Strength.HEAVY : LandingImpact.Strength.DEVASTATING, land(state, 90 - distance));
        }
    }

    private static final WallTraversal.Input RUN = new WallTraversal.Input(1,0,true,false,false);
    private static final WallTraversal.Input STOP = new WallTraversal.Input(0,0,false,false,false);
    private static final WallTraversal.Surface PLATFORM = new WallTraversal.Surface(true,true,false,0,-1,-1,true,false,2);
    private static final WallTraversal.Surface GAP = new WallTraversal.Surface(false,false,false,0,0,0);

    @Test void releaseBeforeOrAtTheLipGivesGravityBack() {
        for (int release : new int[]{2, 4, 6, 7}) {
            var wall = new WallTraversal();
            double y = 0;
            for (int tick = 1; tick < release; tick++) {
                var frame = wall.tick(RUN, tick == 1 ? PLATFORM : GAP, y, .5, .6, 1);
                assertEquals(WallTraversal.Mode.PARKOUR, frame.mode());
                y += frame.y();
            }
            assertFalse(wall.tick(STOP, GAP, y, .5, .6, 1).handled());
            assertFalse(wall.attached());
            assertFalse(wall.finishedOnTop());
        }
    }

    @Test void releaseOverSupportedRoofSettlesBeforeClaimingTheLanding() {
        var wall = new WallTraversal();
        wall.tick(RUN, PLATFORM, 0, .5, .6, 1);
        var roof = new WallTraversal.Surface(false,false,false,0,0,0,false,true,2);
        assertTrue(wall.tick(STOP, roof, 2.05, .5, .6, 1).y() < 0);
        assertFalse(wall.finishedOnTop());
        var landed = new WallTraversal.Surface(false,false,false,0,0,0,true,true,2);
        assertFalse(wall.tick(STOP, landed, 2, .5, .6, 1).handled());
        assertTrue(wall.finishedOnTop());
    }

    @Test void climbingOverTheRoofReleasesIfForwardIsLostInMidair() {
        var wall = new WallTraversal();
        wall.tick(RUN, new WallTraversal.Surface(true,true,false,0,-1,-1), 0, .5, .6, 1);
        var lip = new WallTraversal.Surface(false,true,false,0,-1,-1,false,false,2);
        assertEquals(WallTraversal.Mode.TOP, wall.tick(RUN, lip, 1.7, .5, .6, 1).mode());
        assertFalse(wall.tick(STOP, GAP, 2, .5, .6, 1).handled());
        assertFalse(wall.finishedOnTop());
    }
}
