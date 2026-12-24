package com.codex.blacklight.client.renderer;

import com.codex.blacklight.firearms.HelicopterCannonTrace;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AutomaticTracerTest {
    @Test void allRapidWeaponsLeaveAVisibleTrailBetweenFrames(){
        for(int id:new int[]{2,12,15}){
            var first=AutomaticTracer.sample(id,20,.5);
            var second=AutomaticTracer.sample(id,20,1.0);
            var after=AutomaticTracer.sample(id,20,2.5);
            assertTrue(first.head()<second.head());
            assertTrue(second.heat()>.9);
            assertEquals(20,after.head(),1e-8);
            assertEquals(0,after.heat(),1e-8);
            assertTrue(after.glow()>.3&&after.back()<19);
        }
        assertTrue(AutomaticTracer.sample(12,32,3.2).glow()>.25);
        assertNull(AutomaticTracer.sample(12,32,4));
    }

    @Test void neverExtendsPastAnyConfirmedHit(){
        for(int id:new int[]{2,12,15})for(double length:new double[]{.105,1.1,7,42,109,160,192,256}){
            double prev=0;
            var impact=AutomaticTracer.sample(id,length,HelicopterCannonTrace.travel(id,length));
            assertEquals(length,impact.head(),1e-7);
            for(double age=0;age<7;age+=.05){
                var f=AutomaticTracer.sample(id,length,age);
                if(f==null)continue;
                assertTrue(f.back()>=0&&f.back()<=f.core()&&f.core()<=f.head());
                assertTrue(prev<=f.head()&&f.head()<=length);
                assertTrue(f.heat()>=0&&f.heat()<=1&&f.glow()>=0&&f.glow()<=1);
                prev=f.head();
            }
            assertNull(AutomaticTracer.sample(id,length,7));
        }
    }

    @Test void noBeamForRiflesRocketsOrInvalidEvents(){
        for(int id:new int[]{0,1,3,5,6,8,9,10,11,13,14,16})assertNull(AutomaticTracer.sample(id,120,1));
        assertNull(AutomaticTracer.sample(12,0,.5));
        assertNull(AutomaticTracer.sample(12,32,-.1));
        assertNull(AutomaticTracer.sample(15,Double.NaN,1));
        assertEquals(.8,HelicopterCannonTrace.travel(0,20));
        assertEquals(256D/70,HelicopterCannonTrace.travel(15,256),1e-8);
    }

    @Test void perspectiveDoesNotTurnTheSightIntoAMuzzleFlash(){
        for(int id:new int[]{2,12,15}){
            assertTrue(AutomaticTracer.width(id,.55)<.006);
            assertTrue(AutomaticTracer.width(id,100)>AutomaticTracer.width(id,20));
            assertTrue(AutomaticTracer.width(id,260)<.5);
        }
        assertTrue(AutomaticTracer.width(12,65)>AutomaticTracer.width(2,65));
    }

    @Test void aShellHasToClearItsOwnBreech(){
        assertEquals(0,AutomaticTracer.shellSpan("tank_he",3.75,0,.22));
        assertEquals(0,AutomaticTracer.shellSpan("tank_ap",3.88,-1,.41));
        assertEquals(1.61,AutomaticTracer.shellSpan("tank_he",3.75,.5,.265),1e-7);
        assertEquals(12,AutomaticTracer.shellSpan("tank_ap",3.88,60,.41));
        assertEquals(9.5,AutomaticTracer.shellSpan("tank_he",3.75,60,.22));
        assertEquals(6.2,AutomaticTracer.shellSpan("autocannon",3.8,60,.22));
        assertEquals(0,AutomaticTracer.shellSpan("vehicle_rocket",3.45,60,.22));
    }
}
