package com.codex.blacklight.infection;

import java.util.Arrays;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.pathfinder.BlockPathTypes;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.level.BlockGetter;

/**
 * The normal path finder caches the cost of the whole mob at a node. Adjacent nodes
 * of wide mobs also inspect many of the same individual blocks. Reuse just that
 * classification inside one search, before applying door, fence and malus rules.
 * No map is shared between mobs, searches, dimensions or ticks.
 */
public final class FootprintEvaluator extends WalkNodeEvaluator {
    private Cells cells;
    private boolean indexing, probing;
    private final net.minecraft.core.BlockPos.MutableBlockPos cell = new net.minecraft.core.BlockPos.MutableBlockPos();

    @Override public void prepare(PathNavigationRegion region, Mob mob) {
        indexing = false;
        super.prepare(region, mob);
        if (entityWidth <= 1 && entityDepth <= 1) return;
        if (cells == null) cells = new Cells();
        else cells.clear();
        indexing = true;
    }

    @Override public void done() {
        indexing = false;
        super.done();
    }

    @Override public BlockPathTypes getBlockPathType(BlockGetter region, int x, int y, int z) {
        // The vanilla method builds a new mutable cursor on every miss. Use
        // the same classifier and all its mod hooks with a per-navigator cursor.
        // A nested query must never change the coordinates of the outer one.
        if (region != level || probing) return super.getBlockPathType(region,x,y,z);
        int slot = Cells.slot(x,y,z);
        if (indexing) {
            var hit = cells.get(slot,x,y,z);
            if (hit != null) return hit;
        }
        probing = true;
        try {
            var type = WalkNodeEvaluator.getBlockPathTypeStatic(region, cell.set(x,y,z));
            if (indexing) cells.set(slot,x,y,z,type);
            return type;
        } finally {
            probing = false;
        }
    }

    static final class Cells {
        private static final int SIZE = 256;
        private final int[] xs = new int[SIZE], ys = new int[SIZE], zs = new int[SIZE];
        private final BlockPathTypes[] types = new BlockPathTypes[SIZE];

        static int slot(int x, int y, int z) {
            return (x + y * 91 + z * 13) & (SIZE - 1);
        }

        BlockPathTypes get(int slot, int x, int y, int z) {
            return xs[slot] == x && ys[slot] == y && zs[slot] == z ? types[slot] : null;
        }

        void set(int slot, int x, int y, int z, BlockPathTypes value) {
            xs[slot] = x;
            ys[slot] = y;
            zs[slot] = z;
            types[slot] = value;
        }

        void clear() {
            Arrays.fill(types,null);
        }
    }
}
