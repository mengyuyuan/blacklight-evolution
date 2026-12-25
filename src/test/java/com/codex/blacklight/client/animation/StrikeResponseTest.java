package com.codex.blacklight.client.animation;

import com.codex.blacklight.animation.BlacklightPose;
import com.codex.blacklight.animation.BlacklightSkeleton;
import com.codex.blacklight.combat.WeaponMove;
import com.codex.blacklight.combat.WeaponVisual;
import org.junit.jupiter.api.Test;
import com.codex.blacklight.combat.FleshStrike;
import com.codex.blacklight.combat.HullImpact;
import com.codex.blacklight.network.PhysicalFeedbackPayload.Effect;
import static com.codex.blacklight.combat.WeaponMove.*;
import static org.junit.jupiter.api.Assertions.*;

class StrikeResponseTest {
    @Test void aLateBurstHasWeightButNeverPullsTheCurrentHand() {
        for (Effect e : Effect.values()) {
            if (e == e.pattern()) continue;
            assertTrue(e.combatImpact());
            assertSame(e.pattern(), e.pattern().pattern());
            assertEquals(0, e.lateralSign());
            for (WeaponMove m : values()) assertFalse(StrikeResponse.matches(m, e));
        }
        assertSame(Effect.HAMMER_SLAM, Effect.REMOTE_SLAM.pattern());
        assertSame(Effect.HAMMER_IMPACT, Effect.HOST_RUPTURE.pattern());
        assertSame(Effect.HAMMER_IMPACT, Effect.HULL_BLOCK.pattern());
        assertSame(Effect.MUSCLE_IMPACT, Effect.HULL_BODY.pattern());
        assertSame(Effect.WHIP_RETURN_SNAP, Effect.WEB_PULL.pattern());
        assertSame(Effect.WHIP_SNAP, Effect.WEB_TEAR.pattern());
        assertTrue(StrikeResponse.matches(HAMMER_JAB_CHARGED, Effect.HAMMER_IMPACT));
        assertTrue(StrikeResponse.matches(AIR_AUTO4, Effect.HAMMER_SLAM));
        assertFalse(StrikeResponse.matches(CLAW_AUTO1, Effect.HAMMER_SLAM));
        assertFalse(StrikeResponse.matches(BLADE_CUT, Effect.WHIP_SNAP));
    }
    @Test void impactReceiptsMatchTheLimbThatStruck() {
        assertTrue(StrikeResponse.matches(BLADE_CUT, FleshStrike.EDGE));
        assertTrue(StrikeResponse.matches(BLADE_CUT, FleshStrike.FIST));
        assertTrue(StrikeResponse.matches(CLAW_AUTO1, FleshStrike.FIST));
        assertTrue(StrikeResponse.matches(MUSCLE_CROSS, FleshStrike.FIST));
        assertTrue(StrikeResponse.matches(AIR_AUTO1, FleshStrike.MUSCLE));
        assertFalse(StrikeResponse.matches(HAMMER_HOOK, FleshStrike.EDGE));
        assertFalse(StrikeResponse.matches(CLAW_AUTO1, FleshStrike.GENERIC));
        assertFalse(StrikeResponse.matches(BLADE_RETURN, FleshStrike.LASH));
        assertTrue(HullImpact.HAMMER.matches(HAMMER_JAB));
        assertFalse(HullImpact.HAMMER.matches(CLAW_AUTO1));
        assertFalse(HullImpact.SPIKE.matches(CLAW_GROUNDSPIKE));
        assertFalse(HullImpact.THROWN_BODY.matches(AIR_AUTO1));
        assertFalse(HullImpact.THROWN_BLOCK.matches(HAMMER_HOOK));
    }

