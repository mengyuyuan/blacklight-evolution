package com.codex.blacklight.infection;

import java.util.UUID;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PackInterceptTest {
    private final UUID lead = new UUID(0,1), left = new UUID(0,2), right = new UUID(0,3);
    private final Vec3 at = new Vec3(0,64,0);
    private final PackApproach pack = new PackApproach();

    @Test void twoFlanksDoNotPickTheSameExit() {
        assertEquals(0,pack.reserve(lead,0,1,at.add(-9,0,0),at));
        var a=at.add(-6,0,-2);
        var b=at.add(6,0,2);
        int l=pack.reserve(left,0,1,a,at), r=pack.reserve(right,0,-1,b,at);
        assertEquals(-1,l);
        assertEquals(1,r);
        assertTrue(pack.intercept(a,at,l).z < -2);
        assertTrue(pack.intercept(b,at,r).z > 2);
        assertEquals(0,pack.reserve(new UUID(0,4),0,1,b,at));
    }

    @Test void targetMotionIsPredictedOnceAndBounded() {
        var from=at.add(-6,0,0);
        pack.reserve(lead,0,1,from,at);
        var moving=at.add(1,0,0);
        int side=pack.reserve(left,4,-1,from,moving);
        var aim=pack.intercept(from,moving,side);
        assertTrue(aim.x > moving.x);
        assertTrue(aim.distanceTo(from) <= 9.0001);
        var jumped=at.add(10,0,0);
        pack.reserve(lead,8,1,from,jumped);
        assertTrue(pack.intercept(from,jumped,side).x < jumped.x);
        assertNull(pack.intercept(from,at.add(0,5,0),side));
    }

    @Test void expiredRoutesReleaseTheFrameForAnotherPack() {
        pack.reserve(lead,0,1,at.add(-8,0,0),at);
        pack.reserve(left,0,-1,at.add(-8,0,0),at);
        var from=at.add(0,0,-7);
        assertEquals(0,pack.reserve(right,18,1,from,at));
        int side=pack.reserve(left,19,-1,from,at);
        assertTrue(pack.intercept(from,at,side).x > 2);
    }
}
