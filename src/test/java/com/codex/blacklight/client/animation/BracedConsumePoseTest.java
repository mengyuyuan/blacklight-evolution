package com.codex.blacklight.client.animation;

import com.codex.blacklight.animation.BlacklightPose;
import com.codex.blacklight.animation.BlacklightSkeleton;
import com.codex.blacklight.combat.ConsumeSequence;
import com.codex.blacklight.power.PowerForm;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BracedConsumePoseTest {
    private static Vector3f point(BlacklightPose pose, String name, float length) {
        var rig = BlacklightSkeleton.get();
        return rig.getBoundTransformFor(pose, rig.searchJointByName(name)).transformPosition(new Vector3f(0, length, 0));
    }

    @Test void bothShinsReachTheFloorWithoutSlidingOrStretchingDuringAllThreeBlows() {
        for (var form : new PowerForm[]{PowerForm.BLADE, PowerForm.CLAWS, PowerForm.HAMMERFISTS,
                PowerForm.MUSCLE_MASS, PowerForm.WHIPFIST, PowerForm.NONE}) {
            for (int i = 0; i <= 100; i++) {
                float t = i / 100F;
                var pose = BracedConsumePose.sample(null, form, t, .63F, 1.10F);
                for (int sign : new int[]{-1, 1}) {
                    String side = sign > 0 ? "R" : "L";
                    var foot = point(pose, "Leg_" + side, .375F);
                    var knee = point(pose, "Leg_" + side, 0);
                    var hip = point(pose, "Thigh_" + side, 0);
                    assertEquals(.375F, hip.distance(knee), .0001F);
                    assertEquals(.375F, knee.distance(foot), .0001F);
                    if (sign > 0 && t > .741F && t < .804F || sign < 0 && t > .805F && t < .866F) {
                        assertTrue(foot.y > 0 && foot.y < .10F, () -> form + " step " + t + " " + foot);
                    } else {
                        assertEquals(0, foot.y, .002F, () -> form + " t=" + t + " foot=" + foot);
                    }
                    if (t < .74F) {
                        assertEquals(sign * .227F, foot.x, .002F);
                        assertEquals(sign * .212F, foot.z, .002F);
                    }
                }
            }
        }
    }

    @Test void bothMusclePalmsMeetTheShellAndSeparateOnThePull() {
        PowerForm form = PowerForm.MUSCLE_MASS;
        var beats = ConsumeSequence.mountedBeatFractions(form);
        var hit = BracedConsumePose.sample(null, form, beats[1], .63F, 1.10F);
        var pull = BracedConsumePose.sample(null, form, beats[2], .63F, 1.10F);
        var rig = BlacklightSkeleton.get();
        for (int sign : new int[]{-1, 1}) {
            String side = sign < 0 ? "L" : "R";
            var joint = rig.searchJointByName("Hand_" + side);
            var anchor = WeaponModelAnchors.get(form, "palm_" + side, new Vector3f(Float.NaN));
            var contact = rig.getBoundTransformFor(hit, joint).transformPosition(new Vector3f(anchor));
            var release = rig.getBoundTransformFor(pull, joint).transformPosition(new Vector3f(anchor));
            assertEquals(0, contact.distance(new Vector3f(sign * .21F, .98F, -.63F)), .10F, contact::toString);
            assertTrue(sign * (release.x - contact.x) > .20F, release::toString);
            assertTrue(release.z - contact.z > .15F, release::toString);
        }
    }

    @Test void bladeReachesAnElevatedShellWithoutLiftingTheActor() {
        var rig = BlacklightSkeleton.get();
        var form = PowerForm.BLADE;
        float strike = ConsumeSequence.mountedBeatFractions(form)[1];
        var hit = BracedConsumePose.sample(null, form, strike, .72F, 1.92F);
        var grip = WeaponModelAnchors.get(form, "bladeGrip_R", new Vector3f(Float.NaN));
        var at = rig.getBoundTransformFor(hit, rig.handR).transformPosition(grip);
        assertTrue(at.distance(new Vector3f(.14F, 1.79F, -.72F)) < .10F, at::toString);
        assertEquals(0, point(hit, "Leg_L", .375F).y, .002F);
        assertEquals(0, point(hit, "Leg_R", .375F).y, .002F);
    }

    @Test void bladeRaisesThenDrivesForwardAndComesBackWithTheHips() {
        float[] beats = ConsumeSequence.mountedBeatFractions(PowerForm.BLADE);
        var wind = BracedConsumePose.sample(null, PowerForm.BLADE, beats[1] - .10F, .63F, 1.10F);
        var hit = BracedConsumePose.sample(null, PowerForm.BLADE, beats[1], .63F, 1.10F);
        var pull = BracedConsumePose.sample(null, PowerForm.BLADE, beats[2], .63F, 1.10F);
        assertTrue(point(wind, "Hand_R", 1.33F).y > point(hit, "Hand_R", 1.33F).y + .8F);
        assertTrue(point(hit, "Hand_R", 1.33F).z < -.72F);
        assertTrue(point(hit, "Root", 0).y < point(wind, "Root", 0).y - .10F);
        assertTrue(point(pull, "Chest", 0).z > point(hit, "Chest", 0).z + .22F);
        assertTrue(point(hit, "Tool_L", 0).distance(new Vector3f(-.235F, .97F, -.63F)) < .12F);
    }

    @Test void holdBreathesAndPressureContinuesBetweenStrikeAndExtraction() {
        var form = PowerForm.BLADE;
        var left = BracedConsumePose.sample(null, form, 0, .63F, 1.10F, -1);
        var right = BracedConsumePose.sample(null, form, 0, .63F, 1.10F, 1);
        assertTrue(point(left, "Chest", 0).distance(point(right, "Chest", 0)) > .03F);
        assertEquals(0, point(left, "Leg_L", .375F).distance(point(right, "Leg_L", .375F)), .002F);
        var onHit = BracedConsumePose.sample(null, form, .43F, .63F, 1.10F);
        var recoil = BracedConsumePose.sample(null, form, .467F, .63F, 1.10F);
        var turn = BracedConsumePose.sample(null, form, .56F, .63F, 1.10F);
        assertTrue(point(recoil, "Root", 0).y > point(onHit, "Root", 0).y + .02F);
        assertTrue(point(turn, "Hand_R", 1.33F).distance(point(onHit, "Hand_R", 1.33F)) > .13F);
        assertEquals(0, point(turn, "Leg_R", .375F).distance(point(onHit, "Leg_R", .375F)), .002F);
    }

    @Test void drawnBladeClearsTheGroundAndNeitherEdgeSwingsThroughTheHead() {
        var form = PowerForm.BLADE;
        var rig = BlacklightSkeleton.get();
        var tip = WeaponModelAnchors.get(form, "trailTip_R", new Vector3f(Float.NaN));
        var back = WeaponModelAnchors.get(form, "reverseTip_R", new Vector3f(Float.NaN));
        var root = WeaponModelAnchors.get(form, "reverseRoot_R", new Vector3f(Float.NaN));
        for (float height : new float[]{.58f, .83f, 1.1f, 1.42f, 1.92f}) {
            for (int n = 0; n <= 176; n++) {
                float t = n / 200f;
                var pose = BracedConsumePose.sample(null, form, t, .72f, height);
                var hand = rig.getBoundTransformFor(pose, rig.handR);
                var front = hand.transformPosition(new Vector3f(tip));
                var reverse = hand.transformPosition(new Vector3f(back));
                var grip = hand.transformPosition(new Vector3f(root));
                var head = point(pose, "Head", .21f);
                assertTrue(front.y > 0, () -> height + " t=" + t + " tip=" + front);
                assertTrue(segmentDistance(head, grip, reverse) > .275f, () -> height + " t=" + t + " reverse");
                assertTrue(segmentDistance(head, point(pose, "Hand_R", 0), front) > .275f,
                        () -> height + " t=" + t + " front");
            }
        }
    }

    private static float segmentDistance(Vector3f p, Vector3f a, Vector3f b) {
        var ab = new Vector3f(b).sub(a);
        var ap = new Vector3f(p).sub(a);
        float t = Math.max(0, Math.min(1, ap.dot(ab) / ab.lengthSquared()));
        return ap.fma(-t, ab).length();
    }

    @Test void foldedElbowsAndWristsNeverFlipDuringTheReturn() {
        var joints = new String[]{"Arm_L", "Arm_R", "Hand_L", "Hand_R"};
        for (var form : new PowerForm[]{PowerForm.CLAWS, PowerForm.HAMMERFISTS, PowerForm.BLADE,
                PowerForm.MUSCLE_MASS, PowerForm.WHIPFIST, PowerForm.TENDRILS, PowerForm.NONE}) {
            for (float h : new float[]{.58f, 1.10f, 1.42f, 1.92f}) {
                var previous = BracedConsumePose.sample(null, form, 0, .57f, h);
                for (int n = 1; n <= 352; n++) {
                    float t = n/400f;
                    var pose = BracedConsumePose.sample(null, form, t, .57f, h);
                    for (var name : joints) {
                        var q = pose.orElseEmpty(name).rotation();
                        float dot = Math.abs(q.dot(previous.orElseEmpty(name).rotation()));
                        assertTrue(dot > .98f, () -> form + " " + name + " t=" + t + " height=" + h + " dot=" + dot);
                    }
                    previous = pose;
                }
            }
        }
    }
}
