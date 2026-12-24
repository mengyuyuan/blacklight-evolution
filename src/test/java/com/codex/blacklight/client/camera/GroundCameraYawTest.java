package com.codex.blacklight.client.camera;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GroundCameraYawTest {
    @Test
    void keepTheGroundInputBasisForStrafingAndBackingUp() {
        for (float forward : new float[]{-1, 0, 1}) {
            for (float left : new float[]{-1, 0, 1}) {
                var orbit = new SourceCameraOrbit();
                assertEquals(left != 0 || forward < 0,
                        orbit.holdGroundYaw("Ground", true, false, forward, left, 0));
            }
        }
    }

    @Test
    void stoppingBetweenStrafingAndDiagonalTravelRetainsTheDisplayedHeading() {
        var orbit = new SourceCameraOrbit();
        orbit.reset(.6F, 15);
        assertTrue(orbit.holdGroundYaw("Ground", true, false, 0, -1, 2.07F));
        assertEquals(2.07F, orbit.controlYaw(), 1E-5F);
        for (int frame = 0; frame < 90; frame++) {
            assertTrue(orbit.holdGroundYaw("Ground", true, false, 0, 0, 1.2F));
        }
        assertTrue(orbit.holdGroundYaw("Ground_Running", true, false, .3F, -.3F, .6F));
        assertEquals(2.07F, orbit.controlYaw(), 1E-5F);
        assertFalse(orbit.holdGroundYaw("Ground", true, false, 1, 0, 4));
        assertFalse(orbit.holdGroundYaw("Ground", true, false, 0, 0, 4));
        assertTrue(orbit.holdGroundYaw("Ground", true, false, -1, 0, -179));
        assertEquals(-179F, orbit.controlYaw(), 1E-5F);
    }

    @Test
    void preserveManualTargetAndAirborneCameraControl() {
        var orbit = new SourceCameraOrbit();
        orbit.input(10, 0);
        assertFalse(orbit.holdGroundYaw("Ground", true, false, 0, 1, 30));
        assertEquals(1.5F, orbit.controlYaw(), 1E-5F);
        orbit.reset(15, 0);
        assertTrue(orbit.holdGroundYaw("Ground", true, false, 0, 1, Float.NaN));
        assertEquals(15F, orbit.controlYaw(), 1E-5F);
        assertFalse(orbit.holdGroundYaw("Ground", true, true, -1, 1, 20));
        assertFalse(orbit.holdGroundYaw("Ground", false, false, 0, 1, 20));
        for (String state : new String[]{"Jump", "WallRun", "Target", "Climb", "Grapple"}) {
            assertFalse(orbit.holdGroundYaw(state, true, false, -1, 1, 20));
        }
        assertTrue(orbit.holdGroundYaw("Ground", true, false, 0, 1, 71));
        orbit.reset(-40, 0);
        assertFalse(orbit.holdGroundYaw("Ground", true, false, 0, 0, 71));
        assertEquals(-40F, orbit.controlYaw(), 1E-5F);
    }
}
