package com.codex.blacklight.client;

import static org.junit.jupiter.api.Assertions.*;

import com.codex.blacklight.city.CivicStadiumLayout;
import com.codex.blacklight.city.FortressBastionLayout;
import com.codex.blacklight.military.FieldMedicalEvacSystem;
import com.codex.blacklight.military.FieldMedicalEvacSystem.TriageDecision;
import com.codex.blacklight.network.DroneReconPayload;
import com.codex.blacklight.swarm.SwarmController;
import com.codex.blacklight.world.BestiaryLedger;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Pure headless regression & unit tests for R12 post-audit mechanics & bugfixes:
 * - GTA-style ContextualKeybindHud priority & zero-overlap layout across 480p..4K
 * - Smart Post-Battle Field Hospital Triage & CASEVAC Ambulance policy (never flees frontline on a scratch!)
 * - Atlas HUBS summary chip zero-overlap with district floating card
 * - Stadium South Apron & Fortress North Kill-Zone terrain bounds
 * - Swarm Biomass skills, Drone ETA, Bestiary canonical ID normalization, unconsumable aircraft tag, and lang parity.
 */
class R12MechanicsAndBugfixTest {

    @Test
    void contextualKeybindPriorityAndCleanCinemaSuppression() {
        assertEquals(ContextualKeybindHud.ContextMode.NONE, ContextualKeybindHud.resolveContext(
                TacticalCameraController.Mode.DIRECTOR_DRONE, true, false, false, false, true, false, true, true, true));
        assertEquals(ContextualKeybindHud.ContextMode.DIRECTOR_DRONE, ContextualKeybindHud.resolveContext(
                TacticalCameraController.Mode.DIRECTOR_DRONE, false, false, false, false, true, false, true, true, true));
        assertEquals(ContextualKeybindHud.ContextMode.MILITARY_DRONE, ContextualKeybindHud.resolveContext(
                TacticalCameraController.Mode.MILITARY_DRONE, false, false, false, false, false, false, true, false, true));
        assertEquals(ContextualKeybindHud.ContextMode.FLYER_PROJECTION, ContextualKeybindHud.resolveContext(
                TacticalCameraController.Mode.FLYER_PROJECTION, false, false, false, false, true, false, false, true, true));
        assertEquals(ContextualKeybindHud.ContextMode.NONE, ContextualKeybindHud.resolveContext(
                TacticalCameraController.Mode.MILITARY_RTS, false, false, false, false, false, false, true, false, true));
        assertEquals(ContextualKeybindHud.ContextMode.HELICOPTER, ContextualKeybindHud.resolveContext(
                TacticalCameraController.Mode.NONE, false, true, false, true, true, true, true, true, true));
        assertEquals(ContextualKeybindHud.ContextMode.MILITARY_VEHICLE, ContextualKeybindHud.resolveContext(
                TacticalCameraController.Mode.NONE, false, false, true, true, true, false, true, true, true));
        assertEquals(ContextualKeybindHud.ContextMode.PROTOTYPE_CARRYING, ContextualKeybindHud.resolveContext(
                TacticalCameraController.Mode.NONE, false, false, false, true, true, true, true, true, true));
        assertEquals(ContextualKeybindHud.ContextMode.FIREARM, ContextualKeybindHud.resolveContext(
                TacticalCameraController.Mode.NONE, false, false, false, true, false, false, true, false, true));
        assertEquals(ContextualKeybindHud.ContextMode.PROTOTYPE, ContextualKeybindHud.resolveContext(
                TacticalCameraController.Mode.NONE, false, false, false, false, true, false, true, true, true));
        assertEquals(ContextualKeybindHud.ContextMode.OFFICER, ContextualKeybindHud.resolveContext(
                TacticalCameraController.Mode.NONE, false, false, false, false, false, false, true, false, true));
        assertEquals(ContextualKeybindHud.ContextMode.GENERAL, ContextualKeybindHud.resolveContext(
                TacticalCameraController.Mode.NONE, false, false, false, false, false, false, false, true, false));
    }

