package com.codex.blacklight.military.aircraft;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HelicopterMotionTest {
    @Test void reversingDoorsDoNotJumpAndTheShutPositionIsExact() {
        var motion=new HelicopterMotion();
        for(int i=0;i<7;i++)motion.tick(1,true,false,0,0,0,0);
        assertEquals(.5,motion.door(1),1e-5);
        float at=motion.door(1);
        motion.tick(1,false,false,0,0,0,0);
        assertEquals(at,motion.door(0));
        assertTrue(motion.door(.5f)<at && motion.door(1)<motion.door(.5f));
        for(int i=0;i<14;i++)motion.tick(1,false,false,0,0,0,0);
        assertEquals(0,motion.door(1));
        for(int i=0;i<16;i++)motion.tick(1,true,false,0,0,0,0);
        assertEquals(1,motion.door(1));
    }
    @Test void rotorAndDriveShaftKeepPhaseThroughWrapAndGunCoasts() {
        var m=new HelicopterMotion();
        for(int i=0;i<1200;i++){
            m.tick(1,false,false,0,0,0,0);
            double expected=(i+.25)*1.25;
            assertEquals(Math.cos(expected),Math.cos(m.main(.25f)),1e-5);
            assertEquals(Math.sin(expected*2.1),Math.sin(m.main(.25f)*2.1),1e-5);
        }
        assertEquals(0,m.barrel(1));
        m.cannonShot();
        m.tick(1,false,false,179,3,0,0);
        assertTrue(m.barrel(1)>.3 && m.recoil()>0);
        m.tick(1,false,false,-179,4,0,0);
        assertEquals(HelicopterArmament.TRAVERSE,m.yaw(0),1e-5);
        assertEquals(0,m.yaw(.5f),1e-5,"A chin joint must not interpolate through the cabin");
        assertEquals(-HelicopterArmament.TRAVERSE,m.yaw(1),1e-5);
        for(int i=0;i<52;i++)m.tick(0,false,true,0,0,0,0);
        assertEquals(m.barrel(0),m.barrel(1),.0001);
        assertEquals(0,m.recoil());
        assertEquals(0,m.strut(.75f),.0001);
        m.tick(0,false,true,0,0,.2125,0);
        assertEquals(.5,m.wheels(1)-m.wheels(0),1e-5);
        m.tick(0,false,true,0,0,-.2125,0);
        assertEquals(-.5,m.wheels(1)-m.wheels(0),1e-5);
    }
}
