package com.codex.blacklight.client.animation;

import com.codex.blacklight.animation.BlacklightPose;
import com.codex.blacklight.animation.BlacklightSkeleton;
import com.codex.blacklight.combat.HeavyConsumeMove;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static com.codex.blacklight.combat.HeavyConsumeMove.*;
import static org.junit.jupiter.api.Assertions.*;

class HeavyPairPoseTest {
    private static Vector3f point(BlacklightPose pose, String name, float length) {
        var rig = BlacklightSkeleton.get();
        return rig.getBoundTransformFor(pose, rig.searchJointByName(name)).transformPosition(new Vector3f(0, length, 0));
    }

    @Test void hipsClearFloorAndFeetStayPlantedAcrossShellHeights() {
        for (var move : values()) {
            if (move == ORIGINAL) continue;
            for (float h : new float[]{.55F, 1.12F, 1.88F}) {
                for (int i = 0; i <= 100; i++) {
                    float tick = i*.5F;
                    var pose = HeavyPairPose.sample(move, tick, .79F, h);
                    var action = new HeavyAction(move, tick);
                    for (var side : List.of("L", "R")) {
                        var hip = point(pose, "Thigh_" + side, 0);
                        var knee = point(pose, "Leg_" + side, 0);
                        var sole = point(pose, "Leg_" + side, .375F);
                        var desired = side.equals("L") ? action.footL : action.footR;
                        assertEquals(.375F, hip.distance(knee), .0001F);
                        assertEquals(.375F, knee.distance(sole), .0001F);
                        assertTrue(sole.y > -.01F, () -> move+" below floor at "+tick+" "+sole);
                        if (desired.y == 0) assertTrue(sole.distance(desired) < .008F,
                                () -> move+" "+side+" floating at "+tick+" h="+h+" "+sole);
                    }
                }
            }
        }
    }

    @Test void distinctSilhouettesAndNoPopWhenReceiverDisappears() {
        var paths = new ArrayList<List<Vector3f>>();
        for (var move : values()) {
            if (move == ORIGINAL) continue;
            var path = new ArrayList<Vector3f>();
            for (float tick : new float[]{7, 13, 21, 25, 30, 39, 44, 50, 59}) {
                var pose = HeavyPairPose.sample(move, tick, .70F, 1.18F);
                for (String joint : List.of("Chest","Head","Tool_L","Tool_R","Leg_L","Leg_R")) {
                    var p = point(pose, joint, 0);
                    assertTrue(p.isFinite());
                    path.add(p);
                }
            }
            for (var prior : paths) {
                float separation = 0;
                for (int j = 0; j < path.size(); j++) separation += path.get(j).distance(prior.get(j));
                assertTrue(separation > 2F);
            }
            paths.add(path);
            var last = HeavyPairPose.sample(move, 49.99F, 1.15F, 1.92F);
            var free = HeavyPairPose.sample(move, 50, .72F, 1.12F);
            for (String joint : List.of("Head","Chest","Tool_L","Tool_R","Leg_L","Leg_R")) {
                assertTrue(point(last, joint, 0).distance(point(free, joint, 0)) < .01F);
            }
        }
    }

    @Test void impactsHaveOpposingDirectionsAndRelease() {
        assertTrue(HeavyPairPose.reaction(CRUSH, 15).lift() < 0);
        assertTrue(HeavyPairPose.reaction(CRUSH, 32).lift() > .6F);
        assertTrue(HeavyPairPose.reaction(KNEE, 32).lift() < 0);
        assertTrue(HeavyPairPose.reaction(RAKE, 15).turn() < 0);
        assertTrue(HeavyPairPose.reaction(RAKE, 32).turn() > 0);
        for (var move : HeavyConsumeMove.values()) {
            assertEquals(0, HeavyPairPose.reaction(move, 0).brace());
            assertEquals(1, HeavyPairPose.reaction(move, 50).release());
        }
    }
}
