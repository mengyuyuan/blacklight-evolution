package com.codex.blacklight.infection;

import java.util.EnumMap;
import org.junit.jupiter.api.Test;
import static com.codex.blacklight.infection.TissueCore.*;
import static com.codex.blacklight.infection.TissuePursuit.Medium.*;
import static org.junit.jupiter.api.Assertions.*;

class TissuePursuitTest {
    private static TissueInheritance organ(TissueCore key, double amount, double pending, double work) {
        var map = new EnumMap<TissueCore, TissueInheritance.Organ>(TissueCore.class);
        map.put(key, new TissueInheritance.Organ(amount, pending, pending == 0 ? 0 : 3600, work, 0, 1));
        return new TissueInheritance(map, 0, 0, false, null, 1);
    }

    private static TissuePursuit gait(TissuePursuit.Medium medium, TissueInheritance genes, TissueCore bud) {
        return TissuePursuit.derive(medium, 1, 12000, 1, JAW, genes, bud);
    }

    @Test void immatureUnknownAndBrokenInputsRemainNeutral() {
        var genes = organ(TENDON, 55, 0, 0);
        assertEquals(TissuePursuit.NORMAL, TissuePursuit.derive(GROUND, 1, 11999, 1, JAW, genes, TENDON));
        assertEquals(TissuePursuit.NORMAL, TissuePursuit.derive(GROUND, 1, 12000, 1, null, genes, TENDON));
        assertEquals(TissuePursuit.NORMAL, TissuePursuit.derive(GROUND, 1, 12000, Float.NaN, JAW, genes, TENDON));
        assertEquals(1, gait(GROUND, genes, TENDON).factor(Double.NaN));
    }

    @Test void onlyIntegratedMatureOrgansAndRealBudsCountOnce() {
        var plain = gait(GROUND, TissueInheritance.EMPTY, null);
        assertEquals(plain, gait(GROUND, TissueInheritance.EMPTY, TENDON));
        assertEquals(plain, gait(GROUND, organ(TENDON, 0, 55, 3600), TENDON));
        assertEquals(plain, gait(GROUND, organ(TENDON, 54, 1, 1), TENDON));
        var genes = organ(TENDON, 55, 0, 0);
        var adult = gait(GROUND, genes, null);
        assertTrue(adult.chase() > plain.chase() + .06);
        assertTrue(gait(GROUND, genes, TENDON).chase() > adult.chase());
        assertEquals(adult, gait(GROUND, organ(TENDON, 55, 550, 0), null));
        assertEquals(adult, gait(GROUND, genes, HEART));
    }

    @Test void eachEnvironmentHasDistinctPropulsionAndContactControl() {
        var gills = organ(GILL_LAMELLA, 55, 0, 0);
        var air = organ(AIRFLOW, 55, 0, 0);
        var grip = organ(CHELA, 55, 0, 0);
        assertTrue(gait(WATER, gills, GILL_LAMELLA).chase() > gait(WATER, air, null).chase() + .08);
        assertTrue(gait(AIR, air, null).chase() > gait(AIR, gills, GILL_LAMELLA).chase() + .08);
        assertEquals(gait(GROUND, gills, null), gait(GROUND, air, null));
        assertTrue(gait(AIR, grip, null).close() > gait(AIR, air, null).close());
        assertTrue(gait(WATER, grip, null).close() > gait(WATER, TissueInheritance.EMPTY, null).close());
    }

    @Test void heavyBodiesBrakeEarlierAndPlansAffectOnlyGroundGait() {
        var genes = organ(OSTEODERM, 55, 0, 0);
        var light = gait(GROUND, genes, OSTEODERM);
        var heavy = TissuePursuit.derive(GROUND, 1, 12000, 3, JAW, genes, OSTEODERM);
        assertTrue(heavy.approach() > light.approach());
        assertTrue(heavy.chase() < light.chase());
        assertTrue(heavy.close() < light.close());
        assertTrue(light.close() < gait(GROUND, TissueInheritance.EMPTY, null).close());
        assertNotEquals(light, TissuePursuit.derive(GROUND, 2, 12000, 1, JAW, genes, OSTEODERM));
        assertEquals(gait(AIR, genes, null), TissuePursuit.derive(AIR, 2, 12000, 1, JAW, genes, null));
    }

    @Test void mixedInheritanceStaysBoundedAndDoesNotAccumulateAcrossDistances() {
        var map = new EnumMap<TissueCore, TissueInheritance.Organ>(TissueCore.class);
        for (var core : TissueCore.values()) map.put(core, new TissueInheritance.Organ(1e12, 0, 0, 0, 0, 1));
        var genes = new TissueInheritance(map, 1, 0, false, null, 2);
        for (var medium : TissuePursuit.Medium.values()) for (int plan = 0; plan < 3; plan++) {
            var result = TissuePursuit.derive(medium, plan, Long.MAX_VALUE, 5000, JAW, genes, HEART);
            assertEquals(result.close(), result.factor(-100), 1e-9);
            assertEquals(result.chase(), result.factor(100), 1e-9);
            for (int i = 0; i <= 100; i++) {
                double speed = result.factor(i * .1);
                assertTrue(speed >= .86 && speed <= 1.19);
                assertEquals(speed, result.factor(i * .1));
            }
        }
    }
}
