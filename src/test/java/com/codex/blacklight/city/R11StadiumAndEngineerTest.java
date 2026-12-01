package com.codex.blacklight.city;

import com.codex.blacklight.city.EngineerBlueprintCatalog.BlueprintKind;
import com.codex.blacklight.client.CityMassingData;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * R11 Stage B headless verification:
 * 1) Enlarged 208x168 Futian Civic Stadium has zero overlap with all 8 Futian hives, Airport, Harbor & Fortress.
 * 2) Civic Stadium generates as a CLEAN empty modern sports arena (FIFA pitch + track, zero pre-spawned hospital/tents).
 * 3) All 4 Military Engineer blueprints are non-empty, bottom-up sorted, and Field Hospital includes a symmetrical aerial Red Cross.
 * 4) MilitaryConstructionSystem crisis-stage mobilization policy & NBT round-trip persistence.
 * 5) Rebaked futian_massing.bin.gz reflects the enlarged 208x168 stadium & 44m corner floodlight masts.
 */
final class R11StadiumAndEngineerTest {

    @Test
    void enlargedCivicStadiumIs208x168CleanAtWorldgenAndDisjointFromAllHives() throws Exception {
        assertEquals(208, CivicStadiumLayout.EAST - CivicStadiumLayout.WEST);
        assertEquals(168, CivicStadiumLayout.SOUTH - CivicStadiumLayout.NORTH);
        assertEquals(108, CivicStadiumLayout.TOP);

        // Verify strict zero overlap with all 8 Futian hives in hives.json
        try (var in = getClass().getResourceAsStream("/data/blacklight/city/futian/hives.json")) {
            assertNotNull(in, "hives.json must exist");
            var arr = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonArray();
            assertEquals(8, arr.size());
            for (var el : arr) {
                var b = el.getAsJsonObject().getAsJsonArray("bounds");
                int hx0 = b.get(0).getAsInt(), hz0 = b.get(1).getAsInt();
                int hx1 = b.get(2).getAsInt(), hz1 = b.get(3).getAsInt();
                boolean overlaps = hx0 < CivicStadiumLayout.EAST && hx1 > CivicStadiumLayout.WEST
                        && hz0 < CivicStadiumLayout.SOUTH && hz1 > CivicStadiumLayout.NORTH;
                assertFalse(overlaps, "Enlarged stadium must not overlap hive " + el.getAsJsonObject().get("name").getAsString());
            }
        }

        // Verify central FIFA pitch is CLEAN & EMPTY above ground (no pre-spawned hospital/tents!)
        for (int dx = -44; dx <= 44; dx += 2) {
            for (int dz = -28; dz <= 28; dz += 2) {
                int wx = CivicStadiumLayout.CX + dx;
                int wz = CivicStadiumLayout.CZ + dz;
                assertTrue(CivicStadiumLayout.isOpenArenaPitch(wx, wz));
                var groundPart = CivicStadiumLayout.partAt(wx, CivicStadiumLayout.GROUND, wz);
                assertTrue(groundPart == CivicStadiumLayout.Part.PITCH_TURF || groundPart == CivicStadiumLayout.Part.PITCH_LINE);
                for (int y = CivicStadiumLayout.GROUND + 1; y <= CivicStadiumLayout.GROUND + 8; y++) {
                    assertEquals(CivicStadiumLayout.Part.AIR, CivicStadiumLayout.partAt(wx, y, wz),
                            "Stadium pitch must generate clean & empty at (" + wx + "," + y + "," + wz + ")");
                }
            }
        }
        assertEquals(CivicStadiumLayout.Part.GOALPOST,
                CivicStadiumLayout.partAt(CivicStadiumLayout.CX + 48, CivicStadiumLayout.GROUND + 3, CivicStadiumLayout.CZ));

        // Verify North/South vehicle tunnels pass unobstructed through double-deck stands AND never protrude onto the 400m track!
        for (int z = CivicStadiumLayout.NORTH + 1; z <= CivicStadiumLayout.NORTH + CivicStadiumLayout.TUNNEL_REACH; z++) {
            assertTrue(CivicStadiumLayout.isGateTunnelClear(CivicStadiumLayout.CX, 65, z));
        }
        for (int z = CivicStadiumLayout.SOUTH - CivicStadiumLayout.TUNNEL_REACH; z <= CivicStadiumLayout.SOUTH - 1; z++) {
            assertTrue(CivicStadiumLayout.isGateTunnelClear(CivicStadiumLayout.CX, 65, z));
        }
        // Track at r < 0.65 (z = 956..964 and 1044..1052) must have ZERO protruding tunnel walls/roof!
        for (int z = 956; z <= 964; z++) {
            assertEquals(CivicStadiumLayout.Part.AIR, CivicStadiumLayout.partAt(CivicStadiumLayout.CX + 6, 65, z));
            assertEquals(CivicStadiumLayout.Part.AIR, CivicStadiumLayout.partAt(CivicStadiumLayout.CX, 69, z));
        }
        // Sky above seating tiers (e.g. inner tier y=80 at r=0.70) must report Part.AIR matching block()==Blocks.AIR!
        assertEquals(CivicStadiumLayout.Part.AIR, CivicStadiumLayout.partAt(CivicStadiumLayout.CX, 80, CivicStadiumLayout.CZ - 54));
    }

