package com.codex.blacklight.city;

import com.codex.blacklight.registry.MilitaryFacilityBlocks;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Pure deterministic geometry and tactical scoring helpers for close-range (<56m) embodied combat
 * and directional civilian evacuation — zero Minecraft entity bootstrap dependency for offline tests.
 */
public final class EmbodiedTactics {
    public record Point2D(double x, double z) {}

    public static final double PINCER_SNAP_DIST = 7.5;
    public static final double CRESCENT_SNAP_DIST = 6.5;
    public static final double EVAC_STEP_DIST = 16.0;

    private EmbodiedTactics() {}

    /**
     * Bilateral +/-38-degree flanking wing arc for Stalkers & Hunters approaching a firing line.
     * Curves laterally around the target outside PINCER_SNAP_DIST, then snaps direct into melee/pounce.
     */
    public static Point2D computePincerWaypoint(double ux, double uz, double tx, double tz,
                                                int wingSign, double lateralOffset) {
        double dx = tx - ux;
        double dz = tz - uz;
        double distSq = dx * dx + dz * dz;
        if (distSq <= PINCER_SNAP_DIST * PINCER_SNAP_DIST || distSq < 1.0e-6) {
            return new Point2D(tx, tz);
        }
        double dist = Math.sqrt(distSq);
        double dirX = dx / dist;
        double dirZ = dz / dist;
        double sign = wingSign >= 0 ? 1.0 : -1.0;
        double perpX = -dirZ * sign;
        double perpZ = dirX * sign;
        double lat = Math.min(Math.max(2.0, lateralOffset), dist * 0.65);
        double anchorDist = dist * 0.42;
        return new Point2D(tx - dirX * anchorDist + perpX * lat,
                tz - dirZ * anchorDist + perpZ * lat);
    }

    /**
     * 5-lane arched crescent approach for coordinated infected commons (-2..+2), preventing single-file
     * conga lines and feeding BodyPileClimbSystem across the full barricade width.
     */
    public static Point2D computeCrescentWaypoint(double ux, double uz, double tx, double tz, int laneIndex) {
        int lane = Math.clamp(laneIndex, -2, 2);
        double dx = tx - ux;
        double dz = tz - uz;
        double distSq = dx * dx + dz * dz;
        if (lane == 0 || distSq <= CRESCENT_SNAP_DIST * CRESCENT_SNAP_DIST || distSq < 1.0e-6) {
            return new Point2D(tx, tz);
        }
        double dist = Math.sqrt(distSq);
        double dirX = dx / dist;
        double dirZ = dz / dist;
        double perpX = -dirZ;
        double perpZ = dirX;
        double lateral = lane * Math.min(2.4, dist * 0.22);
        double setback = Math.abs(lane) * 0.9;
        return new Point2D(tx - dirX * setback + perpX * lateral,
                tz - dirZ * setback + perpZ * lateral);
    }

    /** Deterministic bilateral flank wing sign (+1 or -1) shared by commanders and Stalker/Hunter goals. */
    public static int wingSignFor(java.util.UUID id) {
        return id != null && (id.getLeastSignificantBits() & 1L) == 0L ? 1 : -1;
    }

    /**
     * Directional avenue evacuation selector fixing <36m radial civilian scatter:
     * 1) Prefer nearest primary shelter/post strictly in the safe hemisphere (dot >= 0.0, dist >= 3.0m),
     * 2) Otherwise project escape onto the local street axis (X or Z) away from threat and blend
     *    gently with nearby fleeing civilians to form coherent panicked evacuation streams.
     */
    public static Point2D selectCivilianEvacuationVector(double rx, double rz, double threatX, double threatZ,
                                                         List<Point2D> safeRefuges, List<Point2D> fleeingHeadings,
                                                         boolean eastWestRoad) {
        return selectCivilianEvacuationVector(rx, rz, threatX, threatZ, safeRefuges, List.of(), fleeingHeadings, eastWestRoad);
    }

