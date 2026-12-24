package com.codex.blacklight.client.renderer;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FirstPersonTracerTest {
    @Test void handProjectionMatchesBothShouldersBeforeAiming(){
        Vec3 forward=new Vec3(0,0,1), left=new Vec3(1,0,0), up=new Vec3(0,1,0);
        for(double x:new double[]{-.21,.21}){
            var v=AutomaticTracer.barrelRay(forward,left,up,x,-.14);
            assertEquals(x,-v.x/v.z,1.e-6);
            assertEquals(-.14,v.y/v.z,1.e-6);
        }
        assertNull(AutomaticTracer.barrelRay(forward,left,up,1,.2));
        assertNull(AutomaticTracer.barrelRay(forward,left,up,0,Double.NaN));
    }

    @Test void nearViewReleasesTailAfterFlashAndRetainsImpact(){
        var shot=AutomaticTracer.sample(2,35,1.22);
        assertEquals(0,AutomaticTracer.rear(shot,true));
        assertTrue(AutomaticTracer.rear(shot,false)>0);
        var fading=AutomaticTracer.sample(2,35,2.42);
        assertEquals(AutomaticTracer.rear(fading,false),AutomaticTracer.rear(fading,true));
        assertEquals(35,fading.head());
        assertTrue(fading.back()<fading.head());
    }
}