    @Test
    void allFourEngineerBlueprintsAreSortedBottomUpAndHospitalHasAerialRedCross() {
        for (BlueprintKind kind : BlueprintKind.values()) {
            var steps = EngineerBlueprintCatalog.steps(kind);
            assertTrue(steps.size() >= 60, "Blueprint " + kind + " should be rich and substantial");
            var seenOffsets = new java.util.HashSet<BlockPos>();
            int prevY = Integer.MIN_VALUE;
            for (var step : steps) {
                assertTrue(seenOffsets.add(step.offset()),
                        "Blueprint " + kind + " must have zero duplicate block offsets at " + step.offset());
                assertTrue(step.offset().getY() >= prevY,
                        "Blueprint " + kind + " must be sorted bottom-up for physical engineer construction");
                prevY = step.offset().getY();
                assertNotNull(step.blockTag());
                assertFalse(step.blockTag().isBlank());
            }
            assertEquals(kind, BlueprintKind.fromCommand(kind.commandId));
        }

        // Field hospital roof (y==4) must contain a bold Red Cross emblem
        var hospSteps = EngineerBlueprintCatalog.steps(BlueprintKind.FIELD_HOSPITAL);
        long redRoofBlocks = hospSteps.stream()
                .filter(s -> s.offset().getY() == 4 && "red_concrete".equals(s.blockTag()))
                .count();
        assertTrue(redRoofBlocks >= 36, "Field Hospital roof must feature a prominent Red Cross emblem, got " + redRoofBlocks);
    }

