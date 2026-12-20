package com.codex.blacklight.client.animation;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FirstPersonHunterGripTest {
    @Test void bothHandsFollowTheirOwnSourceGripAndReleaseWithoutASnap() {
        var grip = FirstPersonHunterGrip.sample(20F / 30F);
        assertTrue(grip.right().x() < -.25F && grip.right().z() < grip.left().z() - .09F);
        assertTrue(grip.right().y() > grip.left().y() + .08F);
        var windup = FirstPersonHunterGrip.sample(8F / 30F);
        assertTrue(windup.left().z() < windup.right().z());
        var pull = FirstPersonHunterGrip.sample(60F / 30F);
        assertTrue(pull.right().y() > grip.right().y());
        assertTrue(pull.right().z() > grip.right().z());
        var first = FirstPersonHunterGrip.sample(0);
        var last = FirstPersonHunterGrip.sample(2.5F);
        assertEquals(first, last);
        assertEquals(0F, last.right().y());
        assertTrue(last.left().y() < -.5F);
    }
}
