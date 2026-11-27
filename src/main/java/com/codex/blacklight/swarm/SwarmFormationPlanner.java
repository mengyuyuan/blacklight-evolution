package com.codex.blacklight.swarm;

import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.entity.BlacklightHunter;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.entity.BlacklightMutant;
import com.codex.blacklight.entity.ChoirMind;
import com.codex.blacklight.entity.HiveVariant;
import com.codex.blacklight.entity.RelayHost;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;

/**
 * Total-War-style multi-rank depth formation planner.
 * Front rank holds vanguard/meatshields, mid rank holds fast strikers, rear rank holds ranged/commanders.
 */
public final class SwarmFormationPlanner {
    public static final int RANK_FRONT = 0;
    public static final int RANK_MID = 1;
    public static final int RANK_REAR = 2;
    public static final double COLUMN_SPACING = 1.8;
    public static final double ROW_DEPTH = 2.2;
    public static final int MAX_ROWS = 4;

    public record Slot(BlockPos pos, int row, int col, int totalRows) {}

    /**
     * Dist-independent participant resolver matching server {@code SwarmController.handleFormation}:
     * expands single-selected coalesced AggregateFormation teammates and excludes anchored units.
     */
    public static List<com.codex.blacklight.network.SwarmStatePayload.Member> resolveFormationParticipants(
            List<com.codex.blacklight.network.SwarmStatePayload.Member> allMembers,
            java.util.function.Predicate<com.codex.blacklight.network.SwarmStatePayload.Member> selected) {
        if (allMembers == null || allMembers.isEmpty()) return List.of();
        var initial = new ArrayList<com.codex.blacklight.network.SwarmStatePayload.Member>();
        var linkedAggIds = new java.util.HashSet<Integer>();
        for (var m : allMembers) {
            if (selected.test(m)) {
                initial.add(m);
                if (m.aggregateId() >= 0) linkedAggIds.add(m.aggregateId());
            }
        }
        if (initial.isEmpty()) return List.of();
        var result = new java.util.LinkedHashMap<Integer, com.codex.blacklight.network.SwarmStatePayload.Member>();
        for (var m : initial) {
            if (!m.anchored()) result.put(m.entityId(), m);
        }
        if (!linkedAggIds.isEmpty()) {
            for (var m : allMembers) {
                if (m.aggregateId() >= 0 && linkedAggIds.contains(m.aggregateId()) && !m.anchored()) {
                    result.put(m.entityId(), m);
                }
            }
        }
        return List.copyOf(result.values());
    }

    public record UnitSpec(int id, int rankTier) {}

    private SwarmFormationPlanner() {}

    public static int rankTierOf(Mob mob) {
        if (mob == null) return RANK_FRONT;
        if (mob instanceof ChoirMind || mob instanceof RelayHost
                || (mob instanceof BlacklightInfectedHost host && host.isEvolved())
                || mob instanceof HiveVariant) {
            return RANK_REAR;
        }
        if (mob instanceof BlacklightHunter) return RANK_MID;
        if (mob instanceof BlacklightCommonInfected || mob instanceof BlacklightMutant) return RANK_FRONT;
        return SwarmUnits.commandCost(mob) >= SwarmRoster.EVOLVED_HOST_COST ? RANK_REAR : RANK_FRONT;
    }

