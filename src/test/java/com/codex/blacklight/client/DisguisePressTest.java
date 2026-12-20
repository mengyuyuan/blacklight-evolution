package com.codex.blacklight.client;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DisguisePressTest {
    @Test void holdingSevenTicksAlwaysOpensTheWheelExactlyOnce() {
        for (boolean eligible:new boolean[]{true,false}) {
            var gesture=new DisguisePress();
            gesture.begin(eligible);
            for(int i=0;i<6;i++)assertFalse(gesture.tick(true));
            assertTrue(gesture.tick(true));
            assertFalse(gesture.tick(true));
            assertEquals(DisguisePress.Tap.NONE,gesture.release(true,true));
        }
    }

    @Test void shortTapUsesOnlyTheEligibleActionAndRejectsRepeats() {
        var gesture=new DisguisePress();
        gesture.begin(false);
        assertEquals(DisguisePress.Tap.DISGUISE,gesture.release(true,true));
        gesture.begin(true);
        for(int i=0;i<6;i++)assertFalse(gesture.tick(true));
        assertEquals(DisguisePress.Tap.IMPLANT,gesture.release(true,true));
        assertEquals(DisguisePress.Tap.NONE,gesture.release(true,true));
    }

    @Test void losingFocusOrSneakDoesNotTriggerUnintendedDisguise() {
        var gesture=new DisguisePress();
        gesture.begin(true);
        assertFalse(gesture.tick(false));
        assertEquals(DisguisePress.Tap.NONE,gesture.release(true,true));
        gesture.begin(true);
        assertEquals(DisguisePress.Tap.NONE,gesture.release(true,false));
        gesture.begin(false);
        assertEquals(DisguisePress.Tap.NONE,gesture.release(false,true));
    }
}
