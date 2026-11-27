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

    @Test
    void p2_06_losAngelesDoublePrecisionPreservesTorsoWidthAtThirteenMillionX() {
        double laX = 13_129_400.0;
        double laZ = 200.0;
        var front = new CrowdProxySimulation.FrontSpec(laX, 64.0, laZ, 1.0, 0.0, 80, false, 42);
        var agents = CrowdProxySimulation.buildProxiesForFronts(List.of(front), 20);
        assertFalse(agents.isEmpty());
        for (var a : agents) {
            double camX = a.x - 80.0;
            float torsoWidth = CrowdProxyRenderer.torsoWidthAtWorldX(a.x, camX);
            assertEquals(0.44F, torsoWidth, 1e-4F,
                    "Torso vertices at Los Angeles X=" + a.x + " must keep exact 0.44 separation");
        }
    }

    @Test
    void p2_07_largePositiveAndNegative32BitSeedsAnimateAcrossFrames() {
        int[] extremeSeeds = { Integer.MAX_VALUE, Integer.MIN_VALUE, 0x7FFF1234, -1_234_567_890, 0x61C88647 };
        for (int seed : extremeSeeds) {
            float phase = CrowdProxySimulation.normalizedPhase(seed);
            assertTrue(phase >= 0.0F && phase < net.minecraft.util.Mth.TWO_PI,
                    "Normalized phase must be in [0, 2*PI) for seed=" + seed);
            float prev = CrowdProxyRenderer.computeStride(0.0F, CrowdProxySimulation.Faction.INFECTED, seed);
            int changes = 0;
            for (int tick = 1; tick <= 12; tick++) {
                float cur = CrowdProxyRenderer.computeStride(tick, CrowdProxySimulation.Faction.INFECTED, seed);
                if (Math.abs(cur - prev) > 1e-3F) changes++;
                prev = cur;
            }
            assertTrue(changes >= 10, "Stride must animate smoothly across consecutive frames for seed=" + seed + " (changes=" + changes + ")");
        }
    }

    @Test
    void perf_03_frontAabbCullingSkipsOutOfRangeFrontsAndHordeVistaStopsCleanlyAt56m() {
        var nearFront = new CrowdProxySimulation.FrontSpec(200.0, 64.0, 200.0, 1.0, 0.0, 90, false, 11);
        var farFront = new CrowdProxySimulation.FrontSpec(1100.0, 64.0, 1100.0, 0.0, 1.0, 90, true, 22);
        var clusters = CrowdProxySimulation.buildClustersForFronts(List.of(nearFront, farFront), 120);
        assertEquals(2, clusters.size());
        // Player at (100, 64, 200): nearFront is ~100m away (in range), farFront is ~1345m away (culled!)
        assertTrue(CrowdProxySimulation.isClusterWithinUpdateRange(clusters.get(0).bounds, 100.0, 64.0, 200.0));
        assertFalse(CrowdProxySimulation.isClusterWithinUpdateRange(clusters.get(1).bounds, 100.0, 64.0, 200.0),
                "Out-of-range front AABB (~1345m) must be skipped before updating individual agents");

        // Explicit 80m vs 400m front-culling check as well
        var front80 = new CrowdProxySimulation.FrontSpec(180.0, 64.0, 200.0, 1.0, 0.0, 90, false, 33);
        var front400 = new CrowdProxySimulation.FrontSpec(500.0, 64.0, 200.0, 1.0, 0.0, 90, true, 44);
        var pair = CrowdProxySimulation.buildClustersForFronts(List.of(front80, front400), 120);
        assertTrue(CrowdProxySimulation.isClusterWithinUpdateRange(pair.get(0).bounds, 100.0, 64.0, 200.0),
                "80m front must stay within Tier 1 update range");
        assertFalse(CrowdProxySimulation.isClusterWithinUpdateRange(pair.get(1).bounds, 100.0, 64.0, 200.0),
                "400m front must be culled before per-agent Tier 1 updates");

        // Crisp ownership boundary between HordeVista ([17, 56)m) and CrowdProxy ([56, 140]m) — ZERO 56..125m overlap!
        assertEquals(56.0, HordeVista.maxDrawDistance(true), 1e-6);
        assertEquals(125.0, HordeVista.maxDrawDistance(false), 1e-6);
        assertTrue(HordeVista.shouldDrawBodyAtDistSq(35.0 * 35.0, true));
        assertFalse(HordeVista.shouldDrawBodyAtDistSq(56.0 * 56.0, true), "HordeVista must not overlap Tier 1 at 56m");
        assertFalse(HordeVista.shouldDrawBodyAtDistSq(90.0 * 90.0, true), "HordeVista must not double-draw at 90m");
        assertTrue(CrowdProxySimulation.isInTier1Band(56.0 * 56.0));
        assertTrue(CrowdProxySimulation.isInTier1Band(90.0 * 90.0));
    }

    @Test
    void r7_multiEchelonOrderVsChaosGeneratesDistinctTacticalRolesAndEnvelopmentVectors() {
        var front = new CrowdProxySimulation.FrontSpec(670.0, 64.0, 800.0, 0.0, -1.0, 95, false, 777);
        var agents = CrowdProxySimulation.buildProxiesForFronts(List.of(front), 240);
        assertTrue(agents.size() <= 240 && agents.size() >= 180, "Expected rich populated front: " + agents.size());

        long vanguard = agents.stream().filter(a -> a.role == CrowdProxySimulation.Role.VANGUARD).count();
        long pincers = agents.stream().filter(a -> a.role == CrowdProxySimulation.Role.PINCER_FLANK).count();
        long juggernauts = agents.stream().filter(a -> a.role == CrowdProxySimulation.Role.JUGGERNAUT).count();
        long swarmNodes = agents.stream().filter(a -> a.role == CrowdProxySimulation.Role.SWARM_NODE).count();
        long firingLine = agents.stream().filter(a -> a.role == CrowdProxySimulation.Role.FIRING_LINE).count();
        long armor = agents.stream().filter(a -> a.role == CrowdProxySimulation.Role.ARMOR_SPEARHEAD).count();
        long reserves = agents.stream().filter(a -> a.role == CrowdProxySimulation.Role.RESERVE_COLUMN).count();
        long cmdPosts = agents.stream().filter(a -> a.role == CrowdProxySimulation.Role.COMMAND_POST).count();

        assertTrue(vanguard > 20, "Must have surging vanguard wave");
        assertTrue(pincers >= 10, "Must have intelligent flanking pincers");
        assertTrue(juggernauts >= 2, "Must have towering heavy Juggernauts");
        assertTrue(swarmNodes >= 1, "Must have rear intelligent Swarm Nodes");
        assertTrue(firingLine >= 15, "Must have disciplined front firing-line fireteams");
        assertTrue(armor >= 2, "Must have hull-down armored spearhead");
        assertTrue(reserves >= 8, "Must have disciplined rear twin-file reserve columns");
        assertEquals(1, cmdPosts, "Must anchor a field command post behind the defense");

        // Verify Juggernauts genuinely tower above standard infected and pincers angle inward!
        assertTrue(agents.stream().filter(a -> a.role == CrowdProxySimulation.Role.JUGGERNAUT)
                .allMatch(a -> a.heightScale >= 2.0F), "Juggernauts must tower >= 2.0x height");
        assertTrue(agents.stream().filter(a -> a.role == CrowdProxySimulation.Role.PINCER_FLANK)
                .allMatch(a -> Math.abs(a.dirX) > 0.4F), "Flanking pincers must curve inward across the wings");
    }
}
