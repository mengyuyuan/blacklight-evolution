package com.codex.blacklight.city;

import com.codex.blacklight.client.MusterScreen;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TheaterPhase3EbbtideTest {
    @Test
    void theaterArmyEscalationPreservesStrictPersonnelConservationAndLegacySaveCompat() {
        var regular = new TheaterArmy(false);
        assertEquals(FutianForce.TOTAL, regular.establishment);
        assertEquals(FutianForce.TOTAL, regular.totalAuthorized());
        assertEquals(FutianForce.TOTAL, regular.living() + regular.fallen);

        // Save at Tier 0 (should omit escalationTier/reinforcedTotal for .34 compatibility)
        CompoundTag legacyTag = regular.save();
        assertFalse(legacyTag.contains("escalationTier"));
        assertFalse(legacyTag.contains("reinforcedTotal"));
        var reloadedLegacy = TheaterArmy.load(legacyTag);
        assertEquals(0, reloadedLegacy.escalationTier);
        assertEquals(FutianForce.TOTAL, reloadedLegacy.totalAuthorized());

        // Escalate all the way to Tier 3 (102,400 Regular Army + Marine Brigades)
        int needed = TheaterEscalationSystem.targetAuthorized(false, 3) - reloadedLegacy.totalAuthorized();
        assertTrue(needed > 80_000);
        int added = reloadedLegacy.applyEscalation(3, needed);
        assertEquals(needed, added);
        assertEquals(3, reloadedLegacy.escalationTier);
        assertEquals(102_400, reloadedLegacy.totalAuthorized());
        assertEquals(102_400, reloadedLegacy.living() + reloadedLegacy.fallen);

        // Round-trip save & load at Tier 3 must keep strict personnel conservation
        CompoundTag escalatedTag = reloadedLegacy.save();
        var reloadedEscalated = TheaterArmy.load(escalatedTag);
        assertEquals(3, reloadedEscalated.escalationTier);
        assertEquals(102_400, reloadedEscalated.totalAuthorized());
        assertEquals(102_400, reloadedEscalated.living() + reloadedEscalated.fallen);

        // Regression: escalated mobilization must clamp CorpsStores serials to battalion kit size and never break idleKit()
        var postId = java.util.UUID.randomUUID();
        var front = reloadedEscalated.register(postId);
        int sent = reloadedEscalated.mobilize(front, TheaterArmy.Grade.CORPS, 6000);
        assertTrue(sent > 0);
        assertFalse(reloadedEscalated.idleKit(front.leaf / 64));
        reloadedEscalated.rotateHome(front, 0);
        assertEquals(102_400, reloadedEscalated.living() + reloadedEscalated.fallen);

        // Regression: partial escalation at tier 3 followed by lower tier-2 pulse must NOT deadlock
        var watch = new TheaterArmy(true);
        assertEquals(1024, watch.applyEscalation(3, 1024));
        assertEquals(1024, watch.applyEscalation(2, 1024));
        assertEquals(FutianForce.WATCH.total + 2048, watch.living() + watch.fallen);
    }

    @Test
    void escalationTiersAndChokepointInflowRespondToCrisisAndEncirclement() {
        assertEquals(0, TheaterEscalationSystem.evaluateTargetTier(0, 0, 0));
        assertEquals(1, TheaterEscalationSystem.evaluateTargetTier(2, 1, 500));
        assertEquals(1, TheaterEscalationSystem.evaluateTargetTier(0, 3, 0));
        assertEquals(1, TheaterEscalationSystem.evaluateTargetTier(0, 0, 15_000));
        assertEquals(2, TheaterEscalationSystem.evaluateTargetTier(3, 2, 0));
        assertEquals(2, TheaterEscalationSystem.evaluateTargetTier(0, 6, 0));
        assertEquals(2, TheaterEscalationSystem.evaluateTargetTier(0, 0, 120_000));
        assertEquals(3, TheaterEscalationSystem.evaluateTargetTier(4, 0, 0));
        assertEquals(3, TheaterEscalationSystem.evaluateTargetTier(0, 9, 0));
        assertEquals(3, TheaterEscalationSystem.evaluateTargetTier(0, 0, 600_000));

        // Chokepoint inflow rates: normal 100%, 1-gate bottleneck 60%, all gates cut = 25% (-75%)
        assertEquals(1.00, TheaterEscalationSystem.computeInflowRate(4, 2), 1e-6);
        assertEquals(1.00, TheaterEscalationSystem.computeInflowRate(1, 1), 1e-6);
        assertEquals(0.60, TheaterEscalationSystem.computeInflowRate(1, 0), 1e-6);
        assertEquals(0.60, TheaterEscalationSystem.computeInflowRate(0, 1), 1e-6);
        assertEquals(0.25, TheaterEscalationSystem.computeInflowRate(0, 0), 1e-6);
    }

    @Test
    void bodyPileClimbScalesBarricadesOnlyAndTriggersAntiPilePriority() {
        assertEquals(BodyPileClimbSystem.CLIMB_VY_BOOST,
                BodyPileClimbSystem.computeClimbBoost(5, true, 2, 1.0), 1e-6);
        assertEquals(0.0, BodyPileClimbSystem.computeClimbBoost(4, true, 2, 1.0), 1e-6);
        assertEquals(0.0, BodyPileClimbSystem.computeClimbBoost(8, false, 2, 1.0), 1e-6);
        // 5-block wall or >3.5m above base must NOT climb (no skyscraper scaling)
        assertEquals(0.0, BodyPileClimbSystem.computeClimbBoost(10, true, 5, 1.0), 1e-6);
        assertEquals(0.0, BodyPileClimbSystem.computeClimbBoost(10, true, 2, 3.8), 1e-6);

        assertEquals(BodyPileClimbSystem.ANTI_PILE_PRIORITY_BONUS, BodyPileClimbSystem.antiPileTargetPriority(5));
        assertEquals(0, BodyPileClimbSystem.antiPileTargetPriority(3));
    }

    @Test
    void lowHoverHelicopterTakesHullRiskAndAbortsBelowFortyFivePercent() {
        var safeHigh = BodyPileClimbSystem.evaluateLowHoverRisk(true, 12.0, 20, true, 0.80F);
        assertEquals(0F, safeHigh.damage());
        assertFalse(safeHigh.shouldAbort());

        var safeCruise = BodyPileClimbSystem.evaluateLowHoverRisk(false, 5.0, 20, true, 0.80F);
        assertEquals(0F, safeCruise.damage());
        assertFalse(safeCruise.shouldAbort());

        var riskLow = BodyPileClimbSystem.evaluateLowHoverRisk(true, 6.0, 12, false, 0.80F);
        assertTrue(riskLow.damage() > 0F);
        assertFalse(riskLow.shouldAbort());

        var abortRisk = BodyPileClimbSystem.evaluateLowHoverRisk(true, 5.0, 14, true, 0.46F);
        assertTrue(abortRisk.damage() >= 16.0F);
        assertTrue(abortRisk.shouldAbort());
    }

    @Test
    void musterBroodPresetsPreserveExactBudgetAndSpecialization() {
        for (var preset : MusterScreen.Preset.values()) {
            int[] counts = MusterScreen.computePresetCounts(preset, 1000);
            assertEquals(10, counts.length);
            int sum = 0;
            for (int c : counts) {
                assertTrue(c >= 0);
                sum += c;
            }
            assertEquals(1000, sum);
        }
        int[] siege = MusterScreen.computePresetCounts(MusterScreen.Preset.SIEGE_BREAKER, 1000);
        int[] speed = MusterScreen.computePresetCounts(MusterScreen.Preset.SPEED_FLOOD, 1000);
        assertTrue(siege[4] > speed[4]); // Brute (index 4) heavier in Siege Breaker
        assertTrue(speed[1] > siege[1]); // Stalker (index 1) heavier in Speed Flood
    }
}
