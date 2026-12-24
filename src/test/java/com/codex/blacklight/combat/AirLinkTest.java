package com.codex.blacklight.combat;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AirLinkTest {
    private static final Vec3 FORWARD=new Vec3(0,0,1);

    @Test void noLungeWhenAlreadyInRange() {
        Vec3 gap=FORWARD.scale(1.8);
        for(int t=4;t>=0;t--)assertEquals(0,AirComboControl.advance(gap,FORWARD,0,.45,t).length(),1.e-9);
    }
    @Test void pendingMotionPacketsCannotDriveThroughTheVictim() {
        for(double d:new double[]{1.8,2.1,2.75,3.75}){
            Vec3 gap=FORWARD.scale(d);
            for(int i=0;i<16;i++){
                Vec3 actual=AirComboControl.predict(FORWARD.scale(.49),gap);
                gap=gap.subtract(actual);
                assertTrue(gap.z>=1.67);
            }
        }
        assertEquals(0,AirComboControl.predict(FORWARD,FORWARD.scale(-2)).length());
        assertEquals(0,AirComboControl.predict(FORWARD,new Vec3(Double.NaN,0,2)).length());
    }
    @Test void continueTheSameLaunchButNeverReverseOrCoverTheNextLane() {
        assertTrue(AirComboControl.linked(new Vec3(.12,1.9,2),FORWARD));
        assertFalse(AirComboControl.linked(new Vec3(1.5,1.5,1.4),FORWARD));
        assertFalse(AirComboControl.linked(new Vec3(0,2.6,1),FORWARD));
        assertFalse(AirComboControl.linked(new Vec3(0,.4,4.3),FORWARD));
        assertFalse(AirComboControl.linked(new Vec3(0,.2,-2),FORWARD));
        assertFalse(AirComboControl.linked(new Vec3(0,0,Double.NaN),FORWARD));
    }
    @Test void predictedLiftIsNeverStrongerThanTheCommand() {
        Vec3 input=new Vec3(.2,.24,.22);
        for(int step=-10;step<=10;step++){
            double height=step/20.;
            Vec3 out=AirComboControl.predict(input,new Vec3(1,height,1.1));
            assertEquals(0,out.horizontalDistance(),1.e-7);
            assertEquals(Math.min(.24,Math.max(0,height)),out.y,1.e-7);
            assertTrue(out.length()<=input.length());
        }
    }
}
