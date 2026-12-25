package com.codex.blacklight.client.camera;

import com.codex.blacklight.network.PhysicalFeedbackPayload.Effect;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.codex.blacklight.combat.WeaponMove.*;

class ContactCameraTest {
    @Test void capsAreVectorLengthsNotIndependentAxisAllowances(){
        for(boolean first:new boolean[]{false,true})for(boolean locked:new boolean[]{false,true}){
            for(var effect:Effect.values())for(double amount:new double[]{.18,.51,.89,1.5,7,Double.NaN}){
                double gain=ContactCamera.peak(effect,amount);
                var kick=ContactCamera.angles(first,locked,3,gain,-1,1);
                double cap=(first?.45:.8)*(locked?.5:1);
                assertTrue(kick.length()<=cap+1e-7);
                if(first||locked)assertEquals(0,kick.y,1e-9);
                if(effect==Effect.CLAW_HIT||effect==Effect.CLAW_RETURN||effect==Effect.BLADE_CUT)
                    assertTrue(kick.length()<=cap/3+1e-7);
                assertEquals(0,ContactCamera.angles(first,locked,0,gain,1,1).length(),1e-9);
            }
        }
    }
    @Test void alternateHandAndRearAreReadableWithoutChangingAim(){
        assertEquals(1,ContactCamera.side(HAMMER_JAB,0));
        assertEquals(-1,ContactCamera.side(HAMMER_HOOK_CHARGED,0));
        assertEquals(0,ContactCamera.side(AIR_AUTO4,1));
        assertEquals(-1,ContactCamera.side(MUSCLE_CROSS,0));
        assertTrue(ContactCamera.angles(true,false,1,1,0,-1).x<0);
        assertTrue(ContactCamera.angles(true,false,1,1,0,1).x>0);
    }
}
