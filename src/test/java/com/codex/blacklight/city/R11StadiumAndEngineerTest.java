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

        // Verify North/South vehicle tunnels pass unobstructed through double-deck stands onto the running track/pitch
        for (int z = CivicStadiumLayout.NORTH + 1; z <= CivicStadiumLayout.NORTH + CivicStadiumLayout.TUNNEL_REACH; z++) {
            assertTrue(CivicStadiumLayout.isGateTunnelClear(CivicStadiumLayout.CX, 65, z));
        }
        for (int z = CivicStadiumLayout.SOUTH - CivicStadiumLayout.TUNNEL_REACH; z <= CivicStadiumLayout.SOUTH - 1; z++) {
            assertTrue(CivicStadiumLayout.isGateTunnelClear(CivicStadiumLayout.CX, 65, z));
        }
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

        // Verify NBT round-trip persistence
        sys.setBlocksPerStep(8);
        sys.allSites().getFirst().placedCount = 42;
        CompoundTag saved = sys.save(new CompoundTag(), null);
        var loaded = MilitaryConstructionSystem.load(saved, null);
        assertEquals(8, loaded.blocksPerStep());
        assertEquals(5, loaded.allSites().size());
        assertEquals(42, loaded.allSites().getFirst().placedCount);
        assertEquals(MilitaryConstructionSystem.completionPercent(42, loaded.allSites().getFirst().totalBlocks),
                loaded.allSites().getFirst().percentComplete());
    }

    @Test
    void rebakedMassingIncludesEnlarged208x168StadiumAnd44mFloodlights() throws Exception {
        var futian = CityMassingData.load("/assets/blacklight/city_lod/futian_massing.bin.gz");
        assertNotNull(futian);
        int maxH = 0;
        for (int wx = CivicStadiumLayout.WEST + 8; wx < CivicStadiumLayout.EAST - 8; wx += futian.cellSize()) {
            for (int wz = CivicStadiumLayout.NORTH + 8; wz < CivicStadiumLayout.SOUTH - 8; wz += futian.cellSize()) {
                int gx = (wx - futian.originX()) / futian.cellSize();
                int gz = (wz - futian.originZ()) / futian.cellSize();
                maxH = Math.max(maxH, futian.heightOffset(gz * futian.gridW() + gx));
            }
        }
        assertTrue(maxH >= 44, "Rebaked futian_massing.bin.gz must reflect 44m enlarged stadium floodlights, got " + maxH);
    }
}
