package com.codex.blacklight.firearms;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FirearmAimTest {
    private static final Vec3 FORWARD = new Vec3(0, 0, 1);

    @Test void manualTurnOverridesAnOffscreenLock() {
        assertTrue(FirearmAim.insideLockCone(FORWARD, new Vec3(6, 0, 10)));
        assertFalse(FirearmAim.insideLockCone(FORWARD, new Vec3(8, 0, 10)));
        assertFalse(FirearmAim.insideLockCone(FORWARD, new Vec3(0, 8, 10)));
        assertFalse(FirearmAim.insideLockCone(FORWARD, new Vec3(-10, 0, 0)));
        assertFalse(FirearmAim.insideLockCone(FORWARD, FORWARD.scale(-1)));
    }

    @Test void gateIsAngularAndRejectsInvalidInput() {
        assertTrue(FirearmAim.insideLockCone(FORWARD.scale(2), new Vec3(1, 1, 3)));
        assertTrue(FirearmAim.insideLockCone(FORWARD, new Vec3(100, 100, 300)));
        assertFalse(FirearmAim.insideLockCone(FORWARD, Vec3.ZERO));
        assertFalse(FirearmAim.insideLockCone(Vec3.ZERO, FORWARD));
        assertFalse(FirearmAim.insideLockCone(FORWARD, new Vec3(0, 0, Double.NaN)));
        assertFalse(FirearmAim.insideLockCone(FORWARD, new Vec3(0, 0, Double.POSITIVE_INFINITY)));
    }
}