    @Test
    void contextualKeybindHudNeverOverlapsExistingHudBoxes() {
        int[][] viewports = {{480, 270}, {640, 360}, {960, 540}, {1280, 800}};
        for (int[] vp : viewports) {
            int w = vp[0], h = vp[1];
            var bGun = ContextualKeybindHud.layout(w, h, 140, 62, true, true, false, false);
            assertTrue(bGun.y() + bGun.h() <= h - 88, "Must stay strictly above FirearmHud at " + w + "x" + h);
            assertFalse(bGun.overlaps(w / 2 - 98, h - 46, w / 2 + 98, h), "Never overlap vanilla hotbar");

            var bVeh = ContextualKeybindHud.layout(w, h, 146, 68, true, false, true, false);
            assertTrue(bVeh.y() + bVeh.h() <= h - 106, "Must stay strictly above compact VehicleHud at " + w + "x" + h);

            var bDrone = ContextualKeybindHud.layout(w, h, 150, 72, false, false, false, true);
            assertTrue(bDrone.y() + bDrone.h() <= h - 46, "Must stay strictly above aerial bar at " + w + "x" + h);
            assertTrue(bDrone.x() >= 6 && bDrone.x() + bDrone.w() <= w - 6);
        }
    }

    @Test
    void fieldHospitalTriageNeverAbandonsFrontlineOnScratchAndHandlesCasevac() {
        assertEquals(TriageDecision.HOLD_LINE, FieldMedicalEvacSystem.evaluateSoldierTriage(
                0.75F, true, 0L, 4, 24.0, true, false, true, 0L));
        assertEquals(TriageDecision.HOLD_LINE, FieldMedicalEvacSystem.evaluateSoldierTriage(
                0.35F, true, 0L, 4, 24.0, true, false, true, 0L));

        assertEquals(TriageDecision.HOLD_LINE, FieldMedicalEvacSystem.evaluateSoldierTriage(
                0.20F, true, 0L, 1, 24.0, true, false, true, 0L));
        assertEquals(TriageDecision.TACTICAL_ROTATE, FieldMedicalEvacSystem.evaluateSoldierTriage(
                0.20F, true, 0L, 2, 32.0, true, false, true, 0L));
        assertEquals(TriageDecision.HOLD_LINE, FieldMedicalEvacSystem.evaluateSoldierTriage(
                0.20F, true, 0L, 3, 80.0, true, false, true, 0L));

        assertEquals(TriageDecision.HOLD_LINE, FieldMedicalEvacSystem.evaluateSoldierTriage(
                0.60F, false, 60L, 2, 30.0, true, false, true, 0L));
        assertEquals(TriageDecision.POST_BATTLE_WALK, FieldMedicalEvacSystem.evaluateSoldierTriage(
                0.60F, false, 120L, 2, 30.0, true, false, true, 0L));

        assertEquals(TriageDecision.CASEVAC_AWAIT_AMBULANCE, FieldMedicalEvacSystem.evaluateSoldierTriage(
                0.60F, false, 140L, 2, 95.0, true, false, true, 100L));
        assertEquals(TriageDecision.POST_BATTLE_WALK, FieldMedicalEvacSystem.evaluateSoldierTriage(
                0.60F, false, 140L, 2, 95.0, true, false, false, 300L));
        assertEquals(TriageDecision.CASEVAC_AWAIT_AMBULANCE, FieldMedicalEvacSystem.evaluateSoldierTriage(
                0.30F, false, 140L, 2, 95.0, true, false, false, 300L));

        assertEquals(TriageDecision.HEALING_AT_HOSPITAL, FieldMedicalEvacSystem.evaluateSoldierTriage(
                0.70F, false, 10L, 0, 12.0, true, true, false, 0L));
        assertEquals(TriageDecision.RETURN_TO_POST, FieldMedicalEvacSystem.evaluateSoldierTriage(
                0.99F, false, 10L, 0, 12.0, true, true, false, 0L));

        assertEquals(TriageDecision.HOLD_LINE, FieldMedicalEvacSystem.evaluateSoldierTriage(
                0.50F, false, 200L, 3, 25.0, false, false, true, 0L));
    }

    @Test
    void atlasHubSummaryChipNeverCollidesWithBottomLeftDistrictCard() {
        int[][] views = {{10, 20, 440, 220}, {10, 20, 600, 310}, {10, 20, 900, 480}};
        for (int[] v : views) {
            int[] chip = CityAtlasCanvas.hubSummaryChipBounds(v[0], v[1], v[2], 190);
            var card = CityAtlasCanvas.floatingCardLayout(v[0], v[1], v[2], v[3], v[0] + 180, true);
            boolean overlaps = chip[0] < card.x() + card.w() && chip[2] > card.x()
                    && chip[1] < card.y() + card.h() && chip[3] > card.y();
            assertFalse(overlaps, "HUBS summary chip must NEVER overlap bottom-left district card!");
        }
    }

