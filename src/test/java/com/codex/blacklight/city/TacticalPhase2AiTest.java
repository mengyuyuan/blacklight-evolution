package com.codex.blacklight.city;

import com.codex.blacklight.military.CasualtyRescueSystem;
import com.codex.blacklight.military.FrontlineLogisticsSystem;
import com.codex.blacklight.military.MilitaryCover;
import com.codex.blacklight.military.MilitaryRole;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TacticalPhase2AiTest {
    @Test
    void humanUtilityEvaluatorSelectsRescueReconFlankAndFallbackAppropriately() {
        var rescue = TacticalUtilityEvaluator.evaluateHuman(new TacticalUtilityEvaluator.HumanInput(
                0.5, 0.8, 0.25, false, false, true, false, false, false, false,
                true, 3, false, false, null), false);
        assertEquals(TacticalUtilityEvaluator.HumanPosture.RESCUE_CONSOLIDATE, rescue.posture());
        assertEquals(TacticalCommandKernel.Primitive.LOGISTICS_TETHER, rescue.intent().primitive());

        var recon = TacticalUtilityEvaluator.evaluateHuman(new TacticalUtilityEvaluator.HumanInput(
                0.4, 0.7, 0.1, false, false, false, false, true, true, false,
                false, 3, false, false, null), true);
        assertEquals(TacticalUtilityEvaluator.HumanPosture.CALL_RECON_FIRE, recon.posture());
        assertEquals(TacticalCommandKernel.Primitive.RECON_FIRE_NET, recon.intent().primitive());

        var fallback = TacticalUtilityEvaluator.evaluateHuman(new TacticalUtilityEvaluator.HumanInput(
                0.1, 0.05, 0.75, true, true, false, false, false, false, true,
                false, 1, true, false, null), false);
        assertEquals(TacticalUtilityEvaluator.HumanPosture.TACTICAL_FALLBACK, fallback.posture());

        var flank = TacticalUtilityEvaluator.evaluateHuman(new TacticalUtilityEvaluator.HumanInput(
                0.2, 0.95, 0.0, false, false, true, true, false, false, false,
                false, 4, false, false, null), true);
        assertEquals(TacticalUtilityEvaluator.HumanPosture.SUPPRESS_FLANK, flank.posture());
        assertEquals(TacticalCommandKernel.Primitive.SUPPRESS_AND_FLANK, flank.intent().primitive());
    }

    @Test
    void utilityHysteresisPreventsPostureThrashingOnBorderlineInputs() {
        // Without hysteresis: uHold = 30 + 22.5 = 52.5, uSuppress = 25 + 13.75 + 20 = 58.75 (delta 6.25 < 12.0).
        var fresh = new TacticalUtilityEvaluator.HumanInput(
                0.9, 0.55, 0.0, false, false, true, false, false, false, false,
                false, 3, false, false, null);
        assertEquals(TacticalUtilityEvaluator.HumanPosture.SUPPRESS_FLANK,
                TacticalUtilityEvaluator.evaluateHuman(fresh, false).posture());

        var sticky = new TacticalUtilityEvaluator.HumanInput(
                0.9, 0.55, 0.0, false, false, true, false, false, false, false,
                false, 3, false, false, TacticalUtilityEvaluator.HumanPosture.HOLD_COVER);
        var held = TacticalUtilityEvaluator.evaluateHuman(sticky, false);
        assertEquals(TacticalUtilityEvaluator.HumanPosture.HOLD_COVER, held.posture());
    }

    @Test
    void infectedUtilityEvaluatorAmbushesRescuersCutsLogisticsAndRegroupsWhenLow() {
        var ambush = TacticalUtilityEvaluator.evaluateInfected(new TacticalUtilityEvaluator.InfectedInput(
                0.85, 6, 4, true, false, false, false, true, null));
        assertEquals(TacticalUtilityEvaluator.InfectedPosture.AMBUSH_RESCUE, ambush.posture());

        var flank = TacticalUtilityEvaluator.evaluateInfected(new TacticalUtilityEvaluator.InfectedInput(
                0.85, 6, 4, false, true, true, false, true, null));
        assertEquals(TacticalUtilityEvaluator.InfectedPosture.FLANK_LOGISTICS, flank.posture());

        var regroup = TacticalUtilityEvaluator.evaluateInfected(new TacticalUtilityEvaluator.InfectedInput(
                0.25, 2, 6, false, false, false, false, false, null));
        assertEquals(TacticalUtilityEvaluator.InfectedPosture.REGROUP_CONSOLIDATE, regroup.posture());
    }

    @Test
    void defiladeCoverPriorityAndReactiveDodgeThresholds() {
        assertTrue(MilitaryCover.coverQualityBonus(MilitaryCover.CoverType.CHEST_DEFILADE)
                > MilitaryCover.coverQualityBonus(MilitaryCover.CoverType.CORNER_PEEK));
        assertTrue(MilitaryCover.coverQualityBonus(MilitaryCover.CoverType.CORNER_PEEK)
                > MilitaryCover.coverQualityBonus(MilitaryCover.CoverType.FULL_WALL));

        assertTrue(CasualtyRescueSystem.shouldReactiveDodge(25.0, 0.0, true, 500L, 400L));
        assertTrue(CasualtyRescueSystem.shouldReactiveDodge(64.0, -0.80, false, 500L, 400L));
        assertFalse(CasualtyRescueSystem.shouldReactiveDodge(64.0, -0.20, false, 500L, 400L));
        assertFalse(CasualtyRescueSystem.shouldReactiveDodge(16.0, -0.90, true, 300L, 400L));
    }

    @Test
    void apcDismountPreservesOfficersCoreCrewFleetAndMovingVehicles() {
        assertTrue(FrontlineLogisticsSystem.isDismountablePassenger(MilitaryRole.TROOPER, false, false, 0.0));
        assertFalse(FrontlineLogisticsSystem.isDismountablePassenger(MilitaryRole.OFFICER, false, false, 0.0));
        assertFalse(FrontlineLogisticsSystem.isDismountablePassenger(MilitaryRole.COMMANDER, false, false, 0.0));
        assertFalse(FrontlineLogisticsSystem.isDismountablePassenger(MilitaryRole.TROOPER, true, false, 0.0));
        assertFalse(FrontlineLogisticsSystem.isDismountablePassenger(MilitaryRole.TROOPER, false, true, 0.0));
        assertFalse(FrontlineLogisticsSystem.isDismountablePassenger(MilitaryRole.TROOPER, false, false, 0.04));
    }

    @Test
    void p1_01_02_convoyRationsAmmoAndPendingSiegeDrainAreSeparateAndPersistAcrossNbt() {
        var line = new DistrictCampaign(
                new net.minecraft.core.BlockPos(10, 64, 10),
                java.util.UUID.randomUUID(),
                java.util.UUID.randomUUID(),
                java.util.UUID.randomUUID(),
                new net.minecraft.core.BlockPos(12, 64, 10));
        line.cargo = 24;
        line.ammoCargo = 180;
        line.ammoSourceTheater = 1; // Blackwatch source theater
        line.pendingDepotDrain = 4;

        var post = new DistrictCampaign.Post(java.util.UUID.randomUUID(), new net.minecraft.core.BlockPos(50, 64, 50), false);
        post.stock = 12;
        post.pendingSiegeDrain = 3;
        line.posts.add(post);

        var reloaded = DistrictCampaign.load(line.save());
        assertEquals(24, reloaded.cargo, "Rations (bread) must stay separate from ammo");
        assertEquals(180, reloaded.ammoCargo, "Dedicated convoy ammo cargo must round-trip in NBT");
        assertEquals(1, reloaded.ammoSourceTheater, "Convoy ammo source theater must round-trip in NBT");
        assertEquals(4, reloaded.pendingDepotDrain, "Queued unloaded depot starve drain must persist across save/load");
        assertEquals(1, reloaded.posts.size());
        assertEquals(3, reloaded.posts.getFirst().pendingSiegeDrain, "Queued unloaded post starve drain must persist across save/load");

        // Zero ammo must clear ammoSourceTheater on reload
        line.ammoCargo = 0;
        var cleared = DistrictCampaign.load(line.save());
        assertEquals(-1, cleared.ammoSourceTheater);

        // R4 P1-01: Real R2 (594d06f3) returning mixed-route NBT (returning=true, target=null, ammoCargo=330, NO ammoSourceTheater!)
        var r2Depot = new net.minecraft.core.BlockPos(100, 64, 100);
        var r2RegPos = new net.minecraft.core.BlockPos(140, 64, 100);
        var r2BwPos = new net.minecraft.core.BlockPos(180, 64, 100);
        var r2Line = new DistrictCampaign(r2Depot, java.util.UUID.randomUUID(), java.util.UUID.randomUUID(),
                java.util.UUID.randomUUID(), r2BwPos);
        var r2RegPost = new DistrictCampaign.Post(java.util.UUID.randomUUID(), r2RegPos, false);
        var r2BwPost = new DistrictCampaign.Post(java.util.UUID.randomUUID(), r2BwPos, true);
        r2RegPost.delivered = 0;
        r2BwPost.delivered = 8;
        r2Line.posts.add(r2RegPost); // index 0 = Regular Army
        r2Line.posts.add(r2BwPost);  // index 1 = Blackwatch
        r2Line.returning = true;
        r2Line.target = null;
        r2Line.ammoCargo = 330;
        r2Line.ammoSourceTheater = -1; // Simulate authentic R2 NBT without ammoSourceTheater
        var r2Tag = r2Line.save();
        assertFalse(r2Tag.contains("ammoSourceTheater"), "Authentic R2 NBT must not carry ammoSourceTheater");
        var loadedR2 = DistrictCampaign.load(r2Tag);
        assertEquals(-1, loadedR2.ammoSourceTheater);
        var data = new MilitaryCampaignData();
        var regArmy = new TheaterArmy(false);
        var bwArmy = new TheaterArmy(true);
        data.theaters.put(false, regArmy);
        data.theaters.put(true, bwArmy);
        int regBefore = regArmy.depot.rounds[CorpsStores.Asset.RIFLE.ordinal()];
        int bwBefore = bwArmy.depot.rounds[CorpsStores.Asset.RIFLE.ordinal()];
        // Case A: Unique delivered post (Blackwatch=8, Regular=0) even with empty reports
        assertEquals(1, DistrictOperations.resolveAmmoSourceTheater(data, loadedR2, null),
                "Real R2 returning NBT must resolve Blackwatch from unique delivered post");
        // Case B: Multi-trip R2 returning NBT where BOTH factions previously delivered, disambiguated by persisted DELIVERED report!
        loadedR2.posts.getFirst().delivered = 8;
        data.report(com.codex.blacklight.network.CityFrontView.Event.DELIVERED, r2Depot, r2RegPos, 8, 100L);
        data.report(com.codex.blacklight.network.CityFrontView.Event.DELIVERED, r2Depot, r2BwPos, 8, 200L);
        assertEquals(1, DistrictOperations.resolveAmmoSourceTheater(data, loadedR2, null),
                "Multi-trip R2 returning NBT must resolve Blackwatch from latest persisted DELIVERED report");
        DistrictOperations.returnConvoyAmmo(data, loadedR2, null);
        assertEquals(regBefore, regArmy.depot.rounds[CorpsStores.Asset.RIFLE.ordinal()],
                "Regular Army depot must remain untouched when R2 Blackwatch returning convoy returns ammo");
        assertEquals(bwBefore + 330, bwArmy.depot.rounds[CorpsStores.Asset.RIFLE.ordinal()],
                "Blackwatch depot must receive exact 330 rounds back from R2 returning convoy");

        // R5 P1-01 hardening (ConvoyManagement pause/retire/depot-move on outbound R2 mixed route):
        // Calling sendHome (or latchAmmoTheaterIfNeeded before clearing target) must latch Blackwatch before target=null!
        var pauseLine = new DistrictCampaign(r2Depot, java.util.UUID.randomUUID(), java.util.UUID.randomUUID(),
                java.util.UUID.randomUUID(), r2Depot);
        var pauseRegPost = new DistrictCampaign.Post(java.util.UUID.randomUUID(), r2RegPos, false);
        var pauseBwPost = new DistrictCampaign.Post(java.util.UUID.randomUUID(), r2BwPos, true);
        pauseLine.posts.add(pauseRegPost);
        pauseLine.posts.add(pauseBwPost);
        pauseLine.target = pauseBwPost.id; // Outbound to Blackwatch post on mixed route (0 deliveries so far!)
        pauseLine.returning = false;
        pauseLine.ammoCargo = 210;
        pauseLine.ammoSourceTheater = -1; // Pre-R3 legacy outbound convoy without ammoSourceTheater
        var cleanData = new MilitaryCampaignData();
        var cleanReg = new TheaterArmy(false);
        var cleanBw = new TheaterArmy(true);
        cleanData.theaters.put(false, cleanReg);
        cleanData.theaters.put(true, cleanBw);
        int cleanRegBefore = cleanReg.depot.rounds[CorpsStores.Asset.RIFLE.ordinal()];
        int cleanBwBefore = cleanBw.depot.rounds[CorpsStores.Asset.RIFLE.ordinal()];
        ConvoyManagement.sendHome(null, cleanData, pauseLine);
        assertNull(pauseLine.target, "sendHome clears target");
        assertTrue(pauseLine.returning, "sendHome switches convoy to returning");
        assertEquals(1, pauseLine.ammoSourceTheater, "sendHome must latch Blackwatch source theater BEFORE clearing target");
        DistrictOperations.returnConvoyAmmo(cleanData, pauseLine, null);
        assertEquals(cleanRegBefore, cleanReg.depot.rounds[CorpsStores.Asset.RIFLE.ordinal()],
                "Regular Army depot must stay untouched after mid-trip pause/retire");
        assertEquals(cleanBwBefore + 210, cleanBw.depot.rounds[CorpsStores.Asset.RIFLE.ordinal()],
                "Blackwatch depot must receive exact 210 rounds back after mid-trip pause/retire");
    }

    @Test
    void p2_02_officerIntelExpiresAt120SecondsAndStaysSeparateFromPermanentSurvey() {
        var survey = new UrbanSurvey();
        var player = java.util.UUID.randomUUID();
        var permPost = java.util.UUID.randomUUID();
        var tempPost = java.util.UUID.randomUUID();

        survey.noteSite(player, permPost);
        assertTrue(survey.noteTempSite(player, tempPost, 1000L + UrbanSurvey.OFFICER_INTEL_TICKS));
        // Recording temp intel for an already-permanent site must be a no-op
        assertFalse(survey.noteTempSite(player, permPost, 1000L + UrbanSurvey.OFFICER_INTEL_TICKS));

        assertTrue(survey.knowsPermanent(player, permPost));
        assertFalse(survey.knowsPermanent(player, tempPost), "Officer intel must NEVER pollute permanent knownSites");
        assertTrue(survey.knows(player, tempPost, 1000L + UrbanSurvey.OFFICER_INTEL_TICKS - 1L),
                "Officer intel must remain valid through tick 2399");
        assertFalse(survey.knows(player, tempPost, 1000L + UrbanSurvey.OFFICER_INTEL_TICKS),
                "Officer intel must expire strictly AT 120 seconds (tick +2400)");
        assertTrue(survey.knows(player, permPost, 1000L + UrbanSurvey.OFFICER_INTEL_TICKS + 10_000L),
                "Permanent discoveries must remain known after temp expiry");

        // NBT save/load keeps permanent and temporary sites in separate ledgers
        var survey2 = new UrbanSurvey();
        survey2.noteSite(player, permPost);
        survey2.noteTempSite(player, tempPost, 5000L);
        var loaded = new UrbanSurvey();
        loaded.loadSites(survey2.saveSites());
        loaded.loadTempSites(survey2.saveTempSites());
        assertTrue(loaded.knowsPermanent(player, permPost));
        assertFalse(loaded.knowsPermanent(player, tempPost));
        assertTrue(loaded.knows(player, tempPost, 4999L));
        assertFalse(loaded.knows(player, tempPost, 5000L));
    }

    @Test
    void p2_03_infectedCommandTargetsActiveRescuerAndSupplyCrewWithHysteresis() {
        var downedId = java.util.UUID.randomUUID();
        var rescuerId = java.util.UUID.randomUUID();
        var truckCrewId = java.util.UUID.randomUUID();
        var plainId = java.util.UUID.randomUUID();

        var candidates = java.util.List.of(
                new EvolvedFieldCommand.TargetCandidate(downedId, true, false, false, false, false, 9.0),
                new EvolvedFieldCommand.TargetCandidate(plainId, false, false, false, false, true, 16.0),
                new EvolvedFieldCommand.TargetCandidate(rescuerId, false, true, false, false, false, 25.0),
                new EvolvedFieldCommand.TargetCandidate(truckCrewId, false, false, true, false, false, 36.0)
        );
        // AMBUSH_RESCUE must prioritize the active rescuer, NOT the already-downed soldier
        var ambushPick = EvolvedFieldCommand.chooseTarget(TacticalUtilityEvaluator.InfectedPosture.AMBUSH_RESCUE, candidates);
        assertNotNull(ambushPick);
        assertEquals(rescuerId, ambushPick.id(), "AMBUSH_RESCUE must target the active rescuer, not the downed body");

        // FLANK_LOGISTICS must prioritize real supply truck crew over closer plain troopers
        var flankPick = EvolvedFieldCommand.chooseTarget(TacticalUtilityEvaluator.InfectedPosture.FLANK_LOGISTICS, candidates);
        assertNotNull(flankPick);
        assertEquals(truckCrewId, flankPick.id(), "FLANK_LOGISTICS must prioritize supply truck crew/escorts");

        // Borderline case: without hysteresis AMBUSH_RESCUE (62) beats FLANK_LOGISTICS (56); with previous=FLANK_LOGISTICS hysteresis (+12 => 68) holds FLANK_LOGISTICS.
        var withoutHysteresis = TacticalUtilityEvaluator.evaluateInfected(new TacticalUtilityEvaluator.InfectedInput(
                0.85F, 6, 4, true, true, false, false, false, null));
        assertEquals(TacticalUtilityEvaluator.InfectedPosture.AMBUSH_RESCUE, withoutHysteresis.posture());
        var sticky = TacticalUtilityEvaluator.evaluateInfected(new TacticalUtilityEvaluator.InfectedInput(
                0.85F, 6, 4, true, true, false, false, false,
                TacticalUtilityEvaluator.InfectedPosture.FLANK_LOGISTICS));
        assertEquals(TacticalUtilityEvaluator.InfectedPosture.FLANK_LOGISTICS, sticky.posture(),
                "Passing previous posture must engage hysteresis");

        // R4 P2-03: Strict per-truck escort & driver isolation (no cross-truck escort leakage!)
        var driverA = java.util.UUID.randomUUID();
        var guardA = java.util.UUID.randomUUID();
        var driverB = java.util.UUID.randomUUID();
        var guardB = java.util.UUID.randomUUID();
        var scopes = java.util.List.of(
                new EvolvedFieldCommand.TruckEscortScope(java.util.UUID.randomUUID(), 0.0, 64.0, 0.0, driverA, java.util.Set.of(guardA)),
                new EvolvedFieldCommand.TruckEscortScope(java.util.UUID.randomUUID(), 20.0, 64.0, 0.0, driverB, java.util.Set.of(guardB))
        );
        // guardA stands 2m from Truck B (and 18m from its own Truck A) -> MUST NOT be matched as Truck B's escort!
        assertFalse(EvolvedFieldCommand.matchesAssignedSupplyTruck(guardA, 18.0, 64.0, 0.0, scopes),
                "Guard of Truck A standing beside Truck B must NEVER match Truck B's logistics scope");
        // driverA standing 18m from Truck A beside Truck B -> MUST NOT match!
        assertFalse(EvolvedFieldCommand.matchesAssignedSupplyTruck(driverA, 18.0, 64.0, 0.0, scopes),
                "Driver of Truck A far from Truck A must not match Truck B");
        // guardB & driverB standing 2m from Truck B -> MUST match!
        assertTrue(EvolvedFieldCommand.matchesAssignedSupplyTruck(guardB, 22.0, 64.0, 0.0, scopes),
                "Guard of Truck B standing within 12m of Truck B must match");
        assertTrue(EvolvedFieldCommand.matchesAssignedSupplyTruck(driverB, 21.0, 64.0, 0.0, scopes),
                "Driver of Truck B standing within 12m of Truck B must match");
    }

    @Test
    void perf_02_militaryCoverClampsRaysToThreeBlocksAndSplitsIntoTwentyFourCandidateSlices() {
        var from = new net.minecraft.world.phys.Vec3(10.0, 65.0, 10.0);
        var farThreat = new net.minecraft.world.phys.Vec3(60.0, 65.0, 10.0); // 50 blocks away
        var clamped = MilitaryCover.clampRayToCoverReach(from, farThreat);
        assertEquals(3.0, from.distanceTo(clamped), 1e-6,
                "Cover raycast & vehicle AABB must be clamped strictly to 3.0 blocks");
        assertEquals(13.0, clamped.x, 1e-6);

        var nearThreat = new net.minecraft.world.phys.Vec3(12.0, 65.0, 10.0); // 2 blocks away
        assertEquals(nearThreat, MilitaryCover.clampRayToCoverReach(from, nearThreat));

        assertEquals(24, MilitaryCover.CANDIDATE_BUDGET_PER_SCAN);
        assertTrue(MilitaryCover.totalCandidateRingSize() > 24,
                "Full candidate ring (" + MilitaryCover.totalCandidateRingSize() + ") must split into <=24-candidate slices");
    }
}
