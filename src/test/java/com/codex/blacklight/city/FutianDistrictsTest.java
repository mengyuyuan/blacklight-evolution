package com.codex.blacklight.city;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class FutianDistrictsTest {
    @Test
    void allTwelveDistrictsCoverFutianAndWaterfrontWithoutGaps() {
        var districts = FutianDistricts.all();
        assertEquals(12, districts.size());
        var seen = new HashSet<Integer>();
        for (int z = 0; z < FutianDistricts.SOUTH_LIMIT; z += 16) {
            for (int x = 0; x < FutianMap.WIDTH; x += 16) {
                var d = FutianDistricts.at(x, z);
                assertNotNull(d, "Expected geographic district at (" + x + ", " + z + ")");
                seen.add(d.id());
            }
        }
        assertEquals(12, seen.size(), "Every named Futian district should occupy real map territory");
        assertNull(FutianDistricts.at(-1, 500));
        assertNull(FutianDistricts.at(FutianMap.WIDTH, 500));
        assertNull(FutianDistricts.at(500, -1));
        assertNull(FutianDistricts.at(500, FutianDistricts.SOUTH_LIMIT));
        assertEquals("futian_harbor", FutianDistricts.at(450, 1520).key());
        assertEquals("south_airfield", FutianDistricts.at(980, 1520).key());
    }

    @Test
    void districtAdjacencyIsSymmetricNonReflexiveAndIncludesFunctionalRoles() {
        var districts = FutianDistricts.all();
        int totalEdges = 0;
        for (var a : districts) {
            assertFalse(FutianDistricts.adjacent(a, a), "District must not be adjacent to itself");
            int degree = 0;
            for (var b : districts) {
                boolean ab = FutianDistricts.adjacent(a, b);
                boolean ba = FutianDistricts.adjacent(b, a);
                assertEquals(ab, ba, "Adjacency must be symmetric between " + a.key() + " and " + b.key());
                if (ab) degree++;
            }
            assertTrue(degree > 0, "District " + a.key() + " must border at least one neighbor");
            totalEdges += degree;
        }
        assertTrue(totalEdges >= 24, "12-district map should have rich road-connected adjacency graph");
        assertTrue(FutianDistricts.adjacent(FutianDistricts.byId(11), FutianDistricts.byId(12)));
        assertTrue(districts.stream().anyMatch(FutianDistricts.District::supplyHub));
        assertTrue(districts.stream().anyMatch(FutianDistricts.District::denseHousing));
    }

    @Test
    void boundarySegmentsAndCentroidsStayInsideFutianBounds() {
        var segs = FutianDistricts.boundarySegments();
        assertFalse(segs.isEmpty(), "Merged geographic boundary segments must exist");
        for (int[] s : segs) {
            assertEquals(4, s.length);
            assertTrue(s[0] >= 0 && s[0] <= FutianMap.WIDTH && s[2] >= 0 && s[2] <= FutianMap.WIDTH);
            assertTrue(s[1] >= 0 && s[1] <= FutianDistricts.SOUTH_LIMIT && s[3] >= 0 && s[3] <= FutianDistricts.SOUTH_LIMIT);
        }
        for (var d : FutianDistricts.all()) {
            int lx = FutianDistricts.labelX(d.id());
            int lz = FutianDistricts.labelZ(d.id());
            assertTrue(lx >= 0 && lx < FutianMap.WIDTH, "Label X in bounds for " + d.key());
            assertTrue(lz >= 0 && lz < FutianDistricts.SOUTH_LIMIT, "Label Z in bounds for " + d.key());
        }
    }

    @Test
    void reliefRoadsDetectsBothAxesAndAdvancesRoadGuidedWaypoints() {
        boolean sawX = false, sawZ = false;
        for (int z = 64; z < FutianMap.DEPTH - 64; z += 48) {
            for (int x = 64; x < FutianMap.WIDTH - 64; x += 48) {
                var axis = ReliefRoads.roadAxis(new BlockPos(x, 64, z));
                if (axis == Direction.Axis.X) sawX = true;
                if (axis == Direction.Axis.Z) sawZ = true;
            }
        }
        assertTrue(sawX && sawZ, "Futian road grid must yield both east-west (X) and north-south (Z) road axes");

        BlockPos from = new BlockPos(256, 64, 858);
        BlockPos to = new BlockPos(1024, 64, 860);
        BlockPos step = ReliefRoads.nextStep(from, to, 16);
        assertNotNull(step, "Road-guided step between connected urban hubs should resolve");
        assertEquals(64, step.getY());
        assertTrue(step.distSqr(to) < from.distSqr(to), "Next road step should reduce distance toward destination");
        assertNull(ReliefRoads.nextStep(new BlockPos(1012, 235, 540), new BlockPos(1040, 235, 540), 12), "Elevated sky decks must bypass ground road snapping");
        assertNull(ReliefRoads.nextStep(new BlockPos(664, 64, 806), new BlockPos(670, 64, 820), 12), "Short doorstep walks under 36 blocks must use direct local pathing");
    }

    @Test
    void civicStreetCordonCrossingWorksOnBothZAndXRoadAxes() {
        BlockPos gate = new BlockPos(100, 64, 200);
        // Z-axis street (north-south travel crossing Z = gate.z + 2.5)
        assertTrue(CivicStreet.crosses(gate, Direction.Axis.Z, new Vec3(100.5, 64, 198), new Vec3(100.5, 64, 206)));
        assertFalse(CivicStreet.crosses(gate, Direction.Axis.Z, new Vec3(100.5, 64, 198), new Vec3(100.5, 64, 201)));
        assertFalse(CivicStreet.crosses(gate, Direction.Axis.Z, new Vec3(115.0, 64, 198), new Vec3(115.0, 64, 206)));

        // X-axis avenue (east-west travel crossing X = gate.x + 2.5)
        assertTrue(CivicStreet.crosses(gate, Direction.Axis.X, new Vec3(98, 64, 200.5), new Vec3(106, 64, 200.5)));
        assertFalse(CivicStreet.crosses(gate, Direction.Axis.X, new Vec3(98, 64, 200.5), new Vec3(101, 64, 200.5)));
        assertFalse(CivicStreet.crosses(gate, Direction.Axis.X, new Vec3(98, 64, 215.0), new Vec3(106, 64, 215.0)));
    }
}
