package com.codex.blacklight.infection;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HiveSupportTest {
    @Test void onlySmallVerticalGravityStepsQualify(){
        assertTrue(HiveSupport.restingStep(new Vec3(0,-.0784000015258789,0)));
        assertFalse(HiveSupport.restingStep(Vec3.ZERO));
        assertFalse(HiveSupport.restingStep(new Vec3(1e-9,-.08,0)));
        assertFalse(HiveSupport.restingStep(new Vec3(0,-.08,-1e-9)));
        assertFalse(HiveSupport.restingStep(new Vec3(0,.01,0)));
        assertFalse(HiveSupport.restingStep(new Vec3(0,-.11,0)));
        assertFalse(HiveSupport.restingStep(new Vec3(0,Double.NaN,0)));
    }

    @Test void requireExactContactAndUnambiguousFloorAcrossNegativeCoordinates(){
        var box=new AABB(-6.5,9,-4.5,-.5,14,1.5);
        var floor=new BlockPos(-4,8,-2);
        assertTrue(HiveSupport.centered(box,floor));
        assertFalse(HiveSupport.centered(box.move(.5,0,0),floor));
        assertFalse(HiveSupport.centered(box.move(0,0,-.5),floor));
        assertFalse(HiveSupport.centered(box.move(0,.000001,0),floor));
        assertFalse(HiveSupport.centered(box.move(0,-.5,0),floor));
        assertFalse(HiveSupport.centered(box,floor.east()));
    }
}
