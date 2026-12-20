package com.codex.blacklight.infection;

import java.util.ArrayList;
import java.util.Random;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TerrainWardsTest {
    @Test void cornersAreInclusiveAndReversibleAcrossNegativeChunkBoundaries() {
        var area = WardArea.select(-16, -1, 48, 63, -80, -65);
        assertEquals(129, area.width());
        assertEquals(129, area.depth());
        assertEquals(area, WardArea.select(-16, -1, -80, -65, 48, 63));
        assertTrue(area.contains(-80, 63));
        assertFalse(area.contains(-81, -1));
        assertTrue(area.intersects(48, 63, 65, 70));
        assertFalse(area.intersects(49, -80, 55, 0));
        assertEquals(1, WardArea.select(0, 0, 0, -4, 0, 2).width());
    }

    @Test void invalidRangesCannotMoveOrEraseAnExistingField() {
        var wards = new TerrainWards();
        var p = new BlockPos(10, 70, -2);
        var field = wards.install(p, UUID.randomUUID());
        assertNull(wards.calibrate(field, p.north(), p.east(65)));
        assertNull(wards.calibrate(field, p.east(), p.east(3)));
        assertSame(field, wards.at(p));
        assertTrue(wards.covers(42, -34));
        assertFalse(wards.covers(43, -34));
        assertFalse(WardArea.reachable(Integer.MAX_VALUE, 0, Integer.MIN_VALUE, 0));
        assertThrows(IllegalArgumentException.class, () -> new WardArea(Integer.MIN_VALUE, 0, Integer.MAX_VALUE, 0));
    }

    @Test void capturedPlacementIsIdempotentAndReplacementsInvalidateOldSelections() {
        var wards = new TerrainWards();
        var pos = new BlockPos.MutableBlockPos(-17, 70, -1);
        var source = pos.immutable();
        var owner = UUID.randomUUID();
        wards.install(pos, null);
        var placed = wards.install(pos, owner);
        assertSame(placed, wards.install(pos, null));
        assertSame(placed, wards.install(pos, UUID.randomUUID()));
        pos.set(1000, 71, 1000);
        assertEquals(owner, wards.at(source).owner());
        assertNull(wards.at(pos));
        wards.remove(source);
        wards.install(source, owner);
        assertNull(wards.calibrate(placed, source, source));
        assertEquals(65, wards.at(source).area().depth());
        wards.remove(source);
        wards.remove(source);
        assertFalse(wards.covers(-17, -1));
    }

    @Test void eitherPipelineWorksButHalfOfEachDoesNot() {
        assertEquals(26, StationPlan.SLOTS.stream().map(s -> s.position(BlockPos.ZERO)).distinct().count());
        assertEquals(18, Integer.bitCount(StationPlan.missing(0)));
        for (int pipes : new int[]{ StationPlan.EAST_WEST, StationPlan.NORTH_SOUTH }) {
            int correct = StationPlan.TANKS | pipes;
            assertTrue(StationPlan.complete(correct));
            for (var slot : StationPlan.SLOTS) {
                var p = slot.position(BlockPos.ZERO);
                assertEquals(BlockPos.ZERO, slot.origin(p));
                assertEquals((correct & slot.bit()) == 0, StationPlan.complete(correct & ~slot.bit()));
            }
        }
        assertFalse(StationPlan.complete(StationPlan.TANKS | (15 << 10) | (15 << 18)));
        assertTrue(StationPlan.complete(StationPlan.ALL));
    }

    @Test void repairsRestoreTheOriginalAsymmetricSelectionEvenAfterRestart() {
        var wards = new TerrainWards();
        var p = new BlockPos(-4, 88, 22);
        var base = wards.install(p, UUID.randomUUID());
        assertNull(wards.calibrate(base, p.west(33), p.east()));
        var station = wards.setParts(base, StationPlan.TANKS | StationPlan.NORTH_SOUTH);
        assertEquals(129, station.area().width());
        assertFalse(wards.covers(p.getX() + 65, p.getZ()));
        var selected = wards.calibrate(station, p.offset(-63, 0, -13), p.offset(18, 1, 60));
        var reduced = wards.setParts(selected, selected.parts() & ~1);
        assertFalse(reduced.assembled());
        assertEquals(new WardArea(-36, 9, 14, 54), reduced.area());
        assertFalse(wards.covers(-67, 82));
        assertTrue(wards.covers(-36, 54));
        var loaded = TerrainWards.load(wards.save(new CompoundTag(), null), null);
        assertEquals(reduced, loaded.at(p));
        var restored = loaded.setParts(loaded.at(p), selected.parts());
        assertEquals(selected, restored);
        assertTrue(loaded.covers(-67, 82));
        assertFalse(loaded.covers(-68, 82));
    }

    @Test void malformedBoundsCannotCreateHugeOrRemoteProtection() {
        var records = new ListTag();
        var tag = new CompoundTag();
        tag.put("Fields", records);
        for (int[] bounds : new int[][] { {}, {0, 0, 0}, {2, 2, 3, 3}, {-3, -4, Integer.MAX_VALUE, 9} }) {
            var row = new CompoundTag();
            row.putLong("Source", BlockPos.ZERO.asLong());
            row.putIntArray("Bounds", bounds);
            records.add(row);
        }
        var restored = TerrainWards.load(tag, null);
        assertNull(restored.at(BlockPos.ZERO));
        assertFalse(restored.covers(0, 0));
    }

    @Test void indexedFieldsMatchIndependentColumnChecksAfterReloadResizeAndOverlapRemoval() {
        var wards = new TerrainWards();
        var points = new ArrayList<BlockPos>();
        var areas = new ArrayList<WardArea>();
        var r = new Random(1971);
        for (int i = 0; i < 100; i++) {
            var pos = new BlockPos(r.nextInt(401) - 200, i, r.nextInt(401) - 200);
            var f = wards.setParts(wards.install(pos, null), StationPlan.TANKS | StationPlan.EAST_WEST);
            points.add(pos);
            int left = r.nextInt(65), right = r.nextInt(65), north = r.nextInt(65), south = r.nextInt(65);
            var a = pos.offset(-left, 4, -north);
            var b = pos.offset(right, 9, south);
            areas.add(new WardArea(a.getX(), a.getZ(), b.getX(), b.getZ()));
            assertNotNull(wards.calibrate(f, a, b));
        }
        wards = TerrainWards.load(wards.save(new CompoundTag(), null), null);
        assertFalse(wards.isDirty());
        for (int i = 0; i < 61; i++) wards.remove(points.get(i));
        assertTrue(wards.isDirty());
        for (int i = 0; i < 30000; i++) {
            int x = r.nextInt(551) - 275, z = r.nextInt(551) - 275;
            boolean expected = false;
            for (int n = 61; n < areas.size(); n++) if (areas.get(n).contains(x, z)) { expected = true; break; }
            assertEquals(expected, wards.covers(x, z));
            assertEquals(expected, wards.overlaps(x, z, x, z));
        }
    }
}