    private StrikeResponse.Contact hit(WeaponMove m) {
        return new StrikeResponse.Contact(m,100,107,.98F,Float.NaN,false);
    }
    @Test void actorContactDoesNotLeakIntoAReplacementOrACharge() {
        var c=hit(HAMMER_JAB);
        assertTrue(c.matches(new WeaponVisual(c.move().ordinal(),103,0)));
        assertFalse(c.matches(new WeaponVisual(c.move().ordinal(),122,0)));
        assertFalse(c.matches(new WeaponVisual(c.move().ordinal(),100,0,true,0)));
        assertFalse(c.matches(new WeaponVisual(HAMMER_HOOK.ordinal(),100,0)));
    }
    @Test void everyClipReturnsExactlyToAuthoredPoseWithoutMovingRoot() {
        for(var m:values())for(boolean view:new boolean[]{false,true}){
            var end=StrikeResponse.length(m);
            for(float phase:new float[]{-.1F,0F,.17F,.33F,.63F,.98F,1F,1.1F}){
                var pose=new BlacklightPose();
                StrikeResponse.layer(pose,hit(m),end*phase,view);
                assertFalse(pose.hasTransform("Root"));
                if(phase<=0||phase>=1)assertTrue(pose.getJointTransformData().isEmpty());
                else {
                    assertTrue(pose.hasTransform("Chest"));
                    for(var entry:pose.getJointTransformData().entrySet()){
                        assertNotNull(BlacklightSkeleton.get().searchJointByName(entry.getKey()));
                        assertEquals(1,entry.getValue().rotation().lengthSquared(),.0001F);
                        assertEquals(0,entry.getValue().translation().lengthSquared());
                    }
                }
            }
        }
    }
    @Test void leadHandDrivesForearmAndTheFirstPersonVersionIsLighter() {
        for(var m:new WeaponMove[]{CLAW_AUTO1,CLAW_AUTO2,HAMMER_JAB,HAMMER_HOOK,MUSCLE_JAB,MUSCLE_CROSS}){
            boolean left=m==CLAW_AUTO2||m==HAMMER_HOOK||m==MUSCLE_CROSS;
            var world=new BlacklightPose();
            var view=new BlacklightPose();
            float peak=StrikeResponse.length(m)*.30F;
            StrikeResponse.layer(world,hit(m),peak,false);
            StrikeResponse.layer(view,hit(m),peak,true);
            assertFalse(world.hasTransform(left?"Hand_R":"Hand_L"));
            assertTrue(world.hasTransform(left?"Hand_L":"Hand_R"));
            var key=left?"Arm_L":"Arm_R";
            float angle=world.get(key).rotation().angle();
            assertTrue(angle>view.get(key).rotation().angle());
            if(m==HAMMER_JAB||m==HAMMER_HOOK){
                double fold=elbow(world,left)-elbow(new BlacklightPose(),left);
                assertTrue(fold>8&&fold<14.5);
            }
        }
    }

    private double elbow(BlacklightPose pose,boolean left) {
        var sk=BlacklightSkeleton.get();
        var bones=sk.getPoseMatrices(pose);
        var a=bones[(left?sk.armL:sk.armR).getId()].getTranslation(new org.joml.Vector3f());
        var b=bones[(left?sk.handL:sk.handR).getId()].getTranslation(new org.joml.Vector3f());
        var c=bones[sk.searchJointByName(left?"Tool_L":"Tool_R").getId()].getTranslation(new org.joml.Vector3f());
        var lower=c.sub(b);
        return Math.toDegrees(lower.angle(b.sub(a)));
    }
    @Test void allAuthoredHammerBendsCompressInTheirExistingPlane() {
        for(var m:new WeaponMove[]{HAMMER_JAB,HAMMER_HOOK,HAMMER_COMBO_C,HAMMER_COMBO_D,HAMMER_DROP}){
            boolean left=StrikeResponse.left(m);
            for(int tick=m.start;tick<m.end;tick++){
                var pose=com.codex.blacklight.animation.MotionLibrary.pose(m.id,tick/20F,false);
                double before=elbow(pose,left);
                StrikeResponse.flex(pose,left,.18F);
                double after=elbow(pose,left);
                assertTrue(after>=before-.05 && after-before<10.5,m+" "+tick+" "+before+" -> "+after);
                if(before<140)assertEquals(Math.toDegrees(.18),after-before,.15);
            }
        }
    }
}
