package com.codex.blacklight.infection;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;

/** Offsets from the control unit. Both horizontal orientations share the same ten tank blocks. */
public final class StationPlan {
    public record Slot(int x, int y, int z, int bit, boolean pipe) {
        public BlockPos position(BlockPos origin) { return origin.offset(x, y, z); }
        public BlockPos origin(BlockPos part) { return part.offset(-x, -y, -z); }
    }
    public static final int TANKS = (1 << 10) - 1;
    public static final int EAST_WEST = 255 << 10;
    public static final int NORTH_SOUTH = 255 << 18;
    public static final int ALL = TANKS | EAST_WEST | NORTH_SOUTH;
    public static final List<Slot> SLOTS = slots();

    private StationPlan() {}

    private static void add(List<Slot> slots, int x, int y, int z, boolean pipe) {
        slots.add(new Slot(x, y, z, 1 << slots.size(), pipe));
    }

    private static List<Slot> slots() {
        var slots = new ArrayList<Slot>(26);
        add(slots, 0, 1, 0, false);
        add(slots, 0, 2, 0, false);
        for (int x : new int[]{-2, 2}) for (int z : new int[]{-2, 2}) {
            add(slots, x, 0, z, false);
            add(slots, x, 1, z, false);
        }
        for (int side : new int[]{-1, 1}) {
            add(slots, side, 0, 0, true);
            for (int z = -1; z <= 1; z++) add(slots, 2 * side, 0, z, true);
        }
        for (int side : new int[]{-1, 1}) {
            add(slots, 0, 0, side, true);
            for (int x = -1; x <= 1; x++) add(slots, x, 0, 2 * side, true);
        }
        return List.copyOf(slots);
    }

    public static int preferredPipes(int mask) {
        return Integer.bitCount(mask & NORTH_SOUTH) > Integer.bitCount(mask & EAST_WEST)
                ? NORTH_SOUTH : EAST_WEST;
    }

    public static int missing(int mask) {
        return (TANKS | preferredPipes(mask)) & ~mask;
    }

    public static boolean complete(int mask) { return missing(mask) == 0; }
}
