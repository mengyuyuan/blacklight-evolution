package com.codex.blacklight.city;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * Baked road-constrained geographic & functional zoning for the Futian urban map.
 * Uses the 4x4-block road lattice (360x308) for O(1) runtime lookup without chunk loading,
 * keeping buildings grouped with their fronting avenue instead of splitting them along square grids.
 */
public final class FutianDistricts {
    public enum Role {
        CIVIC, COMMERCIAL, MARKET_HUB, RESIDENTIAL, HIGH_DENSITY,
        TRANSIT_HUB, LOGISTICS, BORDER_CORDON, NAVAL_PORT, MILITARY_BASE;
        public String labelKey() { return "district.blacklight.role." + name().toLowerCase(Locale.ROOT); }
    }

    public record District(int id, String key, Role role, int hubX, int hubZ, int tint) {
        public String nameKey() { return "district.blacklight." + key; }
        public String shortNameKey() { return "district.blacklight." + key + ".short"; }
        public boolean supplyHub() { return role == Role.MARKET_HUB || role == Role.LOGISTICS; }
        public boolean denseHousing() { return role == Role.HIGH_DENSITY || role == Role.RESIDENTIAL; }
    }

    public static final int W = FutianMap.WIDTH / 4;
    public static final int H = FutianMap.DEPTH / 4;
    public static final int SOUTH_LIMIT = 1810;

    private static final List<District> DISTRICTS = List.of(
            new District(1, "civic_core", Role.CIVIC, 670, 560, 0xff7cc8c4),
            new District(2, "central_cbd", Role.COMMERCIAL, 670, 820, 0xff8bbbe0),
            new District(3, "huaqiang_market", Role.MARKET_HUB, 1024, 860, 0xffe8c170),
            new District(4, "lianhua_north", Role.RESIDENTIAL, 303, 149, 0xff86c69c),
            new District(5, "meilin_housing", Role.RESIDENTIAL, 640, 220, 0xff94c990),
            new District(6, "yuanling_transit", Role.TRANSIT_HUB, 1160, 260, 0xffd9a46c),
            new District(7, "xiangmihu_gate", Role.TRANSIT_HUB, 256, 520, 0xffcfa372),
            new District(8, "shatou_village", Role.HIGH_DENSITY, 256, 858, 0xffe2937c),
            new District(9, "futian_port", Role.BORDER_CORDON, 820, 1100, 0xffd6828a),
            new District(10, "huanggang_logistics", Role.LOGISTICS, 1280, 960, 0xffe5b869),
            new District(11, "futian_harbor", Role.NAVAL_PORT, 450, 1520, 0xff74acc8),
            new District(12, "south_airfield", Role.MILITARY_BASE, 980, 1520, 0xff95b88c)
    );

    private static final class Baked {
        static final byte[] GRID = new byte[W * H];
        static final boolean[][] ADJACENT = new boolean[DISTRICTS.size() + 1][DISTRICTS.size() + 1];
        static final int[] LABEL_X = new int[DISTRICTS.size() + 1];
        static final int[] LABEL_Z = new int[DISTRICTS.size() + 1];
        static final List<int[]> BOUNDARIES;

