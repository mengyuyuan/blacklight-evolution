package com.codex.blacklight.city;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Futian Dual-Use Civil-Military International Airport located east of South Harbor (District 12).
 * Strictly disjoint from HarborLayout (x in [320, 728)) and WING19 pads.
 * Features: 09L/27R 536m international runway, parallel taxiway, north glass civilian passenger
 * terminal & evacuation bus apron, 45m ATC tower, and 3 south reinforced military airlift hangars.
 */
public final class DualUseAirportLayout {
    public static final int WEST = 768;
    public static final int EAST = 1344;
    public static final int NORTH = 1344;
    public static final int SOUTH = 1760;
    public static final int GROUND = 63;
    public static final int TOP = 112;

    public static final BlockPos HUB_CENTER = new BlockPos(1056, 64, 1504);
    public static final BlockPos EVAC_APRON = new BlockPos(1008, 64, 1456);
    public static final BlockPos MILITARY_APRON = new BlockPos(1010, 64, 1602);
    public static final BlockPos ATC_TOWER = new BlockPos(1160, 64, 1400);

    private DualUseAirportLayout() {}

    public static boolean bounds(int x, int z) {
        return x >= WEST && x < EAST && z >= NORTH && z < SOUTH;
    }

    public static int top(int x, int z) {
        if (!bounds(x, z)) return GROUND;
        if (x >= 1146 && x <= 1174 && z >= 1386 && z <= 1414) return TOP;
        if (x >= 884 && x <= 1132 && z >= 1364 && z <= 1450) return 84;
        if (x >= 828 && x <= 1192 && z >= 1614 && z <= 1736) return 85;
        return 70;
    }

    public static BlockState state(int x, int y, int z) {
        Block block = block(x, y, z);
        return block == null ? null : block.defaultBlockState();
    }

    static Block block(int x, int y, int z) {
        if (!bounds(x, z) || y < GROUND || y > TOP) return null;

        // 1) Ground surface layer (y == 63)
        if (y == GROUND) {
            return groundBlock(x, z);
        }

        // 2) Perimeter concrete blast wall & security checkpoint fence
        if (z == NORTH + 2 || z == SOUTH - 4 || x == WEST + 2 || x == EAST - 4) {
            boolean northGate = z == NORTH + 2 && x >= 992 && x <= 1024;
            if (!northGate && y >= 64 && y <= 67) {
                return y == 67 ? Blocks.IRON_BARS : Blocks.LIGHT_GRAY_CONCRETE;
            }
            if (northGate && y == 68) return Blocks.SMOOTH_STONE;
        }

        // 3) Runway 09L/27R edge beacon lights
        if ((z == 1518 || z == 1575) && x >= 784 && x <= 1320 && (x - 784) % 24 == 0) {
            if (y == 64) return Blocks.POLISHED_ANDESITE;
            if (y == 65) return Blocks.SEA_LANTERN;
        }

        // 4) 45m Air Traffic Control (ATC) Tower (x=1148..1172, z=1388..1412)
        Block atc = atcTower(x, y, z);
        if (atc != null) return atc;

        // 5) North Glass Civilian Terminal & Evacuation Concourse (x=888..1128, z=1368..1446)
        Block term = civilianTerminal(x, y, z);
        if (term != null) return term;

        // 6) South 3 Reinforced Military Airlift Hangars (z=1618..1732)
        Block hangar = militaryHangars(x, y, z);
        if (hangar != null) return hangar;

        // 7) Civilian Evacuation Checkpoint Booths (z=1352..1360)
        if (z >= 1352 && z <= 1360 && ((x >= 984 && x <= 990) || (x >= 1026 && x <= 1032)) && y >= 64 && y <= 68) {
            if (y == 68) return Blocks.SMOOTH_STONE;
            if (y == 66) return Blocks.LIGHT_BLUE_STAINED_GLASS;
            return Blocks.WHITE_CONCRETE;
        }

        return null;
    }