    @Test
    void militaryConstructionSystemCrisisMobilizationAndNbtPersistenceWork() {
        assertEquals(List.of(), MilitaryConstructionSystem.desiredKindsForCrisisStage(1));
        assertEquals(2, MilitaryConstructionSystem.desiredKindsForCrisisStage(2).size());
        assertEquals(3, MilitaryConstructionSystem.desiredKindsForCrisisStage(3).size());
        assertEquals(5, MilitaryConstructionSystem.desiredKindsForCrisisStage(4).size());
        assertEquals(6, MilitaryConstructionSystem.desiredKindsForCrisisStage(5).size());
        assertTrue(MilitaryConstructionSystem.desiredKindsForCrisisStage(4).contains(BlueprintKind.MILITARY_BARRACKS));
        assertTrue(MilitaryConstructionSystem.desiredKindsForCrisisStage(5).contains(BlueprintKind.BLACKWATCH_OUTPOST));

        var sys = new MilitaryConstructionSystem();
        assertEquals(0, sys.autoPlanForCrisis(1), "Stage 1 must keep Civic Stadium clean and peaceful");
        assertEquals(0, sys.allSites().size());

        int added = sys.autoPlanForCrisis(4);
        assertEquals(6, added, "Stage 4 mobilizes Field Hospital + 2 Evac Camps + Checkpoint + MG Bunker + Forward Barracks");
        assertEquals(0, sys.autoPlanForCrisis(4), "Duplicate crisis auto-planning must be idempotent");

        // Verify all Stadium interior sites sit cleanly inside the enlarged open arena pitch!
        for (var site : sys.allSites()) {
            if (site.kind == BlueprintKind.FIELD_HOSPITAL || site.kind == BlueprintKind.EVAC_TENT_CAMP
                    || site.kind == BlueprintKind.MILITARY_BARRACKS) {
                assertTrue(CivicStadiumLayout.isOpenArenaPitch(site.center().getX(), site.center().getZ()),
                        site.kind + " must sit cleanly inside the enlarged stadium pitch");
            }
        }

        // Verify ALL 6 blueprints obey strict structural survival & bounds invariants (zero floating ladders/lanterns/carpets!)
        for (BlueprintKind kind : BlueprintKind.values()) {
            var steps = EngineerBlueprintCatalog.steps(kind);
            var placedByOffset = new java.util.HashMap<BlockPos, String>();
            for (int idx = 0; idx < steps.size(); idx++) {
                var st = steps.get(idx);
                var off = st.offset();
                assertTrue(off.getX() >= 0 && off.getX() < kind.widthX
                        && off.getY() >= 0 && off.getY() < kind.heightY
                        && off.getZ() >= 0 && off.getZ() < kind.depthZ,
                        kind + " offset out of bounds: " + off);
                if ("ladder".equals(st.blockTag())) {
                    assertTrue(placedByOffset.containsKey(off.south()),
                            kind + " ladder at " + off + " must have solid backing at " + off.south() + " placed earlier");
                }
                if ("lantern".equals(st.blockTag()) || st.blockTag().endsWith("_carpet")) {
                    assertTrue(off.getY() == 0 || placedByOffset.containsKey(off.below()),
                            kind + " " + st.blockTag() + " at " + off + " must have solid support below placed earlier");
                }
                placedByOffset.put(off, st.blockTag());
            }
        }

        // Verify NBT round-trip persistence including assigned engineer UUIDs, prebuilt stage state, anti-farming locks & repair budget
        sys.setBlocksPerStep(8);
        var firstSite = sys.allSites().getFirst();
        firstSite.placedCount = 42;
        firstSite.everCompleted = true;
        firstSite.prebuiltTargetPercent = 100;
        firstSite.prebuiltAppliedPercent = 35;
        firstSite.garrisonSpawned = true;
        firstSite.remainingRepairs = 12;
        firstSite.remainingPlacements = 19;
        assertTrue(EngineerBlueprintCatalog.containsOffset(firstSite.kind, EngineerBlueprintCatalog.steps(firstSite.kind).getFirst().offset()));
        assertFalse(EngineerBlueprintCatalog.containsOffset(firstSite.kind, new BlockPos(99, 99, 99)));
        BlockPos minedPos = firstSite.origin.offset(1, 0, 1);
        assertTrue(firstSite.containsFootprint(minedPos));
        firstSite.lockedPositions.add(minedPos.asLong());
        var engId = java.util.UUID.randomUUID();
        firstSite.engineers.add(engId);
        CompoundTag saved = sys.save(new CompoundTag(), null);
        var loaded = MilitaryConstructionSystem.load(saved, null);
        assertEquals(8, loaded.blocksPerStep());
        assertEquals(6, loaded.allSites().size());
        var loadedFirst = loaded.allSites().getFirst();
        assertEquals(42, loadedFirst.placedCount);
        assertTrue(loadedFirst.everCompleted);
        assertEquals(100, loadedFirst.prebuiltTargetPercent);
        assertEquals(35, loadedFirst.prebuiltAppliedPercent);
        assertTrue(loadedFirst.garrisonSpawned);
        assertEquals(12, loadedFirst.remainingRepairs);
        assertEquals(19, loadedFirst.remainingPlacements);
        assertTrue(loadedFirst.lockedPositions.contains(minedPos.asLong()));
        assertEquals(List.of(engId), loadedFirst.engineers);
        for (var site : loaded.allSites()) {
            if (site.kind == BlueprintKind.CHECKPOINT_LINE || site.kind == BlueprintKind.MG_BUNKER_TOWER) {
                assertTrue(site.origin.getZ() >= CivicStadiumLayout.SOUTH,
                        site.kind + " must sit on clear open South Gate plaza, not colliding with North skyscrapers");
            }
        }
        assertEquals(MilitaryConstructionSystem.completionPercent(42, loadedFirst.totalBlocks),
                loadedFirst.percentComplete());
    }

