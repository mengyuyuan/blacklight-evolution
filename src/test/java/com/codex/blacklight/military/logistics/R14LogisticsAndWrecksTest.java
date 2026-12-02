package com.codex.blacklight.military.logistics;

import static org.junit.jupiter.api.Assertions.*;

import com.codex.blacklight.military.logistics.LogisticsConvoyRules.CookoffYield;
import com.codex.blacklight.military.logistics.LogisticsConvoyRules.CorridorCandidate;
import com.codex.blacklight.military.logistics.LogisticsConvoyRules.EscortTier;
import com.codex.blacklight.military.logistics.LogisticsConvoyRules.SupplyCorridor;
import com.codex.blacklight.military.logistics.LogisticsConvoyRules.SupplyPosture;
import java.util.List;
import org.junit.jupiter.api.Test;

final class R14LogisticsAndWrecksTest {

    @Test
    void corridorSelectionShiftsFromAmbushedHighwayToAlternateOrSeaLane() {
        List<CorridorCandidate> quiet = List.of(
                new CorridorCandidate(SupplyCorridor.LAND_NW_GATE, true, 0, 320.0),
                new CorridorCandidate(SupplyCorridor.LAND_NE_GATE, true, 0, 600.0),
                new CorridorCandidate(SupplyCorridor.SEA_PORT_BARGE, true, 0, 700.0)
        );
        assertEquals(SupplyCorridor.LAND_NW_GATE, LogisticsConvoyRules.pickBestCorridor(quiet, false));

        // High ambush danger on NW highway forces automatic rerouting to safer NE highway
        List<CorridorCandidate> ambushedNw = List.of(
                new CorridorCandidate(SupplyCorridor.LAND_NW_GATE, true, 60, 320.0),
                new CorridorCandidate(SupplyCorridor.LAND_NE_GATE, true, 5, 600.0),
                new CorridorCandidate(SupplyCorridor.SEA_PORT_BARGE, true, 0, 700.0)
        );
        assertEquals(SupplyCorridor.LAND_NE_GATE, LogisticsConvoyRules.pickBestCorridor(ambushedNw, false));

        // When all land gates are heavily ambushed/contested, logistics shifts organically to maritime sea corridor!
        List<CorridorCandidate> highwaysBlocked = List.of(
                new CorridorCandidate(SupplyCorridor.LAND_NW_GATE, true, 96, 320.0),
                new CorridorCandidate(SupplyCorridor.LAND_NE_GATE, true, 80, 600.0),
                new CorridorCandidate(SupplyCorridor.SEA_PORT_BARGE, true, 0, 700.0),
                new CorridorCandidate(SupplyCorridor.SEA_HARBOR_RORO, false, 0, 400.0)
        );
        assertEquals(SupplyCorridor.SEA_PORT_BARGE, LogisticsConvoyRules.pickBestCorridor(highwaysBlocked, false));

        // Maritime preference selects harbor/barge when operational
        assertEquals(SupplyCorridor.SEA_PORT_BARGE, LogisticsConvoyRules.pickBestCorridor(List.of(
                new CorridorCandidate(SupplyCorridor.LAND_NW_GATE, true, 0, 650.0),
                new CorridorCandidate(SupplyCorridor.SEA_PORT_BARGE, true, 0, 700.0)
        ), true));
    }

    @Test
    void escortEscalationScalesWithAmbushDangerAndCargoValue() {
        assertEquals(EscortTier.NONE, LogisticsConvoyRules.computeEscortTier(0, false));
        assertEquals(EscortTier.NONE, LogisticsConvoyRules.computeEscortTier(10, false));
        assertEquals(EscortTier.ARMORED_APC, LogisticsConvoyRules.computeEscortTier(25, false));
        assertEquals(EscortTier.ARMORED_APC, LogisticsConvoyRules.computeEscortTier(10, true));
        assertEquals(EscortTier.HEAVY_ARMOR_AND_AIR_COVER, LogisticsConvoyRules.computeEscortTier(55, false));
        assertEquals(EscortTier.HEAVY_ARMOR_AND_AIR_COVER, LogisticsConvoyRules.computeEscortTier(42, true));
    }

    @Test
    void frontlineSupplyPostureConservesAndContractsWhenDry() {
        assertEquals(SupplyPosture.FULL_COMBAT, LogisticsConvoyRules.evaluatePosture(200, 360, false));
        assertEquals(SupplyPosture.CONSERVE_AMMO, LogisticsConvoyRules.evaluatePosture(60, 360, false));
        assertEquals(SupplyPosture.CONSERVE_AMMO, LogisticsConvoyRules.evaluatePosture(0, 360, true));
        assertEquals(SupplyPosture.DEPLETED_FALLBACK, LogisticsConvoyRules.evaluatePosture(0, 360, false));
    }

    @Test
    void cookoffYieldScalesHonestlyAndStaysZeroWhenDry() {
        CookoffYield dry = LogisticsConvoyRules.computeCookoffYield(0.0F);
        assertFalse(dry.detonates());
        assertEquals(0, dry.secondaryBlasts());
        assertFalse(LogisticsConvoyRules.computeCookoffYield(Float.NaN).detonates());
        assertFalse(LogisticsConvoyRules.computeCookoffYield(7.9F).detonates());

        CookoffYield small = LogisticsConvoyRules.computeCookoffYield(20.0F);
        CookoffYield massive = LogisticsConvoyRules.computeCookoffYield(1200.0F);
        assertTrue(small.detonates());
        assertTrue(massive.detonates());
        assertTrue(massive.blastRadius() > small.blastRadius());
        assertTrue(massive.primaryDamage() > small.primaryDamage());
        assertTrue(massive.secondaryBlasts() >= small.secondaryBlasts());
        assertTrue(massive.blastRadius() <= 15.0, "Blast radius must stay bounded to protect city geometry");
        assertTrue(massive.scorchRadius() <= 12, "Scorch radius must stay bounded");
        assertTrue(massive.secondaryBlasts() <= 6, "Secondary chain count must stay bounded");
    }

    @Test
    void dangerDecayClampsWithinZeroToHundred() {
        assertEquals(0, LogisticsConvoyRules.decayDanger(3, 10));
        assertEquals(46, LogisticsConvoyRules.decayDanger(50, 4));
        assertEquals(100, LogisticsConvoyRules.decayDanger(150, 0));
    }

    @Test
    void corridorSelectionReturnsNullWhenAllBlockedAndIgnoresMalformedCandidates() {
        assertNull(LogisticsConvoyRules.pickBestCorridor(List.of(), false));
        assertNull(LogisticsConvoyRules.pickBestCorridor(List.of(
                new CorridorCandidate(SupplyCorridor.LAND_NW_GATE, false, 0, 100.0),
                new CorridorCandidate(SupplyCorridor.LAND_NE_GATE, true, 96, 100.0),
                new CorridorCandidate(null, true, 0, 50.0),
                new CorridorCandidate(SupplyCorridor.SEA_PORT_BARGE, true, 0, Double.NaN)
        ), false));
    }

    @Test
    void wreckFireCooldownAdvancesHonestlyWithoutUnderflow() {
        assertEquals(600, LogisticsConvoyRules.advanceFireCooldown(600, 1000L, 900L));
        assertEquals(350, LogisticsConvoyRules.advanceFireCooldown(600, 1000L, 1250L));
        assertEquals(0, LogisticsConvoyRules.advanceFireCooldown(600, 1000L, 11000L));
        assertEquals(0, LogisticsConvoyRules.advanceFireCooldown(0, 1000L, 2000L));
    }
}
