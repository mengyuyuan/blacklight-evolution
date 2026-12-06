package com.codex.blacklight.disguise;

import com.codex.blacklight.client.renderer.MorphTendrilVfx;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class MorphTendrilVfxTest {
    @Test
    void coatCurveCoversOutwardReshapesCleanlyAndHandoffsWithoutPop() {
        float[] start = MorphTendrilVfx.bodyCoatParams(0.0F, false);
        assertEquals(0.0F, start[0], 1e-4F);
        assertEquals(0.0F, start[1], 1e-4F);

        float[] end = MorphTendrilVfx.bodyCoatParams(1.0F, true);
        assertEquals(0.0F, end[0], 1e-4F);
        assertEquals(0.0F, end[1], 1e-4F);

        // Outgoing Phase 1: coverage rises monotonically to 1.0, reshape stays capped <= 0.55
        float prevCov = -1.0F;
        float prevReshape = -1.0F;
        for (float p = 0.05F; p <= 0.49F; p += 0.04F) {
            float[] coat = MorphTendrilVfx.bodyCoatParams(p, false);
            assertTrue(coat[0] >= prevCov, "Outgoing coverage must not drop at p=" + p);
            assertTrue(coat[1] >= prevReshape, "Outgoing reshape must not drop at p=" + p);
            assertTrue(coat[1] <= 0.55F, "Outgoing reshape must stay <= 0.55 at p=" + p);
            prevCov = coat[0];
            prevReshape = coat[1];
        }
        assertEquals(1.0F, MorphTendrilVfx.bodyCoatParams(0.49F, false)[0], 1e-3F);

        // Incoming Phase 2: coverage and reshape recede monotonically to 0.0
        float inPrevCov = 2.0F;
        float inPrevReshape = 2.0F;
        for (float p = 0.51F; p <= 0.99F; p += 0.04F) {
            float[] coat = MorphTendrilVfx.bodyCoatParams(p, true);
            assertTrue(coat[0] <= inPrevCov, "Incoming coverage must not rise at p=" + p);
            assertTrue(coat[1] <= inPrevReshape, "Incoming reshape must not rise at p=" + p);
            inPrevCov = coat[0];
            inPrevReshape = coat[1];
        }
        assertEquals(0.0F, MorphTendrilVfx.bodyCoatParams(0.99F, true)[0], 1e-3F);

        // Continuity across CONTACT swap (0.495 vs 0.505)
        float[] beforeSwap = MorphTendrilVfx.bodyCoatParams(0.495F, false);
        float[] afterSwap = MorphTendrilVfx.bodyCoatParams(0.505F, true);
        assertTrue(beforeSwap[0] >= 0.99F);
        assertTrue(afterSwap[0] >= 0.99F);
        assertTrue(Math.abs(beforeSwap[1] - afterSwap[1]) < 0.05F, "Reshape discontinuity across contact");
    }
}
