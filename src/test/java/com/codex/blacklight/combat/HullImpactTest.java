package com.codex.blacklight.combat;

import com.codex.blacklight.military.vehicle.VehicleFeedbackMotion;
import com.codex.blacklight.network.GunplayFeedbackPayload;
import com.codex.blacklight.power.PowerForm;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class HullImpactTest {
    @Test void frontPlateStopsStepButLeavesStrafingAndRetreatFree() {
        var body = new AABB(-.3, 0, -.3, .3, 1.8, .3);
        var plate = ExternalHull.axisBox(new AABB(-8, 0, 1.44, 8, 3, 5));
        var plates = List.of(plate);
        var step = ExplicitTarget.standOff(body, new Vec3(.32, 0, 4), plates);
        assertEquals(.96, step.z, 1e-6);
        assertEquals(.32, step.x, 1e-6);
        var atHull = body.move(step);
        assertEquals(0, ExplicitTarget.standOff(atHull, new Vec3(0, 0, 1), plates).length(), 1e-6);
        for (var free : List.of(new Vec3(.7, 0, 0), new Vec3(.3, 0, -1))) {
            assertEquals(free, ExplicitTarget.standOff(atHull, free, plates));
            assertEquals(free, ExplicitTarget.standOff(atHull.move(0, 0, .1), free, plates));
        }
        assertEquals(4, ExplicitTarget.standOff(body.move(0, 3.1, 0), new Vec3(0, 0, 4), plates).z);
    }

    @Test void overlappingHullPartsCannotPushAPlayerAroundTheCorner() {
        var body = new AABB(-.3, 0, -.3, .3, 1.8, .3);
        var front = ExternalHull.axisBox(new AABB(-5, 0, 1.44, 5, 2, 4));
        var side = ExternalHull.axisBox(new AABB(1.8, 0, -.2, 3, 2, 3));
        var back = ExternalHull.axisBox(new AABB(-5, 0, 2, 5, 2, 4));
        for (var boxes : List.of(List.of(back, front, side), List.of(side, front, back))) {
            var step = ExplicitTarget.standOff(body, new Vec3(2, 0, 2), boxes);
            assertEquals(.96, step.z, 1e-6);
            assertEquals(1.32, step.x, 1e-6);
        }
    }

    @Test void aSmallInitialWallOverlapDoesNotLetASwingCarryThePlayerThroughCover() {
        var body = new AABB(.2, 101, -2.58, .8, 102.8, -1.98);
        var wall = ExternalHull.axisBox(new AABB(0, 101, -2, 1, 102, -1));
        var tank = ExternalHull.axisBox(new AABB(-1.8, 101, .875, 2.8, 104, 10.9));
        var plates = List.of(tank, wall);
        var step = ExplicitTarget.standOff(body, new Vec3(.09, 0, 2.5), plates);
        assertEquals(0, step.z, 1e-6);
        assertEquals(0, ExplicitTarget.standOff(body, new Vec3(0, 0, .34), List.of(wall)).z, 1e-6);
        assertEquals(.09, step.x, 1e-6);
        assertEquals(-.4, ExplicitTarget.standOff(body, new Vec3(0, 0, -.4), plates).z, 1e-6);
    }

    @Test void longHullsTurnWithTheShipAndLeaveTheAirAboveTheDeckClear() {
        var hull = new AABB(-1.75, 0, -1.75, 1.75, 1.25, 1.75);
        for (var type : List.of("cog", "brigg", "galley", "drakkar")) {
            var fore = ExternalHull.shipBoxes(hull, type, 0);
            var turned = ExternalHull.shipBoxes(hull, type, 90);
            assertEquals(3, fore.size());
            var rear = new Vec3(0, 1, -3.5);
            assertTrue(fore.stream().anyMatch(p -> p.contains(rear)));
            assertFalse(turned.stream().anyMatch(p -> p.contains(rear)));
            assertTrue(turned.stream().anyMatch(p -> p.contains(new Vec3(3.5, 1, 0))));
            assertTrue(fore.stream().noneMatch(p -> p.contains(new Vec3(0, 2.2, 0))));
            assertTrue(fore.stream().noneMatch(p -> p.contains(new Vec3(2.1, .9, 0))));
            var body = new AABB(-.3, 0, -5.3, .3, 1.8, -4.7);
            var dash = ExplicitTarget.standOff(body, new Vec3(0, 0, 5), fore);
            assertTrue(dash.z > 0 && dash.z < 1);
        }
        assertEquals(1, ExternalHull.shipBoxes(hull, "unknown", 0).size());
        assertEquals(1, ExternalHull.shipBoxes(hull.inflate(.25), "brigg", 0).size());
    }

    @Test void angledPlateUsesItsActualFaceAndDoesNotCreateVerticalLaunch() {
        var body = new AABB(-.3, 0, -.3, .3, 1.8, .3);
        var rot = new Quaterniond().rotateY(.65).rotateX(.17);
        var plate = ExternalHull.oriented(Vec3.ZERO, new Vector3d(0, .9, 2.3), new Vector3d(3, 1, .16), rot);
        var step = ExplicitTarget.standOff(body, new Vec3(0, 0, 2.4), List.of(plate));
        assertTrue(step.z > 0 && step.z < 2.4);
        assertTrue(Math.abs(step.x) > .1 && step.length() <= 2.4);
        assertEquals(0, step.y, 1e-7);
        assertTrue(step.z > plate.bounds.minZ - .48);
    }

    private GunplayFeedbackPayload packet(int id, int actor, float scale, float normal) {
        return new GunplayFeedbackPayload(actor,id,GunplayFeedbackPayload.HULL_STRIKE,3,
                1,80,1,2,81,1,normal,0,0,scale,5);
    }

    @Test void metalReceiptHasItsOwnBoundsAndNeverFallsThroughToGunfire() {
        for (var profile : HullImpact.values()) {
            assertEquals(profile, HullImpact.byId(profile.ordinal()));
            assertTrue(packet(profile.ordinal(), 2, 1.9F, 1).valid());
        }
        assertEquals(7, HullImpact.BLAST.ordinal());
        assertFalse(packet(HullImpact.values().length, 1, 1, 1).valid());
        assertFalse(packet(-1, 1, 1, 1).valid());
        assertFalse(packet(1, -1, 1, 1).valid());
        assertFalse(packet(1, 1, 2.6F, 1).valid());
        assertFalse(packet(1, 1, 1, 0).valid());
        assertFalse(packet(1, 1, 1, Float.NaN).valid());
        assertFalse(packet(1, 1, 1, -2).valid());
    }

    @Test void markIsOnTheFirstPlateAndFacesTheAttacker() {
        var eye = new Vec3(.5, 1.6, -2);
        var body = ExternalHull.axisBox(new AABB(0, 0, 0, 2, 2, 3));
        var skirt = ExternalHull.axisBox(new AABB(.2, .5, -.4, 1.2, 1.75, .15));
        var boxes = List.of(body, skirt);
        var point = HullImpact.surface(boxes, new Vec3(.5, 1.6, 1), eye);
        assertEquals(-.4, point.z, 1e-6);
        assertEquals(-1, HullImpact.normal(boxes, point, eye).z, 1e-6);
        assertEquals(point, HullImpact.surface(boxes, point, eye));
    }

    @Test void rotatedPlatesUseTheActualHalfExtentsAndRejectBrokenOptionalData() {
        var half = new Vector3d(.75, .5, 2);
        var at = new Vector3d(0, 1, 2);
        var rot = new Quaterniond().rotateY(Math.PI / 2);
        var box = ExternalHull.oriented(Vec3.ZERO, at, half, rot);
        assertNotNull(box);
        assertTrue(box.contains(new Vec3(1.9, 1, 2)));
        assertFalse(box.contains(new Vec3(0, 1, 3)));
        assertEquals(1.25, box.nearest(new Vec3(0, 1, -10)).z, 1e-6);
        assertNull(ExternalHull.oriented(Vec3.ZERO, at, new Vector3d(-1, 2, 1), rot));
        assertNull(ExternalHull.oriented(Vec3.ZERO, at, half, new Quaterniond(0, 0, 0, 0)));
        assertNull(ExternalHull.oriented(Vec3.ZERO, new Vector3d(Double.NaN, 1, 2), half, rot));
        assertNull(ExternalHull.oriented(Vec3.ZERO, new Vector3d(900, 1, 2), half, rot));
        assertNull(ExternalHull.oriented(Vec3.ZERO, at, new Vector3d(1, 69, 2), rot));
    }

    @Test void quickLinksDoNotInheritHammerPauseAndChassisResponseIsBounded() {
        for (var form : new PowerForm[]{PowerForm.CLAWS,PowerForm.WHIPFIST})
            assertTrue(HullImpact.hold(form, ImpactTier.FINISHER, 2, true) <= 2);
        assertTrue(HullImpact.hold(PowerForm.HAMMERFISTS, ImpactTier.FINISHER, 2, true) >= 3);
        var weapon = VehicleFeedbackMotion.Impact.WEAPON;
        assertTrue(VehicleFeedbackMotion.strength(10, 400, weapon) >
                VehicleFeedbackMotion.strength(10, 400, VehicleFeedbackMotion.Impact.HEAVY));
        assertEquals(0, VehicleFeedbackMotion.strength(0, 400, weapon));
        assertTrue(VehicleFeedbackMotion.strength(1e6F, 400, weapon) <= 1.2);
    }
}