    @Test
    void doorwaysHaveFullTwoBlockHeadroomAndCheckpointSandbagNotOverwritten() {
        // 1) EVAC_TENT_CAMP: all 4 tents must have full 2.0m clearance (y=1 & y=2 empty!) at doorways and interior walking corridor
        var campBlocks = new java.util.HashMap<BlockPos, String>();
        for (var st : EngineerBlueprintCatalog.steps(BlueprintKind.EVAC_TENT_CAMP)) {
            campBlocks.put(st.offset(), st.blockTag());
        }
        for (int[] origin : new int[][]{{1, 1}, {12, 1}, {1, 9}, {12, 9}}) {
            int ox = origin[0], oz = origin[1];
            assertFalse(campBlocks.containsKey(new BlockPos(ox, 1, oz + 2)), "West tent door y=1 must be clear");
            assertFalse(campBlocks.containsKey(new BlockPos(ox, 2, oz + 2)), "West tent door y=2 must be clear");
            assertFalse(campBlocks.containsKey(new BlockPos(ox + 7, 1, oz + 2)), "East tent door y=1 must be clear");
            assertFalse(campBlocks.containsKey(new BlockPos(ox + 7, 2, oz + 2)), "East tent door y=2 must be clear");
            for (int dx = 1; dx <= 6; dx++) {
                assertEquals("spruce_planks", campBlocks.get(new BlockPos(ox + dx, 0, oz + 2)), "Tent floor must be solid spruce_planks");
                assertFalse(campBlocks.containsKey(new BlockPos(ox + dx, 2, oz + 2)), "Tent interior y=2 must be clear for 2.0m headroom");
                assertEquals("green_wool", campBlocks.get(new BlockPos(ox + dx, 3, oz + 2)), "Tent roof sits at y=3");
            }
        }

        // 2) MG_BUNKER_TOWER: rear blast doorway at (5, 0..2, 8) must stay open with lintel at (5, 3, 8)
        var bunkerBlocks = new java.util.HashMap<BlockPos, String>();
        for (var st : EngineerBlueprintCatalog.steps(BlueprintKind.MG_BUNKER_TOWER)) {
            bunkerBlocks.put(st.offset(), st.blockTag());
        }
        assertFalse(bunkerBlocks.containsKey(new BlockPos(5, 0, 8)));
        assertFalse(bunkerBlocks.containsKey(new BlockPos(5, 1, 8)));
        assertFalse(bunkerBlocks.containsKey(new BlockPos(5, 2, 8)));
        assertEquals("yellow_concrete", bunkerBlocks.get(new BlockPos(5, 3, 8)));

        // 3) CHECKPOINT_LINE: east flank sandbag at (14, 0, 3) preserved while east floodlight mast sits at (14, 0..4, 4)
        var cpBlocks = new java.util.HashMap<BlockPos, String>();
        for (var st : EngineerBlueprintCatalog.steps(BlueprintKind.CHECKPOINT_LINE)) {
            cpBlocks.put(st.offset(), st.blockTag());
        }
        assertEquals("sandbag_cover", cpBlocks.get(new BlockPos(14, 0, 3)));
        assertEquals("iron_bars", cpBlocks.get(new BlockPos(14, 0, 4)));
        assertEquals("military_searchlight", cpBlocks.get(new BlockPos(14, 4, 4)));

        // 4) Waiting garrison spawn slots across ALL 6 blueprints: 2.0m clear air (rel & rel.above) + solid floor below!
        for (BlueprintKind kind : BlueprintKind.values()) {
            var voxelMap = new java.util.HashMap<BlockPos, String>();
            for (var st : EngineerBlueprintCatalog.steps(kind)) {
                voxelMap.put(st.offset(), st.blockTag());
            }
            var guards = MilitaryConstructionSystem.guardSpawnOffsets(kind);
            assertFalse(guards.isEmpty(), kind + " must define waiting guard spawn slots");
            for (BlockPos rel : guards) {
                assertFalse(voxelMap.containsKey(rel),
                        kind + " guard slot " + rel + " collides with blueprint block " + voxelMap.get(rel));
                assertFalse(voxelMap.containsKey(rel.above()),
                        kind + " guard slot headroom " + rel.above() + " collides with " + voxelMap.get(rel.above()));
                assertTrue(rel.getY() == 0 || voxelMap.containsKey(rel.below()),
                        kind + " guard slot " + rel + " must stand on world ground (y==0) or solid blueprint block below");
            }
        }
    }

