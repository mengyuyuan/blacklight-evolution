package com.codex.blacklight.client.renderer;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class PhysicsDeathBridgeTest {
    @Test void allowPacketsAndOneFrameBeforeReleasingOriginalDeath() {
        assertFalse(PhysicsDeathBridge.ready(0,false));
        assertFalse(PhysicsDeathBridge.ready(1,false));
        assertTrue(PhysicsDeathBridge.ready(2,false));
        assertFalse(PhysicsDeathBridge.ready(2,true));
        assertTrue(PhysicsDeathBridge.ready(6,true));
    }
}
