package com.codex.blacklight.client;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LandingFractureTest {
    @Test void raysStopAtGapsAndNeverResumeOnTheFarSide() {
        var result = LandingFracture.trace(0, 0, 7, 14, .05, true, 7,
                (x, z) -> x < 1 || x > 2);
        assertTrue(result.size() > 50);
        for (var s : result) {
            assertTrue(s.x() < 1 && s.x() + s.dx() < 1);
            assertTrue(s.end() - s.start() <= .42001);
            assertTrue(s.tip() >= 0 && s.tip() < s.width());
        }
        assertTrue(LandingFracture.trace(0, 0, 7, 14, .05, true, 8, (x, z) -> false).isEmpty());
    }

    @Test void growthIsContinuousAndTheEmberCoolsBeforeTheScarDisappears() {
        var segments = LandingFracture.trace(0, 0, 6, 1, .05, false, 4, (x, z) -> true);
        double total = segments.get(segments.size() - 1).end();
        for (int i = 0; i < 150; i++) {
            double front = i * .05;
            double sum = segments.stream().mapToDouble(s -> s.visible(front) * (s.end()-s.start())).sum();
            assertEquals(Math.min(front, total), sum, 1e-7);
        }
        assertEquals(0, LandingFracture.heat(-.1));
        assertEquals(1, LandingFracture.heat(0));
        assertEquals(0, LandingFracture.heat(5));
        assertEquals(1, LandingFracture.fade(5, 35));
        assertEquals(.5, LandingFracture.fade(73.5, 100), 1e-7);
        assertEquals(0, LandingFracture.fade(36, 35));
    }

    @Test void replayAndDetailChangesPreserveTheMainPaths() {
        var full = LandingFracture.trace(28_000_000, 1, 7, 14, .04, true, 65, (x,z) -> true);
        var reduced = LandingFracture.trace(28_000_000, 1, 7, 14, .04, false, 65, (x,z) -> true);
        assertTrue(full.containsAll(reduced));
        assertTrue(full.size() > reduced.size());
        assertEquals(14, full.stream().filter(LandingFracture.Segment::ember).count());
    }
}