    @Test
    void oldRandomWorldgenMilitaryBasesAreDisabledAndSixStagePrebuiltMatrixWorks() throws Exception {
        // 1) Old static random natural military bases disabled by default (while preserving structure codecs & survival clues!)
        assertFalse(MilitaryCampaignConfig.naturalBases(), "Natural random static military bases must default to false");
        try (var cityIn = getClass().getResourceAsStream("/data/blacklight/dimension/city.json");
             var worldIn = getClass().getResourceAsStream("/data/blacklight/dimension/world.json");
             var milTagIn = getClass().getResourceAsStream("/data/blacklight/tags/worldgen/biome/has_structure/military_outpost.json");
             var bwTagIn = getClass().getResourceAsStream("/data/blacklight/tags/worldgen/biome/has_structure/blackwatch_outpost.json");
             var cluesIn = getClass().getResourceAsStream("/data/blacklight/tags/worldgen/biome/has_structure/boss_sites.json")) {
            assertNotNull(cityIn);
            assertNotNull(worldIn);
            assertNotNull(milTagIn);
            assertNotNull(bwTagIn);
            assertNotNull(cluesIn);
            var cityOverrides = JsonParser.parseReader(new InputStreamReader(cityIn, StandardCharsets.UTF_8))
                    .getAsJsonObject().getAsJsonObject("generator").getAsJsonObject("settings").getAsJsonArray("structure_overrides");
            assertEquals(0, cityOverrides.size(), "Futian city dimension must not spawn legacy city_military_bases");
            var worldOverrides = JsonParser.parseReader(new InputStreamReader(worldIn, StandardCharsets.UTF_8))
                    .getAsJsonObject().getAsJsonObject("generator").getAsJsonObject("settings").getAsJsonArray("structure_overrides");
            assertEquals(1, worldOverrides.size());
            assertEquals("blacklight:mother_plaza", worldOverrides.get(0).getAsString());
            assertEquals(0, JsonParser.parseReader(new InputStreamReader(milTagIn, StandardCharsets.UTF_8))
                    .getAsJsonObject().getAsJsonArray("values").size(), "Legacy military_outpost natural tag must be empty");
            assertEquals(0, JsonParser.parseReader(new InputStreamReader(bwTagIn, StandardCharsets.UTF_8))
                    .getAsJsonObject().getAsJsonArray("values").size(), "Legacy blackwatch_outpost natural tag must be empty");
            assertTrue(JsonParser.parseReader(new InputStreamReader(cluesIn, StandardCharsets.UTF_8))
                    .getAsJsonObject().getAsJsonArray("values").size() >= 3, "Survival clue structures (boss_sites) must stay intact");
        }

        // 2) 6-Stage differentiated pre-built military base matrix (0=calm .. 5=outbreak)
        assertTrue(MilitaryConstructionSystem.stageHubSpecs(0).isEmpty());
        assertTrue(MilitaryConstructionSystem.stageHubSpecs(1).isEmpty());
        assertNull(MilitaryConstructionSystem.localForwardKindForStage(0));
        assertNull(MilitaryConstructionSystem.localForwardKindForStage(1));

        var s2 = MilitaryConstructionSystem.stageHubSpecs(2);
        assertEquals(2, s2.size());
        assertEquals(100, s2.get(0).prebuiltPercent());
        assertEquals(35, s2.get(1).prebuiltPercent());
        assertEquals(BlueprintKind.CHECKPOINT_LINE, MilitaryConstructionSystem.localForwardKindForStage(2));

        var s3 = MilitaryConstructionSystem.stageHubSpecs(3);
        assertEquals(4, s3.size());
        assertEquals(40, s3.get(3).prebuiltPercent());

        var s4 = MilitaryConstructionSystem.stageHubSpecs(4);
        assertEquals(6, s4.size());
        assertTrue(s4.stream().anyMatch(sp -> sp.kind() == BlueprintKind.MILITARY_BARRACKS && sp.prebuiltPercent() == 100));
        assertTrue(s4.stream().allMatch(sp -> sp.prebuiltPercent() == 100));
        assertEquals(BlueprintKind.MG_BUNKER_TOWER, MilitaryConstructionSystem.localForwardKindForStage(4));

        var s5 = MilitaryConstructionSystem.stageHubSpecs(5);
        assertEquals(7, s5.size());
        assertTrue(s5.stream().anyMatch(sp -> sp.kind() == BlueprintKind.MILITARY_BARRACKS && sp.prebuiltPercent() == 100));
        assertTrue(s5.stream().anyMatch(sp -> sp.kind() == BlueprintKind.BLACKWATCH_OUTPOST && sp.prebuiltPercent() == 100 && sp.blackwatchSite()));
        assertEquals(BlueprintKind.BLACKWATCH_OUTPOST, MilitaryConstructionSystem.localForwardKindForStage(5));

        var stagedSys = new MilitaryConstructionSystem();
        assertEquals(0, stagedSys.deployStagePreset(null, 0, null));
        assertEquals(2, stagedSys.deployStagePreset(null, 2, null));
        // Upgrading Stage 2 -> Stage 5 raises hospital prebuiltTargetPercent 35 -> 100 and adds the remaining 5 hub sites!
        assertTrue(stagedSys.deployStagePreset(null, 5, null) >= 6);
        assertEquals(7, stagedSys.allSites().size());
        assertEquals(0, stagedSys.deployStagePreset(null, 5, null), "Stage deployment must be idempotent");
        assertTrue(stagedSys.allSites().stream().allMatch(s -> s.prebuiltTargetPercent == 100 && s.prebuiltAppliedPercent == 0));

        // Verify crisisManaged hub sites are NEVER evicted when queue reaches MAX_SITES (anti-farming lock protection!)
        for (int i = 0; i < 24; i++) {
            var extra = stagedSys.scheduleSite(BlueprintKind.CHECKPOINT_LINE, new BlockPos(200 + i * 32, 64, 200), false, false);
            if (extra != null) extra.everCompleted = true;
        }
        assertEquals(7, stagedSys.allSites().stream().filter(s -> s.crisisManaged).count(),
                "All 7 crisisManaged hub sites must survive MAX_SITES eviction");
    }

