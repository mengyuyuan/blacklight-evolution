package com.codex.blacklight.client.animation;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class TravelInertiaTest {
    private static final Vec3 FORWARD=new Vec3(0,0,.9);
    @Test void bothStrafesLeadWithOppositeShoulders(){
        for(int s:new int[]{-1,1}){
            var clock=new TravelInertia();
            clock.commit(FORWARD,true,false,false,false);
            clock.commit(new Vec3(-s*.5,0,.5),true,false,false,false);
            var frame=clock.sample(1);
            assertTrue(frame.turn()*s>.3F);
            assertTrue(frame.panel(s,true)>frame.panel(-s,true));
            assertEquals(frame,clock.sample(1));
        }
    }
    @Test void rapidStopSettlesAndResumingCancelsTheSlide(){
        var clock=new TravelInertia();
        clock.commit(FORWARD,true,false,false,false);
        clock.commit(Vec3.ZERO,true,false,false,false);
        assertEquals(1,clock.sample(1).brake());
        clock.commit(FORWARD,true,false,false,false);
        assertEquals(0,clock.sample(1).brake());
        for(int n=0;n<8;n++)clock.commit(Vec3.ZERO,true,false,false,false);
        assertEquals(TravelInertia.Frame.REST,clock.sample(1));
    }
    @Test void vaultRaisesTheHemAndTeleportClearsIt(){
        var clock=new TravelInertia();
        clock.commit(new Vec3(0,.25,.05),false,true,false,false);
        assertTrue(clock.sample(1).hem()>.46F);
        assertEquals(0,clock.sample(1).brake());
        clock.commit(new Vec3(0,.25,24),false,true,false,false);
        assertEquals(TravelInertia.Frame.REST,clock.sample(.5F));
    }
}
