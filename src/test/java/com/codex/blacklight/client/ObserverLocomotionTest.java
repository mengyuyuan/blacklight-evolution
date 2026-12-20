package com.codex.blacklight.client;

import static org.junit.jupiter.api.Assertions.*;
import com.codex.blacklight.movement.LandingImpact;
import com.codex.blacklight.movement.LocomotionPhase;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

class ObserverLocomotionTest {
    @Test void remoteTravelCanStartAndStopWithLocalControlsLocked() {
        boolean moving = PrototypeAnimationController.movingForGait(false, false, 0, .25);
        assertTrue(moving);
        assertEquals(LocomotionPhase.START, LocomotionPhase.resolve(false, true, 0, moving,
                true, false, false, LandingImpact.Strength.NONE));
        assertFalse(PrototypeAnimationController.movingForGait(false, true, 0, 0));
        assertFalse(PrototypeAnimationController.movingForGait(false, false, 3, .25));
        assertFalse(PrototypeAnimationController.movingForGait(true, false, 0, .25));
        assertTrue(PrototypeAnimationController.movingForGait(true, true, 0, 0));
    }

    @Test void observerPassPrecedesAllLocalMovementOwners() throws IOException {
        // Check the actual registered event, including the Forge END-phase guard.
        var events = new ClassNode();
        try (var in = getClass().getResourceAsStream("ClientMovementEvents.class")) {
            assertNotNull(in);
            new ClassReader(in).accept(events, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        var tick = events.methods.stream().filter(m -> m.name.equals("onClientTick")).findFirst().orElseThrow();
        int passes = 0;
        int owners = 0;
        for (var instruction : tick.instructions) {
            if (!(instruction instanceof MethodInsnNode call)) continue;
            if (call.owner.endsWith("/PrototypeAnimationController") && call.name.equals("tickObservers"))
                passes++;
            if (call.owner.endsWith("/DisguiseSystem") || call.owner.endsWith("/BiomassSystem")
                    || call.owner.endsWith("/ConsumeVisual") || call.owner.endsWith("/ClientWingFlight")) {
                assertEquals(1, passes, call.owner);
                owners++;
            }
        }
        assertTrue(owners > 0);
        assertEquals(1, passes);
    }
}
