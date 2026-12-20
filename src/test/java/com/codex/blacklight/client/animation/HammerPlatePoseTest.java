package com.codex.blacklight.client.animation;

import com.codex.blacklight.animation.BlacklightSkeleton;
import com.codex.blacklight.animation.MotionLibrary;
import com.codex.blacklight.combat.HullImpact;
import com.codex.blacklight.combat.WeaponMove;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HammerPlatePoseTest {
    @Test void allDirectHammerMovesSettleIntoTheCurrentGait() {
        var rig=BlacklightSkeleton.get();
        var guard=MotionLibrary.pose("basic_walk",.31F,true);
        int moves=0;
        for (var move:WeaponMove.values()) {
            if (!HullImpact.brace(move)) continue;
            moves++;
            for (double time=0;time<=11;time+=.5) {
                var pose=HammerPlatePose.brace(move,time,new Vector3f(.19F,1.35F,-1),guard);
                assertTrue(rig.getBoundTransformFor(pose,rig.handR).isFinite());
                assertTrue(rig.getBoundTransformFor(pose,rig.handL).isFinite());
                assertTrue(rig.getBoundTransformFor(pose,rig.torso).isFinite());
            }
            assertSame(guard,HammerPlatePose.brace(move,15,new Vector3f(0,.7F,-1),guard));
        }
        assertEquals(8,moves);
    }

    @Test void aLowerPanelPullsTheLeadingFistDownWithoutTheFloorPose() {
        var rig=BlacklightSkeleton.get();
        var guard=MotionLibrary.pose("basic_idle",0,true);
        var move=WeaponMove.HAMMER_JAB;
        var high=HammerPlatePose.brace(move,1,new Vector3f(.23F,1.5F,-1.15F),guard);
        var low=HammerPlatePose.brace(move,1,new Vector3f(.23F,.56F,-1.15F),guard);
        float lowY=rig.getBoundTransformFor(low,rig.handR).m31();
        assertTrue(rig.getBoundTransformFor(high,rig.handR).m31()>lowY+.1F);
        assertTrue(lowY>.25F);
        var planted=HammerPlatePose.brace(move,6,new Vector3f(.23F,1.5F,-1.15F),guard);
        assertTrue(rig.getBoundTransformFor(planted,rig.head).m31()>1.02F);
    }
}
