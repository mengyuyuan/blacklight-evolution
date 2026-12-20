package com.codex.blacklight.combat;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HunterSeparationTest {
    @Test void lockedThroughFrame67ThenFollowTheGrappleOffset() {
        var base = new Vec3(31, 70.5, -77);
        for (float yaw : new float[]{-180, -53, 0, 90, 145}) {
            var forward = Vec3.directionFromRotation(0, yaw);
            assertEquals(base, HunterConsume.withdraw(base, yaw, 67F / 30F));
            double previous = 0;
            for (int i=1; i<=64; i++) {
                var delta = base.subtract(HunterConsume.withdraw(base, yaw, (67 + i/8F) / 30F));
                assertEquals(0, delta.y);
                assertTrue(delta.dot(forward) > previous);
                previous = delta.dot(forward);
            }
            var end = HunterConsume.withdraw(base, yaw, HunterConsume.COMPLETE_SECONDS);
            assertEquals(.600 * .875 * .9375, previous, .0001);
            assertEquals(.039 * .875 * .9375, end.subtract(base).dot(new Vec3(-forward.z, 0, forward.x)), .0001);
            assertEquals(end, HunterConsume.withdraw(base, yaw, 15));
        }
    }
}
