package com.codex.blacklight.infection;

import net.minecraft.world.level.pathfinder.BlockPathTypes;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FootprintEvaluatorTest {
    @Test void collisionsAndNewSearchesNeverBorrowTerrain() {
        var cells = new FootprintEvaluator.Cells();
        int i = FootprintEvaluator.Cells.slot(-9,-20,37);
        cells.set(i,-9,-20,37,BlockPathTypes.WALKABLE);
        assertEquals(BlockPathTypes.WALKABLE,cells.get(i,-9,-20,37));
        assertEquals(i,FootprintEvaluator.Cells.slot(-9,4076,37));
        assertNull(cells.get(i,-9,4076,37));
        assertNull(cells.get(i,-9,-20,293));
        assertNull(cells.get(i,247,-20,37));
        cells.set(i,247,-20,37,BlockPathTypes.BLOCKED);
        assertNull(cells.get(i,-9,-20,37));
        assertEquals(BlockPathTypes.BLOCKED,cells.get(i,247,-20,37));
        cells.clear();
        assertNull(cells.get(i,247,-20,37));
    }

    @Test void neighboursOfAWideHostShareWorkWithoutSharingCostsBetweenActors() {
        var cells = new FootprintEvaluator.Cells();
        var second = new FootprintEvaluator.Cells();
        int visits = 0, lookups = 0;
        for (int x = -12; x <= 12; x++) for (int i=x;i<x+3;i++)
            for (int y=77;y<81;y++) for (int z=5;z<=7;z++) {
                visits++;
                int at=FootprintEvaluator.Cells.slot(i,y,z);
                assertNull(second.get(at,i,y,z));
                if (cells.get(at,i,y,z) == null) {
                    lookups++;
                    cells.set(at,i,y,z,BlockPathTypes.WALKABLE);
                }
            }
        assertTrue(lookups < visits / 2, "one sweep should reuse its overlapping block checks");
    }
}