    /** Compute 1-to-4 deep formation slots along a dragged front from start to end. */
    public static List<Slot> previewSlots(BlockPos start, BlockPos end, int count) {
        if (count <= 0 || start == null) return List.of();
        if (count == 1) {
            return List.of(new Slot(start.immutable(), 0, 0, 1));
        }
        if (end == null || start.equals(end)) {
            int span = Math.max(2, (int) Math.ceil(Math.min(count, 6) * COLUMN_SPACING));
            end = start.offset(span, 0, 0);
        }
        double dx = end.getX() - start.getX();
        double dy = end.getY() - start.getY();
        double dz = end.getZ() - start.getZ();
        double width = Math.max(1.0, Math.hypot(dx, dz));
        // Perpendicular rear direction (units face left-hand normal of start -> end).
        double backX = dz / width;
        double backZ = -dx / width;

        int maxCols = Math.max(1, (int) Math.floor(width / COLUMN_SPACING) + 1);
        int rows = Math.clamp((int) Math.ceil(count / (double) maxCols), 1, MAX_ROWS);
        int cols = Math.max(1, (int) Math.ceil(count / (double) rows));

        var slots = new ArrayList<Slot>(count);
        for (int i = 0; i < count; i++) {
            int row = i / cols;
            int col = i % cols;
            int rowCount = Math.min(cols, count - row * cols);
            double t = rowCount <= 1 ? 0.5 : col / (double) (rowCount - 1);
            double worldX = start.getX() + dx * t + backX * (row * ROW_DEPTH);
            double worldY = start.getY() + dy * t;
            double worldZ = start.getZ() + dz * t + backZ * (row * ROW_DEPTH);
            slots.add(new Slot(new BlockPos((int) Math.round(worldX), (int) Math.round(worldY), (int) Math.round(worldZ)),
                    row, col, rows));
        }
        return slots;
    }

    /** Compute terrain-snapped world formation slots so client ghost preview matches server landing spots 1:1. */
    public static List<Slot> previewSnappedSlots(Level level, BlockPos start, BlockPos end, int count) {
        var raw = previewSlots(start, end, count);
        if (level == null || raw.isEmpty()) return raw;
        var out = new ArrayList<Slot>(raw.size());
        for (var slot : raw) {
            out.add(new Slot(snapToGround(level, slot.pos()), slot.row(), slot.col(), slot.totalRows()));
        }
        return out;
    }

    /** Assign sorted units (front -> mid -> rear) to depth-layered formation slots. */
    public static Map<Integer, BlockPos> assignRanks(BlockPos start, BlockPos end, List<UnitSpec> specs) {
        if (specs == null || specs.isEmpty() || start == null) return Map.of();
        var sorted = new ArrayList<>(specs);
        sorted.sort(Comparator.comparingInt(UnitSpec::rankTier).thenComparingInt(UnitSpec::id));
        var slots = previewSlots(start, end, sorted.size());
        var out = new LinkedHashMap<Integer, BlockPos>(sorted.size());
        for (int i = 0; i < Math.min(sorted.size(), slots.size()); i++) {
            out.put(sorted.get(i).id(), slots.get(i).pos());
        }
        return out;
    }

    /** Server-side helper that snaps each assigned slot onto nearby standable solid ground (+/-3 Y). */
    public static Map<Integer, BlockPos> assignSnapped(Level level, BlockPos start, BlockPos end, List<Mob> units) {
        if (units == null || units.isEmpty() || start == null) return Map.of();
        var specs = new ArrayList<UnitSpec>(units.size());
        for (var mob : units) specs.add(new UnitSpec(mob.getId(), rankTierOf(mob)));
        var raw = assignRanks(start, end, specs);
        if (level == null) return raw;
        var snapped = new LinkedHashMap<Integer, BlockPos>(raw.size());
        for (var entry : raw.entrySet()) {
            snapped.put(entry.getKey(), snapToGround(level, entry.getValue()));
        }
        return snapped;
    }

    public static BlockPos snapToGround(Level level, BlockPos candidate) {
        if (level == null || candidate == null || !level.hasChunkAt(candidate)) return candidate;
        for (int dy : new int[]{0, 1, -1, 2, -2, 3, -3}) {
            var pos = candidate.above(dy);
            if (level.isOutsideBuildHeight(pos.below()) || level.isOutsideBuildHeight(pos.above())) continue;
            if (level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP)
                    && level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()
                    && level.getBlockState(pos.above()).getCollisionShape(level, pos.above()).isEmpty()
                    && level.getFluidState(pos).isEmpty()) {
                return pos.immutable();
            }
        }
        return candidate.immutable();
    }
}
