package com.codex.blacklight.infection;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ColossusPhysicsTest {
    @Test void unlocatedDamageCannotCritOrOverflow(){
        assertEquals(1F, ColossusPhysics.weakPointMultiplier(ColossusPhysics.HitZone.NONE, true));
        assertEquals(Float.MAX_VALUE, ColossusPhysics.scaleHit(Float.MAX_VALUE, 1.75F));
        assertEquals(14F, ColossusPhysics.scaleHit(8F, 1.75F));
        assertEquals(0F, ColossusPhysics.scaleHit(Float.POSITIVE_INFINITY, 1.75F));
        assertEquals(0F, ColossusPhysics.scaleHit(Float.NaN, 1F));
    }
    @Test void stepHeightScalesAndCapsForGiants() {
        assertEquals(0.0, ColossusPhysics.stepHeightBonus(1.0F), 0.0001);
        assertEquals(0.0, ColossusPhysics.stepHeightBonus(Float.NaN), 0.0001);
        double mid = ColossusPhysics.stepHeightBonus(6.0F);
        double titan = ColossusPhysics.stepHeightBonus(17.4F);
        assertTrue(mid > 2.0 && mid < titan, "Expected mid-giant step boost around 2.75, got " + mid);
        assertEquals(7.4, titan, 0.0001);
    }

    @Test void weakPointZonesAndMultiplierRespondToScaleAndStagger() {
        assertEquals(ColossusPhysics.HitZone.NONE, ColossusPhysics.classifyHit(10.0, 20.0, 15.0, 4.9F));
        assertEquals(ColossusPhysics.HitZone.LEGS, ColossusPhysics.classifyHit(10.0, 40.0, 14.0, 17.4F));
        assertEquals(ColossusPhysics.HitZone.REACTOR_CORE, ColossusPhysics.classifyHit(10.0, 40.0, 32.0, 17.4F));
        assertEquals(ColossusPhysics.HitZone.BODY, ColossusPhysics.classifyHit(10.0, 40.0, 48.0, 17.4F));

        assertEquals(1.0F, ColossusPhysics.weakPointMultiplier(ColossusPhysics.HitZone.LEGS, false), 0.0001F);
        assertEquals(ColossusPhysics.WEAKPOINT_MULTIPLIER, ColossusPhysics.weakPointMultiplier(ColossusPhysics.HitZone.LEGS, true), 0.0001F);
        assertEquals(ColossusPhysics.WEAKPOINT_MULTIPLIER, ColossusPhysics.weakPointMultiplier(ColossusPhysics.HitZone.REACTOR_CORE, false), 0.0001F);
        assertEquals(1.0F, ColossusPhysics.weakPointMultiplier(ColossusPhysics.HitZone.BODY, false), 0.0001F);
    }
}
