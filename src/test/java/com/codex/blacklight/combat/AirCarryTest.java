package com.codex.blacklight.combat;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AirCarryTest {
    @Test void closingIsBlockedButStrafeSurvives(){
        var v=new Vec3(.28,.04,.21);
        var out=AirComboControl.coast(v,new Vec3(0,.6,1.2),false);
        assertTrue(out.x>.15 && out.x<v.x);
        assertEquals(0,out.z,1e-9);
        assertTrue(out.y>0);
        assertEquals(0,AirComboControl.coast(v,new Vec3(0,.6,1.2),true).y,1e-9);
    }
    @Test void noSpeedOrDirectionIsInvented(){
        for(int i=0;i<200;i++){
            Vec3 v=new Vec3(Math.sin(i),Math.cos(2*i),Math.cos(i)).scale(i*.008);
            Vec3 axis=new Vec3(Math.sin(3*i),0,Math.cos(3*i));
            var result=AirComboControl.coast(v,axis,false);
            assertTrue(result.length()<=Math.min(.45,v.length())+1e-8);
            assertTrue(result.dot(axis)<1e-8);
            assertTrue(result.dot(v)>=-1e-8);
        }
        assertEquals(Vec3.ZERO,AirComboControl.coast(Vec3.ZERO,new Vec3(Double.NaN,0,1),true));
    }
}