        static {
            byte[] roads = loadRoads();
            var queue = new ArrayDeque<Integer>();
            // Phase 1: Seed the 10 urban districts onto their nearest connected road tiles and flood along roads.
            for (int i = 0; i < 10; i++) {
                District d = DISTRICTS.get(i);
                int seed = nearestRoad(roads, d.hubX, d.hubZ);
                if (seed >= 0 && GRID[seed] == 0) {
                    GRID[seed] = (byte) d.id;
                    queue.addLast(seed);
                }
            }
            while (!queue.isEmpty()) {
                int k = queue.removeFirst();
                byte owner = GRID[k];
                int kx = k % W;
                for (int n : new int[]{k - 1, k + 1, k - W, k + W}) {
                    if (n < 0 || n >= GRID.length || Math.abs(n % W - kx) > 1 || roads[n] == 0) continue;
                    if (GRID[n] == 0) {
                        GRID[n] = owner;
                        queue.addLast(n);
                    } else if (GRID[n] != owner) {
                        ADJACENT[owner][GRID[n]] = true;
                        ADJACENT[GRID[n]][owner] = true;
                    }
                }
            }
            // Phase 2: Flood from labeled road tiles into non-road building/park interiors so each block matches its fronting avenue.
            for (int i = 0; i < GRID.length; i++) {
                if (GRID[i] != 0) queue.addLast(i);
            }
            while (!queue.isEmpty()) {
                int k = queue.removeFirst();
                byte owner = GRID[k];
                int kx = k % W;
                for (int n : new int[]{k - 1, k + 1, k - W, k + W}) {
                    if (n < 0 || n >= GRID.length || Math.abs(n % W - kx) > 1) continue;
                    if (GRID[n] == 0) {
                        GRID[n] = owner;
                        queue.addLast(n);
                    }
                }
            }
            // Fallback for any completely isolated corner without road adjacency.
            for (int i = 0; i < GRID.length; i++) {
                if (GRID[i] != 0) continue;
                int wx = (i % W) * 4 + 2, wz = (i / W) * 4 + 2;
                District best = DISTRICTS.get(0);
                long bestDist = Long.MAX_VALUE;
                for (int j = 0; j < 10; j++) {
                    District d = DISTRICTS.get(j);
                    long dx = wx - d.hubX, dz = wz - d.hubZ, d2 = dx * dx + dz * dz;
                    if (d2 < bestDist) { bestDist = d2; best = d; }
                }
                GRID[i] = (byte) best.id;
            }
            // Record all real geographic district borders from the final road-constrained lattice.
            for (int rz = 0; rz < H; rz++) {
                for (int rx = 0; rx < W; rx++) {
                    byte a = GRID[rz * W + rx];
                    if (a <= 0) continue;
                    if (rx + 1 < W) {
                        byte b = GRID[rz * W + rx + 1];
                        if (b > 0 && b != a) { ADJACENT[a][b] = true; ADJACENT[b][a] = true; }
                    }
                    if (rz + 1 < H) {
                        byte b = GRID[(rz + 1) * W + rx];
                        if (b > 0 && b != a) { ADJACENT[a][b] = true; ADJACENT[b][a] = true; }
                    }
                }
            }
            // Link waterfront districts to adjacent southern urban districts.
            for (int rx = 0; rx < W; rx++) {
                byte northOwner = GRID[(H - 1) * W + rx];
                int southOwner = (rx * 4 >= 220 && rx * 4 <= 760) ? 11 : 12;
                if (northOwner > 0) {
                    ADJACENT[northOwner][southOwner] = true;
                    ADJACENT[southOwner][northOwner] = true;
                }
            }
            ADJACENT[11][12] = true;
            ADJACENT[12][11] = true;

            // Compute visual centroids for crisp map labels.
            long[] sumX = new long[DISTRICTS.size() + 1];
            long[] sumZ = new long[DISTRICTS.size() + 1];
            int[] cnt = new int[DISTRICTS.size() + 1];
            for (int rz = 0; rz < H; rz++) {
                for (int rx = 0; rx < W; rx++) {
                    int id = GRID[rz * W + rx];
                    if (id > 0) {
                        sumX[id] += rx * 4 + 2;
                        sumZ[id] += rz * 4 + 2;
                        cnt[id]++;
                    }
                }
            }
            for (District d : DISTRICTS) {
                if (cnt[d.id] > 0) {
                    LABEL_X[d.id] = (int) (sumX[d.id] / cnt[d.id]);
                    LABEL_Z[d.id] = (int) (sumZ[d.id] / cnt[d.id]);
                } else {
                    LABEL_X[d.id] = d.hubX;
                    LABEL_Z[d.id] = d.hubZ;
                }
            }

            // Merge straight runs along district boundaries for lightweight map contour rendering.
            var segs = new ArrayList<int[]>();
            for (int rz = 0; rz < H - 1; rz++) {
                int runStart = -1;
                for (int rx = 0; rx < W; rx++) {
                    boolean diff = GRID[rz * W + rx] != GRID[(rz + 1) * W + rx];
                    if (diff && runStart < 0) runStart = rx;
                    if (!diff && runStart >= 0) {
                        segs.add(new int[]{runStart * 4, (rz + 1) * 4, rx * 4, (rz + 1) * 4});
                        runStart = -1;
                    }
                }
                if (runStart >= 0) segs.add(new int[]{runStart * 4, (rz + 1) * 4, W * 4, (rz + 1) * 4});
            }
            for (int rx = 0; rx < W - 1; rx++) {
                int runStart = -1;
                for (int rz = 0; rz < H; rz++) {
                    boolean diff = GRID[rz * W + rx] != GRID[rz * W + rx + 1];
                    if (diff && runStart < 0) runStart = rz;
                    if (!diff && runStart >= 0) {
                        segs.add(new int[]{(rx + 1) * 4, runStart * 4, (rx + 1) * 4, rz * 4});
                        runStart = -1;
                    }
                }
                if (runStart >= 0) segs.add(new int[]{(rx + 1) * 4, runStart * 4, (rx + 1) * 4, H * 4});
            }
            // Waterfront divider between urban Futian and Harbor/Airfield, and between Harbor and Airfield.
            segs.add(new int[]{0, FutianMap.DEPTH, FutianMap.WIDTH, FutianMap.DEPTH});
            segs.add(new int[]{220, FutianMap.DEPTH, 220, SOUTH_LIMIT});
            segs.add(new int[]{760, FutianMap.DEPTH, 760, SOUTH_LIMIT});
            BOUNDARIES = List.copyOf(segs);
        }

