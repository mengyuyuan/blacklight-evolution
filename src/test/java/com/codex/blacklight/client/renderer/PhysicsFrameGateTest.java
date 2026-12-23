package com.codex.blacklight.client.renderer;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PhysicsFrameGateTest {
    @Test void intactFatalPayloadAlsoGetsARealRenderPass() {
        var gate=new PhysicsDeathBridge.FrameGate(20);
        assertFalse(gate.release(1,false,21));
        assertFalse(gate.release(2,true,22));
        assertFalse(gate.release(7,true,22));
        assertTrue(gate.release(8,true,23));
    }

    @Test void stalledFrameDoesNotConsumeTheCutWindow() {
        var gate = new PhysicsDeathBridge.FrameGate(30);
        for(int age=0; age<=10; age++) assertFalse(gate.release(age,true,30));
        assertTrue(gate.release(11,true,31));
    }
    @Test void framesBeforeTheFatalPayloadDoNotCount() {
        var gate = new PhysicsDeathBridge.FrameGate(0);
        assertFalse(gate.release(1,false,3));
        assertFalse(gate.release(2,true,8));
        assertFalse(gate.release(6,true,8));
        assertTrue(gate.release(7,true,9));
    }
    @Test void unseenMobStillFallsBackBeforeVanillaRemoval() {
        var gate = new PhysicsDeathBridge.FrameGate(1);
        assertFalse(gate.release(2,false,1));
        assertTrue(gate.release(16,true,1));
        var normal = new PhysicsDeathBridge.FrameGate(4);
        assertTrue(normal.release(2,false,5));
    }
}
