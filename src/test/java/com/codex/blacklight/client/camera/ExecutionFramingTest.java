package com.codex.blacklight.client.camera;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ExecutionFramingTest {
    @Test void oppositeShoulderKeepsBothBodiesInView(){
        for(double angle:new double[]{.69,.96}){
            var anchor=new Vec3(210202,72,-323342);
            var eye=anchor.add(0,.4,-3.65);
            var left=ExecutionFraming.orbit(anchor,eye,angle);
            var right=ExecutionFraming.orbit(anchor,eye,-angle);
            assertEquals(eye.y,left.y);
            assertEquals(anchor.distanceTo(eye),anchor.distanceTo(left),.0001);
            assertEquals(anchor.x-left.x,right.x-anchor.x,.0001);
            assertTrue(left.x<anchor.x-2 && right.x>anchor.x+2);
            assertEquals(eye,ExecutionFraming.orbit(anchor,eye,0));
        }
    }
}
