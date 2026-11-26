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

    @Test
    void p1_03_consolidateKeeps15PercentAndAdvances85PercentAndHandlesFourFrontCap() {
        // Case 1: 1,000 marching troops with next post available -> 150 stay stationed, 850 advance directly, 0 dumped to ready.
        var root = new StrategicHorde();
        root.ready = 1000;
        root.brood.born(1000);
        var postA = java.util.UUID.randomUUID();
        var postB = java.util.UUID.randomUUID();
        var wing = root.send(postA, 1000, 200);
        assertSame(root, wing);
        wing.mandate = "consolidate";
        assertEquals(0, root.ready);
        assertEquals(1000, wing.marching);

        int autoKeep = Math.max(8, wing.marching * 15 / 100);
        assertEquals(150, autoKeep);
        var advance = root.splitConsolidateAdvance(wing, postB,
                new net.minecraft.core.BlockPos(100, 64, 100),
                new net.minecraft.core.BlockPos(300, 64, 100),
                autoKeep, 200);
        root.collect();

        assertNotNull(advance, "Remaining 850 troops must advance directly onto next post");
        assertTrue(wing.stationed);
        assertEquals(150, wing.keep);
        assertEquals(150, wing.held());
        assertEquals(postB, advance.operation);
        assertEquals("consolidate", advance.mandate);
        assertEquals(850, advance.marching);
        assertEquals(0, root.ready, "Consolidate must NOT dump surplus back into ready reserve when next target is available");
        assertEquals(1000, root.living(), "Total personnel must remain strictly conserved");

        // Save/load must NOT clamp keep back down to 32.
        var reloaded = StrategicHorde.load(root.save());
        assertEquals(150, reloaded.keep);
        assertEquals(150, reloaded.held());
        assertEquals(850, reloaded.ordered(postB).marching);
        assertEquals(0, reloaded.ready);
        assertEquals(1000, reloaded.living());

        // Case 2: All 4 fronts already full -> keep 150 stationed, cleanly return 850 surplus to reserve without exceeding MAX_FRONTS.
        var full = new StrategicHorde();
        full.ready = 1300;
        full.brood.born(1300);
        var op1 = java.util.UUID.randomUUID();
        var op2 = java.util.UUID.randomUUID();
        var op3 = java.util.UUID.randomUUID();
        var op4 = java.util.UUID.randomUUID();
        var op5 = java.util.UUID.randomUUID();
        var w1 = full.send(op1, 1000, 200);
        full.send(op2, 100, 200);
        full.send(op3, 100, 200);
        full.send(op4, 100, 200);
        assertEquals(StrategicHorde.MAX_FRONTS, full.wings().size());
        w1.mandate = "consolidate";

        var overflowAdvance = full.splitConsolidateAdvance(w1, op5,
                new net.minecraft.core.BlockPos(0, 64, 0),
                new net.minecraft.core.BlockPos(200, 64, 0),
                150, 200);
        full.collect();
        assertNull(overflowAdvance, "Must not exceed MAX_FRONTS when 4 fronts are already active");
        assertEquals(StrategicHorde.MAX_FRONTS, full.wings().size());
        assertEquals(150, w1.held());
        assertEquals(850, full.ready);
        assertEquals(1300, full.living());
        var reloadedFull = StrategicHorde.load(full.save());
        assertEquals(1300, reloadedFull.living());
        assertEquals(150, reloadedFull.held());
    }

    @Test
    void p1_13_tier3EscalationOpensAddressableFormationsMobilizesAboveInitialCapAndPreservesLegacySaves() {
        var army = new TheaterArmy(false);
        assertEquals(FutianForce.TOTAL, army.establishment);
        assertEquals(FutianForce.POOLS, army.packages.length);
        assertEquals(FutianForce.TOTAL, army.size(TheaterArmy.Grade.CORPS, 0));

        // Simulate incremental TheaterEscalationSystem pulses all the way to Tier 3 (102,400)
        int target = TheaterEscalationSystem.targetAuthorized(false, 3);
        assertEquals(102_400, target);
        while (army.totalAuthorized() < target) {
            int pulse = Math.min(4096, target - army.totalAuthorized());
            army.applyEscalation(3, pulse);
        }
        assertEquals(102_400, army.totalAuthorized());
        assertEquals(102_400, army.living() + army.fallen);
        assertTrue(army.packages.length > FutianForce.POOLS, "Escalation must open real new battalion pools");
        assertEquals(army.packages.length * 64, army.postingLeaves());
        assertEquals(102_400, army.size(TheaterArmy.Grade.CORPS, 0), "CORPS limit must scale to escalated authorization");

        // Single CORPS-grade front must mobilize well above initial 15,870 cap!
        var frontA = army.registerLeaf(java.util.UUID.randomUUID(), 0);
        int sentCorps = army.mobilize(frontA, TheaterArmy.Grade.CORPS, 60_000);
        assertEquals(60_000, sentCorps);
        assertEquals(60_000, frontA.committed());
        assertTrue(frontA.arms.vehicles() > 0, "Mobilized escalated pools must allocate organic vehicles");

        // Newly opened escalated battalion pool (pool index 28 + 128 = 156 -> Reinforcement Division 9, still untouched in reserve)
        int escalatedPool = FutianForce.POOLS + 128;
        int escalatedLeaf = escalatedPool * 64;
        assertTrue(escalatedLeaf < army.postingLeaves());
        assertTrue(army.covers(TheaterArmy.Grade.CORPS, 0, escalatedLeaf));
        assertTrue(army.covers(TheaterArmy.Grade.DIVISION, escalatedLeaf, (escalatedPool + 15) * 64));
        assertFalse(army.covers(TheaterArmy.Grade.DIVISION, 0, escalatedLeaf), "Escalated division must not alias initial division");
        assertTrue(army.covers(TheaterArmy.Grade.BRIGADE, escalatedLeaf, (escalatedPool + 3) * 64));
        assertEquals(512, army.size(TheaterArmy.Grade.BATTALION, escalatedLeaf));
        assertEquals(2048, army.size(TheaterArmy.Grade.BRIGADE, escalatedLeaf));
        assertEquals(8192, army.size(TheaterArmy.Grade.DIVISION, escalatedLeaf));
        assertNotEquals(army.appointment(0, TheaterArmy.Grade.DIVISION), army.appointment(escalatedLeaf, TheaterArmy.Grade.DIVISION));

        var frontB = army.registerLeaf(java.util.UUID.randomUUID(), escalatedLeaf);
        int sentDiv = army.mobilize(frontB, TheaterArmy.Grade.DIVISION, 8192);
        assertEquals(8192, sentDiv, "Untouched escalated reinforcement division must mobilize full 8,192 strength");
        assertEquals(102_400, army.living() + army.fallen, "Multi-front mobilization must conserve personnel");

        // Save/load round-trip at Tier 3 preserves fronts, escalated pools, and vehicle serials
        int hullsBefore = army.depot.vehicles() + frontA.arms.vehicles() + frontB.arms.vehicles();
        var reloaded = TheaterArmy.load(army.save());
        assertEquals(102_400, reloaded.totalAuthorized());
        assertEquals(102_400, reloaded.living() + reloaded.fallen);
        assertEquals(army.packages.length, reloaded.packages.length);
        assertEquals(60_000, reloaded.fronts.get(frontA == null ? null : army.fronts.keySet().iterator().next()).committed());
        int hullsAfter = reloaded.depot.vehicles() + reloaded.fronts.values().stream().mapToInt(f -> f.arms.vehicles()).sum();
        assertEquals(hullsBefore, hullsAfter, "Equipment serial/hull ledger must round-trip without loss");

        // Legacy 6829da30 escalated save (reinforcedTotal > 0, no escalatedPools tag) must still load cleanly
        var legacy6829 = new TheaterArmy(false).save();
        int[] legacyRes = legacy6829.getIntArray("reserve");
        legacyRes[0] += 1000;
        legacy6829.putIntArray("reserve", legacyRes);
        legacy6829.putInt("escalationTier", 1);
        legacy6829.putInt("reinforcedTotal", 1000);
        var loaded6829 = TheaterArmy.load(legacy6829);
        assertEquals(FutianForce.TOTAL + 1000, loaded6829.totalAuthorized());
        assertEquals(FutianForce.TOTAL + 1000, loaded6829.living() + loaded6829.fallen);
        assertEquals(FutianForce.TOTAL + 1000, loaded6829.size(TheaterArmy.Grade.CORPS, 0));
    }

    @Test
    void p2_01_doctrineDistinguishesSingleWingAllArmyAndStaleIdAndRoundTrips() {
        var root = new StrategicHorde();
        root.ready = 1200;
        var opA = java.util.UUID.randomUUID();
        var opB = java.util.UUID.randomUUID();
        var staleId = java.util.UUID.randomUUID();
        var wA = root.send(opA, 400, 200);
        var wB = root.send(opB, 400, 200);
        assertEquals("march", wA.mandate);
        assertEquals("march", wB.mandate);

        // Single-wing order updates ONLY wing A
        assertEquals(1, StrategicHordeSystem.applyDoctrine(root, opA, "starve"));
        assertEquals("starve", wA.mandate);
        assertEquals("march", wB.mandate);

        // Explicit stale/invalid wing ID returns 0 and MUST NOT broadcast to any wing
        assertEquals(0, StrategicHordeSystem.applyDoctrine(root, staleId, "consolidate"));
        assertEquals("starve", wA.mandate);
        assertEquals("march", wB.mandate);

        // Explicit null target broadcasts to all active non-stationed wings
        assertEquals(2, StrategicHordeSystem.applyDoctrine(root, null, "overwhelm"));
        assertEquals("overwhelm", wA.mandate);
        assertEquals("overwhelm", wB.mandate);

        // Protocol round-trip preserves Force.mandate and Horde.doctrine
        var force = new com.codex.blacklight.network.CityFrontView.Force(
                opA, net.minecraft.core.BlockPos.ZERO, net.minecraft.core.BlockPos.ZERO, net.minecraft.core.BlockPos.ZERO,
                400, false, "starve");
        var view = new com.codex.blacklight.network.CityFrontView(
                java.util.List.of(), java.util.List.of(), java.util.List.of(force), java.util.List.of(),
                java.util.List.of(), java.util.List.of(), com.codex.blacklight.network.CityFrontView.Briefing.NONE,
                java.util.List.of(), com.codex.blacklight.network.TheaterView.EMPTY);
        var horde = new com.codex.blacklight.network.SwarmCampaignStatePayload.Horde(
                400, 800, 0, 0, 0L, null, opA, net.minecraft.core.BlockPos.ZERO, 32, -1, 0, "overwhelm");
        var payload = new com.codex.blacklight.network.SwarmCampaignStatePayload(
                1, true, true, 0, 0, 8, false, java.util.List.of(), null, null, null, null,
                com.codex.blacklight.network.SwarmCampaignRequestPayload.Action.CITY_MAP, 1, horde, view);
        var buf = new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        try {
            com.codex.blacklight.network.SwarmCampaignStatePayload.STREAM_CODEC.encode(buf, payload);
            var decoded = com.codex.blacklight.network.SwarmCampaignStatePayload.STREAM_CODEC.decode(buf);
            assertEquals("starve", decoded.city().forces().getFirst().mandate());
            assertEquals("overwhelm", decoded.horde().doctrine());
        } finally {
            buf.release();
        }
    }

    @Test
    void p2_05_bodyPileClimbCountsAcrossTwoBlockBucketSeamWithDedup() {
        // 5 infected straddling the x=2.0 bucket boundary (3 on x=1.8..1.95, 2 on x=2.05..2.20), plus 1 distant mob at x=9.0
        var points = java.util.List.of(
                new BodyPileClimbSystem.MobPoint(1, 1.80, 64.0, 10.0),
                new BodyPileClimbSystem.MobPoint(2, 1.90, 64.0, 10.4),
                new BodyPileClimbSystem.MobPoint(3, 1.95, 64.0, 10.8),
                new BodyPileClimbSystem.MobPoint(4, 2.05, 64.0, 10.2),
                new BodyPileClimbSystem.MobPoint(5, 2.20, 64.0, 10.6),
                new BodyPileClimbSystem.MobPoint(5, 2.20, 64.0, 10.6), // duplicate entity ID must not double-count
                new BodyPileClimbSystem.MobPoint(6, 9.00, 64.0, 10.0)  // outside 2.25m radius
        );
        int count = BodyPileClimbSystem.countNeighborsAcrossBuckets(points, 0);
        assertEquals(5, count, "3+2 split across a bucket seam must be counted together as 5");
        assertTrue(BodyPileClimbSystem.computeClimbBoost(count, true, 2, 0.5) > 0.0);

        // Edge sliver check (x=1.9 vs x=4.1 -> dist=2.20 <= 2.25): stride 3 guarantees 3x3 bucket probe never misses it
        var sliverPoints = java.util.List.of(
                new BodyPileClimbSystem.MobPoint(10, 1.90, 64.0, 10.0),
                new BodyPileClimbSystem.MobPoint(11, 4.10, 64.0, 10.0)
        );
        assertEquals(2, BodyPileClimbSystem.countNeighborsAcrossBuckets(sliverPoints, 0),
                "Pair at x=1.9 and x=4.1 (dist=2.20 <= 2.25) must be found by 3x3 bucket probe");

        // Co-located players merge into 1 AABB while a far player remains separate
        var merged = BodyPileClimbSystem.mergePlayerBoxes(java.util.List.of(
                new net.minecraft.world.phys.AABB(0, 60, 0, 128, 108, 128),
                new net.minecraft.world.phys.AABB(20, 60, 20, 148, 108, 148),
                new net.minecraft.world.phys.AABB(500, 60, 500, 628, 108, 628)
        ));
        assertEquals(2, merged.size(), "Two overlapping player boxes must merge into one query");
    }

    @Test
    void p2_12_consecutiveSiegesClearContactLossAndPersistMidChain() {
        var root = new StrategicHorde();
        root.ready = 1000;
        var post1 = java.util.UUID.randomUUID();
        var post2 = java.util.UUID.randomUUID();
        var wing = root.send(post1, 1000, 0);
        wing.mandate = "overwhelm";
        // Simulate battle 1 taking 75 losses across skirmish pulses
        wing.loseMarching(75);
        wing.contactLoss += 75;
        wing.contact = 200;
        wing.lastBattleLoss = wing.contactLoss;
        wing.siegeCommitted = true;

        // Settle battle 1 before chaining to post 2
        wing.settleBattleForNextOrder();
        wing.operation = post2;
        wing.departure = new net.minecraft.core.BlockPos(0, 64, 0);
        wing.orderedAt = new net.minecraft.core.BlockPos(150, 64, 0);
        wing.travel = 200;
        wing.travelAtDeparture = 200;

        assertEquals(0, wing.contactLoss, "contactLoss must reset to 0 before starting battle 2");
        assertEquals(0, wing.contact, "contact clock must reset to 0 before starting battle 2");
        assertFalse(wing.siegeCommitted, "siegeCommitted must clear so post 2 mobilizes cleanly");

        // Mid-chain save/reload must keep reset counters intact
        var reloaded = StrategicHorde.load(root.save());
        var reloadedWing = reloaded.ordered(post2);
        assertNotNull(reloadedWing);
        assertEquals(0, reloadedWing.contactLoss);
        assertEquals(0, reloadedWing.contact);
        assertFalse(reloadedWing.siegeCommitted);

        // Battle 2 takes 30 losses -> battle 2 report MUST record 30, NOT 105!
        reloadedWing.loseMarching(30);
        reloadedWing.contactLoss += 30;
        reloadedWing.contact = 200;
        reloadedWing.lastBattleLoss = reloadedWing.contactLoss;
        assertEquals(30, reloadedWing.lastBattleLoss, "Battle 2 report must not bleed Battle 1 losses");
    }
}