    public static Point2D selectCivilianEvacuationVector(double rx, double rz, double threatX, double threatZ,
                                                         List<Point2D> primaryRefuges, List<Point2D> secondaryRefuges,
                                                         List<Point2D> fleeingHeadings, boolean eastWestRoad) {
        double awayX = rx - threatX;
        double awayZ = rz - threatZ;
        double awayLen = Math.hypot(awayX, awayZ);
        double ax = awayLen > 1.0e-4 ? awayX / awayLen : (eastWestRoad ? 1.0 : 0.0);
        double az = awayLen > 1.0e-4 ? awayZ / awayLen : (eastWestRoad ? 0.0 : 1.0);

        Point2D picked = pickSafeRefuge(rx, rz, ax, az, primaryRefuges, true);
        if (picked != null) return picked;
        picked = pickSafeRefuge(rx, rz, ax, az, secondaryRefuges, false);
        if (picked != null) return picked;

        // Road-aligned escape corridor away from threat
        double roadX, roadZ;
        if (eastWestRoad) {
            roadX = ax >= 0.0 ? 1.0 : -1.0;
            roadZ = Math.clamp(az * 0.25, -0.25, 0.25);
        } else {
            roadX = Math.clamp(ax * 0.25, -0.25, 0.25);
            roadZ = az >= 0.0 ? 1.0 : -1.0;
        }
        double rLen = Math.hypot(roadX, roadZ);
        roadX /= rLen;
        roadZ /= rLen;

        // Blend gently with nearby already-fleeing civilians heading in the safe hemisphere
        if (fleeingHeadings != null && !fleeingHeadings.isEmpty()) {
            double fx = 0.0, fz = 0.0;
            for (var h : fleeingHeadings) {
                if (h == null) continue;
                double hl = Math.hypot(h.x(), h.z());
                if (hl < 1.0e-4) continue;
                double hx = h.x() / hl, hz = h.z() / hl;
                if (hx * ax + hz * az > 0.1) {
                    fx += hx;
                    fz += hz;
                }
            }
            double fLen = Math.hypot(fx, fz);
            if (fLen > 1.0e-4) {
                roadX = roadX * 0.65 + (fx / fLen) * 0.35;
                roadZ = roadZ * 0.65 + (fz / fLen) * 0.35;
                double mLen = Math.hypot(roadX, roadZ);
                if (mLen > 1.0e-4) {
                    roadX /= mLen;
                    roadZ /= mLen;
                }
            }
        }
        return new Point2D(rx + roadX * EVAC_STEP_DIST, rz + roadZ * EVAC_STEP_DIST);
    }

    private static Point2D pickSafeRefuge(double rx, double rz, double ax, double az,
                                          List<Point2D> refuges, boolean stayIfInside) {
        if (refuges == null || refuges.isEmpty()) return null;
        Point2D bestRefuge = null;
        double bestDistSq = 64.0 * 64.0;
        for (var ref : refuges) {
            if (ref == null) continue;
            double vx = ref.x() - rx;
            double vz = ref.z() - rz;
            double dSq = vx * vx + vz * vz;
            if (dSq < 9.0) {
                // Once inside a primary shelter/post (<3.0m), stay sheltered instead of being ejected back onto the street!
                if (stayIfInside) return ref;
                continue;
            }
            if (dSq >= bestDistSq) continue;
            double d = Math.sqrt(dSq);
            double dot = (vx / d) * ax + (vz / d) * az;
            if (dot >= 0.0) {
                bestDistSq = dSq;
                bestRefuge = ref;
            }
        }
        return bestRefuge;
    }

    /** Deterministic priority score for tanks/APCs selecting high-value infected threats over stray commons. */
    public static double armorTargetScore(boolean reconMarked, boolean juggernaut, boolean brute,
                                          boolean spitterOrSpine, boolean commandNode,
                                          int clusterSize, double distSq) {
        double score = 0.0;
        if (juggernaut) score += 120.0;
        if (brute) score += 85.0;
        if (commandNode) score += 70.0;
        if (spitterOrSpine) score += 50.0;
        if (reconMarked) score += 45.0;
        if (clusterSize >= 4) score += Math.min(55.0, 35.0 + (clusterSize - 4) * 5.0);
        score -= Math.min(35.0, Math.sqrt(Math.max(0.0, distSq)) * 0.9);
        return score;
    }

    /** True ONLY for lightweight street barricades (never solid stone/building walls). */
    public static boolean isFragileBarricade(BlockState state) {
        if (state == null) return false;
        return state.is(MilitaryFacilityBlocks.SANDBAG_COVER.get())
                || state.is(MilitaryFacilityBlocks.FIELD_BARRIER.get())
                || state.is(Blocks.COBBLESTONE_WALL)
                || state.is(Blocks.IRON_BARS);
    }

    /** Stride-1 zero-allocation scan checking whether fragile street barricades exist near an anchor (zero parity blindness). */
    public static boolean hasNearbyBarricade(ServerLevel level, BlockPos center, int radius) {
        if (level == null || center == null) return false;
        int r = Math.clamp(radius, 1, 8);
        var cursor = new BlockPos.MutableBlockPos();
        int cx = center.getX(), cy = center.getY(), cz = center.getZ();
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                int wx = cx + dx, wz = cz + dz;
                if (!level.hasChunk(wx >> 4, wz >> 4)) continue;
                for (int dy = -1; dy <= 1; dy++) {
                    cursor.set(wx, cy + dy, wz);
                    if (isFragileBarricade(level.getBlockState(cursor))) return true;
                }
            }
        }
        return false;
    }
}
