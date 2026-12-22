package com.codex.blacklight.military.aircraft;

import com.codex.blacklight.military.UavFlightMotion;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HelicopterMotionLoadTest {
    private static float land(double descent){
        var m=new HelicopterMotion();
        for(int i=0;i<=12;i++){
            m.sample(1,false,i>=10,0,0,0,100+(12-i)*descent,0,0);
            assertEquals(0,m.heave(1),1e-7,"wait for the actual touchdown");
        }
        float low=0;
        for(int i=0;i<36;i++){
            float old=m.heave(1);
            m.sample(1,false,true,0,0,0,100,0,0);
            assertEquals(i==0,m.touchdown()>.1f,"only one gear sound");
            assertEquals(old,m.heave(0),1e-7);
            low=Math.min(low,m.heave(1));
            double a=m.nose(1);
            // Gear compression absorbs the cabin motion at each axle.
            for(boolean front:new boolean[]{true,false}){
                double z=front?2.325:-1.79;
                assertEquals(0,m.heave(1)+Math.cos(a)*m.gear(1,front)/16-z*Math.sin(a),.0006);
            }
            if(i==2)assertTrue(m.gear(1,true)>m.gear(1,false));
        }
        assertEquals(0,m.heave(1),.0001);
        assertEquals(0,m.nose(1),.0001);
        return low;
    }

    @Test void hardTouchdownUsesBothStrutsAndRetainsPreContactSinkSpeed(){
        float hard=land(.21),soft=land(.055);
        assertTrue(hard<2*soft&&hard<-.055&&soft<0);
    }

    @Test void takeoffAccelerationAndBrakingTiltForwardAndBackWithoutTeleportKick(){
        var m=new HelicopterMotion();
        for(int i=0;i<12;i++)m.sample(1,false,false,0,0,i*.34,110,0,90);
        assertTrue(m.nose(1)>.008);
        float previous=m.nose(1);
        for(int i=0;i<5;i++)m.sample(1,false,false,0,0,11*.34,110,0,90);
        assertTrue(m.nose(1)<previous);
        m.sample(1,false,true,0,0,100,30,50,0);
        assertEquals(0,m.heave(1),1e-6);
        assertEquals(0,m.nose(1),1e-6);
    }

    @Test void hoveringDroneChecksItsMomentumAndSettlesWithoutMovingItsSight(){
        var drone=new UavFlightMotion();
        var direction=new Vec3(2,-3,2);
        for(int i=0;i<35;i++)drone.tick(i,true,0,new Vec3(i*.14,4,i*.21),direction);
        assertTrue(drone.roll(1)>.06&&drone.pitch(1)<-.08);
        float aim=drone.pan(1);
        double forward=0,side=0;
        for(int i=35;i<78;i++){
            drone.tick(i,true,0,new Vec3(34*.14,4,34*.21),direction);
            forward=Math.max(forward,drone.pitch(1));
            side=Math.min(side,drone.roll(1));
            assertEquals(aim,drone.pan(1),.0001);
        }
        assertTrue(forward>.012&&side<-.012);
        assertEquals(0,drone.pitch(1),.001);
        assertEquals(0,drone.roll(1),.001);
    }
}
