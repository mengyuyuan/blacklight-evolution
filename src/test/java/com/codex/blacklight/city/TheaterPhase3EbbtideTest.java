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

        // Case 3 (Codex R2 counterexample): Mixed 60 troops = 20 live field entities + 40 abstract marching -> 9 stay stationed, 51 advance directly, 0 to ready!
        var mixed = new StrategicHorde();
        mixed.ready = 60;
        mixed.brood.born(60);
        var p1 = java.util.UUID.randomUUID();
        var p2 = java.util.UUID.randomUUID();
        var mWing = mixed.send(p1, 60, 0);
        mWing.mandate = "consolidate";
        for (int i = 0; i < 20; i++) {
            assertTrue(mWing.deploy(java.util.UUID.randomUUID()));
        }
        assertEquals(20, mWing.field.size());
        assertEquals(40, mWing.marching);
        int keep9 = Math.max(8, 60 * 15 / 100);
        assertEquals(9, keep9);
        var mAdv = mixed.splitConsolidateAdvance(mWing, p2,
                new net.minecraft.core.BlockPos(100, 64, 100),
                new net.minecraft.core.BlockPos(260, 64, 100),
                keep9, 200);
        mixed.collect();
        assertNotNull(mAdv);
        assertEquals(9, mWing.held());
        assertEquals(9, mWing.field.size());
        assertEquals(0, mWing.marching);
        assertEquals(40, mAdv.marching);
        assertEquals(11, mAdv.field.size());
        assertEquals(51, mAdv.marching + mAdv.field.size(), "51 troops (40 marching + 11 transferred live field) must advance");
        assertEquals(0, mixed.ready, "0 surplus may be dumped into ready reserve");
        assertEquals(60, mixed.living());

        var mReloaded = StrategicHorde.load(mixed.save());
        var mAdvReloaded = mReloaded.ordered(p2);
        assertNotNull(mAdvReloaded);
        assertEquals(9, mReloaded.ordered(p1).held());
        assertEquals(51, mAdvReloaded.marching + mAdvReloaded.field.size());
        assertEquals(0, mReloaded.ready);
        assertEquals(60, mReloaded.living());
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

        // Legacy 6829da30 INCREMENTAL-PULSE Tier 3 save (21 x 4096 + 514 = 86,530 stuffed into 28 base pools unevenly:
        // pools 0..7 got +3106, pools 8..9 got +3085, pools 10..27 got +3084, NO escalatedPools tag!)
        // Case A: 0 casualties incremental pulses -> EVERY base pool stays exact layout.size(3,b) (NO 527 overflow, NO 506 robbery!) and #197 has ready=2!
        var legacyCleanBase = new TheaterArmy(false);
        var legacyCleanTag = legacyCleanBase.save();
        int[] cleanRes = legacyCleanTag.getIntArray("reserve");
        int legacyExtra = TheaterEscalationSystem.targetAuthorized(false, 3) - FutianForce.TOTAL; // 86,530
        assertEquals(86_530, legacyExtra);
        int remToPulse = legacyExtra;
        while (remToPulse > 0) {
            int pulse = Math.min(4096, remToPulse);
            int share = pulse / FutianForce.POOLS;
            int r = pulse % FutianForce.POOLS;
            for (int i = 0; i < FutianForce.POOLS; i++) cleanRes[i] += share + (i < r ? 1 : 0);
            remToPulse -= pulse;
        }
        assertEquals(legacyCleanBase.layout.size(3, 0) + 3106, cleanRes[0], "Incremental 6829da30 pulses skew pools 0..7 to +3106");
        assertEquals(legacyCleanBase.layout.size(3, 10) + 3084, cleanRes[10], "Incremental 6829da30 pulses skew pools 10..27 to +3084");
        legacyCleanTag.putIntArray("reserve", cleanRes);
        legacyCleanTag.putInt("escalationTier", 3);
        legacyCleanTag.putInt("reinforcedTotal", legacyExtra);
        assertFalse(legacyCleanTag.contains("escalatedPools"));

        var loadedClean6829 = TheaterArmy.load(legacyCleanTag);
        assertEquals(102_400, loadedClean6829.totalAuthorized());
        assertEquals(102_400, loadedClean6829.living() + loadedClean6829.fallen);
        assertEquals(FutianForce.POOLS + 170, loadedClean6829.packages.length);
        for (int p = 0; p < loadedClean6829.packages.length; p++) {
            assertEquals(loadedClean6829.poolCapacity(p), loadedClean6829.reserve[p],
                    "Clean 6829da30 incremental-pulse migration must match exact poolCapacity at pool #" + p);
        }
        assertEquals(2, loadedClean6829.reserve[loadedClean6829.packages.length - 1],
                "Clean 6829da30 incremental-pulse partial battalion #197 must have exact 2 ready troops");
        assertTrue(loadedClean6829.idleKit(10), "Base pool #10 must keep full organic strength and idleKit=true");

        // Case B: Legacy 6829da30 INCREMENTAL-PULSE Tier 3 save WITH active mobilized front (4000), dead former officer in seats, + 250 casualties!
        var legacyBase = new TheaterArmy(false);
        var legacyFrontId = java.util.UUID.randomUUID();
        var legacyFront = legacyBase.registerLeaf(legacyFrontId, 0);
        var fallenOfficerId = java.util.UUID.randomUUID();
        assertTrue(legacyBase.appoint(64 * 12, TheaterArmy.Grade.BATTALION, fallenOfficerId));
        legacyBase.lostOfficer(fallenOfficerId); // leaves stale key in seats while removing from officers -> must NOT rob pool #12!
        assertEquals(4000, legacyBase.mobilize(legacyFront, TheaterArmy.Grade.CORPS, 4000));
        assertEquals(249, legacyBase.casualty(legacyFront, 249));
        assertEquals(250, legacyBase.fallen);
        int baseHullsBefore = legacyBase.depot.vehicles() + legacyFront.arms.vehicles();
        var legacy6829 = legacyBase.save();
        int[] legacyRes = legacy6829.getIntArray("reserve");
        int remCasualtyPulse = legacyExtra;
        while (remCasualtyPulse > 0) {
            int pulse = Math.min(4096, remCasualtyPulse);
            int share = pulse / FutianForce.POOLS;
            int r = pulse % FutianForce.POOLS;
            for (int i = 0; i < FutianForce.POOLS; i++) legacyRes[i] += share + (i < r ? 1 : 0);
            remCasualtyPulse -= pulse;
        }
        legacy6829.putIntArray("reserve", legacyRes);
        legacy6829.putInt("escalationTier", 3);
        legacy6829.putInt("reinforcedTotal", legacyExtra);
        assertFalse(legacy6829.contains("escalatedPools"));

        var loaded6829 = TheaterArmy.load(legacy6829);
        assertEquals(102_400, loaded6829.totalAuthorized());
        assertEquals(250, loaded6829.fallen, "Legacy casualties must be preserved");
        assertEquals(3751, loaded6829.fronts.get(legacyFrontId).committed(), "Legacy deployed front must be preserved");
        assertEquals(102_400, loaded6829.living() + loaded6829.fallen, "Migrated Tier 3 save must conserve every soldier");
        assertEquals(FutianForce.POOLS + 170, loaded6829.packages.length, "Legacy Tier 3 save must migrate into 170 escalated pools (198 total)");
        assertEquals(2, loaded6829.poolCapacity(loaded6829.packages.length - 1), "Final escalated battalion holds exact remainder cap of 2 troops");
        for (int p = 0; p < loaded6829.packages.length; p++) {
            int liveInP = loaded6829.reserve[p] + loaded6829.fronts.get(legacyFrontId).reinforcements[p];
            assertTrue(liveInP >= 0 && liveInP <= loaded6829.poolCapacity(p),
                    "Pool #" + p + " live strength (" + liveInP + ") must NEVER exceed poolCapacity (" + loaded6829.poolCapacity(p) + ")");
        }
        assertEquals(loaded6829.layout.size(3, 12), loaded6829.reserve[12],
                "Stale dead officer entry in seats must NOT cause pool #12 to be robbed below organic capacity");
        assertTrue(loaded6829.idleKit(12), "Base pool #12 must remain idleKit=true after dead-officer legacy migration");
        assertEquals(512, loaded6829.reserve[loaded6829.packages.length - 3], "Escalated battalion #195 must be full 512");
        assertEquals(264, loaded6829.reserve[loaded6829.packages.length - 2], "Escalated battalion #196 reflects 250 theater fallen (512+2-250=264)");
        assertEquals(0, loaded6829.reserve[loaded6829.packages.length - 1], "Tail battalion #197 has 0 ready while 250 fallen are unreplaced");
        int migratedHulls = loaded6829.depot.vehicles() + loaded6829.fronts.get(legacyFrontId).arms.vehicles();
        assertTrue(migratedHulls > baseHullsBefore, "Migrated escalated pools must receive organic vehicles");
        // Second save/load must be strictly idempotent (no duplicate pools or vehicles)
        var reloaded6829 = TheaterArmy.load(loaded6829.save());
        assertEquals(loaded6829.packages.length, reloaded6829.packages.length);
        assertEquals(102_400, reloaded6829.living() + reloaded6829.fallen);
        assertEquals(migratedHulls, reloaded6829.depot.vehicles() + reloaded6829.fronts.get(legacyFrontId).arms.vehicles());

        // Case C: Legacy 6829da30 Blackwatch incremental bottleneck pulses (0.60 * 1536 = 922 -> uneven across 16 base pools)
        var bwLegacyBase = new TheaterArmy(true);
        var bwLegacyTag = bwLegacyBase.save();
        int bwExtra = TheaterEscalationSystem.targetAuthorized(true, 3) - FutianForce.WATCH.total;
        int[] bwLegacyRes = bwLegacyTag.getIntArray("reserve");
        int bwRem = bwExtra;
        while (bwRem > 0) {
            int pulse = Math.min(922, bwRem);
            int share = pulse / FutianForce.WATCH.pools;
            int r = pulse % FutianForce.WATCH.pools;
            for (int i = 0; i < FutianForce.WATCH.pools; i++) bwLegacyRes[i] += share + (i < r ? 1 : 0);
            bwRem -= pulse;
        }
        bwLegacyTag.putIntArray("reserve", bwLegacyRes);
        bwLegacyTag.putInt("escalationTier", 3);
        bwLegacyTag.putInt("reinforcedTotal", bwExtra);
        var loadedBw6829 = TheaterArmy.load(bwLegacyTag);
        assertEquals(27_626, loadedBw6829.living());
        for (int p = 0; p < loadedBw6829.packages.length; p++) {
            assertEquals(loadedBw6829.poolCapacity(p), loadedBw6829.reserve[p],
                    "Blackwatch 6829da30 bottleneck incremental migration must match exact poolCapacity at pool #" + p);
        }

        // UI drill-down from CORPS (6) -> 11th Reinforcement Division (5) -> 3rd Escalated Brigade (4) -> last partial Battalion #197 (3)
        var postView = new com.codex.blacklight.network.TheaterView.Post(
                legacyFrontId, false, 0, reloaded6829.living(), reloaded6829.ready(), 3751, 250, 0,
                TheaterArmy.Grade.CORPS.ordinal(), "AUTO", java.util.List.of(), 0, 0,
                reloaded6829.establishment, 0, 0, 0, 0, 0, 0, 0, false, null, 0, false,
                "DEFEND_BASE", "HEALTHY", reloaded6829.totalAuthorized(), reloaded6829.packages.length);
        var canvas = new com.codex.blacklight.client.FormationCanvas();
        canvas.bind(postView);
        assertEquals(6, canvas.focusedLevel());
        assertEquals(102_400, canvas.currentEstablishment());
        var corpsBranches = canvas.visibleBranches();
        assertEquals(2 + 11, corpsBranches.size(), "CORPS root must list base Army Div + Marine Regt + 11 Reinforcement Divisions");
        assertEquals(102_400, corpsBranches.stream().mapToInt(com.codex.blacklight.client.FormationCanvas.BranchEntry::size).sum());
        var lastDiv = corpsBranches.getLast();
        assertEquals(5, lastDiv.grade());
        assertEquals(11, lastDiv.id());
        assertEquals(4610, lastDiv.size());
        canvas.drillInto(lastDiv.grade(), lastDiv.id());
        var divBranches = canvas.visibleBranches();
        assertEquals(3, divBranches.size(), "11th partial Reinforcement Division must list 3 Escalated Brigades (2048+2048+514)");
        var lastBde = divBranches.getLast();
        assertEquals(4, lastBde.grade());
        assertEquals(514, lastBde.size());
        canvas.drillInto(lastBde.grade(), lastBde.id());
        var bdeBranches = canvas.visibleBranches();
        assertEquals(2, bdeBranches.size(), "Last partial Escalated Brigade must list 2 Battalions (512 + 2)");
        var lastBn = bdeBranches.getLast();
        assertEquals(3, lastBn.grade());
        assertEquals(197, lastBn.id());
        assertEquals(2, lastBn.size());
        canvas.drillInto(lastBn.grade(), lastBn.id());
        assertEquals(3, canvas.focusedLevel());
        assertEquals(197, canvas.focusedBattalion());
        assertEquals(2, canvas.currentEstablishment());
        assertFalse(canvas.skipsDivisionInBreadcrumbs(), "Escalated Regular battalion must keep Reinforcement Division in breadcrumbs");

        // Blackwatch Tier 3 drill-down (watch=true, 27,626, 58 pools): first escalated brigade id == 4 == FutianForce.MARINES must NOT skip Reserve Div 1!
        var bw = new TheaterArmy(true);
        int bwAdd = TheaterEscalationSystem.targetAuthorized(true, 3) - bw.totalAuthorized();
        bw.applyEscalation(3, bwAdd);
        assertEquals(27_626, bw.totalAuthorized());
        assertEquals(FutianForce.WATCH.pools + 48, bw.packages.length);
        var bwPostView = new com.codex.blacklight.network.TheaterView.Post(
                java.util.UUID.randomUUID(), true, 0, bw.living(), bw.ready(), 0, 0, 0,
                TheaterArmy.Grade.CORPS.ordinal(), "AUTO", java.util.List.of(), 0, 0,
                bw.establishment, 0, 0, 0, 0, 0, 0, 0, false, null, 0, false,
                "DEFEND_BASE", "HEALTHY", bw.totalAuthorized(), bw.packages.length);
        var bwCanvas = new com.codex.blacklight.client.FormationCanvas();
        bwCanvas.bind(bwPostView);
        var bwCorpsBranches = bwCanvas.visibleBranches();
        assertEquals(4 + 3, bwCorpsBranches.size(), "Blackwatch CORPS must list 4 base groups + 3 Reinforcement Divisions");
        var bwDiv1 = bwCorpsBranches.get(4);
        assertEquals(5, bwDiv1.grade());
        assertEquals(0, bwDiv1.id());
        bwCanvas.drillInto(bwDiv1.grade(), bwDiv1.id());
        var bwBde0 = bwCanvas.visibleBranches().getFirst();
        assertEquals(4, bwBde0.grade());
        assertEquals(4, bwBde0.id()); // collides numerically with FutianForce.MARINES!
        bwCanvas.drillInto(bwBde0.grade(), bwBde0.id());
        assertFalse(bwCanvas.skipsDivisionInBreadcrumbs(), "Blackwatch escalated Brigade #4 must NOT collide with Regular MARINES or skip Reserve Div 1");
        var bwBn0 = bwCanvas.visibleBranches().getFirst();
        bwCanvas.drillInto(bwBn0.grade(), bwBn0.id());
        assertEquals(FutianForce.WATCH.pools, bwCanvas.focusedBattalion());
        assertFalse(bwCanvas.skipsDivisionInBreadcrumbs(), "Blackwatch escalated Battalion #10 must keep Reserve Div 1 in breadcrumbs");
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

        // Edge sliver check (x=1.9 vs x=4.35 -> dist=2.45 <= 2.50): stride 3 guarantees 3x3 bucket probe never misses it
        var sliverPoints = java.util.List.of(
                new BodyPileClimbSystem.MobPoint(10, 1.90, 64.0, 10.0),
                new BodyPileClimbSystem.MobPoint(11, 4.35, 64.0, 10.0),
                new BodyPileClimbSystem.MobPoint(12, 4.55, 64.0, 10.0) // dist=2.65 > 2.50 excluded
        );
        assertEquals(2, BodyPileClimbSystem.countNeighborsAcrossBuckets(sliverPoints, 0),
                "Pair at x=1.9 and x=4.35 (dist=2.45 <= 2.50) must be found by 3x3 bucket probe while 2.65m is excluded");
        assertEquals(2, BodyPileClimbSystem.countClusterAtObstruction(sliverPoints, 1.90, 64.0, 10.0),
                "Obstruction-centered radius=2.50m count must match");

        // Co-located players merge into 1 AABB while a far player remains separate
        var merged = BodyPileClimbSystem.mergePlayerBoxes(java.util.List.of(
                new net.minecraft.world.phys.AABB(0, 60, 0, 128, 108, 128),
                new net.minecraft.world.phys.AABB(20, 60, 20, 148, 108, 148),
                new net.minecraft.world.phys.AABB(500, 60, 500, 628, 108, 628)
        ));
        assertEquals(2, merged.size(), "Two overlapping player boxes must merge into one query");

        // Perf 05 counterexample: players at (0,0) and (120,120) merge into [-64..184], but corner mob at (0,120) MUST be excluded!
        var rawDiag = java.util.List.of(
                new net.minecraft.world.phys.AABB(-64, 40, -64, 64, 88, 64),
                new net.minecraft.world.phys.AABB(56, 40, 56, 184, 88, 184)
        );
        var mergedDiag = BodyPileClimbSystem.mergePlayerBoxes(rawDiag);
        assertEquals(1, mergedDiag.size(), "Intersecting diagonal boxes merge into 1 query");
        assertTrue(mergedDiag.getFirst().contains(0.0, 64.0, 120.0), "Merged envelope covers empty corner (0,120)");
        assertFalse(BodyPileClimbSystem.inAnyBox(rawDiag, 0.0, 64.0, 120.0),
                "Post-filter against raw player boxes MUST reject corner mob at (0,120) outside both players' range");
        assertTrue(BodyPileClimbSystem.inAnyBox(rawDiag, 30.0, 64.0, 30.0),
                "Mob genuinely inside player A's box must be accepted");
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
