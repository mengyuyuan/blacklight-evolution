package com.codex.blacklight.infection;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TissueFormTest {
    private static final float EPS=.000002F;

    private static float[] pose(TissueForm f) {
        return new float[]{f.width(),f.height(),f.length(),f.pitch(),f.lift(),f.headDrop(),
                f.headReach(),f.foreLength(),f.hindLength()};
    }

    private static TissueForm sample(long age,int mask) {
        return TissueForm.of(age,mask&1,(mask>>1)&1,(mask>>2)&1,(mask>>3)&1,(mask>>4)&1);
    }

    @Test void immatureHostKeepsItsOriginalSkeletonEvenWithEveryOrgan() {
        var original=new TissueForm(0,0,0,0,0,0,0,1,1,1,0,0,0,0,1,1);
        for(long age:new long[]{Long.MIN_VALUE,-1,0,11999,12000})
            assertEquals(original,sample(age,31),"age "+age);
    }

    @Test void twoMoultsShareTheSameClockAndReachOneStableAdultForm() {
        var first=sample(18000,1);
        assertEquals(.5F,first.early(),EPS);
        assertEquals(0,first.late(),EPS);
        assertEquals(.33F,first.hunt(),EPS);
        var join=sample(24000,1);
        assertEquals(1,join.early(),EPS);
        assertEquals(0,join.late(),EPS);
        assertEquals(.66F,join.hunt(),EPS);
        var second=sample(30000,1);
        assertEquals(.5F,second.late(),EPS);
        assertEquals(.83F,second.hunt(),EPS);
        var peak=sample(36000,1);
        assertEquals(1,peak.late(),EPS);
        assertEquals(1,peak.hunt(),EPS);
        for(int mask=0;mask<32;mask++) {
            var adult=sample(36000,mask);
            assertEquals(adult,sample(48000,mask));
            assertEquals(adult,sample(Long.MAX_VALUE,mask));
        }
    }

    @Test void consecutiveTicksCannotSnapTheBodyOrReverseDevelopment() {
        var prev=sample(11999,1);
        var before=pose(prev);
        for(int tick=12000;tick<=36001;tick++) {
            var f=sample(tick,1);
            assertTrue(f.early()>=prev.early()&&f.late()>=prev.late()&&f.hunt()>=prev.hunt());
            assertTrue(f.hunt()-prev.hunt()<.0001F);
            var now=pose(f);
            for(int i=0;i<now.length;i++)assertTrue(Math.abs(now[i]-before[i])<.0001F);
            before=now;
            prev=f;
        }
        for(int tick:new int[]{12000,24000,36000}) {
            var centre=pose(sample(tick,1));
            assertArrayEquals(centre,pose(sample(tick-1,1)),EPS);
            assertArrayEquals(centre,pose(sample(tick+1,1)),EPS);
        }
    }

    @Test void specializationsChangeDifferentPartsOfTheSameAdultSkeleton() {
        var base=sample(36000,0);
        var chase=sample(36000,1);
        var plate=sample(36000,2);
        var colony=sample(36000,4);
        var water=sample(36000,8);
        var gut=sample(36000,16);
        assertTrue(chase.width()<base.width()&&chase.hindLength()>chase.foreLength()
                &&chase.headReach()>water.headReach()&&chase.pitch()>base.pitch());
        assertTrue(plate.width()>gut.width()&&plate.height()>base.height()&&plate.lift()<base.lift());
        assertTrue(colony.foreLength()>plate.foreLength()&&colony.headDrop()>plate.headDrop()
                &&colony.pitch()<base.pitch());
        assertTrue(water.length()>base.length()&&water.height()<base.height()
                &&water.foreLength()<base.foreLength()&&water.hindLength()<base.hindLength());
        assertTrue(gut.width()>base.width()&&gut.height()>base.height()&&gut.length()<base.length());
    }

    @Test void weakSignalsStayPartialAndCrowdedSignalsShareOneBudget() {
        var weak=TissueForm.of(36000,.2F,0,0,.3F,0);
        assertEquals(.2F,weak.hunt(),EPS);
        assertEquals(.3F,weak.water(),EPS);
        var mixed=TissueForm.of(36000,1,.5F,.5F,0,0);
        assertEquals(.5F,mixed.hunt(),EPS);
        assertEquals(.25F,mixed.armor(),EPS);
        assertEquals(.25F,mixed.colony(),EPS);
        for(long age:new long[]{12001,18000,24000,30000,36000}) {
            var full=sample(age,31);
            float[] expected=new float[9];
            for(int mask=1;mask<=16;mask*=2) {
                var single=pose(sample(age,mask));
                for(int i=0;i<single.length;i++)expected[i]+=single[i]/5;
            }
            assertArrayEquals(expected,pose(full),EPS,"five-way blend at age "+age);
            for(int mask=0;mask<32;mask++) {
                var f=sample(age,mask);
                float sum=f.hunt()+f.armor()+f.colony()+f.water()+f.gut();
                assertEquals(mask==0?0F:sample(age,1).hunt(),sum,EPS);
                for(float scale:new float[]{f.width(),f.height(),f.length(),f.foreLength(),f.hindLength()})
                    assertTrue(scale>.8F&&scale<1.4F,"unstable bone scale "+scale);
            }
        }
    }

    @Test void malformedSignalsCannotPoisonValidOnesOrGainExtraWeight() {
        assertEquals(TissueForm.of(36000,0,1,0,0,0),
                TissueForm.of(36000,Float.NaN,Float.MAX_VALUE,Float.POSITIVE_INFINITY,-1,Float.NEGATIVE_INFINITY));
        assertEquals(sample(36000,0),TissueForm.of(36000,-2,-1,Float.NaN,Float.NEGATIVE_INFINITY,Float.POSITIVE_INFINITY));
    }
}
