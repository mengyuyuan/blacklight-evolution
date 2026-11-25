package com.codex.blacklight.city;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/** Road-axis adaptive barricade & player defense-stake layout generator for district engineers. */
public final class DynamicBarricadePlanner {
    public enum Kind { WALL, SANDBAG, BARRIER, WIRE }
    public record Slot(BlockPos pos, Kind kind) {}

    private static final int[] DEFAULT_SPAN = {-2, 2, -3, 3, -4, 4, -5, 5};

    private DynamicBarricadePlanner() {}

    /**
     * Plan an 8-slot + 2-flank road-perpendicular street barricade leaving a 2-block central gate lane.
     * Axis.Z (north-south street) places the line along X at z-4; Axis.X (east-west avenue) places along Z at x-4.
     */
    public static List<Slot> planForRoad(BlockPos origin, Direction.Axis roadAxis) {
        var out = new ArrayList<Slot>(10);
        boolean eastWest = roadAxis == Direction.Axis.X;
        for (int i = 0; i < DEFAULT_SPAN.length; i++) {
            int off = DEFAULT_SPAN[i];
            BlockPos pos = eastWest ? origin.offset(-4, 0, off) : origin.offset(off, 0, -4);
            Kind kind = i < 4 ? Kind.SANDBAG : i < 6 ? Kind.BARRIER : Kind.WALL;
            out.add(new Slot(pos, kind));
        }
        // Two flanking embrasure shoulder blocks behind the outer wings.
        out.add(new Slot(eastWest ? origin.offset(-3, 0, -5) : origin.offset(-5, 0, -3), Kind.WIRE));
        out.add(new Slot(eastWest ? origin.offset(-3, 0, 5) : origin.offset(5, 0, -3), Kind.WIRE));
        return List.copyOf(out);
    }

    /** Plan a player-staked defense line between two anchors (clamped to 12 blocks, preserving a center crossing). */
    public static List<Slot> planStakeLine(BlockPos start, BlockPos end) {
        if (start == null || end == null) return List.of();
        int dx = end.getX() - start.getX();
        int dz = end.getZ() - start.getZ();
        int steps = Math.clamp(Math.max(Math.abs(dx), Math.abs(dz)), 2, 12);
        var out = new ArrayList<Slot>(steps);
        int mid = steps / 2;
        for (int i = 0; i <= steps; i++) {
            if (steps >= 5 && (i == mid || i == mid - 1)) continue; // keep 2-block convoy/infantry passage
            double t = i / (double) steps;
            int x = (int) Math.round(start.getX() + dx * t);
            int y = (int) Math.round(start.getY() + (end.getY() - start.getY()) * t);
            int z = (int) Math.round(start.getZ() + dz * t);
            BlockPos p = new BlockPos(x, y, z);
            if (out.stream().noneMatch(s -> s.pos.equals(p))) {
                Kind kind = (i == 0 || i == steps) ? Kind.BARRIER : (i % 2 == 0 ? Kind.SANDBAG : Kind.WALL);
                out.add(new Slot(p, kind));
            }
        }
        return List.copyOf(out);
    }
}
