package com.codex.blacklight.animation;

import org.joml.Quaternionf;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MotionContinuityTest {
    private static double angle(BlacklightPose a, BlacklightPose b, String joint) {
        Quaternionf delta = new Quaternionf(a.get(joint).rotation()).conjugate().mul(b.get(joint).rotation());
        return Math.toDegrees(2 * Math.atan2(Math.sqrt(delta.x*delta.x + delta.y*delta.y + delta.z*delta.z), Math.abs(delta.w)));
    }

    @Test void seamClosesWithoutBrakingAlreadyCyclicLegs() {
        for (String key : new String[]{"basic_walk", "basic_run", "basic_sprint_fastest", "basic_wall_climb_right",
                "basic_wall_climb_up", "basic_idle_whip", "basic_idle_tendril"}) {
            float d = MotionLibrary.duration(key);
            var first = LocomotionBlend.loop(key, 0, d);
            var last = LocomotionBlend.loop(key, Math.nextDown(d), d);
            for (String joint : first.getJointTransformData().keySet()) {
                assertTrue(angle(first, last, joint) < .02, key + "/" + joint);
                assertTrue(first.get(joint).translation().distance(last.get(joint).translation()) < .0001, key + "/" + joint);
            }
        }
        String key = "basic_wall_climb_up";
        float d = MotionLibrary.duration(key), time = d - 1F/60;
        var raw = MotionLibrary.pose(key, time, false);
        var corrected = LocomotionBlend.loop(key, time, d);
        double max = 0;
        for (String joint : new String[]{"Leg_L", "Leg_R", "Thigh_L", "Thigh_R"}) {
            max = Math.max(max, angle(raw, MotionLibrary.pose(key, 0, false), joint));
            assertTrue(angle(raw, corrected, joint) < .05, joint);
        }
        assertTrue(max > 1, "fixture must contain real motion near the seam");
    }

    @Test void switchingSpeedsFollowsBothFootCyclesAndInterruptionsKeepTheirActualPose() {
        var blend = new LocomotionBlend();
        String old = "basic_run", next = "basic_sprint";
        float d1 = MotionLibrary.duration(old), d2 = MotionLibrary.duration(next);
        blend.commit(0, old, null, false, null);
        var previous = LocomotionBlend.loop(old, 0, d1);
        blend.commit(5, next, null, false, previous);
        var target = LocomotionBlend.loop(next, d2*.1F, d2);
        var actual = blend.apply(target, next, d2*.1F, d2, 5, 1);
        float t = 1/2.4F;
        var expected = BlacklightPose.interpolatePose(LocomotionBlend.loop(old, d1*.1F, d1), target, t*t*(3-2*t));
        assertTrue(angle(expected, actual, "Thigh_R") < .01);
        assertTrue(angle(previous, actual, "Thigh_R") > 1);
        blend.commit(6, old, null, false, actual);
        assertTrue(angle(actual, blend.apply(previous, old, 0, d1, 6, 0), "Thigh_R") < .01);
    }

    @Test void landingRetainsGroundContactAndArmedRunsBlendGuardChanges() {
        var blend = new LocomotionBlend();
        String key = "basic_run";
        float d = MotionLibrary.duration(key);
        var stride = LocomotionBlend.loop(key, .1F, d);
        var air = MotionLibrary.pose("basic_fall", .1F, true);
        blend.commit(1, key, null, true, air);
        var landing = blend.apply(stride, key, .1F, d, 1, 0);
        assertTrue(angle(stride, landing, "Thigh_L") < .01);
        assertTrue(angle(air, landing, "Arm_L") < .01);
        blend.commit(6, key, "basic_idle_blade", false, stride);
        assertTrue(angle(stride, blend.apply(stride, key, .1F, d, 6, 0), "Arm_L") < .01);
        var armed = RunningArmLayer.apply(stride, key, "basic_idle_blade");
        assertTrue(angle(armed, blend.apply(stride, key, .1F, d, 8, 1), "Arm_L") < .01);
    }

    private static BlacklightPose rotated(float degrees) {
        var p = new BlacklightPose();
        for (String name : new String[]{"Root", "Arm_R", "Thigh_L"})
            p.orElseEmpty(name).rotation().rotationY((float)Math.toRadians(degrees));
        return p;
    }

    @Test void boundedArmVelocityUsesShortArcAndEndsOnTheAuthoredFrame() {
        var blend = new CombatPoseTransition();
        var first = rotated(160);
        var last = rotated(-170);
        blend.commit(null, 1, null, first, 2);
        blend.commit(null, 2, null, last, 2);
        blend.commit("strike", 3, null, last, 2);
        var moving = blend.sample(last, 2F/3);
        assertEquals(18*8.0/27, angle(last, moving, "Arm_R"), .01);
        assertTrue(angle(rotated(-165), moving, "Arm_R") < .4);
        assertTrue(angle(last, moving, "Root") < .001);
        assertTrue(angle(last, moving, "Thigh_L") < .001);
        assertTrue(angle(last, blend.sample(last, 0), "Arm_R") < .001);
        blend.commit("strike", 4, null, last, 2);
        assertTrue(angle(last, blend.sample(last, 1), "Arm_R") < .001);
    }
}