    private static Block groundBlock(int x, int z) {
        // Main international runway 09L/27R (x=784..1320, z=1520..1574)
        if (x >= 784 && x < 1320 && z >= 1520 && z < 1574) {
            if (z == 1521 || z == 1572) return Blocks.WHITE_CONCRETE;
            if (z == 1546 || z == 1547) return ((x - 784) % 20 < 11) ? Blocks.WHITE_CONCRETE : Blocks.GRAY_CONCRETE;
            // Threshold piano-key stripes at west & east runway ends
            if ((x >= 792 && x <= 812 || x >= 1292 && x <= 1312) && z >= 1526 && z <= 1567 && (z % 4 < 2)) {
                return Blocks.WHITE_CONCRETE;
            }
            return Blocks.GRAY_CONCRETE;
        }
        // Blast overrun pads
        if ((x >= 774 && x < 784 || x >= 1320 && x < 1330) && z >= 1524 && z < 1570) {
            return ((x + z) % 8 == 0) ? Blocks.YELLOW_CONCRETE : Blocks.POLISHED_DEEPSLATE;
        }
        // Parallel taxiway (z=1476..1498) & 4 cross-taxiways
        boolean taxiMain = x >= 808 && x < 1296 && z >= 1476 && z < 1498;
        boolean crossTaxi = (z >= 1498 && z < 1520 || z >= 1574 && z < 1608)
                && ((x >= 836 && x < 854) || (x >= 988 && x < 1006) || (x >= 1120 && x < 1138) || (x >= 1252 && x < 1270));
        if (taxiMain || crossTaxi) {
            if (taxiMain && z == 1487) return Blocks.YELLOW_CONCRETE;
            return Blocks.LIGHT_GRAY_CONCRETE;
        }
        // North civilian evacuation apron + bus forecourt
        if (x >= 864 && x < 1152 && z >= 1348 && z < 1476) {
            if (z == 1462 && x % 24 < 12) return Blocks.YELLOW_TERRACOTTA;
            return Blocks.SMOOTH_STONE;
        }
        // South military airlift C-130 apron & hangar floor
        if (x >= 816 && x < 1216 && z >= 1584 && z < 1742) {
            if (z == 1604 && x % 16 < 8) return Blocks.YELLOW_CONCRETE;
            return Blocks.POLISHED_ANDESITE;
        }
        return Blocks.GRASS_BLOCK;
    }

    private static Block atcTower(int x, int y, int z) {
        int dx = Math.abs(x - 1160);
        int dz = Math.abs(z - 1400);
        if (dx > 12 || dz > 12) return null;
        int h = y - GROUND;
        // Concrete pedestal base
        if (h >= 1 && h <= 8 && dx <= 7 && dz <= 7) {
            boolean door = h <= 4 && dz == 7 && dx <= 2;
            if (door) return Blocks.AIR;
            return (dx == 7 || dz == 7 || h == 8) ? Blocks.LIGHT_GRAY_CONCRETE : Blocks.AIR;
        }
        // Tapered structural tower shaft
        if (h >= 9 && h <= 31 && dx <= 4 && dz <= 4) {
            if (dx == 4 || dz == 4) {
                return (h % 6 == 0) ? Blocks.SMOOTH_STONE : Blocks.WHITE_CONCRETE;
            }
            return (dx == 0 && dz == 0) ? Blocks.SEA_LANTERN : Blocks.AIR;
        }
        // Flared octagonal control cab (y=96..103)
        if (h >= 32 && h <= 39) {
            int rad = h == 32 ? 6 : h <= 38 ? 8 : 7;
            if (dx <= rad && dz <= rad && dx + dz <= rad + rad - 3) {
                if (h == 32 || h == 39) return Blocks.SMOOTH_STONE;
                boolean outer = dx == rad || dz == rad || dx + dz == rad + rad - 3;
                if (outer) {
                    return (h >= 34 && h <= 37) ? Blocks.CYAN_STAINED_GLASS : Blocks.WHITE_CONCRETE;
                }
                return h == 38 && (dx % 4 == 0 && dz % 4 == 0) ? Blocks.SEA_LANTERN : Blocks.AIR;
            }
        }
        // Rooftop radar dome + aviation warning beacon
        if (h >= 40 && h <= 45 && dx <= 2 && dz <= 2) return Blocks.QUARTZ_BLOCK;
        if (h >= 46 && h <= 48 && dx == 0 && dz == 0) return h == 48 ? Blocks.RED_CONCRETE : Blocks.IRON_BARS;
        return null;
    }

