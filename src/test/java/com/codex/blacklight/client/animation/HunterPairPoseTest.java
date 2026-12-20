package com.codex.blacklight.client.animation;

import com.codex.blacklight.animation.MotionLibrary;
import com.codex.blacklight.combat.HunterConsume;
import com.codex.blacklight.combat.ReceiverMotions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HunterPairPoseTest {
    @Test void preserveJointRotationsAtSourceTimeIncludingFollowThrough() {
        for (int frame = 0; frame < 106; frame++) {
            float t = frame / 30F;
            var reference = MotionLibrary.pose("consume_large_actor", t, false);
            var action = HunterPairPose.actor(t);
            assertNotNull(action);
            HunterPairPose.fit(action, HunterConsume.fit(false,t,1.62F));
            assertEquals(reference.getJointTransformData().keySet(), action.getJointTransformData().keySet());
            for (String name : reference.getJointTransformData().keySet()) {
                var a = reference.orElseEmpty(name);
                var b = action.orElseEmpty(name);
                assertEquals(a.rotation(), b.rotation(), name + " frame " + frame);
                if (!name.equals("Root") || frame <= 8 || frame >= 74)
                    assertEquals(a.translation(), b.translation(), name + " frame " + frame);
            }
        }
    }

    @Test void wristAndChestTracksMatchTheRetargetedPlayerSkeleton() {
        var rig = com.codex.blacklight.animation.BlacklightSkeleton.get();
        for (int frame = 0; frame <= 75; frame++) {
            float t = frame / 30F;
            var row = com.codex.blacklight.combat.ConsumePlacementTrack.contactFrame(
                    "large", HunterConsume.actorProgress(t)).orElseThrow();
            var pose = HunterPairPose.actor(t);
            for (int joint : new int[]{0, 7}) {
                var name = joint == 0 ? "Tool_R" : "Chest";
                var point = rig.getBoundTransformFor(pose, rig.searchJointByName(name))
                        .getTranslation(new org.joml.Vector3f());
                var expected = new org.joml.Vector3f((float)row[joint], (float)row[joint+1], -(float)row[joint+2]);
                assertEquals(0, expected.distance(point), .02F, name + " frame " + frame);
            }
        }
    }

    @Test void receiverClockIsIndependentOfTheLongerActorExport() {
        var clip = ReceiverMotions.clip("hunter_consume");
        assertEquals(95, clip.frames().size());
        assertEquals(94F / 30F, clip.seconds(), .0001F);
        var first = clip.frames().get(0);
        for (int frame = 0; frame < 95; frame++) {
            var pose = HunterPairPose.receiver(frame / 30F);
            var sampled = clip.frames().get(frame);
            assertEquals(sampled[1] - first[1], pose.lift(), .0001F);
            assertEquals(sampled[2] - first[2], pose.thrust(), .0001F);
            assertTrue(Float.isFinite(pose.pitch() + pose.head() + pose.gape() + pose.turn()));
        }
        assertEquals(1F, HunterPairPose.receiver(HunterConsume.EFFECT_BEGIN_SECONDS).brace());
        assertEquals(0F, HunterPairPose.receiver(HunterConsume.EFFECT_REVERSE_SECONDS).release());
        assertEquals(1F, HunterPairPose.receiver(HunterConsume.COMPLETE_SECONDS).release());
    }

    @Test void transitionKeepsTheGripAndDoesNotMutateCachedBones() {
        var grab = ReceiverMotions.clip("hunter_grab").frames();
        var a = grab.get(grab.size() - 1);
        var b = ReceiverMotions.clip("hunter_consume").frames().get(0);
        var before = a.clone();
        var after = b.clone();
        assertArrayEquals(a, ReceiverMotions.interpolate(a,b,0), .0001F);
        var mid = ReceiverMotions.interpolate(a,b,.5F);
        for (int i=3; i < mid.length; i+=4) {
            float length = 0;
            for (int j=i; j<i+4; j++) length += mid[j]*mid[j];
            assertEquals(1, length, .0001F);
        }
        assertArrayEquals(before, a);
        assertArrayEquals(after, b);
    }
}
