package com.codex.blacklight.city;

import static com.codex.blacklight.city.DistrictResponse.*;
import static com.codex.blacklight.city.DistrictResponse.Stimulus.*;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class DistrictResponseTest {
    @Test void residentsNeedASightLineAndDoNotPanicOnSprints(){
        assertTrue(perceives(MORPH,true,121,.8,true));
        assertFalse(perceives(MORPH,true,121,-.8,true));
        assertFalse(perceives(COMBAT,true,4,.8,false));
        assertFalse(perceives(SPRINT,true,1,.8,true));
        assertFalse(perceives(IMPACT,true,441,.8,true));
    }
    @Test void noiseIsShortRangeBehindObstacles(){
        assertTrue(perceives(IMPACT,false,36,-.8,false));
        assertFalse(perceives(IMPACT,false,100,-.8,false));
        assertTrue(perceives(COMBAT,false,64,-.8,true));
        assertFalse(perceives(MORPH,false,1,.8,false));
        assertFalse(perceives(COMBAT,false,Double.NaN,1,true));
    }
    @Test void residentsGlanceBackOnlyBetweenStrides(){
        assertTrue(looksBack(2));
        assertFalse(looksBack(12));
        assertTrue(looksBack(23));
        assertFalse(looksBack(37));
        assertTrue(looksBack(42));
        assertFalse(looksBack(55));
    }
    @Test void growthUsesExistingDistrictAuthority(){
        assertEquals(0,growthStage(false,2,4));
        assertEquals(0,growthStage(true,0,4));
        assertEquals(1,growthStage(true,1,3));
        assertEquals(4,growthStage(true,2,8));
        for(int i=1;i<=4;i++)assertTrue(branches(i)>branches(i-1));
    }
    @Test void chassisWavePropagatesDecaysAndStops(){
        assertEquals(0,rock(1,5,8));
        assertTrue(rock(4,5,8)>0);
        assertEquals(0,rock(7,8,8));
        assertEquals(0,rock(22,5,8));
        for(double age=0;age<32;age+=.0625)assertTrue(Math.abs(rock(age,0,9))<=2.45);
        assertTrue(Math.abs(rock(1,0,8))>Math.abs(rock(10,0,8)));
    }
    @Test void faceClippingKeepsSurfacePointsAtBothEndsOfTheNormal(){
        // A floor hit lies on the top boundary. A pane hit can be on either side.
        assertTrue(inFaceRange(1,0,1,1));
        assertTrue(inFaceRange(.5,0,.5,1));
        assertTrue(inFaceRange(0,0,1,-1));
        assertTrue(inFaceRange(.4375,.4375,.5625,-1));
        assertTrue(inFaceRange(.5625,.4375,.5625,1));
        assertTrue(inFaceRange(1.000000003,0,1,1));
        assertFalse(inFaceRange(1.005,0,1,1));
        assertFalse(inFaceRange(-.005,0,1,-1));
    }
    @Test void tangentClippingStillKeepsCracksAndGrowthWithinTheFace(){
        assertTrue(inFaceRange(.5,0,1,0));
        assertFalse(inFaceRange(.004,0,1,0));
        assertFalse(inFaceRange(.996,0,1,0));
        assertTrue(inFaceRange(.5,.4375,.5625,0));
        assertFalse(inFaceRange(.4375,.4375,.5625,0));
        assertFalse(inFaceRange(.5625,.4375,.5625,0));
        assertFalse(inFaceRange(Double.NaN,0,1,0));
    }
    @Test void visualLifetimeAndVariationAreBounded(){
        for(int i=0;i<512;i++){
            double v=variation((long)i*Integer.MAX_VALUE);
            assertTrue(v>=0 && v<1);
            assertEquals(v,variation((long)i*Integer.MAX_VALUE));
        }
        assertEquals(0,fade(-.02,96));
        assertEquals(1,fade(1,96));
        assertTrue(fade(93,96)>fade(95,96));
        assertEquals(0,fade(96,96));
    }
}
