package com.codex.blacklight.client.animation;

import com.codex.blacklight.combat.FleshStrike;
import com.codex.blacklight.combat.HitReaction;
import com.codex.blacklight.combat.ImpactProfile;
import com.codex.blacklight.combat.WeaponDismemberment;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ReceiverRecoilTest {
    private static FleshRecoil.Pose sample(FleshStrike strike, float x, float z, float dx, float dz) {
        return FleshRecoil.sampleAt(FleshRecoil.contact(strike, 0, x, z, dx, dz, .7F, false, 0, null), 1);
    }

    @Test void centeredBlowsStayOnAxisAndMirrorAcrossBothShoulders() {
        var front = sample(FleshStrike.FIST, 0, 1, 0, 1);
        var back = sample(FleshStrike.FIST, 0, -1, 0, -1);
        assertEquals(0, front.twist(), 1e-6F);
        assertEquals(0, front.roll(), 1e-6F);
        assertTrue(front.pitch() < 0);
        assertEquals(-front.pitch(), back.pitch(), 1e-6F);
        var left = sample(FleshStrike.FIST, 1, 0, 1, 0);
        var right = sample(FleshStrike.FIST, -1, 0, -1, 0);
        assertTrue(left.roll() < 0);
        assertEquals(-left.roll(), right.roll(), 1e-6F);
        assertEquals(0, left.pitch(), 1e-6F);
        var swipe = sample(FleshStrike.CLAW, 0, 1, 1, 0);
        assertTrue(Math.abs(swipe.twist()) > .3F);
        assertEquals(-swipe.twist(), sample(FleshStrike.CLAW, 0, 1, -1, 0).twist(), 1e-6F);
    }

    @Test void repeatedContactsCarryTheCurrentPoseOnceWithoutStacking() {
        var first = FleshRecoil.contact(FleshStrike.CLAW, 4, .5F, 1, 1, 0, .7F, false, 0, null);
        var interrupted = FleshRecoil.sampleAt(first, 2.25F);
        var next = FleshRecoil.contact(FleshStrike.CLAW, 6.25, -.5F, 1, -1, 0, .7F, false, 0, first);
        assertEquals(interrupted, FleshRecoil.sampleAt(next, 0));
        assertSame(next, FleshRecoil.contact(FleshStrike.CLAW, 6.25, 1, 1, 1, 0, .3F, false, 0, next));
        var strong = FleshRecoil.contact(FleshStrike.CLAW, 6.25, -.5F, 1, -1, 0, 1, true, 0, next);
        assertEquals(interrupted, FleshRecoil.sampleAt(strong, 0));
        var isolated = FleshRecoil.contact(FleshStrike.CLAW, 6.25, -.5F, 1, -1, 0, 1, true, 0, null);
        assertNull(FleshRecoil.sampleAt(strong, 7));
        assertEquals(FleshRecoil.sampleAt(isolated, 2), FleshRecoil.sampleAt(strong, 2));
        assertTrue(FleshRecoil.sampleAt(strong, 1).twist()*interrupted.twist() < 0);
    }

    @Test void strongerContactTransfersWeightLaterAndOnlyBendsTheStruckLimb() {
        var light = FleshRecoil.contact(FleshStrike.FIST, 0, 0, 1, 0, 1, .55F, false, 0, null);
        var heavy = FleshRecoil.contact(FleshStrike.FIST, 0, 0, 1, 0, 1, 1, true, 0, null);
        assertTrue(FleshRecoil.sampleAt(light, 1.7F).dip() > FleshRecoil.sampleAt(light, 2.8F).dip());
        assertTrue(FleshRecoil.sampleAt(heavy, 1.7F).dip() < FleshRecoil.sampleAt(heavy, 2.8F).dip());
        assertTrue(FleshRecoil.sampleAt(heavy, 2.8F).dip() > FleshRecoil.sampleAt(light, 1.7F).dip());
        var lash = FleshRecoil.contact(FleshStrike.LASH, 0, 1, 0, 1, 0, 1, false, WeaponDismemberment.RIGHT_LEG, null);
        assertTrue(FleshRecoil.sampleAt(lash, 1).leg() < 0);
        assertEquals(0, FleshRecoil.sampleAt(lash, 1).arm(), 1e-6F);
    }

    @Test void compressionKeepsTheSupportPointAtFloorLevelAndYieldsToGroundPoses() {
        int[] kinds = {HitReaction.STAGGER, HitReaction.HEAVY, HitReaction.SLAM, HitReaction.LAUNCH};
        for (int kind : kinds) {
            float y = HitBodyPose.verticalScale(kind, ImpactProfile.BODY, 1.75F, 1, 1);
            float xz = 1F/(float)Math.sqrt(y);
            assertEquals(0, HitBodyPose.support(1.8F, .6F, 0, y, xz) - .9F*y, 1e-6F);
            assertEquals(.3F*xz, HitBodyPose.support(1.8F, .6F, (float)Math.PI/2, y, xz), 1e-6F);
            assertEquals(1, HitBodyPose.verticalScale(kind, ImpactProfile.BODY, 1.75F, 1, 0));
            assertEquals(1, HitBodyPose.verticalScale(kind, ImpactProfile.BODY, 3.5F, 1, 1));
        }
        for (int kind : new int[]{HitReaction.DOWN, HitReaction.GETUP, HitReaction.DEATH}) {
            assertTrue(FleshRecoil.fullBody(kind));
            assertEquals(1, HitBodyPose.verticalScale(kind, ImpactProfile.DOWN, 1.75F, 1, 1));
        }
    }
}
