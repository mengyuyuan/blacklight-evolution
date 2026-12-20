package com.codex.blacklight.infection;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TissueFootfallTest {
    private static float[] heel(TissueFootfall c, float partial) {
        float[] point = {Float.NaN, Float.NaN};
        TissueStride.leg(new TissueStride.Cell() {
            @Override public TissueFootfall.Axis strideAxis() { return c.axis(partial, .8F, 1.2F); }
            @Override public void box(float x,float y,float z,float w,float h,float d,float p,float q,float r,int color) {
                if (Math.abs(w - 1.98F) < .0001F && color == 1) {
                    point[0] = x * .8F;
                    point[1] = z * 1.2F;
                }
            }
        },1,false,false,2,7,0,2.6F,0,c.phase(partial),c.strength(partial),1,-2,1,2,3,4,5);
        return point;
    }

    @Test void plantedHeelCancelsBothHorizontalAxesOnAnAnisotropicBody() {
        for (float lateral : new float[]{-.18F, .18F}) for (float forward : new float[]{-.16F, 0, .16F}) {
            var c = new TissueFootfall();
            int checks = 0;
            for (int tick = 0; tick < 60; ++tick) {
                c.advance(forward, lateral, 1.2F);
                if (tick < 4) continue;
                double a = c.phase(0) / (2 * Math.PI), b = c.phase(1) / (2 * Math.PI);
                if (Math.floor(a) != Math.floor(b) || Math.max(a, b) - Math.floor(a) > .59) continue;
                var start = heel(c, 0);
                for (float partial : new float[]{.3F, .75F, 1}) {
                    var next = heel(c, partial);
                    assertEquals(start[0], next[0] + partial * lateral, .00002);
                    assertEquals(start[1], next[1] + partial * forward, .00002);
                }
                ++checks;
            }
            assertTrue(checks > 10);
        }
    }

    @Test void lateralReversalKeepsTheSupportAxisAndReversesThePhase() {
        var c = new TissueFootfall();
        c.advanceWorld(4, 0, .18, 90, 1);
        c.advanceWorld(5, 0, -.18, 90, 1);
        assertTrue(c.phase(1) < c.phase(0));
        assertEquals(1, c.axis(.5F, 1, 1).x(), 1e-5);
        assertEquals(0, c.axis(.5F, 1, 1).z(), 1e-5);
        c.advanceWorld(6, 20, 12, 90, 1);
        assertEquals(TissueFootfall.Axis.FORWARD, c.axis(.5F, 1, 1));
    }

    @Test void ownerDisplacementUsesBodyHeadingOncePerTick(){
        var clock=new TissueFootfall();
        clock.advanceWorld(10,-.15,0,90,1);
        float phase=clock.phase(1),strength=clock.strength(1);
        assertTrue(phase>0&&strength>0);
        clock.advanceWorld(10,0,0,90,1);
        assertEquals(phase,clock.phase(1));
        assertEquals(strength,clock.strength(1));
        assertEquals(phase*.5F,clock.phase(.5F),1e-6);
        clock.advanceWorld(11,.15,0,90,1);
        assertTrue(clock.phase(1)<phase);
        float reversed=clock.phase(1);
        clock.advanceWorld(12,0,.15,90,1);
        assertTrue(clock.phase(1)>reversed);
        float stopped=clock.phase(1);
        for(int i=13;i<20;i++)clock.advanceWorld(i,0,0,90,1);
        assertEquals(stopped,clock.phase(1));
        assertEquals(0,clock.strength(1));
        clock.advanceWorld(20,24,12,90,1);
        assertEquals(0,clock.phase(.5F));
        assertEquals(0,clock.strength(.5F));
    }

    @Test void movingMorphActuallyLiftsAndReplantsTheFeet(){
        for(int kind:new int[]{TissueCranium.BIRD,TissueCranium.BULL,TissueCranium.HUMAN,TissueCranium.HOG}){
            var clock=new TissueFootfall();
            float unit=TissueFootfall.unit(kind,1.1F)*TissueFootfall.depth(kind);
            boolean lifted=false,landed=false;
            for(int tick=0;tick<32;tick++){
                clock.advanceWorld(tick,0,.16,0,unit);
                float[] lowest={Float.POSITIVE_INFINITY};
                TissueStride.leg((x,y,z,w,h,d,p,q,r,color)->{
                    if(color==5)lowest[0]=Math.min(lowest[0],y-h*.5F);
                },1,false,kind==TissueCranium.BIRD,2,7,0,2,0,clock.phase(1),clock.strength(1),
                        1,-2,1,2,3,4,5);
                assertTrue(Float.isFinite(lowest[0]));
                if(lowest[0]>.35F)lifted=true;
                if(lifted&&Math.abs(lowest[0])<.001F)landed=true;
            }
            assertTrue(landed,"No moving foot contact for kind "+kind);
        }
    }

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
