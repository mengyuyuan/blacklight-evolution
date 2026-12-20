package com.codex.blacklight.client.renderer;

import com.codex.blacklight.combat.HunterConsume;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HunterReturnTest {
    @Test void theShellFlowsFromGripToChestWithoutCracksOrEarlyDisappearance() {
        var grip = new Vector3f(0,1.6F,0);
        var chest = new Vector3f(0,1.2F,-.7F);
        var near = new Vector3f(.3F,1.6F,0);
        var far = new Vector3f(3,1.6F,0);
        float previous = 3;
        for (int tick=0; tick<=51; tick++) {
            var flow = new HunterReturn(grip, chest, 3, HunterConsume.returnFraction(tick/20F));
            var a = flow.pull(near, new Vector3f());
            var b = flow.pull(far, new Vector3f());
            assertTrue(b.x <= previous);
            previous = b.x;
            var seam = new Vector3f(near);
            assertEquals(a, flow.pull(seam, seam));
            if (tick <= 30) assertEquals(near, a);
            if (tick == 37) {
                assertTrue(a.x < near.x);
                assertEquals(far, b);
            }
            if (tick == 47) assertTrue(b.distance(chest) > .1);
            if (tick >= 50) {
                assertEquals(chest, a);
                assertEquals(chest, b);
            }
        }
    }
}
