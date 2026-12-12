package com.codex.blacklight.infection;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TissueFootfallTest {
    @Test void aPlantedFootCancelsTranslationInThePhysicalFrame(){
        for(int kind=0;kind<5;kind++)for(float scale:new float[]{1,2.62F,4.62F,6}){
            var clock=new TissueFootfall();
            float unit=TissueFootfall.unit(kind,1.12F)*TissueFootfall.depth(kind)*scale;
            for(int i=0;i<8;i++)clock.advance(.18*unit,0,unit);
            assertEquals(1F,clock.strength(1));
            for(double dx:new double[]{.15,.22,.31,.21,.14}){
                float p=clock.phase(1);clock.advance(dx*unit,0,unit);
                for(float t:new float[]{0,.25F,.5F,.78F,1}){
                    double swept=(clock.phase(t)-p)*5/(2*Math.PI)*unit;
                    assertEquals(dx*unit*t,swept,1e-5);
                    assertTrue(Double.isFinite(swept));
                }
            }
        }
    }
    @Test void minorSpeedNoiseKeepsContactButCreepingShortensTheStep(){
        var c=new TissueFootfall();
        for(int i=0;i<5;i++)c.advance(.20,0,1);
        for(double move:new double[]{.12,.10,.18,.095,.13}){
            float base=c.phase(1);
            c.advance(move,0,1);
            assertEquals(1F,c.strength(1));
            assertEquals(move,(c.phase(1)-base)*5/(2*Math.PI),1e-5);
        }
        c.advance(.035,0,1);
        assertTrue(c.strength(1)<1F);
    }
    @Test void backingUpSlowingDownAndTeleportingDoNotCreateFakeSteps(){
        var c=new TissueFootfall();
        c.advance(.12,0,.33F);c.advance(.12,0,.33F);
        float old=c.phase(1);
        c.advance(-.12,0,.33F);
        assertTrue(c.phase(1)<old);
        old=c.phase(1);
        for(int i=0;i<8;i++)c.advance(0,0,.33F);
        assertEquals(old,c.phase(1));assertEquals(0,c.strength(1));
        c.advance(1000,0,.33F);
        assertEquals(0,c.phase(.3F));assertEquals(0,c.strength(1));
    }
}
