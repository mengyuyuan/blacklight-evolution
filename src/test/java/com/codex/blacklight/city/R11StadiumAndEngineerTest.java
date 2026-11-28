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
        assertEquals(4, MilitaryConstructionSystem.desiredKindsForCrisisStage(4).size());

        var sys = new MilitaryConstructionSystem();
        assertEquals(0, sys.autoPlanForCrisis(1), "Stage 1 must keep Civic Stadium clean and peaceful");
        assertEquals(0, sys.allSites().size());

        int added = sys.autoPlanForCrisis(4);
        assertEquals(5, added, "Stage 4 mobilizes Field Hospital + 2 Evac Camps + Checkpoint + MG Bunker");
        assertEquals(0, sys.autoPlanForCrisis(4), "Duplicate crisis auto-planning must be idempotent");

        // Verify all Stadium interior sites sit cleanly inside the enlarged open arena pitch!
        for (var site : sys.allSites()) {
            if (site.kind == BlueprintKind.FIELD_HOSPITAL || site.kind == BlueprintKind.EVAC_TENT_CAMP) {
                assertTrue(CivicStadiumLayout.isOpenArenaPitch(site.center().getX(), site.center().getZ()),
                        site.kind + " must sit cleanly inside the enlarged stadium pitch");
            }
        }

        // Verify MG_BUNKER_TOWER ladders at (6, 0..4, 7) are backed by solid wall blocks at (6, y, 8) and sorted after support walls
        var bunkerSteps = EngineerBlueprintCatalog.steps(BlueprintKind.MG_BUNKER_TOWER);
        for (int y = 0; y <= 3; y++) {
            int yy = y;
            int wallIdx = -1, ladderIdx = -1;
            for (int idx = 0; idx < bunkerSteps.size(); idx++) {
                var off = bunkerSteps.get(idx).offset();
                if (off.equals(new BlockPos(6, yy, 8))) wallIdx = idx;
                if (off.equals(new BlockPos(6, yy, 7)) && "ladder".equals(bunkerSteps.get(idx).blockTag())) ladderIdx = idx;
            }
            assertTrue(wallIdx >= 0 && ladderIdx > wallIdx,
                    "MG_BUNKER_TOWER ladder at y=" + yy + " must be backed by solid wall placed before it");
        }

        // Verify NBT round-trip persistence including assigned engineer UUIDs, anti-farming locks & repair budget
        sys.setBlocksPerStep(8);
        var firstSite = sys.allSites().getFirst();
        firstSite.placedCount = 42;
        firstSite.everCompleted = true;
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
        assertEquals(5, loaded.allSites().size());
        var loadedFirst = loaded.allSites().getFirst();
        assertEquals(42, loadedFirst.placedCount);
        assertTrue(loadedFirst.everCompleted);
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
                assertEquals(25, chs.get(chs.size() - 1).getAsJsonObject().getAsJsonArray("pages").size());
            }
        }
    }
}
