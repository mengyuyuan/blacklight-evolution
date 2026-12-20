package com.codex.blacklight.client.animation;

import com.codex.blacklight.animation.BlacklightPose;
import com.codex.blacklight.animation.BlacklightSkeleton;
import com.codex.blacklight.client.renderer.MountedConsumeWound.Load;
import com.codex.blacklight.combat.HeavyConsumeMove;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static com.codex.blacklight.combat.HeavyConsumeMove.*;
import static org.junit.jupiter.api.Assertions.*;

class HeavyBraceTest {
    private static Vector3f point(BlacklightPose pose, String bone) {
        var rig=BlacklightSkeleton.get();
        return rig.getBoundTransformFor(pose,rig.searchJointByName(bone)).getTranslation(new Vector3f());
    }

    @Test void counterforceNeedsARealHitAndExpires() {
        for (var move : values()) {
            var pose=new BlacklightPose();
            HeavyBrace.balance(pose,move,13,3,null);
            HeavyBrace.balance(pose,move,13,3,new Load(13,1,true,false,1.1F,.98F));
            HeavyBrace.balance(pose,move,22,3,new Load(13,1,true,false,1.1F,.98F));
            assertTrue(pose.getJointTransformData().isEmpty());
            HeavyBrace.balance(pose,move,14,3,new Load(13,1,true,false,1.1F,.98F));
            assertTrue(pose.orElseEmpty("Chest").rotation().angle()>.01F);
            assertFalse(pose.getJointTransformData().containsKey("Root"));
        }
    }

    @Test void shoulderReactsToTheStrikingSideAndMass() {
        var left=new BlacklightPose();
        var right=new BlacklightPose();
        var heavy=new BlacklightPose();
        HeavyBrace.balance(left,RAKE,31,1,new Load(30,1,false,true,1.1F,.98F));
        HeavyBrace.balance(right,RAKE,31,1,new Load(30,1,true,true,1.1F,.98F));
        HeavyBrace.balance(heavy,RAKE,31,4,new Load(30,1.21F,true,true,1.1F,.98F));
        float a=left.orElseEmpty("Chest").rotation().y;
        float b=right.orElseEmpty("Chest").rotation().y;
        assertEquals(-a,b,1e-5);
        assertTrue(Math.abs(heavy.orElseEmpty("Chest").rotation().y)>Math.abs(b));
    }

    @Test void recoilAndMaulStopNeverMoveTheSupportLegs() {
        for (var move: HeavyConsumeMove.values()) {
            if(move == ORIGINAL) continue;
            for(float t=29.75F;t<40;t+=.25F) {
                var pose=HeavyPairPose.sample(move,t,.98F,1.1F);
                var before=pose.copy();
                HeavyBrace.balance(pose,move,t,3,new Load(30,1.17F,true,true,1.1F,.98F));
                for(var bone : new String[]{"Root","Leg_L","Leg_R"})
                    assertEquals(0,point(pose,bone).distance(point(before,bone)),1e-5,move.name());
                for(var bone : new String[]{"Head","Chest","Tool_R","Tool_L"})
                    assertTrue(point(pose,bone).isFinite());
            }
        }
    }
}
