package com.codex.blacklight.city;

import static org.junit.jupiter.api.Assertions.*;

import com.codex.blacklight.city.UrbanApocalypseRules.HospitalEval;
import com.codex.blacklight.city.UrbanApocalypseRules.PowerState;
import com.codex.blacklight.city.UrbanApocalypseRules.ShelterPressure;
import com.codex.blacklight.city.UrbanApocalypseRules.VariantMix;
import org.junit.jupiter.api.Test;

final class R14UrbanApocalypseTest {

    @Test
    void zonedPowerGridTransitionsThroughBrownoutAndCascadingBlackoutWithManualOverride() {
        assertEquals(PowerState.POWERED, UrbanApocalypseRules.evaluateDistrictPower(100, 100, 0, null));
        assertEquals(PowerState.BROWNOUT, UrbanApocalypseRules.evaluateDistrictPower(50, 200, 0, null));
        assertEquals(PowerState.BLACKOUT, UrbanApocalypseRules.evaluateDistrictPower(15, 100, 0, null));
        // Cascading blackout: healthy 60% substation collapses into BLACKOUT when 2 adjacent districts fail under high infection!
        assertEquals(PowerState.BLACKOUT, UrbanApocalypseRules.evaluateDistrictPower(60, 720, 2, null));
        // Manual override takes authoritative precedence
        assertEquals(PowerState.BLACKOUT, UrbanApocalypseRules.evaluateDistrictPower(100, 0, 0, PowerState.BLACKOUT));
        assertEquals(PowerState.POWERED, UrbanApocalypseRules.evaluateDistrictPower(0, 1000, 4, PowerState.POWERED));
    }

    @Test
    void emergencyPowerIslandProtectsMilitaryStrongpointLampsDuringBlackout() {
        assertTrue(UrbanApocalypseRules.isInsideEmergencyPowerIsland(10.0 * 10.0, 44.0));
        assertTrue(UrbanApocalypseRules.isInsideEmergencyPowerIsland(44.0 * 44.0, 44.0));
        assertFalse(UrbanApocalypseRules.isInsideEmergencyPowerIsland(45.0 * 45.0, 44.0));
        assertFalse(UrbanApocalypseRules.isInsideEmergencyPowerIsland(-1.0, 44.0));
        assertFalse(UrbanApocalypseRules.isInsideEmergencyPowerIsland(Double.NaN, 44.0));
        assertFalse(UrbanApocalypseRules.isInsideEmergencyPowerIsland(10.0, 0.0));
        assertEquals(PowerState.BLACKOUT, UrbanApocalypseRules.evaluateDistrictPower(100, 0, Integer.MAX_VALUE, null));
    }

    @Test
    void hospitalOverloadDegradesScreeningAccuracyAndTriggersCollapseWithoutSecurity() {
        HospitalEval healthy = UrbanApocalypseRules.evaluateHospital(4, 12, 1, 2);
        assertFalse(healthy.overloaded());
        assertFalse(healthy.collapseTriggered());
        assertTrue(healthy.screeningAccuracy() >= 0.90);

        HospitalEval overloaded = UrbanApocalypseRules.evaluateHospital(11, 12, 2, 2);
        assertTrue(overloaded.overloaded());
        assertFalse(overloaded.collapseTriggered());
        assertTrue(overloaded.screeningAccuracy() < 0.50);

        HospitalEval collapsed = UrbanApocalypseRules.evaluateHospital(12, 12, 2, 1);
        assertTrue(collapsed.overloaded());
        assertTrue(collapsed.collapseTriggered());
        assertTrue(collapsed.screeningAccuracy() <= 0.25);

        // Sufficient military security (>=3 guards) prevents moderate hospital collapse at full beds,
        // while severe >=1.5x overcrowding with guards outnumbered (< pts/4) still collapses!
        HospitalEval secured = UrbanApocalypseRules.evaluateHospital(14, 12, 3, 4);
        assertFalse(secured.collapseTriggered());
        HospitalEval heldAtExactRatio = UrbanApocalypseRules.evaluateHospital(18, 12, 2, 4);
        assertFalse(heldAtExactRatio.collapseTriggered());
        HospitalEval severeSwamp = UrbanApocalypseRules.evaluateHospital(20, 12, 2, 4);
        assertTrue(severeSwamp.overloaded());
        assertTrue(severeSwamp.collapseTriggered());
    }

    @Test
    void shelterPressureEscalatesWithInfectionAndAmmoDepletion() {
        assertEquals(ShelterPressure.STABLE, UrbanApocalypseRules.evaluateShelterPressure(8, 150, 6, 600));
        assertEquals(ShelterPressure.STRAINED, UrbanApocalypseRules.evaluateShelterPressure(14, 200, 5, 150));
        assertEquals(ShelterPressure.CRITICAL, UrbanApocalypseRules.evaluateShelterPressure(10, 650, 3, 200));
        assertEquals(ShelterPressure.BREACHED, UrbanApocalypseRules.evaluateShelterPressure(10, 850, 3, 0));
    }

    @Test
    void macroHordeHydrationAllocationAndVariantMixConserveExactTotals() {
        assertEquals(0, UrbanApocalypseRules.computeHydrationAllocation(0, 0, 20, 8, 4));
        assertEquals(0, UrbanApocalypseRules.computeHydrationAllocation(10, 20, 20, 8, 4));
        assertEquals(3, UrbanApocalypseRules.computeHydrationAllocation(10, 17, 20, 8, 4));
        assertEquals(2, UrbanApocalypseRules.computeHydrationAllocation(10, 0, 20, 2, 4));
        assertEquals(4, UrbanApocalypseRules.computeHydrationAllocation(20, 0, 20, 8, 4));

        VariantMix lowInf = UrbanApocalypseRules.splitMacroHydrationMix(4, 300);
        assertEquals(4, lowInf.total());
        assertEquals(4, lowInf.common());
        assertEquals(0, lowInf.brute());

        VariantMix highInf = UrbanApocalypseRules.splitMacroHydrationMix(10, 820);
        assertEquals(10, highInf.total());
        assertTrue(highInf.hunter() >= 1);
        assertTrue(highInf.brute() >= 1);
        assertEquals(10, highInf.common() + highInf.hunter() + highInf.brute());
    }
}
