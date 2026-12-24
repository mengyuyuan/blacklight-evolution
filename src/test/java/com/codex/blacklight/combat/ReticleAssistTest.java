package com.codex.blacklight.combat;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static com.codex.blacklight.combat.ReticleAssist.Profile.*;
import static org.junit.jupiter.api.Assertions.*;

class ReticleAssistTest {
    private static final Vec3 FORWARD = new Vec3(0, 0, 1);
    private static ReticleAssist.Ray sight(ReticleAssist.Profile profile, double range) {
        return new ReticleAssist.Ray(Vec3.ZERO, FORWARD, range, profile);
    }

    private static AABB body(double x, double depth) {
        return new AABB(x - .30, -1.62, depth - .30, x + .30, .25, depth + .30);
    }

    @Test void directContactWinsEvenOverANearerPreferredBody() {
        var ray = sight(MELEE, 6);
        var flank = ray.match(body(.55, 2), true);
        var center = ray.match(body(0, 4.5), false);
        assertNotNull(flank);
        assertFalse(flank.direct());
        assertTrue(center.direct());
        assertSame(center, flank.better(center));
        assertSame(center, center.better(flank));
    }

    @Test void physicalFrontToBackWinsOverRetention() {
        var ray = sight(RANGED, 64);
        var close = ray.match(body(.25, 6), false);
        var far = ray.match(body(0, 40), true);
        assertTrue(close.direct() && far.direct());
        assertEquals(5.7, close.depth(), 1e-7);
        assertSame(close, far.better(close));
    }

    @Test void tinyMissCanStayOnThePreparedShotButCannotOverrideFreshInput() {
        var ray = sight(RANGED, 64);
        var previous = ray.match(body(.45, 9), true);
        var neighbor = ray.match(body(-.42, 9), false);
        assertSame(previous, previous.better(neighbor));
        var manual = ray.match(body(-.20, 9), false);
        assertSame(manual, previous.better(manual));
    }

    @Test void noSideRearOrDistantSnaps() {
        for (var profile : ReticleAssist.Profile.values()) {
            var ray = sight(profile, 8);
            assertNull(ray.match(body(0, -1), true));
            assertNull(ray.match(body(1.1, 1.1), true));
            assertNull(ray.match(body(0, 10), false));
            assertNull(ray.match(body(1.4, 2), false));
        }
        var ranged = sight(RANGED, 96);
        assertNull(ranged.match(body(.80, 80), true));
        assertNull(ranged.match(body(.54, 3), true));
        assertNotNull(ranged.match(body(.43, 6), false));
        assertTrue(ranged.bounds.getXsize() < 1, "front-facing search stays narrow over long range");
    }

    @Test void lowPreyAssistanceIsLocalAndDoesNotTurnIntoRangedAim() {
        var small = new AABB(-.16, -1.62, 1.8, .16, -1.02, 2.2);
        assertNotNull(sight(GRAB, 12).match(small, false));
        assertNull(sight(RANGED, 12).match(small, false));
        assertNull(sight(GRAB, 12).match(small.move(0, 0, 6), false));
        assertNull(sight(GRAB, 12).match(small.move(0, 0, -3), false));
    }

    @Test void whipCanReachLowBodiesInLaneButCannotBorrowRangeOrTurnSideways() {
        var whip = sight(WHIP_GRAB, 12);
        var low = new AABB(-.16, -1.62, 11.84, .16, -1.02, 12.16);
        var hit = whip.match(low, false);
        assertNotNull(hit);
        assertTrue(hit.point().lengthSqr() <= 144);
        assertNull(whip.match(low.move(0, 0, .6), false));
        assertNull(whip.match(low.move(.65, 0, -3), true));
        assertNull(whip.match(low.move(0, 0, -15), false));
    }

    @Test void clipReachesButDoesNotExtendPastTheChosenEndpoint() {
        var ray = sight(DIRECT, 6);
        assertEquals(6, ray.match(body(0, 6.3), false).depth(), 1e-7);
        assertNull(ray.match(body(0, 6.3001), false));
        assertNull(ray.match(body(.31, 4), true));
    }

    @Test void rotatedSkinCannotBorrowAnEmptyBoundingBoxCorner() {
        double k = Math.sqrt(.5);
        var skin = HydraContact.oriented(Vec3.ZERO, new Vec3(2, .2, .12),
                new Vec3(k, 0, k), new Vec3(0, 1, 0), new Vec3(-k, 0, k));
        var direction = new Vec3(0, 1, 0);
        var outside = new ReticleAssist.Ray(new Vec3(1, -2, -1), direction, 4, DIRECT);
        assertTrue(outside.match(skin.bounds, false).direct());
        assertNull(outside.match(skin, false));
        var inside = new ReticleAssist.Ray(new Vec3(1, -2, 1), direction, 4, DIRECT);
        assertTrue(inside.match(skin, false).direct());
    }

    @Test void steeringUsesTheShortArcAndHasAnAbsoluteCap() {
        assertEquals(12, ReticleAssist.correction(0, 120), 1e-6);
        assertEquals(-12, ReticleAssist.correction(0, -85), 1e-6);
        assertEquals(182, ReticleAssist.correction(179, -178), 1e-6);
        assertFalse(ReticleAssist.revised(179, 1, -179, 0));
        assertTrue(ReticleAssist.revised(0, 0, 0, 10));
        assertTrue(ReticleAssist.revised(0, 0, -90, 0));
    }

    @Test void invalidSightCannotSelectAnyone() {
        var target = body(0, 1);
        for (double range : new double[]{0, -1, 513, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertNull(sight(MELEE, range).match(target, false));
        }
        assertNull(new ReticleAssist.Ray(Vec3.ZERO, Vec3.ZERO, 8, MELEE).match(target, false));
    }
}
