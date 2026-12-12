package com.codex.blacklight.client.renderer;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static com.codex.blacklight.client.renderer.WeaponEffectMotion.*;
import static org.junit.jupiter.api.Assertions.*;

class WeaponEffectMotionTest {
    @Test
    void energyFollowsSpeedAtDifferentFrameRates() {
        double speed = .16;
        double baseline = sweep(speed * speed, 1);
        assertTrue(baseline > .5);
        for (double fps : new double[]{24, 30, 60, 120, 144, 240}) {
            double ticks = 20 / fps;
            assertEquals(baseline, sweep(Math.pow(speed * ticks, 2), ticks), 1e-10);
        }
        assertEquals(0, sweep(0, .12));
        assertEquals(0, sweep(.16, 0));
        assertEquals(1, sweep(10, .5));
    }

    @Test
    void taperedRibbonFadesContinuously() {
        for (double life : new double[]{1.3, 2.5, 3.6, 4.2}) {
            assertEquals(1, fade(-.01, life));
            assertEquals(.5, fade(life * .5, life), 1e-9);
            assertEquals(0, fade(life + .01, life));
            assertTrue(fade(life - .001, life) < .00001);
        }
    }

    @Test
    void sparseArcRetainsClippedEndpointsAndDoesNotOvershootAtReversals() {
        for (double[] q : new double[][]{{2, 3, 1, 0}, {6, 2, 2, -3}, {.4, .5, .52, 3}, {4, 0, .5, .1}}) {
            assertEquals(q[1], arc(q[0], q[1], q[2], q[3], 0), 1e-9);
            assertEquals(q[2], arc(q[0], q[1], q[2], q[3], 1), 1e-9);
            for (int i = 1; i < 20; i++) {
                double x = arc(q[0], q[1], q[2], q[3], i / 20.);
                assertTrue(x >= Math.min(q[1], q[2]) && x <= Math.max(q[1], q[2]));
            }
        }
    }

    @Test
    void chargingPulseHasBoundedFrequencyEvenInAnOldWorld() {
        long start = 95_000_000;
        for (int fuse : new int[]{10, 35, 70, 140}) {
            double previous = 0;
            for (int i = 0; i <= fuse * 8; i++) {
                double now = start + i / 8.;
                double value = heartbeat(now - start, fuse, fuse == 10);
                assertTrue(value >= 0 && value <= 1);
                assertTrue(Math.abs(value - previous) <= .071);
                previous = value;
            }
        }
    }

    @Test
    void meshAndVeinsReachAnchorsTogetherWithoutSnappingAtFullExtension() {
        for (boolean heavy : new boolean[]{true, false}) {
            int life = heavy ? 56 : 16;
            double full = heavy ? 6 : 2.2;
            Vec3 target = new Vec3(4, 1.2, -2);
            assertNull(strand(target, 1, 0, life, heavy));
            assertNull(strand(Vec3.ZERO, 1, full, life, heavy));
            assertEquals(0, reach(0, heavy));
            assertEquals(1, reach(full, heavy));
            assertTrue(reach(full - .01, heavy) > .9999);
            assertTrue(tension(full, life, heavy) > tension(life, life, heavy));
            for (double t : new double[]{.5, 1, full, life * .75, life}) {
                var pose = strand(target, 1, t, life, heavy);
                assertNotNull(pose);
                assertEquals(0, pose.at(0).lengthSqr(), 1e-12);
                assertEquals(0, pose.at(1).distanceToSqr(target.scale(reach(t, heavy))), 1e-12);
                assertEquals(0, pose.side().dot(pose.up()), 1e-12);
                assertTrue(Double.isFinite(pose.at(.44).length()));
            }
        }
    }
}
