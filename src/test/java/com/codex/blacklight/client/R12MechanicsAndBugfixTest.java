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
                    "message.blacklight.rts.support_moab")),
                    "All new Ambush, MOAB, and Armored Convoy lang keys must exist in both lang files");
        }
    }
}