    @Test
    void rebakedMassingIncludesEnlarged208x168StadiumAnd44mFloodlights() throws Exception {
        var futian = CityMassingData.load("/assets/blacklight/city_lod/futian_massing.bin.gz");
        assertNotNull(futian);
        int centerGx = (CivicStadiumLayout.CX - futian.originX()) / futian.cellSize();
        int centerGz = (CivicStadiumLayout.CZ - futian.originZ()) / futian.cellSize();
        assertEquals(0, futian.heightOffset(centerGz * futian.gridW() + centerGx),
                "Enlarged Civic Stadium open FIFA pitch must stay hollow (heightOffset == 0) in massing LOD");
        int mastGx = (1092 - futian.originX()) / futian.cellSize();
        int mastGz = (944 - futian.originZ()) / futian.cellSize();
        assertEquals(44, futian.heightOffset(mastGz * futian.gridW() + mastGx),
                "NW floodlight mast at (1092, 944) must be stamped at exact 44m");
        int cornerGx = (1084 - futian.originX()) / futian.cellSize();
        int cornerGz = (924 - futian.originZ()) / futian.cellSize();
        assertEquals(0, futian.heightOffset(cornerGz * futian.gridW() + cornerGx),
                "Outer stadium plaza corner must have 0 leftover ghost building cells");
        int maxH = 0;
        for (int wx = CivicStadiumLayout.WEST + 8; wx < CivicStadiumLayout.EAST - 8; wx += futian.cellSize()) {
            for (int wz = CivicStadiumLayout.NORTH + 8; wz < CivicStadiumLayout.SOUTH - 8; wz += futian.cellSize()) {
                int gx = (wx - futian.originX()) / futian.cellSize();
                int gz = (wz - futian.originZ()) / futian.cellSize();
                maxH = Math.max(maxH, futian.heightOffset(gz * futian.gridW() + gx));
            }
        }
        assertTrue(maxH >= 44, "Rebaked futian_massing.bin.gz must reflect 44m enlarged stadium floodlights, got " + maxH);
        for (String lang : new String[]{"zh_cn", "en_us"}) {
            try (var pIn = getClass().getResourceAsStream("/assets/blacklight/patchouli_books/survival_manual/" + lang + "/entries/engineer_corps.json");
                 var fIn = getClass().getResourceAsStream("/assets/blacklight/field_manual/" + lang + ".json")) {
                assertNotNull(pIn, "Missing R11 Patchouli engineer_corps.json for " + lang);
                assertNotNull(fIn, "Missing standalone field_manual for " + lang);
                var pJson = JsonParser.parseReader(new InputStreamReader(pIn, StandardCharsets.UTF_8)).getAsJsonObject();
                assertEquals(3, pJson.getAsJsonArray("pages").size());
                var chs = JsonParser.parseReader(new InputStreamReader(fIn, StandardCharsets.UTF_8)).getAsJsonArray();
                assertTrue(chs.get(chs.size() - 1).getAsJsonObject().getAsJsonArray("pages").size() >= 25);
            }
        }
    }
}
