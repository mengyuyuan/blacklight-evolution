package com.codex.blacklight.animation;

import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LocomotionLegContinuityTest {
    private MatrixMotionClip load(String name) throws Exception {
        return MatrixMotionClip.parse(JsonParser.parseString(Files.readString(
                Path.of("art/motion-profile", name + ".json"))).getAsJsonObject());
    }

    @Test void bundledIdleAndWalkNeverFlipOneLegAtStraightKnees() throws Exception {
        // A 177-degree baked pole flip previously occurred in whip idle and walk.
        check("basic_idle_whip", 5);
        check("basic_walk", 15);
        check("basic_sprint", 40);
        check("basic_jump_running", 40);
    }

    private void check(String name, double maximumDegrees) throws Exception {
        var clip = load(name);
        for (String joint : new String[]{"Thigh_L", "Thigh_R", "Leg_L", "Leg_R"}) {
            var previous = clip.sample(joint, 0, false).getNormalizedRotation(new Quaternionf()).normalize();
            // Exercise the runtime interpolator at 240 Hz, not only stored keys.
            int steps = Math.round(clip.duration() * 240);
            for (int i = 1; i <= steps; i++) {
                var rotation = clip.sample(joint, i / 240F, false)
                        .getNormalizedRotation(new Quaternionf()).normalize();
                double degrees = Math.toDegrees(2 * Math.acos(Math.min(1, Math.abs(previous.dot(rotation)))));
                assertTrue(degrees < maximumDegrees / 4 + .1,
                        name + "/" + joint + " at " + i / 240F + ": " + degrees);
                previous = rotation;
            }
            if (!name.equals("basic_jump_running")) {
                var start = clip.sample(joint, 0, false).getNormalizedRotation(new Quaternionf()).normalize();
                var end = clip.sample(joint, clip.duration(), false).getNormalizedRotation(new Quaternionf()).normalize();
                double seam = Math.toDegrees(2 * Math.acos(Math.min(1, Math.abs(start.dot(end)))));
                // Authored cyclic clips have a small wrap interval, blended by the controller.
                assertTrue(seam < 3.5, name + "/" + joint + " excessive loop seam: " + seam);
            }
        }
    }

    @Test void walkBrakeToIdleNeverTwistsThighsFullCircle() throws Exception {
        var skeleton = BlacklightSkeleton.get();
        var rawBrake = load("basic_brake");
        float brakeDuration = MotionLibrary.duration("basic_brake");
        int steps = Math.round(brakeDuration * 240);
        String[] sides = {"L", "R"};
        Quaternionf[] previous = {null, null};
        for (int i = 0; i <= steps; i++) {
            float t = Math.min(brakeDuration, i / 240F);
            var pose = MotionLibrary.pose("basic_brake", t, false);
            var fixedMats = skeleton.getPoseMatrices(pose);
            var rawMats = skeleton.getPoseMatrices(skeleton.localPose(rawBrake, t, false));
            for (int s = 0; s < sides.length; s++) {
                String side = sides[s];
                int legId = skeleton.searchJointByName("Leg_" + side).getId();
                var fixedKnee = fixedMats[legId].getTranslation(new Vector3f());
                var rawKnee = rawMats[legId].getTranslation(new Vector3f());
                float maxDrift = (i % 8 == 0) ? 1e-4F : 5e-3F;
                assertTrue(fixedKnee.distance(rawKnee) < maxDrift,
                        "Knee position drifted on basic_brake/" + side + " at t=" + t + ": " + fixedKnee.distance(rawKnee));

                Quaternionf q = pose.get("Thigh_" + side).rotation();
                float twist = axialTwistDegrees(q);
                assertTrue(Math.abs(twist) <= 50.0F,
                        "Thigh_" + side + " excessive twist on basic_brake at t=" + t + ": " + twist);
                if (previous[s] != null) {
                    double stepDeg = Math.toDegrees(2 * Math.acos(Math.min(1, Math.abs(previous[s].dot(q)))));
                    assertTrue(stepDeg < 6.0,
                            "Thigh_" + side + " 240Hz jump on basic_brake at t=" + t + ": " + stepDeg);
                }
                previous[s] = new Quaternionf(q);
            }
        }

        // Simulate 5 ticks walk -> 14 ticks brake -> 6 ticks idle with 2.4-tick handoff blend
        BlacklightPose from = null;
        BlacklightPose last = null;
        int changed = -100;
        String curKey = null;
        float clipTime = 0.0F;
        Quaternionf[] prevTick = {null, null};
        for (int tick = 0; tick <= 24; tick++) {
            String nextKey = tick < 5 ? "basic_walk" : tick < 19 ? "basic_brake" : "basic_idle";
            if (!nextKey.equals(curKey)) {
                from = last;
                changed = tick;
                curKey = nextKey;
                clipTime = 0.0F;
            } else {
                clipTime += 0.05F;
            }
            boolean loop = MotionLibrary.looping(curKey);
            float dur = MotionLibrary.duration(curKey);
            float t = loop ? (clipTime % dur) : Math.min(clipTime, dur);
            var pose = MotionLibrary.pose(curKey, t, loop);
            GroundGaitPose.apply(pose, curKey, false);
            double age = tick - changed + 1.0;
            if (from != null && age < 2.4) {
                pose = BlacklightPose.interpolatePose(from, pose, (float) (age / 2.4));
            }
            last = pose.copy();
            for (int s = 0; s < sides.length; s++) {
                Quaternionf q = pose.get("Thigh_" + sides[s]).rotation();
                float twist = axialTwistDegrees(q);
                assertTrue(Math.abs(twist) <= 50.0F,
                        "Tick " + tick + " (" + curKey + ") Thigh_" + sides[s] + " twist=" + twist);
                if (prevTick[s] != null) {
                    double deg = Math.toDegrees(2 * Math.acos(Math.min(1, Math.abs(prevTick[s].dot(q)))));
                    assertTrue(deg <= 30.0,
                            "Tick " + tick + " (" + curKey + ") Thigh_" + sides[s] + " delta=" + deg);
                }
                prevTick[s] = new Quaternionf(q);
            }
        }
    }

    @Test void straightKneeLocomotionClipsNeverFlipThighPole() {
        String[] clips = {
                "basic_brake", "basic_jump_rise", "basic_jump_tactical", "basic_land_moving",
                "basic_air_dash", "basic_air_dash_brake", "basic_wall_run_left", "basic_wall_run_right",
                "basic_wall_climb_down", "basic_wall_vault", "basic_wall_top", "basic_parkour_small"
        };
        for (String key : clips) {
            float dur = MotionLibrary.duration(key);
            int steps = Math.max(2, Math.round(dur * 60));
            for (int i = 0; i <= steps; i++) {
                float t = Math.min(dur, dur * i / steps);
                var pose = MotionLibrary.pose(key, t, false);
                for (String side : new String[]{"L", "R"}) {
                    Quaternionf qT = pose.get("Thigh_" + side).rotation();
                    Quaternionf qL = pose.get("Leg_" + side).rotation();
                    double kneeDeg = Math.toDegrees(2 * Math.acos(Math.min(1, Math.abs(qL.w))));
                    if (kneeDeg < 20.0) {
                        float twist = axialTwistDegrees(qT);
                        assertTrue(Math.abs(twist) <= 75.0F,
                                key + " Thigh_" + side + " at t=" + t + " knee=" + kneeDeg + " twist=" + twist);
                    }
                }
            }
        }
    }

    private static float axialTwistDegrees(Quaternionf q) {
        float deg = (float) Math.toDegrees(2.0 * Math.atan2(q.y, q.w));
        while (deg > 180.0F) deg -= 360.0F;
        while (deg <= -180.0F) deg += 360.0F;
        return deg;
    }
}
