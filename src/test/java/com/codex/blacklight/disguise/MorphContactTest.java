package com.codex.blacklight.disguise;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MorphContactTest {
    private static final Vec3 LOOK = new Vec3(0, 0, 1);
    private static final Vec3 EYE = new Vec3(0, 1.65, 0);

    @Test void directAimBeatsNearbyOffAxisContact() {
        var direct = new AABB(-.3, 0, 3.8, .3, 1.9, 4.4);
        var beside = new AABB(.8, 0, 1.4, 1.4, 2, 2);
        assertEquals(3.8, MorphContact.score(EYE, LOOK, 0, direct, 4, true), 1e-6);
        assertTrue(MorphContact.score(EYE, LOOK, 0, beside, 4, true) > 4);
    }

    @Test void tallFormCanReachShortPreyUnderItsViewRay() {
        var tall = new Vec3(0, 3.6, 0);
        var small = new AABB(-.3, 0, 1.4, .3, .5, 2.0);
        assertTrue(Double.isFinite(MorphContact.score(tall, LOOK, 0, small, 4, true)));
        assertTrue(Double.isInfinite(MorphContact.score(tall, LOOK, 0, small, 4, false)));
        assertTrue(Double.isInfinite(MorphContact.score(tall, LOOK, 0, small.move(0, 0, -3.4), 4, true)));
        assertTrue(Double.isInfinite(MorphContact.score(tall, LOOK, 0, small.move(0, -1, 0), 6, true)));
    }

    @Test void testsSurfaceDistanceAndRejectsTargetsOutsideReach() {
        var large = new AABB(-3, 0, 3.9, 3, 6, 10);
        assertEquals(new Vec3(0, 1.65, 3.9), MorphContact.closest(large, EYE));
        assertTrue(Double.isInfinite(MorphContact.score(EYE, LOOK, 0, large.move(0, 0, .2), 4, true)));
        assertEquals(0.0, MorphContact.score(EYE, LOOK, 0, large.move(0, 0, -4), 4, true));
    }
}
