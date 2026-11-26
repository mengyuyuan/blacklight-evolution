package com.codex.blacklight.client;

import com.codex.blacklight.config.BattlefieldVisualConfig;
import com.codex.blacklight.network.TheaterSkylinePayload;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CrowdLodPhase42Test {
    @Test
    void tier1StrictlyMasksNearEntitiesAndTier2CoversFarAvenueBand() {
        // Tier 1: [56, 140] blocks — strictly zero overlap with <56m embodied entities
        assertFalse(CrowdProxySimulation.isInTier1Band(30.0 * 30.0));
        assertFalse(CrowdProxySimulation.isInTier1Band(55.9 * 55.9));
        assertTrue(CrowdProxySimulation.isInTier1Band(56.0 * 56.0));
        assertTrue(CrowdProxySimulation.isInTier1Band(100.0 * 100.0));
        assertTrue(CrowdProxySimulation.isInTier1Band(140.0 * 140.0));
        assertFalse(CrowdProxySimulation.isInTier1Band(141.0 * 141.0));

        // Tier 2: [140, 450] blocks with smooth edge fade
        assertEquals(0.0F, DistantHordeBillboardRenderer.bandAlpha(139.0), 1e-6F);
        assertTrue(DistantHordeBillboardRenderer.bandAlpha(152.5) > 0.4F);
        assertEquals(1.0F, DistantHordeBillboardRenderer.bandAlpha(260.0), 1e-6F);
        assertTrue(DistantHordeBillboardRenderer.bandAlpha(430.0) < 0.6F && DistantHordeBillboardRenderer.bandAlpha(430.0) > 0.4F);
        assertEquals(0.0F, DistantHordeBillboardRenderer.bandAlpha(451.0), 1e-6F);
    }

    @Test
    void dualFactionMultiFrontSimulationRespectsCapAndSpawnsBothSides() {
        var spots = List.of(
                new TheaterSkylinePayload.Hotspot(670, 80, 560, TheaterSkylinePayload.HOTSPOT_BATTLE_SMOKE, 90, 450, 1520),
                new TheaterSkylinePayload.Hotspot(1024, 80, 860, TheaterSkylinePayload.HOTSPOT_HELI_PATROL, 85, 980, 1520),
                new TheaterSkylinePayload.Hotspot(256, 80, 858, TheaterSkylinePayload.HOTSPOT_RED_SPORE, 80, 450, 1520),
                new TheaterSkylinePayload.Hotspot(1280, 80, 960, TheaterSkylinePayload.HOTSPOT_BATTLE_SMOKE, 75, 980, 1520),
                new TheaterSkylinePayload.Hotspot(303, 80, 149, TheaterSkylinePayload.HOTSPOT_BATTLE_SMOKE, 70, 980, 1520)
        );
        var skyline = new TheaterSkylinePayload(ResourceLocation.fromNamespaceAndPath("blacklight", "futian"), 4, new int[12], spots);
        var fronts = CrowdProxySimulation.collectFronts(skyline, null);
        assertEquals(CrowdProxySimulation.MAX_ACTIVE_FRONTS, fronts.size());

        // Cap clamping
        var agentsZero = CrowdProxySimulation.buildProxiesForFronts(fronts, 0);
        assertTrue(agentsZero.isEmpty());

        var agentsCap = CrowdProxySimulation.buildProxiesForFronts(fronts, 240);
        assertTrue(agentsCap.size() <= 240 && agentsCap.size() >= 100);

        long infected = agentsCap.stream().filter(a -> a.faction == CrowdProxySimulation.Faction.INFECTED).count();
        long military = agentsCap.stream().filter(a -> a.faction == CrowdProxySimulation.Faction.MILITARY).count();
        long watch = agentsCap.stream().filter(a -> a.faction == CrowdProxySimulation.Faction.BLACKWATCH).count();
        long armored = agentsCap.stream().filter(a -> a.armored).count();
        assertTrue(infected > 0, "Expected infected wave proxies");
        assertTrue(military > 0, "Expected Regular Army defense proxies");
        assertTrue(watch > 0, "Expected Blackwatch proxies on heli-patrol front");
        assertTrue(armored > 0, "Expected armored silhouettes in defense columns");
    }

    @Test
    void offPresetGuaranteesZeroProxyBudgetAndDhAutoCompatPreservesDynamicLayers() {
        var off = BattlefieldVisualConfig.valuesFor(BattlefieldVisualConfig.QualityPreset.OFF);
        assertFalse(off.crowdProxy());
        assertEquals(0, off.crowdCap());
        assertFalse(off.farBillboard());

        CrowdProxySimulation.clear();
        assertEquals(0, CrowdProxySimulation.activeCount());

        // Even when DH is installed in AUTO_COMPAT, only static City Massing yields; dynamic war/crowd layers stay enabled!
        boolean massingWithDh = DistantHorizonsCompat.shouldRenderCityMassing(
                BattlefieldVisualConfig.MassingMode.AUTO, BattlefieldVisualConfig.DhPolicy.AUTO_COMPAT, true);
        assertFalse(massingWithDh);
        var balanced = BattlefieldVisualConfig.valuesFor(BattlefieldVisualConfig.QualityPreset.BALANCED);
        assertTrue(balanced.skylineWar() && balanced.crowdProxy() && balanced.farBillboard());
    }
}
