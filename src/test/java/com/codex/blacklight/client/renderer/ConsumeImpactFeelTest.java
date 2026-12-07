package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.animation.ReceiverModelPose;
import com.codex.blacklight.combat.BruteMountedBody;
import com.codex.blacklight.combat.ConsumeSequence;
import com.codex.blacklight.combat.ConsumeVisual;
import com.codex.blacklight.combat.CreaturePoseTable;
import com.codex.blacklight.power.PowerForm;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ConsumeImpactFeelTest {
    private static int boneIndex(String target) {
        String[] bones = CreaturePoseTable.BRUTE.bones;
        for (int i = 0; i < bones.length; i++) {
            if (target.equals(bones[i])) return i;
        }
        fail("Missing bone in BRUTE table: " + target);
        return -1;
    }

    @Test
    void bruteMountStrugglesDuringHoldAndSnapsAtImpact() {
        int torso = boneIndex("torso");
        int head = boneIndex("head");
        var hold = new ConsumeVisual(1, 100L, 46, PowerForm.CLAWS.ordinal(), ConsumeVisual.MOUNT_HOLD);
        float[][] early = BruteMountedBody.pose(hold, 100L, 0F, 10);
        float[][] later = BruteMountedBody.pose(hold, 104L, 0F, 10);
        assertTrue(Math.abs(early[torso][0] - later[torso][0]) > 0.05F, "Brute torso must buck during MOUNT_HOLD");
        assertTrue(Math.abs(early[head][0] - later[head][0]) > 0.05F, "Brute head must thrash during MOUNT_HOLD");

        var consume = new ConsumeVisual(1, 100L, 46, PowerForm.CLAWS.ordinal(), ConsumeVisual.MOUNT_CONSUME);
        long hitTick = 100L + Math.round(ConsumeSequence.contact(PowerForm.CLAWS, true) * 46F);
        float[][] idle = CreaturePoseTable.BRUTE.sample("idle", 10F % (CreaturePoseTable.BRUTE.seconds("idle") * 20F));
        float[][] impact = BruteMountedBody.pose(consume, hitTick, 0F, 10);
        assertTrue(Math.abs(impact[head][0] - idle[head][0]) > 0.25F, "Brute head must snap on mounted strike");
        assertTrue(Math.abs(impact[torso][0] - idle[torso][0]) > 0.15F, "Brute torso must recoil on mounted strike");
        long climaxTick = 100L + ConsumeSequence.mountedBeatTick(PowerForm.CLAWS, 46, 2);
        float[][] climax = BruteMountedBody.pose(consume, climaxTick, 0F, 10);
        assertTrue(Math.abs(climax[head][0] - idle[head][0]) > 0.35F, "Brute head must recoil sharply on mounted climax");
        assertTrue(Math.abs(climax[torso][0] - idle[torso][0]) > 0.20F, "Brute torso must recoil sharply on mounted climax");
    }

    @Test
    void mountedBeatFractionsProduceThreeEscalatingPulses() {
        for (PowerForm form : new PowerForm[]{PowerForm.NONE, PowerForm.CLAWS, PowerForm.BLADE, PowerForm.HAMMERFISTS, PowerForm.WHIPFIST, PowerForm.MUSCLE_MASS}) {
            float[] beats = ConsumeSequence.mountedBeatFractions(form);
            assertEquals(3, beats.length, form.name());
            assertTrue(beats[0] > 0.10F && beats[0] < beats[1] && beats[1] < beats[2] && beats[2] < 0.85F, form.name());
            float p0 = ConsumeSequence.mountedImpactPulse(form, beats[0]);
            float p1 = ConsumeSequence.mountedImpactPulse(form, beats[1]);
            float p2 = ConsumeSequence.mountedImpactPulse(form, beats[2]);
            assertTrue(p0 > 0.40F && p1 > 0.70F && p2 > 1.00F, form.name());
            assertTrue(p2 > p0, form.name());
        }
    }

    @Test
    void mountedBodyImpactBoostsLargeCreaturesWhileKeepingFeetPlanted() {
        var feet = new Vec3(10, 64, 10);
        var grip = new Vec3(10.8, 66.2, 10.4);
        var lowChest = new Vec3(10.8, 65.2, 10.4);
        for (int stage : new int[]{ConsumeVisual.MOUNT_CONSUME, ConsumeVisual.HUNTER_CONSUME}) {
            var type = ConsumeBodyImpact.stroke("normal", stage);
            var frame = ConsumeBodyImpact.frame(type, 15, -1, 1.6, grip, feet.y, 3.0);
            assertNotNull(frame);
            assertEquals(0, frame.point(feet).distanceTo(feet), 1e-6);
            assertTrue(frame.point(lowChest).distanceTo(lowChest) > 0.08, "Lowered giant torso must react visibly");
        }
    }

    @Test
    void receiverModelPoseMatchesDiverseCreatureBones() {
        assertEquals(0, ReceiverModelPose.joint("Neck"));
        assertEquals(0, ReceiverModelPose.joint("Jaw"));
        assertEquals(1, ReceiverModelPose.joint("Spine"));
        assertEquals(1, ReceiverModelPose.joint("Thorax"));
        assertEquals(3, ReceiverModelPose.joint("LeftWing"));
        assertEquals(2, ReceiverModelPose.joint("RightClaw"));
        assertEquals(6, ReceiverModelPose.joint("Tail1"));
    }

    @Test
    void impactResponseAddsMountedHeavyWhileKeepingLegacyContracts() {
        assertEquals(ConsumeImpactResponse.Impact.MOUNT_HEAVY, ConsumeImpactResponse.profile("mount_heavy", 0));
        for (String legacyNull : new String[]{"normal", "normal_head_stomp", "normal_beatdown"}) {
            assertNull(ConsumeImpactResponse.profile(legacyNull, 0), legacyNull);
        }
        assertNull(ConsumeImpactResponse.profile("muscle_heart", 0));
    }
}
