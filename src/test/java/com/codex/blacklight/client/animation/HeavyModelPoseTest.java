package com.codex.blacklight.client.animation;

import com.codex.blacklight.combat.HeavyConsumeMove;
import net.minecraft.client.model.IronGolemModel;
import net.minecraft.client.model.RavagerModel;
import net.minecraft.client.model.WardenModel;
import net.minecraft.client.model.geom.ModelPart;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HeavyModelPoseTest {
    private static Matrix4f matrix(ModelPart p) {
        return new Matrix4f().translation(p.x, p.y, p.z).rotateZYX(p.zRot, p.yRot, p.xRot);
    }

    @Test void golemShouldersStayAtTheirOwnSocketsEvenWhileArmsSweep() {
        var root = IronGolemModel.createBodyLayer().bakeRoot();
        ModelPart torso = root.getChild("body");
        for (var move : HeavyConsumeMove.values()) {
            for (float t = 0; t <= 49; t += .5F) {
                root.getAllParts().forEach(ModelPart::resetPose);
                var pose = new HeavyModelPose(HeavyReceiverMotion.sample(move, t), 180);
                assertTrue(pose.articulate(root, true, false));
                for (int sign : new int[]{1, -1}) {
                    var arm = root.getChild(sign > 0 ? "left_arm" : "right_arm");
                    var at = new Vector3f(sign*11, 0, 0);
                    var socket = matrix(torso).transformPosition(new Vector3f(at));
                    var shoulder = matrix(arm).transformPosition(at);
                    assertTrue(shoulder.distance(socket) < .002F, () -> move + " gap=" + shoulder.distance(socket));
                }
            }
        }
    }

    @Test void nestedWardenHeadAndArmsAreNotMovedTwice() {
        var model = WardenModel.createBodyLayer().bakeRoot();
        var root = model.getChild("bone");
        var body = root.getChild("body");
        var head = body.getChild("head");
        var left = body.getChild("left_arm");
        var pose = new HeavyModelPose(HeavyReceiverMotion.sample(HeavyConsumeMove.RAKE, 17), 90);
        assertTrue(pose.articulate(model, false, false));
        assertEquals(head.getInitialPose().y, head.y);
        assertEquals(left.getInitialPose().x, left.x);
        assertTrue(Math.abs(body.yRot) > .15F && Math.abs(left.zRot) > .1F);
        assertTrue(Math.abs(head.xRot) + Math.abs(head.yRot) > .1F);
        assertNotEquals(root.getChild("left_leg").xRot, root.getChild("right_leg").xRot);
    }

    @Test void ravagerJawAndHoovesFollowTheNeckWithoutCrossing() {
        var root = RavagerModel.createBodyLayer().bakeRoot();
        var neck = root.getChild("neck");
        var head = neck.getChild("head");
        for (var move : HeavyConsumeMove.values()) {
            for (int t = 0; t < 43; t++) {
                root.getAllParts().forEach(ModelPart::resetPose);
                assertTrue(new HeavyModelPose(HeavyReceiverMotion.sample(move, t), 180)
                        .articulate(root, false, true));
                for (var leg : new String[]{"left_", "right_"}) {
                    var a = matrix(root.getChild(leg+"front_leg")).transformPosition(new Vector3f(0,37,0));
                    var b = matrix(root.getChild(leg+"hind_leg")).transformPosition(new Vector3f(0,37,0));
                    assertTrue(a.z + 4 < b.z, () -> move + " forefoot overtook the hind foot");
                    assertTrue(a.y <= 24.001F && b.y <= 24.001F);
                }
                if (t == 18) assertTrue(head.getChild("mouth").xRot > .35F);
            }
        }
    }

    @Test void receiverBendsTowardsTheGrabAndUnknownRigsCanFallBack() {
        var r = HeavyReceiverMotion.sample(HeavyConsumeMove.PRESS, 33);
        var left = IronGolemModel.createBodyLayer().bakeRoot();
        var right = IronGolemModel.createBodyLayer().bakeRoot();
        assertTrue(new HeavyModelPose(r, -90).articulate(left, true, false));
        assertTrue(new HeavyModelPose(r, 90).articulate(right, true, false));
        assertEquals(left.getChild("body").zRot, -right.getChild("body").zRot, .001F);
        assertFalse(new HeavyModelPose(r, 0).articulate(left.getChild("head"), false, false));
    }
}
