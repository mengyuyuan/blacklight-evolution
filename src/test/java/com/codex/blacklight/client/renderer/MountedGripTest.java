package com.codex.blacklight.client.renderer;

import com.codex.blacklight.power.PowerForm;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MountedGripTest {
    @Test void skippingTheWholeStrikeCanResumeDuringPressureOnly() {
        var window = new MountedConsumeWound.ContactWindow();
        assertFalse(window.allow(-.26, .2f));
        assertTrue(window.allow(-.2, .30f)); // the wind-up does not consume the hit
        assertTrue(window.allow(.48, .55f));
        assertTrue(window.allow(.49, .56f));
        assertFalse(window.allow(.50, .56f));
        assertTrue(new MountedConsumeWound.ContactWindow().allow(.48, .67f));
        assertFalse(new MountedConsumeWound.ContactWindow().allow(.50, .72f));
        assertFalse(new MountedConsumeWound.ContactWindow().allow(.80, .53f));
    }

    @Test void aVisibleMissCannotHitDuringWithdrawal() {
        var window = new MountedConsumeWound.ContactWindow();
        assertTrue(window.allow(0, .42f));
        assertTrue(window.allow(.34, .51f));
        assertFalse(window.allow(.35, .52f));
        assertFalse(window.allow(.40, .54f));
    }

    @Test void tendrilsPullOppositeFlanksInAndTwistBeforeReleasing() {
        var kind = MountedSurfaceResponse.of(PowerForm.TENDRILS, false, 0);
        assertSame(MountedSurfaceResponse.TENDRILS, kind);
        assertSame(MountedSurfaceResponse.HUNTER_CLAMP, MountedSurfaceResponse.of(PowerForm.TENDRILS, true, 0));
        Vec3 normal = new Vec3(0,0,1), tangent = new Vec3(0,1,0);
        var right = kind.delta(new Vec3(.15,0,0), Vec3.ZERO, normal, tangent, .3, 3);
        var left = kind.delta(new Vec3(-.15,0,0), Vec3.ZERO, normal, tangent, .3, 3);
        assertTrue(left.x > 0 && right.x < 0);
        assertTrue(left.y < 0 && right.y > 0);
        assertTrue(kind.delta(Vec3.ZERO, Vec3.ZERO, normal, tangent, .3, 0).z > 0);
        assertTrue(left.z < 0 && right.z < 0);
        assertEquals(Vec3.ZERO,kind.delta(Vec3.ZERO,Vec3.ZERO,normal,tangent,.3,8));
    }
}
