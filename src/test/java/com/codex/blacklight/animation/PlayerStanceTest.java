package com.codex.blacklight.animation;

import com.codex.blacklight.client.animation.FirstPersonPose;
import com.codex.blacklight.power.PowerForm;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PlayerStanceTest {
    @Test void allHandsUseTheSameLoopAndArmedStridesKeepTheirGrip() {
        assertEquals("basic_idle",PlayerStance.REST);
        assertTrue(MotionLibrary.looping(PlayerStance.REST));
        assertTrue(MotionLibrary.duration(PlayerStance.REST)>1);
        for (PowerForm power:PowerForm.values()) {
            assertEquals(PlayerStance.REST,FirstPersonPose.idle(power));
            String grip=PlayerStance.runningGrip(power);
            assertTrue(MotionLibrary.find(grip).isPresent());
            assertNotEquals("basic_idle_tendril",grip);
            assertFalse(RunningArmLayer.applies(PlayerStance.REST,!grip.equals(PlayerStance.REST)));
        }
        assertEquals("basic_idle_claw",PlayerStance.runningGrip(PowerForm.TENDRILS));
        assertEquals("basic_idle_hammer",PlayerStance.runningGrip(PowerForm.HAMMERFISTS));
    }
}
