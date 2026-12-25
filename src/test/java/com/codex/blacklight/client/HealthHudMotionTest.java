package com.codex.blacklight.client;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HealthHudMotionTest {
    private final HealthHudMotion m = new HealthHudMotion();
    private HealthHudMotion.Frame at(double tick,float hp,float reserve) {
        return m.sample(tick,hp,100,4,reserve);
    }
    private static void still(HealthHudMotion.Frame f) {
        assertEquals(f.health(),f.trail());
        assertEquals(0,f.hit()+f.heal()+f.charge()+f.spend(),1e-6);
    }
    @Test void hitIsImmediateThenHoldsExactlySevenTicksWithoutFrameRateDrift() {
        still(at(12,100,0));
        var hit=at(13,60,0);
        assertEquals(.6F,hit.health());
        assertEquals(1F,hit.hit());
        assertEquals(hit,at(13,60,0));
        assertEquals(1F,at(20,60,0).trail());
        assertEquals(.935F,at(22,60,0).trail(),1e-5);
        var alt=new HealthHudMotion();
        alt.sample(12,100,100,4,0);
        alt.sample(13,60,100,4,0);
        for(int frame=1;frame<90;frame++)alt.sample(13+frame*.1,60,100,4,0);
        assertEquals(.935F,alt.sample(22,60,100,4,0).trail(),1e-5);
        still(at(36,60,0));
    }
    @Test void healingNeverMovesActualHealthBehindItsPresentation() {
        at(0,100,1);at(3,30,1);
        var back=at(6,70,1);
        assertEquals(.7F,back.health());
        assertEquals(1F,back.heal());
        assertTrue(back.trail()>=back.health());
        assertEquals(0F,at(7,50,1).heal());
        assertEquals(1F,at(8,100,1).trail());
    }
    @Test void noFalsePulsesOnLoginRespawnMaxChangeHiddenHudOrClockReset() {
        still(at(30,35,1.5F));
        still(at(2,12,0));
        still(m.sample(3,39,300,2,2));
        still(at(4,0,0));
        still(at(5,25,1));
        still(at(42,60,2));
        m.reset();
        still(at(43,5,0));
    }
    @Test void criticalEntryFullChargeAndSpendUseDifferentEdges() {
        at(1,100,0);
        assertEquals(1F,at(2,100,.05F).charge());
        assertTrue(at(3,100,.8F).charge()<1);
        assertEquals(1F,at(4,100,1).charge());
        var spent=at(5,100,0);
        assertEquals(0F,spent.charge());
        assertEquals(0F,spent.reserve());
        assertEquals(1F,spent.spentFrom());
        assertEquals(1F,spent.spend());
        still(at(9,100,0));
        at(11,100,2);at(12,100,0);
        assertEquals(0F,at(13,100,.4F).spend());
    }
    @Test void learningCapacityCannotInventARelease() {
        at(1,100,4);
        var noSkill=m.sample(2,100,100,0,4);
        still(noSkill);
        assertEquals(0F,noSkill.reserve());
    }
    @Test void twoBeatsOnlyOnLiveLowHealthAndNeverOnOrdinaryOrEmptyBars() {
        assertEquals(1F,at(0,24,0).beat());
        assertEquals(0F,at(4,24,0).beat());
        assertEquals(.56F,at(5,24,0).beat());
        assertEquals(0F,at(10,24,0).beat());
        assertEquals(0F,at(26,25,0).beat());
        assertEquals(0F,at(52,0,0).beat());
    }
    @Test void railFitsTheFullFourChargesAndLeavesTheAvatarUntouched() {
        for(int width:new int[]{240,320,427,480,640,854,960,1280,1920}) {
            int base=HealthHudLayout.meterWidth(width);
            int rail=HealthHudLayout.railWidth(base);
            int full=HealthHudLayout.footprint(base);
            assertEquals(rail,full-base);
            assertEquals(Math.min(180,(width-20)/3),rail);
            assertTrue(HealthHudLayout.RAIL_X>=32);
            assertEquals(0,HealthHudLayout.extension(base,0));
            assertEquals(1,HealthHudLayout.extension(base,.00001F));
            for(int i=1;i<=4;i++)assertEquals(Math.round(i*rail*.25F),HealthHudLayout.extension(base,i));
            assertEquals(rail,HealthHudLayout.extension(base,5));
            for(int height:new int[]{180,240,360,480,720})for(int extra:new int[]{0,11,22}){
                int h=HealthHudLayout.HEIGHT+extra;
                var right=HealthHudLayout.position(width,height,full,h,1,1);
                assertEquals(width-10,right.x()+full);
                assertEquals(height-10,right.y()+h);
                var hotbar=new HealthHudLayout.Bounds(width/2-98,height-46,width/2+98,height);
                var safe=HealthHudLayout.avoid(right,full,h,height,java.util.List.of(hotbar));
                assertFalse(hotbar.overlaps(safe.x(),safe.y(),full,h));
                assertEquals(right.x(),safe.x());
            }
        }
    }
}
