package com.codex.blacklight.combat;

import com.codex.blacklight.power.PowerForm;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HeavyConsumeTest {
    @Test void grabStaysOnTheNearSideEvenWhenCrossingTheYawSeam() {
        Vec3 center = new Vec3(380, 76, -2);
        for (int angle = -360; angle <= 360; angle += 15) {
            Vec3 approach = Vec3.directionFromRotation(0, angle);
            Vec3 player = center.subtract(approach.scale(2.8));
            float facing = HeavyConsume.approach(player, center, 0);
            double radius = HeavyConsume.reach(2.1F, true, facing);
            Vec3 offset = center.subtract(HeavyConsume.stance(center, facing, radius));
            assertEquals(radius + .50, offset.dot(approach), .001);
            assertEquals(0, offset.y, 1e-7);
            assertTrue(offset.length() < 2.8);
        }
        assertEquals(112F, HeavyConsume.approach(center, center, 112F));
        assertTrue(HeavyConsume.reach(2.1F, true, 180) > HeavyConsume.reach(2.1F, true, 0));
        assertTrue(HeavyConsume.reach(2.1F, true, 0) > HeavyConsume.reach(2.1F, true, 90));
        assertEquals(1.25, HeavyConsume.reach(2.5F, false, 90));
    }

    @Test void allWeaponPosesMeetTheExistingDamageBeatsAndFinishOnTime() {
        for (var form : new PowerForm[]{PowerForm.NONE, PowerForm.BLADE, PowerForm.CLAWS,
                PowerForm.WHIPFIST, PowerForm.HAMMERFISTS, PowerForm.MUSCLE_MASS}) {
            float[] beats = ConsumeSequence.mountedBeatFractions(form);
            assertEquals(1, HeavyConsume.stroke(form, beats[0]).brace(), 1e-5);
            assertEquals(1, HeavyConsume.stroke(form, beats[1]).drive(), 1e-5);
            assertEquals(0, HeavyConsume.stroke(form, beats[1]).wind(), 1e-5);
            assertEquals(1, HeavyConsume.stroke(form, beats[2]).pull(), 1e-5);
            assertEquals(1, HeavyConsume.stroke(form, .88F).release(), 1e-5);
        }
    }
}
