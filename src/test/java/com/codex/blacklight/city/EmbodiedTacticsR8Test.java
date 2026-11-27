package com.codex.blacklight.city;

import com.codex.blacklight.client.BattlefieldSkylineRenderer;
import com.codex.blacklight.client.CrowdProxyRenderer;
import com.codex.blacklight.client.DistantBattleAudio;
import com.codex.blacklight.client.EmbodiedBattlefieldOverlayRenderer;
import com.codex.blacklight.client.HordeVista;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class EmbodiedTacticsR8Test {
    @Test
    void stalkerPincerWaypointsSplitBilaterallyAndSnapWithinCloseRange() {
        var left = EmbodiedTactics.computePincerWaypoint(0.0, 20.0, 0.0, 0.0, -1, 9.0);
        var right = EmbodiedTactics.computePincerWaypoint(0.0, 20.0, 0.0, 0.0, 1, 9.0);
        // Moving along -Z toward (0,0): wings must mirror cleanly across X with strong lateral offset
        assertTrue(left.x() * right.x() < 0.0, "Left and right pincer wings must flank opposite sides");
        assertEquals(Math.abs(left.x()), Math.abs(right.x()), 1e-6);
        assertTrue(Math.abs(left.x()) >= 6.0, "Flanking offset must arc wide around firing line: " + left.x());
        assertTrue(left.z() > 0.0 && left.z() < 20.0, "Pincer waypoint must stay forward between attacker and target");

        // Inside 7.5m snap distance, commit directly onto target coordinates
        var snap = EmbodiedTactics.computePincerWaypoint(0.0, 6.0, 0.0, 0.0, 1, 9.0);
        assertEquals(0.0, snap.x(), 1e-6);
        assertEquals(0.0, snap.z(), 1e-6);
    }

    @Test
    void crescentVanguardSpreadsAcrossFiveLanesAndSnapsAtBarricade() {
        var outerL = EmbodiedTactics.computeCrescentWaypoint(0.0, 18.0, 0.0, 0.0, -2);
        var center = EmbodiedTactics.computeCrescentWaypoint(0.0, 18.0, 0.0, 0.0, 0);
        var outerR = EmbodiedTactics.computeCrescentWaypoint(0.0, 18.0, 0.0, 0.0, 2);
        assertEquals(0.0, center.x(), 1e-6);
        assertTrue(outerL.x() * outerR.x() < 0.0, "Outer lanes must mirror laterally");
        assertTrue(Math.abs(outerL.x()) > 3.5, "Outer crescent lanes should spread wider than single file");
        assertTrue(outerL.z() > center.z(), "Outer crescent tips trail slightly behind center apex");

        var close = EmbodiedTactics.computeCrescentWaypoint(0.0, 5.0, 0.0, 0.0, 2);
        assertEquals(0.0, close.x(), 1e-6);
        assertEquals(0.0, close.z(), 1e-6);
    }

    @Test
    void civilianEvacuationPrefersSafeHemisphereShelterAndFormsAvenueStreams() {
        // Threat at north (0, -8), civilian at (0, 0): refuge behind threat (0, -20) MUST be rejected;
        // safe southern police checkpoint at (4, 22) MUST be chosen!
        var behindThreat = new EmbodiedTactics.Point2D(0.0, -20.0);
        var safeCheckpoint = new EmbodiedTactics.Point2D(4.0, 22.0);
        var chosen = EmbodiedTactics.selectCivilianEvacuationVector(
                0.0, 0.0, 0.0, -8.0, List.of(behindThreat, safeCheckpoint), List.of(), false);
        assertEquals(safeCheckpoint.x(), chosen.x(), 1e-6);
        assertEquals(safeCheckpoint.z(), chosen.z(), 1e-6);

        // No safe shelter (only refuge is strictly behind western threat at (-20, 2)) -> align cleanly down east-west avenue
        var behindWestThreat = new EmbodiedTactics.Point2D(-20.0, 2.0);
        var roadStream = EmbodiedTactics.selectCivilianEvacuationVector(
                0.0, 0.0, -6.0, 2.0, List.of(behindWestThreat),
                List.of(new EmbodiedTactics.Point2D(1.0, 0.1)), true);
        assertTrue(roadStream.x() > 12.0, "East-west avenue stream must move decisively eastward away from threat: " + roadStream);
        assertTrue(Math.abs(roadStream.z()) < 6.0, "Avenue escape must stay tightly road-aligned rather than radial scatter");

        // Primary shelter beats closer roving soldier; close <3.0m refuge skipped to prevent walk() 2.5m oscillation
        var farShelter = new EmbodiedTactics.Point2D(0.0, 24.0);
        var nearSoldier = new EmbodiedTactics.Point2D(0.0, 8.0);
        var preferShelter = EmbodiedTactics.selectCivilianEvacuationVector(
                0.0, 0.0, 0.0, -10.0, List.of(farShelter), List.of(nearSoldier), List.of(), false);
        assertEquals(farShelter.z(), preferShelter.z(), 1e-6, "Primary shelter must take precedence over secondary roving soldier");
        // Once inside primary shelter (<3.0m), stay sheltered instead of being ejected back onto the street!
        var arrivedShelter = new EmbodiedTactics.Point2D(0.0, 2.4);
        var stayInside = EmbodiedTactics.selectCivilianEvacuationVector(
                0.0, 0.0, 0.0, -10.0, List.of(arrivedShelter), List.of(), List.of(), false);
        assertEquals(arrivedShelter.z(), stayInside.z(), 1e-6, "Arrived civilian must remain inside primary shelter");
        assertEquals(1, EmbodiedTactics.wingSignFor(new java.util.UUID(0L, 2L)));
        assertEquals(-1, EmbodiedTactics.wingSignFor(new java.util.UUID(0L, 3L)));
    }

    @Test
    void armorTargetPriorityFavorsJuggernautBruteCommandNodeAndReconOverStrayCommon() {
        double strayClose = EmbodiedTactics.armorTargetScore(false, false, false, false, false, 1, 8.0 * 8.0);
        double reconCluster = EmbodiedTactics.armorTargetScore(true, false, false, false, false, 6, 22.0 * 22.0);
        double node = EmbodiedTactics.armorTargetScore(false, false, false, false, true, 1, 20.0 * 20.0);
        double brute = EmbodiedTactics.armorTargetScore(false, false, true, false, false, 1, 20.0 * 20.0);
        double juggernaut = EmbodiedTactics.armorTargetScore(false, true, false, false, false, 1, 24.0 * 24.0);

        assertTrue(juggernaut > brute);
        assertTrue(brute > node);
        assertTrue(node > strayClose);
        assertTrue(reconCluster > strayClose);
    }

    @Test
    void continuousDistanceBridgeEliminatesHardPopInsAcrossVisualAndAudioBands() {
        // Tier 1 CrowdProxy smooth edge scale inside [56, 140]
        assertEquals(0.0F, CrowdProxyRenderer.tier1EdgeScale(55.9), 1e-6F);
        assertEquals(0.35F, CrowdProxyRenderer.tier1EdgeScale(56.0), 1e-4F);
        assertTrue(CrowdProxyRenderer.tier1EdgeScale(59.0) > 0.6F && CrowdProxyRenderer.tier1EdgeScale(59.0) < 0.75F);
        assertEquals(1.0F, CrowdProxyRenderer.tier1EdgeScale(80.0), 1e-6F);
        assertTrue(CrowdProxyRenderer.tier1EdgeScale(137.0) > 0.6F && CrowdProxyRenderer.tier1EdgeScale(137.0) < 0.75F);
        assertEquals(0.0F, CrowdProxyRenderer.tier1EdgeScale(140.1), 1e-6F);

        // BattlefieldSkylineRenderer smooth approach fade over [32, 52]
        assertEquals(0.0F, BattlefieldSkylineRenderer.approachFade(32.0), 1e-6F);
        assertEquals(0.5F, BattlefieldSkylineRenderer.approachFade(42.0), 1e-4F);
        assertEquals(1.0F, BattlefieldSkylineRenderer.approachFade(52.0), 1e-6F);

        // HordeVista smooth edge height scale
        assertEquals(0.0F, HordeVista.edgeHeightScale(16.9, 56.0), 1e-6F);
        assertEquals(1.0F, HordeVista.edgeHeightScale(35.0, 56.0), 1e-6F);
        assertTrue(HordeVista.edgeHeightScale(53.5, 56.0) > 0.6F && HordeVista.edgeHeightScale(53.5, 56.0) < 0.75F);

        // DistantBattleAudio close-range 36..70m bridge
        assertEquals(0.0F, DistantBattleAudio.closeBridgeVolume(30.0, 0.8F), 1e-6F);
        assertTrue(DistantBattleAudio.closeBridgeVolume(55.0, 0.8F) > 0.08F);
        assertEquals(0.0F, DistantBattleAudio.closeBridgeVolume(70.0, 0.8F), 1e-6F);
        assertTrue(DistantBattleAudio.isCloseCombatHotspot(com.codex.blacklight.network.TheaterSkylinePayload.HOTSPOT_ARTILLERY));
        assertTrue(DistantBattleAudio.isCloseCombatHotspot(com.codex.blacklight.network.TheaterSkylinePayload.HOTSPOT_BATTLE_SMOKE));
        assertFalse(DistantBattleAudio.isCloseCombatHotspot(com.codex.blacklight.network.TheaterSkylinePayload.HOTSPOT_RED_SPORE));

        // Embodied overlay synaptic pulse stays strictly normalized in [0, 1] and inactive before config load
        assertFalse(EmbodiedBattlefieldOverlayRenderer.isActiveNow());
        float p = EmbodiedBattlefieldOverlayRenderer.synapticPulse(42.5F, 12345);
        assertTrue(p >= 0.0F && p <= 1.0F);
    }
}