    private static Block civilianTerminal(int x, int y, int z) {
        // 4 boarding jetbridges extending south toward apron (z=1446..1464)
        if (z >= 1446 && z <= 1464 && y >= 67 && y <= 71) {
            for (int jx : new int[]{916, 976, 1036, 1096}) {
                if (Math.abs(x - jx) <= 2) {
                    if (y == 67 || y == 71) return Blocks.WHITE_CONCRETE;
                    if (Math.abs(x - jx) == 2) return Blocks.LIGHT_BLUE_STAINED_GLASS;
                    return Blocks.AIR;
                }
            }
        }
        if (x < 888 || x > 1128 || z < 1368 || z > 1446) return null;
        int h = y - GROUND;
        int arch = 15 + (int) Math.round(4.0 * Math.sin(((z - 1368) / 78.0) * Math.PI));
        if (h > arch + 1) return null;
        // Curved cantilevered roof
        if (h == arch || h == arch + 1) {
            return ((x - 888) % 12 == 0) ? Blocks.WHITE_CONCRETE : Blocks.SMOOTH_STONE;
        }
        boolean wallX = (x == 888 || x == 1128);
        boolean wallZ = (z == 1368 || z == 1446);
        if (wallX || wallZ) {
            // Wide north evacuation doors + south apron doors
            if (wallZ && h <= 5 && ((x >= 998 && x <= 1018) || (x >= 932 && x <= 944) || (x >= 1072 && x <= 1084))) {
                return Blocks.AIR;
            }
            if ((x - 888) % 12 == 0 || (z - 1368) % 12 == 0 || h == 1 || h == 8) {
                return Blocks.WHITE_CONCRETE;
            }
            return Blocks.LIGHT_BLUE_STAINED_GLASS;
        }
        // Mezzanine walkway & ceiling concourse lighting
        if (h == 8 && z >= 1378 && z <= 1398) return Blocks.SMOOTH_STONE;
        if (h == arch - 1 && (x % 16 == 0) && (z % 16 == 0)) return Blocks.SEA_LANTERN;
        return Blocks.AIR;
    }

    private static Block militaryHangars(int x, int y, int z) {
        if (z < 1618 || z > 1732) return null;
        int[] starts = {832, 964, 1096};
        for (int hx0 : starts) {
            int hx1 = hx0 + 92;
            if (x < hx0 || x > hx1) continue;
            int localX = x - hx0;
            double nx = (localX - 46.0) / 46.0;
            int roofH = 12 + (int) Math.round(8.0 * Math.sqrt(Math.max(0.0, 1.0 - nx * nx)));
            int h = y - GROUND;
            if (h > roofH) return null;
            if (h == roofH || h == roofH - 1) {
                return ((z - 1618) % 14 == 0) ? Blocks.POLISHED_ANDESITE : Blocks.GRAY_CONCRETE;
            }
            boolean sideWall = (x == hx0 || x == hx0 + 1 || x == hx1 || x == hx1 - 1);
            boolean backWall = (z == 1732 || z == 1731);
            boolean frontHeader = (z == 1618 && (h >= 12 || localX < 14 || localX > 78));
            if (sideWall || backWall || frontHeader) {
                return (h % 5 == 0) ? Blocks.POLISHED_ANDESITE : Blocks.LIGHT_GRAY_CONCRETE;
            }
            if (h == roofH - 2 && localX == 46 && (z % 18 == 0)) return Blocks.SEA_LANTERN;
            return Blocks.AIR;
        }
        return null;
    }
}
