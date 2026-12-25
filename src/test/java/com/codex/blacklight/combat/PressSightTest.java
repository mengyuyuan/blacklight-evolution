package com.codex.blacklight.combat;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PressSightTest {
    @Test void keepsDifferentEyesAndInterpolatedPanelsSeparate() {
        Vec3 camera = new Vec3(0, 2, -3), site = new Vec3(1, 1, 22);
        int[] calls = {0};
        var shot = new PressSight(camera, Vec3.ZERO, (origin,point) -> {
            calls[0]++;
            return origin.equals(camera) || point.z > 22;
        });
        assertTrue(shot.camera(site));
        assertFalse(shot.eye(site));
        assertFalse(shot.eye(new Vec3(1,1,22)));
        assertTrue(shot.camera(site));
        assertTrue(shot.eye(site.add(0,0,.01)));
        assertEquals(3, calls[0]);
        assertEquals(3, shot.rays());
        var next = new PressSight(camera, Vec3.ZERO, (a,b) -> true);
        assertTrue(next.eye(site));
    }
    @Test void coincidentCameraAndEyesShareOnlyTheSameRay() {
        var sight = new PressSight(Vec3.ZERO,new Vec3(0,0,0),(a,b) -> true);
        assertTrue(sight.camera(new Vec3(1,2,3)));
        assertTrue(sight.eye(new Vec3(1,2,3)));
        assertEquals(1,sight.rays());
    }
}