    @Test
    void warzoneTerrainHelpersCoverSouthGateSitesAndNorthFortressKillZoneWithoutChangingBounds() {
        assertEquals(208, CivicStadiumLayout.EAST - CivicStadiumLayout.WEST);
        assertEquals(168, CivicStadiumLayout.SOUTH - CivicStadiumLayout.NORTH);
        assertTrue(CivicStadiumLayout.inSouthTacticalApron(CivicStadiumLayout.CX, CivicStadiumLayout.SOUTH + 4));
        assertTrue(CivicStadiumLayout.inSouthTacticalApron(CivicStadiumLayout.CX - 20, CivicStadiumLayout.SOUTH + 6));
        assertTrue(CivicStadiumLayout.inSouthTacticalApron(CivicStadiumLayout.CX + 18, CivicStadiumLayout.SOUTH + 8));
        assertFalse(CivicStadiumLayout.inSouthTacticalApron(CivicStadiumLayout.CX, CivicStadiumLayout.SOUTH - 1));

        assertTrue(FortressBastionLayout.inNorthKillZone(FortressBastionLayout.CX, FortressBastionLayout.NORTH - 10));
        assertTrue(FortressBastionLayout.inNorthKillZone(FortressBastionLayout.CX, 1480));
        assertFalse(FortressBastionLayout.inNorthKillZone(FortressBastionLayout.CX, FortressBastionLayout.NORTH));
    }

