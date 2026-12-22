package com.codex.blacklight.military;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class UavFlightMotionTest {
    @Test void opticsAcquireAndStabiliseAndFanLosesPowerOnDeath(){
        var flight=new UavFlightMotion();
        for(int t=0;t<40;t++){
            float prev=flight.pan(1);
            flight.tick(t,true,0,new Vec3(0,0,t*.2),new Vec3(3,-4,3));
            assertEquals(prev,flight.pan(0));
            assertTrue(Math.abs(flight.pan(1)-prev)<.16);
        }
        assertEquals(Math.PI/4,flight.pan(1),1e-4);
        assertTrue(flight.pitch(1)<0 && flight.tilt(1)<-.7);
        for(int i=0;i<20;i++)flight.tick(40+i,false,0,Vec3.ZERO,null);
        assertEquals(flight.fan(0),flight.fan(1));
        assertTrue(Math.abs(flight.tilt(1))<.01);
    }
}
