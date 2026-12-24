package com.codex.blacklight.combat;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AirComboControlTest {
    private static final Vec3 FORWARD = new Vec3(0,0,1);
    @Test void onlyPoweredFlightRearmsAfterTheFourthHit() {
        AirComboControl.Series s=null;
        for (int i=0;i<4;i++) {
            s=AirComboControl.Series.start(s,10*i,false,i==0,i==0);
            assertEquals(i+1,s.strikes());
        }
        assertNull(AirComboControl.Series.start(s,1000,false,true,true));
        assertNull(AirComboControl.Series.start(s,42,true,true,true));
        assertNull(AirComboControl.Series.start(s,50,true,true,false));
        assertNull(AirComboControl.Series.start(s,50,true,false,true));
        assertEquals(1,AirComboControl.Series.start(s,55,true,true,true).strikes());
        assertEquals(1,AirComboControl.Series.start(null,31,false,true,true).strikes());
    }
    @Test void oneBoundForHorizontalAndVerticalMotion() {
        double used = 0;
        for (int tick=0;tick<16;tick++) {
            var step=AirComboControl.advance(new Vec3(2,4,9),FORWARD,used,1.2,4-tick);
            assertTrue(step.length()<=.4900001);
            used += step.length();
        }
        assertEquals(1.65,used,1e-6);
        assertEquals(Vec3.ZERO,AirComboControl.advance(new Vec3(0,1,-3),FORWARD,0,.5,2));
        assertEquals(0,AirComboControl.advance(new Vec3(0,.1,.6),FORWARD,0,.5,2).length(),1e-6);
        assertEquals(Vec3.ZERO,AirComboControl.advance(new Vec3(Double.NaN,0,0),FORWARD,0,.5,2));
    }
    @Test void evenAFullBoostComesToRestOnContact() {
        var v=new Vec3(6,3,9);
        for(int t=0;t<4;t++)v=AirComboControl.release(v,true,false);
        assertTrue(v.length()<.016);
        assertEquals(0,AirComboControl.release(new Vec3(0,.9,0),true,true).y,1e-6);
        assertEquals(.7,AirComboControl.limit(new Vec3(1,1,1),.7).length(),1e-6);
        assertEquals(Vec3.ZERO,AirComboControl.limit(new Vec3(1,2,3),Double.NaN));
    }
}