    @Test
    void swarmSkillsDroneEtaBestiaryAliasesAndUnconsumableTagAreConsistent() throws Exception {
        assertEquals(15, SwarmController.swarmSkillBiomassCost("frenzy"));
        assertEquals(10, SwarmController.swarmSkillBiomassCost("ambush"));
        assertEquals(70, TacticalCameraController.droneStrikeEtaTicks(DroneReconPayload.STRIKE_AIRDROP));
        assertEquals(20, TacticalCameraController.droneStrikeEtaTicks(DroneReconPayload.STRIKE_F35));
        assertEquals(50, DroneReconPayload.strikeEtaTicks(DroneReconPayload.STRIKE_THERMOBARIC));
        assertFalse(com.codex.blacklight.military.ArtilleryFireSupport.isParatrooperSlotDropped(0b000, 0));
        assertTrue(com.codex.blacklight.military.ArtilleryFireSupport.isParatrooperSlotDropped(0b101, 0));
        assertFalse(com.codex.blacklight.military.ArtilleryFireSupport.isParatrooperSlotDropped(0b101, 1));
        assertTrue(com.codex.blacklight.military.ArtilleryFireSupport.isParatrooperSlotDropped(0b101, 2));

        // Armored Convoy Escort Breakout pure state & formation invariants
        var cStart = new net.minecraft.world.phys.Vec3(0.0, 64.0, 0.0);
        var cEnd = new net.minecraft.world.phys.Vec3(100.0, 64.0, 0.0);
        assertEquals(0.0, com.codex.blacklight.military.ArmoredConvoySystem.computeConvoyProgress(cStart, cEnd, cStart), 1e-4);
        assertEquals(0.5, com.codex.blacklight.military.ArmoredConvoySystem.computeConvoyProgress(cStart, cEnd, new net.minecraft.world.phys.Vec3(50.0, 64.0, 0.0)), 1e-4);
        assertEquals(1.0, com.codex.blacklight.military.ArmoredConvoySystem.computeConvoyProgress(cStart, cEnd, new net.minecraft.world.phys.Vec3(140.0, 64.0, 0.0)), 1e-4);
        assertFalse(com.codex.blacklight.military.ArmoredConvoySystem.shouldTriggerAmbush(0.30, 0));
        assertTrue(com.codex.blacklight.military.ArmoredConvoySystem.shouldTriggerAmbush(0.36, 0));
        assertFalse(com.codex.blacklight.military.ArmoredConvoySystem.shouldTriggerAmbush(0.65, 1));
        assertTrue(com.codex.blacklight.military.ArmoredConvoySystem.shouldTriggerAmbush(0.71, 1));
        assertFalse(com.codex.blacklight.military.ArmoredConvoySystem.shouldTriggerAmbush(0.95, 2));
        var leadSlot = com.codex.blacklight.military.ArmoredConvoySystem.computeSlotTarget(
                new net.minecraft.world.phys.Vec3(40.0, 64.0, 0.0), cEnd, 11.0);
        assertEquals(51.0, leadSlot.x, 1e-3);
        var rearSlot = com.codex.blacklight.military.ArmoredConvoySystem.computeSlotTarget(
                new net.minecraft.world.phys.Vec3(40.0, 64.0, 0.0), cEnd, -10.0);
        assertEquals(30.0, rearSlot.x, 1e-3);

        // WWZ 2.0 density-tiered pyramid climb, blast avalanche, and helicopter cling drag/shake-off invariants
        assertEquals(3, com.codex.blacklight.city.BodyPileClimbSystem.maxWallHeightForCluster(10));
        assertEquals(6, com.codex.blacklight.city.BodyPileClimbSystem.maxWallHeightForCluster(15));
        assertEquals(9, com.codex.blacklight.city.BodyPileClimbSystem.maxWallHeightForCluster(25));
        assertEquals(12, com.codex.blacklight.city.BodyPileClimbSystem.maxWallHeightForCluster(40));
        assertEquals(0.0, com.codex.blacklight.city.BodyPileClimbSystem.computeClimbBoost(10, true, 5, 1.0), 1e-6);
        assertTrue(com.codex.blacklight.city.BodyPileClimbSystem.computeClimbBoost(16, true, 6, 4.0) > 0.30);
        assertTrue(com.codex.blacklight.city.BodyPileClimbSystem.computeClimbBoost(40, true, 12, 11.0) > 0.30);
        assertEquals(0.0, com.codex.blacklight.city.BodyPileClimbSystem.computeClimbBoost(80, true, 15, 10.0), 1e-6,
                "Hard 12-block cap prevents scaling 20-story skyscrapers");
        assertTrue(com.codex.blacklight.city.BodyPileClimbSystem.shouldTriggerAvalanche(true, true, 12.0F));
        assertFalse(com.codex.blacklight.city.BodyPileClimbSystem.shouldTriggerAvalanche(false, true, 12.0F));
        assertTrue(com.codex.blacklight.city.BodyPileClimbSystem.computeClingerDrag(6) >= 0.10);
        assertFalse(com.codex.blacklight.city.BodyPileClimbSystem.shouldShakeOffClinger(0.75, 0.0F, 8));
        assertTrue(com.codex.blacklight.city.BodyPileClimbSystem.shouldShakeOffClinger(0.65, 0.0F, 20));
        assertTrue(com.codex.blacklight.city.BodyPileClimbSystem.shouldShakeOffClinger(0.25, 2.4F, 20));
        assertTrue(com.codex.blacklight.city.BodyPileClimbSystem.shouldShakeOffClinger(0.20, 12.0F, 20));
        assertTrue(com.codex.blacklight.city.BodyPileClimbSystem.canGrabHelicopterPhase(false, true, 5.5, false),
                "Low-hovering IDLE helicopters (<10m) must be grabbable by hostile swarms");
        assertFalse(com.codex.blacklight.city.BodyPileClimbSystem.canGrabHelicopterPhase(false, true, 14.0, false));
        assertFalse(com.codex.blacklight.city.BodyPileClimbSystem.canGrabHelicopterPhase(true, false, 3.0, false));
        assertFalse(com.codex.blacklight.city.BodyPileClimbSystem.canGrabHelicopterPhase(false, true, 3.0, true));

        // Civilian & Emergency Vehicles + WWZ Traffic Disaster + Car Breach + Evac Bus Shuttle + PZ Building Raids invariants
        assertEquals(0.0F, com.codex.blacklight.city.UrbanTrafficDisasterSystem.computeRamDamage(0.15F, false), 1e-6F);
        assertTrue(com.codex.blacklight.city.UrbanTrafficDisasterSystem.computeRamDamage(0.18F, false) >= 4.0F,
                "Snappy 0.18 speed launch must deal ram damage");
        assertTrue(com.codex.blacklight.city.UrbanTrafficDisasterSystem.shouldBusEvacuateToStadium(true, 2));
        assertFalse(com.codex.blacklight.city.UrbanTrafficDisasterSystem.shouldBusEvacuateToStadium(true, 1));
        assertFalse(com.codex.blacklight.city.UrbanTrafficDisasterSystem.shouldBusEvacuateToStadium(false, 5));
        assertTrue(com.codex.blacklight.city.UrbanTrafficDisasterSystem.isAtStadiumDropoff(
                com.codex.blacklight.city.UrbanTrafficDisasterSystem.STADIUM_DROPOFF));
        assertFalse(com.codex.blacklight.city.UrbanTrafficDisasterSystem.isAtStadiumDropoff(new net.minecraft.core.BlockPos(670, 64, 820)));
        assertTrue(com.codex.blacklight.city.UrbanTrafficDisasterSystem.computeRamDamage(0.45F, true)
                > com.codex.blacklight.city.UrbanTrafficDisasterSystem.computeRamDamage(0.45F, false));
        assertTrue(com.codex.blacklight.city.UrbanTrafficDisasterSystem.computeBreachStep(true, false)
                > com.codex.blacklight.city.UrbanTrafficDisasterSystem.computeBreachStep(false, false));
        assertTrue(com.codex.blacklight.city.UrbanTrafficDisasterSystem.shouldCommitWreckDetonation(0.0F, false, false),
                "Detonation must fire when HP hits 0 before wreckCommitted is set");
        assertFalse(com.codex.blacklight.city.UrbanTrafficDisasterSystem.shouldCommitWreckDetonation(0.0F, true, false));
        assertFalse(com.codex.blacklight.city.UrbanTrafficDisasterSystem.shouldCommitWreckDetonation(0.0F, false, true));
        assertEquals("sedan", com.codex.blacklight.city.UrbanTrafficDisasterSystem.pickTrafficVariantId(0, 10));
        assertEquals("police", com.codex.blacklight.city.UrbanTrafficDisasterSystem.pickTrafficVariantId(2, 60));
        assertEquals("fire_truck", com.codex.blacklight.city.UrbanTrafficDisasterSystem.pickTrafficVariantId(5, 80));
        assertEquals(com.codex.blacklight.city.UrbanBuildingRaidSystem.RoomProfile.OFFICE,
                com.codex.blacklight.city.UrbanBuildingRaidSystem.classifyRoom(
                        com.codex.blacklight.city.FutianDistricts.Role.COMMERCIAL, false, true));
        assertEquals(com.codex.blacklight.city.UrbanBuildingRaidSystem.RoomProfile.APARTMENT,
                com.codex.blacklight.city.UrbanBuildingRaidSystem.classifyRoom(
                        com.codex.blacklight.city.FutianDistricts.Role.RESIDENTIAL, true, false));
        assertEquals(com.codex.blacklight.city.UrbanBuildingRaidSystem.RoomProfile.SECURITY,
                com.codex.blacklight.city.UrbanBuildingRaidSystem.classifyRoom(
                        com.codex.blacklight.city.FutianDistricts.Role.MILITARY_BASE, false, false));
        assertTrue(com.codex.blacklight.city.UrbanBuildingRaidSystem.isProtectedLandmark(
                com.codex.blacklight.city.CivicStadiumLayout.CX, com.codex.blacklight.city.CivicStadiumLayout.CZ));
        assertTrue(com.codex.blacklight.city.UrbanBuildingRaidSystem.isProtectedLandmark(600, 620),
                "FutianCivicCentre glass wing walls must be protected from raid breakage");
        assertTrue(com.codex.blacklight.city.UrbanBuildingRaidSystem.isProtectedLandmark(450, 380),
                "Shenzhen Library / Concert Hall glass curtain must be protected from raid breakage");
        assertTrue(com.codex.blacklight.city.UrbanBuildingRaidSystem.shouldBreachComplete(true, 4));
        assertFalse(com.codex.blacklight.city.UrbanBuildingRaidSystem.shouldBreachComplete(true, 3));
        assertTrue(com.codex.blacklight.city.UrbanBuildingRaidSystem.shouldBreachComplete(false, 3));

        // Player Civilian Driving 2D Chassis Physics (Handling, Brake-vs-Reverse, Handbrake Drift, Wet Grip)
        var sedanP = com.codex.blacklight.city.UrbanDrivingLogic.profileForVariant(0);
        var policeP = com.codex.blacklight.city.UrbanDrivingLogic.profileForVariant(2);
        var busP = com.codex.blacklight.city.UrbanDrivingLogic.profileForVariant(5);
        assertTrue(policeP.maxSpeed() > sedanP.maxSpeed() && sedanP.maxSpeed() > busP.maxSpeed(),
                "Police interceptor must outpace sedan and heavy evac bus");
        var brakeStep = com.codex.blacklight.city.UrbanDrivingLogic.stepChassis(
                sedanP, 0.0F, 0.0, 0.35, -1.0F, 0.0F, false, true, 0, false);
        assertTrue(brakeStep.braking() && !brakeStep.reversing() && brakeStep.forwardSpeed() > 0.0F,
                "Pressing S at speed must engage service brakes first, not instant reverse");
        var holdStep = com.codex.blacklight.city.UrbanDrivingLogic.stepChassis(
                sedanP, 0.0F, 0.0, 0.02, -1.0F, 0.0F, false, true, 2, false);
        assertTrue(holdStep.braking() && !holdStep.reversing() && holdStep.forwardSpeed() == 0.0F,
                "Brief brake-to-reverse pause prevents accidental backward jerks");
        var revStep = com.codex.blacklight.city.UrbanDrivingLogic.stepChassis(
                sedanP, 0.0F, 0.0, 0.0, -1.0F, 0.0F, false, true, 0, false);
        assertTrue(revStep.reversing() && revStep.forwardSpeed() < 0.0F,
                "Holding S after stop must smoothly engage Reverse gear");
        var normalTurn = com.codex.blacklight.city.UrbanDrivingLogic.stepChassis(
                sedanP, 0.0F, 0.0, 0.42, 1.0F, 1.0F, false, true, 0, false);
        var driftTurn = com.codex.blacklight.city.UrbanDrivingLogic.stepChassis(
                sedanP, 0.0F, 0.0, 0.42, 1.0F, 1.0F, true, true, 0, false);
        assertTrue(driftTurn.drifting(), "Handbrake + steering at speed must enter controllable drift");
        assertTrue(Math.abs(driftTurn.lateralSpeed()) > Math.abs(normalTurn.lateralSpeed()),
                "Handbrake drift must carry higher lateral slip than normal street grip");
        assertTrue(Math.abs(driftTurn.nextYawDeg()) > Math.abs(normalTurn.nextYawDeg()),
                "Handbrake drift must boost corner turn-in yaw rate");

        // Multi-Regime Urban Traffic AI, Right-Hand Lanes, Traffic Lights, Military Checkpoints & Urban Rhythm
        assertEquals(com.codex.blacklight.city.UrbanDrivingLogic.TrafficRegime.PRE_OUTBREAK_CALM,
                com.codex.blacklight.city.UrbanDrivingLogic.resolveTrafficRegime(0, true, false));
        assertEquals(com.codex.blacklight.city.UrbanDrivingLogic.TrafficRegime.SAFE_ZONE_REGULATED,
                com.codex.blacklight.city.UrbanDrivingLogic.resolveTrafficRegime(2, true, false));
        assertEquals(com.codex.blacklight.city.UrbanDrivingLogic.TrafficRegime.ALERT_CONTAINMENT,
                com.codex.blacklight.city.UrbanDrivingLogic.resolveTrafficRegime(3, false, false));
        assertEquals(com.codex.blacklight.city.UrbanDrivingLogic.TrafficRegime.OUTBREAK_PANIC,
                com.codex.blacklight.city.UrbanDrivingLogic.resolveTrafficRegime(5, false, false));
        assertEquals(com.codex.blacklight.city.UrbanDrivingLogic.TrafficRegime.OUTBREAK_PANIC,
                com.codex.blacklight.city.UrbanDrivingLogic.resolveTrafficRegime(0, true, true));

        assertTrue(com.codex.blacklight.city.UrbanDrivingLogic.computeRightLaneOffset(1, 1) > 2.5,
                "3-tile grand avenue places vehicles cleanly on right-hand lane");
        assertTrue(com.codex.blacklight.city.UrbanDrivingLogic.computeRightLaneOffset(0, 0) > 0.5,
                "1-tile street biases vehicles gently toward right curb");

        var inter = new net.minecraft.core.BlockPos(640, 64, 640);
        // Verify orthogonal traffic light axes NEVER show simultaneous green even across 64-block boundaries
        for (long t : new long[]{0L, 155L, 175L, 195L, 345L, 365L}) {
            boolean ewA = com.codex.blacklight.city.UrbanDrivingLogic.isGreenLight(new net.minecraft.core.BlockPos(63, 64, 63), net.minecraft.core.Direction.Axis.X, t);
            boolean nsB = com.codex.blacklight.city.UrbanDrivingLogic.isGreenLight(new net.minecraft.core.BlockPos(65, 64, 65), net.minecraft.core.Direction.Axis.Z, t);
            assertFalse(ewA && nsB, "Orthogonal traffic light axes must NEVER both be green simultaneously at t=" + t);
        }
        var nanSafe = com.codex.blacklight.city.UrbanDrivingLogic.stepChassis(
                sedanP, Float.NaN, Double.NaN, Double.POSITIVE_INFINITY, Float.NaN, Float.NaN, false, true, 0, false);
        assertTrue(Float.isFinite(nanSafe.nextYawDeg()) && Double.isFinite(nanSafe.nextVx()) && Double.isFinite(nanSafe.nextVz()));
        assertTrue(com.codex.blacklight.city.UrbanDrivingLogic.shouldStopForRedLight(
                com.codex.blacklight.city.UrbanDrivingLogic.TrafficRegime.PRE_OUTBREAK_CALM, false, true, false, false));
        assertFalse(com.codex.blacklight.city.UrbanDrivingLogic.shouldStopForRedLight(
                com.codex.blacklight.city.UrbanDrivingLogic.TrafficRegime.PRE_OUTBREAK_CALM, true, true, false, false),
                "Active emergency sirens proceed safely through red lights");
        assertFalse(com.codex.blacklight.city.UrbanDrivingLogic.shouldStopForRedLight(
                com.codex.blacklight.city.UrbanDrivingLogic.TrafficRegime.PRE_OUTBREAK_CALM, false, true, true, false),
                "Vehicles already inside intersection box must finish clearing");
        assertFalse(com.codex.blacklight.city.UrbanDrivingLogic.shouldStopForRedLight(
                com.codex.blacklight.city.UrbanDrivingLogic.TrafficRegime.OUTBREAK_PANIC, false, true, false, false),
                "Traffic lights break down during outbreak panic");

        // Military / Police Checkpoint Screening Decisions
        assertEquals(com.codex.blacklight.city.UrbanDrivingLogic.CheckpointDecision.PRIORITY_PASS,
                com.codex.blacklight.city.UrbanDrivingLogic.evaluateCheckpoint(true, false, false, 4, true, false));
        assertEquals(com.codex.blacklight.city.UrbanDrivingLogic.CheckpointDecision.PRIORITY_PASS,
                com.codex.blacklight.city.UrbanDrivingLogic.evaluateCheckpoint(false, false, false, 3, true, true));
        assertEquals(com.codex.blacklight.city.UrbanDrivingLogic.CheckpointDecision.INSPECT_AND_PASS,
                com.codex.blacklight.city.UrbanDrivingLogic.evaluateCheckpoint(false, false, false, 2, false, false));
        assertEquals(com.codex.blacklight.city.UrbanDrivingLogic.CheckpointDecision.TURN_BACK,
                com.codex.blacklight.city.UrbanDrivingLogic.evaluateCheckpoint(false, false, false, 3, false, false));
        assertEquals(com.codex.blacklight.city.UrbanDrivingLogic.CheckpointDecision.TURN_BACK,
                com.codex.blacklight.city.UrbanDrivingLogic.evaluateCheckpoint(false, false, false, 2, true, false));
        assertEquals(com.codex.blacklight.city.UrbanDrivingLogic.CheckpointDecision.BREACH_ALARM,
                com.codex.blacklight.city.UrbanDrivingLogic.evaluateCheckpoint(true, true, false, 2, false, true));

        // Time-of-day rush hour, rain shelter & siren yielding
        assertTrue(com.codex.blacklight.city.UrbanDrivingLogic.targetTrafficCount(1200L, false, 0, 10)
                > com.codex.blacklight.city.UrbanDrivingLogic.targetTrafficCount(18000L, false, 0, 10),
                "Morning rush hour must have higher calm traffic than late night");
        assertTrue(com.codex.blacklight.city.UrbanDrivingLogic.shouldSeekRainShelter(true, false, 1));
        assertFalse(com.codex.blacklight.city.UrbanDrivingLogic.shouldSeekRainShelter(true, true, 1));
        assertTrue(com.codex.blacklight.city.UrbanDrivingLogic.shouldYieldToSiren(
                false, com.codex.blacklight.city.UrbanDrivingLogic.TrafficRegime.PRE_OUTBREAK_CALM, 12.0 * 12.0, 0.85));
        assertFalse(com.codex.blacklight.city.UrbanDrivingLogic.shouldYieldToSiren(
                false, com.codex.blacklight.city.UrbanDrivingLogic.TrafficRegime.OUTBREAK_PANIC, 12.0 * 12.0, 0.85));

        assertEquals(44, TacticalCameraController.droneBadgeTopY(640, true, 96, 150),
                "Narrow / GUI-scale-3 viewports must shift Drone badges below BattleScoreboardHud (y=44)");
        assertEquals(24, TacticalCameraController.droneBadgeTopY(960, true, 96, 150),
                "Wide viewports keep Drone badges on the top margin flanking BattleScoreboardHud");
        assertEquals(24, TacticalCameraController.droneBadgeTopY(640, false, 96, 150),
                "When BattleScoreboardHud is hidden, Drone badges stay on the top margin");

        var hospSite = new com.codex.blacklight.city.MilitaryConstructionSystem.ConstructionSite(
                java.util.UUID.randomUUID(), com.codex.blacklight.city.EngineerBlueprintCatalog.BlueprintKind.FIELD_HOSPITAL,
                net.minecraft.core.BlockPos.ZERO, true, true);
        assertEquals(2, hospSite.remainingAmbulanceSpawns, "Field hospital starts with finite 2-ambulance budget");
        var bunkerSite = new com.codex.blacklight.city.MilitaryConstructionSystem.ConstructionSite(
                java.util.UUID.randomUUID(), com.codex.blacklight.city.EngineerBlueprintCatalog.BlueprintKind.MG_BUNKER_TOWER,
                net.minecraft.core.BlockPos.ZERO, true, true);
        assertEquals(0, bunkerSite.remainingAmbulanceSpawns, "Non-hospital fortifications have 0 ambulance budget");
        var barracksSite = new com.codex.blacklight.city.MilitaryConstructionSystem.ConstructionSite(
                java.util.UUID.randomUUID(), com.codex.blacklight.city.EngineerBlueprintCatalog.BlueprintKind.MILITARY_BARRACKS,
                net.minecraft.core.BlockPos.ZERO, true, true);
        assertEquals(16, barracksSite.remainingBarracksTroops, "Barracks starts with finite 16-troop muster budget");
        assertEquals("HALTED", com.codex.blacklight.city.MilitaryConstructionSystem.planBarracksReinforcement(
                false, 3, 4, 24, 16, 100).mode(), "Damaged (<65%) barracks must immediately halt reinforcements");
        assertEquals("DEPLETED", com.codex.blacklight.city.MilitaryConstructionSystem.planBarracksReinforcement(
                true, 2, 4, 24, 16, 0).mode(), "Depleted TheaterArmy reserve must halt barracks spawning");
        var replPlan = com.codex.blacklight.city.MilitaryConstructionSystem.planBarracksReinforcement(
                true, 3, 4, 24, 16, 50);
        assertEquals("REPLENISH_GARRISON", replPlan.mode(), "Barracks must replenish missing base garrison slots first");
        assertEquals(2, replPlan.count());
        var patrolPlan = com.codex.blacklight.city.MilitaryConstructionSystem.planBarracksReinforcement(
                true, 0, 4, 24, 16, 50);
        assertEquals("MUSTER_PATROL", patrolPlan.mode(), "Full-strength garrisons trigger bounded 2-trooper patrol muster");
        assertEquals(2, patrolPlan.count());

        assertEquals("blacklight:strike_plane", BestiaryLedger.canonicalId("blacklight:patrol_fighter"));
        assertEquals("blacklight:military_howitzer", BestiaryLedger.canonicalId("blacklight:military_field_gun"));
        assertEquals("blacklight:blackwatch_air_defence", BestiaryLedger.canonicalId("blacklight:blackwatch_flak_post"));
        assertEquals("blacklight:military_officer", BestiaryLedger.canonicalId("blacklight:military_team_leader"));

        try (var s = getClass().getResourceAsStream("/data/blacklight/tags/entity_type/unconsumable.json")) {
            assertNotNull(s);
            var arr = JsonParser.parseReader(new InputStreamReader(s, StandardCharsets.UTF_8))
                    .getAsJsonObject().getAsJsonArray("values");
            var vals = new java.util.HashSet<String>();
            arr.forEach(el -> vals.add(el.getAsString()));
            assertTrue(vals.containsAll(Set.of(
                    "blacklight:recon_uav", "blacklight:strike_uav", "blacklight:loiter_uav",
                    "blacklight:strike_plane", "blacklight:patrol_fighter")));
        }

        try (var en = getClass().getResourceAsStream("/assets/blacklight/lang/en_us.json");
             var zh = getClass().getResourceAsStream("/assets/blacklight/lang/zh_cn.json")) {
            assertNotNull(en);
            assertNotNull(zh);
            var enKeys = JsonParser.parseReader(new InputStreamReader(en, StandardCharsets.UTF_8)).getAsJsonObject().keySet();
            var zhKeys = JsonParser.parseReader(new InputStreamReader(zh, StandardCharsets.UTF_8)).getAsJsonObject().keySet();
            assertEquals(enKeys, zhKeys, "en_us.json and zh_cn.json must have 0-drift key parity");
            assertTrue(enKeys.containsAll(Set.of(
                    "screen.blacklight.swarm.aim_ambush",
                    "hud.blacklight.rts.strike_moab",
                    "screen.blacklight.military_rts.support_convoy",
                    "message.blacklight.convoy.extracted",
                    "message.blacklight.rts.support_moab",
                    "message.blacklight.wwz.heli_clingers",
                    "message.blacklight.wwz.car_breaching",
                    "message.blacklight.pz.scavenged_office",
                    "message.blacklight.pz.burglar_alarm",
                    "entity.blacklight.civilian_vehicle",
                    "message.blacklight.crisis_stage_op_only",
                    "hud.blacklight.ctx.civilian_vehicle",
                    "key.blacklight.vehicle_horn",
                    "hud.blacklight.ctx_act.civ_drift",
                    "hud.blacklight.civ.gear_drift",
                    "message.blacklight.checkpoint.inspecting",
                    "message.blacklight.checkpoint.cleared",
                    "message.blacklight.checkpoint.turn_back",
                    "message.blacklight.checkpoint.run_warning")),
                    "All new Ambush, MOAB, Armored Convoy, Driving & Checkpoint lang keys must exist in both lang files");
        }
    }
}