        private static byte[] loadRoads() {
            byte[] cached = ReliefRoads.rawRoads();
            if (cached != null && cached.length == W * H) return cached;
            try (var in = FutianDistricts.class.getResourceAsStream("/data/blacklight/city/relief_roads.bin")) {
                if (in == null) return new byte[W * H];
                byte[] data = in.readAllBytes();
                return data.length == W * H ? data : new byte[W * H];
            } catch (java.io.IOException ex) {
                return new byte[W * H];
            }
        }

        private static int nearestRoad(byte[] roads, int wx, int wz) {
            int cx = Math.clamp(wx / 4, 0, W - 1), cz = Math.clamp(wz / 4, 0, H - 1);
            int bestConnected = -1, bestConnD2 = Integer.MAX_VALUE;
            int bestAny = -1, bestAnyD2 = Integer.MAX_VALUE;
            for (int rz = Math.max(0, cz - 48); rz <= Math.min(H - 1, cz + 48); rz++) {
                for (int rx = Math.max(0, cx - 48); rx <= Math.min(W - 1, cx + 48); rx++) {
                    int idx = rz * W + rx;
                    if (roads[idx] == 0) continue;
                    int dx = rx * 4 + 2 - wx, dz = rz * 4 + 2 - wz, d2 = dx * dx + dz * dz;
                    if (ReliefRoads.connectedRoad(idx) && d2 < bestConnD2) { bestConnD2 = d2; bestConnected = idx; }
                    if (d2 < bestAnyD2) { bestAnyD2 = d2; bestAny = idx; }
                }
            }
            return bestConnected >= 0 ? bestConnected : (bestAny >= 0 ? bestAny : cz * W + cx);
        }
    }

    private FutianDistricts() {}

    public static List<District> all() { return DISTRICTS; }

    public static District byId(int id) {
        return id >= 1 && id <= DISTRICTS.size() ? DISTRICTS.get(id - 1) : null;
    }

    public static District at(BlockPos pos) {
        return pos == null ? null : at(pos.getX(), pos.getZ());
    }

    public static District at(int x, int z) {
        if (x < 0 || x >= FutianMap.WIDTH || z < 0 || z >= SOUTH_LIMIT) return null;
        if (z >= FutianMap.DEPTH) {
            return (x >= 220 && x <= 760) ? DISTRICTS.get(10) : DISTRICTS.get(11);
        }
        int id = Baked.GRID[(z / 4) * W + (x / 4)];
        return byId(id);
    }

    public static boolean adjacent(District a, District b) {
        if (a == null || b == null || a.id == b.id) return false;
        return Baked.ADJACENT[a.id][b.id];
    }

    public static int labelX(int id) { return id >= 1 && id <= DISTRICTS.size() ? Baked.LABEL_X[id] : 0; }
    public static int labelZ(int id) { return id >= 1 && id <= DISTRICTS.size() ? Baked.LABEL_Z[id] : 0; }
    public static List<int[]> boundarySegments() { return Baked.BOUNDARIES; }
    public static Component name(District d) { return Component.translatable(d.nameKey()); }
    public static Component shortName(District d) { return Component.translatable(d.shortNameKey()); }
    public static Component roleName(Role r) { return Component.translatable(r.labelKey()); }
}
