package com.codex.blacklight.combat;

import java.util.Arrays;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EvolvedSurgeTest {
    @Test void burstOpensBothArmsPreservesStrideAndReturnsToTheCurrentPose() {
        for (String clip : new String[]{"idle", "run", "left"}) {
            var source = EvolvedMotions.sample(clip, 5, true);
            var before = source.clone();
            var load = EvolvedVariantPose.surge(source, EvolvedVariantPose.SURGE_CONTACT - 3);
            var pulse = EvolvedVariantPose.surge(source, EvolvedVariantPose.SURGE_CONTACT);
            for (String side : new String[]{"R", "L"}) {
                int arm = EvolvedMotions.index("Shoulder_" + side) * 7;
                int knee = EvolvedMotions.index("Knee_" + side) * 7;
                assertFalse(Arrays.equals(load, arm, arm + 4, pulse, arm, arm + 4));
                assertTrue(Arrays.equals(source, knee, knee + 7, pulse, knee, knee + 7));
            }
            for (float v : pulse) assertTrue(Float.isFinite(v));
            assertArrayEquals(before, source);
            assertSame(source, EvolvedVariantPose.surge(source, 0));
            assertSame(source, EvolvedVariantPose.surge(source, EvolvedVariantPose.SURGE_END));
        }
    }
}
