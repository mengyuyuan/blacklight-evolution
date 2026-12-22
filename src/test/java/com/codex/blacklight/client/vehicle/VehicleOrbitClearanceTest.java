package com.codex.blacklight.client.vehicle;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VehicleOrbitClearanceTest {
    private static final Vec3 ORIGIN = new Vec3(12, 71, -84);
    private static Vec3 world(Vec3 local, float heading) {
        return ORIGIN.add(local.yRot((float) Math.toRadians(heading)));
    }

    @Test void cameraNeverCrossesAHullEvenWhenBothEndpointsAreOutside() {
        for (float angle : new float[]{0, 30, 90, 159, -175}) {
            for (int side : new int[]{-1, 1}) {
                var from = world(new Vec3(side * 3, 1.62, .1), angle);
                for (double x : new double[]{0, -side * 4}) {
                    var to = world(new Vec3(x, 1.62, .1), angle);
                    var safe = VehicleOrbitClearance.hull(from, to, ORIGIN, angle, 3, 7, 2.7, .12);
                    // Vec3.yRot uses the game's lookup table in both directions.
                    assertEquals(1.33, safe.distanceTo(from), .0005);
                }
            }
        }
    }

    @Test void aboveTheRoofAndLookingAwayLeaveTheOrbitUnchanged() {
        for (double y : new double[]{1.62, 4}) {
            var from = world(new Vec3(-3, y, 0), 0);
            var to = world(new Vec3(y > 3 ? 4 : -7, y, 0), 0);
            assertSame(to, VehicleOrbitClearance.hull(from, to, ORIGIN, 0, 3, 7, 2.7, .12));
        }
    }

    @Test void noReverseTravelOrStickingAtTheDoor() {
        var near = world(new Vec3(-1.51, 1.62, 0), 0);
        var inside = world(new Vec3(-1.4, 1.62, 0), 0);
        var away = world(new Vec3(-5, 1.62, 0), 0);
        assertEquals(near, VehicleOrbitClearance.hull(near, inside, ORIGIN, 0, 3, 7, 2.7, .12));
        assertSame(away, VehicleOrbitClearance.hull(inside, away, ORIGIN, 0, 3, 7, 2.7, .12));
    }
}
