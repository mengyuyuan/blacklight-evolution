package com.codex.blacklight.combat;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GoddessExecutionCurveTest {
    @Test void timelineMatchesExactContinuityEndpointsAndStaysStrictlyMonotonic() {
        for (int stage = 0; stage < 3; stage++) {
            assertEquals(0F, GoddessExecutionCurve.executionDelta(stage, 0F), 1e-5F);
            assertEquals(GoddessEncounter.EXTRACTION_TICKS * 1.2F,
                    GoddessExecutionCurve.executionDelta(stage, GoddessEncounter.EXTRACTION_TICKS), 1e-5F);
            float prev = -1F;
            for (float t = 0F; t <= GoddessEncounter.EXTRACTION_TICKS; t += 0.25F) {
                float cur = GoddessExecutionCurve.executionDelta(stage, t);
                assertTrue(Float.isFinite(cur), "stage " + stage + " t=" + t);
                assertTrue(cur > prev, "strictly increasing at stage=" + stage + " t=" + t);
                prev = cur;
            }
        }
    }

    @Test void kineticContrastShowsHeavyStrainSnapRuptureAndMicroHitStop() {
        for (int stage = 0; stage < 3; stage++) {
            float strainMid = (GoddessExecutionCurve.braceTick(stage) + GoddessExecutionCurve.tearTick(stage)) * 0.5F - 2F;
            float strainRate = GoddessExecutionCurve.executionDelta(stage, strainMid + 1F)
                    - GoddessExecutionCurve.executionDelta(stage, strainMid);
            assertTrue(strainRate < 0.90F * 1.2F, "strain slow-in at stage " + stage + " was " + strainRate);

            float snapMid = (GoddessExecutionCurve.tearTick(stage) + GoddessExecutionCurve.separationTick(stage)) * 0.5F;
            float snapRate = GoddessExecutionCurve.executionDelta(stage, snapMid + 0.5F)
                    - GoddessExecutionCurve.executionDelta(stage, snapMid - 0.5F);
            assertTrue(snapRate > 1.45F * 1.2F, "rupture snap at stage " + stage + " was " + snapRate);

            float stopAt = GoddessExecutionCurve.separationTick(stage) + 1.25F;
            float stopRate = (GoddessExecutionCurve.executionDelta(stage, stopAt + 0.25F)
                    - GoddessExecutionCurve.executionDelta(stage, stopAt - 0.25F)) * 2F;
            assertTrue(stopRate < 0.35F * 1.2F, "hitstop freeze at stage " + stage + " was " + stopRate);
        }
    }

    @Test void impulseChannelsPeakOnBeatsEscalateByStageAndSettleCleanlyAtExit() {
        assertTrue(GoddessExecutionCurve.stagePower(0) < GoddessExecutionCurve.stagePower(1));
        assertTrue(GoddessExecutionCurve.stagePower(1) < GoddessExecutionCurve.stagePower(2));

        for (int stage = 0; stage < 3; stage++) {
            float tearT = GoddessExecutionCurve.tearTick(stage);
            float sepT = GoddessExecutionCurve.separationTick(stage);
            assertTrue(GoddessExecutionCurve.tearImpulse(stage, tearT) > 0.9F);
            assertTrue(GoddessExecutionCurve.severanceImpulse(stage, sepT) > 0.9F);
            for (int ti = 0; ti < GoddessExecutionCurve.TUG_COUNT; ti++) {
                float tt = GoddessExecutionCurve.tugTick(stage, ti);
                assertTrue(GoddessExecutionCurve.tugPulse(stage, tt) > 0.70F, "tug " + ti + " stage " + stage);
            }
            for (int g = 0; g < GoddessExecutionCurve.GULP_COUNT; g++) {
                float gt = GoddessExecutionCurve.gulpTick(stage, g);
                assertTrue(GoddessExecutionCurve.gulpWave(stage, gt) > 0.65F, "gulp " + g + " stage " + stage);
            }

            float end = GoddessEncounter.EXTRACTION_TICKS;
            assertEquals(0F, GoddessExecutionCurve.exitFade(end), 1e-5F);
            assertEquals(0F, GoddessExecutionCurve.strain(stage, end), 1e-5F);
            assertEquals(0F, GoddessExecutionCurve.tugPulse(stage, end), 1e-5F);
            assertEquals(0F, GoddessExecutionCurve.tearImpulse(stage, end), 1e-5F);
            assertEquals(0F, GoddessExecutionCurve.severanceImpulse(stage, end), 1e-5F);
            assertEquals(0F, GoddessExecutionCurve.gulpWave(stage, end), 1e-5F);
            assertEquals(0F, GoddessExecutionCurve.followThrough(stage, end), 1e-5F);
            assertEquals(0F, GoddessExecutionCurve.tremor(stage, end, 1.3F), 1e-5F);
        }
    }
}
