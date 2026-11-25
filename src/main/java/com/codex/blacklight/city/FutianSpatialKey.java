package com.codex.blacklight.city;

import java.util.Arrays;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.ChunkPos;

/**
 * Unified Futian spatial key uniting geographic districts (1..12, 0 = outside Futian)
 * with legacy 128-block and 256-block grid sub-cells for reversible, chunk-free O(1) indexing.
 */
public record FutianSpatialKey(int districtId, int cellX, int cellZ, int cellSize) {
    public static final int OUTSIDE_FUTIAN = 0;
    public static final int DISTRICT_SLOTS = 13; // 0 = outside Futian, 1..12 = FutianDistricts

    public FutianSpatialKey {
        if (districtId < 0 || districtId >= DISTRICT_SLOTS) {
            throw new IllegalArgumentException("Invalid Futian district id: " + districtId);
        }
        if (cellSize <= 0) {
            throw new IllegalArgumentException("Invalid cell size: " + cellSize);
        }
    }

    public long legacyPacked() {
        return ChunkPos.asLong(cellX, cellZ);
    }

    public FutianDistricts.District district() {
        return districtId == OUTSIDE_FUTIAN ? null : FutianDistricts.byId(districtId);
    }

    public static FutianSpatialKey fromBlock(BlockPos pos, int cellSize) {
        if (pos == null) return new FutianSpatialKey(OUTSIDE_FUTIAN, 0, 0, cellSize);
        var d = FutianDistricts.at(pos);
        int id = d == null ? OUTSIDE_FUTIAN : d.id();
        return new FutianSpatialKey(id, Math.floorDiv(pos.getX(), cellSize), Math.floorDiv(pos.getZ(), cellSize), cellSize);
    }

    public static FutianSpatialKey fromLegacyPacked(long packed, int cellSize) {
        int cx = ChunkPos.getX(packed);
        int cz = ChunkPos.getZ(packed);
        return fromCell(cx, cz, cellSize);
    }

    public static FutianSpatialKey fromCell(int cellX, int cellZ, int cellSize) {
        int id = dominantDistrict(cellX, cellZ, cellSize);
        return new FutianSpatialKey(id, cellX, cellZ, cellSize);
    }

    /**
     * Counts 4x4-block samples inside [cellX*cellSize, (cellX+1)*cellSize) x [cellZ*cellSize, (cellZ+1)*cellSize)
     * belonging to each district id (0 = outside Futian, 1..12 = FutianDistricts).
     */
    public static int[] districtAreaWeights(int cellX, int cellZ, int cellSize) {
        int[] weights = new int[DISTRICT_SLOTS];
        int minX = cellX * cellSize;
        int maxX = minX + cellSize;
        int minZ = cellZ * cellSize;
        int maxZ = minZ + cellSize;
        int step = Math.max(4, cellSize / 32);
        if (maxX <= 0 || minX >= FutianMap.WIDTH || maxZ <= 0 || minZ >= FutianDistricts.SOUTH_LIMIT) {
            weights[OUTSIDE_FUTIAN] = 1;
            return weights;
        }
        for (int wz = minZ + step / 2; wz < maxZ; wz += step) {
            for (int wx = minX + step / 2; wx < maxX; wx += step) {
                var d = FutianDistricts.at(wx, wz);
                weights[d == null ? OUTSIDE_FUTIAN : d.id()]++;
            }
        }
        return weights;
    }

    public static int dominantDistrict(int cellX, int cellZ, int cellSize) {
        int[] weights = districtAreaWeights(cellX, cellZ, cellSize);
        int bestId = OUTSIDE_FUTIAN;
        int bestWeight = 0;
        for (int id = 1; id < DISTRICT_SLOTS; id++) {
            if (weights[id] > bestWeight) {
                bestWeight = weights[id];
                bestId = id;
            }
        }
        return bestId;
    }

    /**
     * Exact Hamilton / largest-remainder allocation of a conserved scalar (e.g. household residents)
     * across district slots 0..12 so sum(result) == total with zero rounding drift.
     */
    public static long[] allocateByDistrict(long total, int cellX, int cellZ, int cellSize) {
        long[] out = new long[DISTRICT_SLOTS];
        if (total <= 0) return out;
        int[] weights = districtAreaWeights(cellX, cellZ, cellSize);
        int futianWeight = 0;
        for (int id = 1; id < DISTRICT_SLOTS; id++) futianWeight += weights[id];
        if (futianWeight <= 0) {
            out[OUTSIDE_FUTIAN] = total;
            return out;
        }
        long assigned = 0;
        long[] remainders = new long[DISTRICT_SLOTS];
        for (int id = 1; id < DISTRICT_SLOTS; id++) {
            if (weights[id] == 0) continue;
            long num = total * weights[id];
            long floor = num / futianWeight;
            out[id] = floor;
            assigned += floor;
            remainders[id] = num % futianWeight;
        }
        long left = total - assigned;
        while (left > 0) {
            int best = -1;
            long bestRem = -1;
            for (int id = 1; id < DISTRICT_SLOTS; id++) {
                if (weights[id] == 0) continue;
                if (remainders[id] > bestRem) {
                    bestRem = remainders[id];
                    best = id;
                }
            }
            if (best < 0) break;
            out[best]++;
            remainders[best] = -1;
            left--;
        }
        return out;
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        tag.putByte("d", (byte) districtId);
        tag.putInt("x", cellX);
        tag.putInt("z", cellZ);
        tag.putShort("s", (short) cellSize);
        return tag;
    }

    public static FutianSpatialKey load(CompoundTag tag) {
        int d = Math.clamp(tag.getByte("d"), 0, DISTRICT_SLOTS - 1);
        int s = tag.getShort("s");
        return new FutianSpatialKey(d, tag.getInt("x"), tag.getInt("z"), s > 0 ? s : 256);
    }

    public static int totalWeight(int[] weights) {
        return Arrays.stream(weights).sum();
    }
}
