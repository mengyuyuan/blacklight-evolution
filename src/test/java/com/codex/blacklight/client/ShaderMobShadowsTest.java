package com.codex.blacklight.client;

import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ShaderMobShadowsTest {
    private final AABB box=new AABB(-1,0,-1,1,2,1);

    @Test void packDefaultAndUnknownViewsNeverLimitShadows() {
        assertFalse(ShaderMobShadows.outside(box,100,6,2,0));
        assertFalse(ShaderMobShadows.outside(box,Double.NaN,0,0,16));
        assertFalse(ShaderMobShadows.outside(box,1,Double.POSITIVE_INFINITY,0,16));
    }

    @Test void useNearestPointInThreeDimensions() {
        assertFalse(ShaderMobShadows.outside(box,17,1,0,16));
        assertTrue(ShaderMobShadows.outside(box,-17.01,2,0,16));
        assertFalse(ShaderMobShadows.outside(box,4,6,0,5));
        assertTrue(ShaderMobShadows.outside(box,4,6,-2,5));
        assertFalse(ShaderMobShadows.outside(box,0,1,0,1));
        assertTrue(ShaderMobShadows.outside(box,0,-16.01,0,16));
    }

    @Test void preserveLargeSilhouettes() {
        assertFalse(ShaderMobShadows.outside(new AABB(0,0,0,3,2,1),90,0,0,8));
        assertFalse(ShaderMobShadows.outside(new AABB(0,0,0,2,4,1),90,0,0,8));
        assertFalse(ShaderMobShadows.outside(new AABB(0,0,0,1,2,3),90,0,0,8));
    }
}
