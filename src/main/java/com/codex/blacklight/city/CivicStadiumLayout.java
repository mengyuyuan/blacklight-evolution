package com.codex.blacklight.city;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Futian Civic Stadium & Emergency Evacuation Bastion located on an open flat urban plaza
 * (x in [1088, 1216), z in [960, 1072)), causing zero overlap with imported skyscrapers or hives.
 * Features an elliptical tiered stadium bowl, cantilevered arched roof canopy, 4 corner floodlight
 * pylons, central emergency refugee tent camp + field medical pavilion, and dual armored quarantine gates.
 */
public final class CivicStadiumLayout {
    public static final int WEST = 1088;
    public static final int EAST = 1216;
    public static final int NORTH = 960;
    public static final int SOUTH = 1072;
    public static final int CX = 1152;
    public static final int CZ = 1016;
    public static final int RX = 58;
    public static final int RZ = 48;
    public static final int GROUND = 63;
    public static final int TOP = 99;

    public static final BlockPos HUB_CENTER = new BlockPos(CX, 64, CZ);
    public static final BlockPos NORTH_GATE = new BlockPos(CX, 64, NORTH + 6);
    public static final BlockPos SOUTH_GATE = new BlockPos(CX, 64, SOUTH - 6);

    private CivicStadiumLayout() {}

    public static boolean bounds(int x, int z) {
        return x >= WEST && x < EAST && z >= NORTH && z < SOUTH;
    }

    public static int top(int x, int z) {
        return bounds(x, z) ? TOP : GROUND;
    }

    public static BlockState state(int x, int y, int z) {
        Block block = block(x, y, z);
        return block == null ? null : block.defaultBlockState();
    }

    /** Pure headless-verifiable predicate matching the unobstructed North/South quarantine gate tunnels onto the pitch. */
    public static boolean isGateTunnelClear(int x, int y, int z) {
        if (!bounds(x, z)) return false;
        int h = y - GROUND;
        return Math.abs(x - CX) <= 4 && (z <= NORTH + 30 || z >= SOUTH - 30) && h >= 1 && h <= 4;
    }

    static Block block(int x, int y, int z) {
        if (!bounds(x, z) || y < GROUND || y > TOP) return null;

        double dx = (x - CX) / (double) RX;
        double dz = (z - CZ) / (double) RZ;
        double r = Math.hypot(dx, dz);
        int h = y - GROUND;

        // 1) Ground surface layer (y == 63)
        if (y == GROUND) {
            if (r < 0.60) {
                // Central green arena pitch + crisp cross access walkways for refugee triage
                if (Math.abs(x - CX) <= 2 || Math.abs(z - CZ) <= 2) return Blocks.SMOOTH_STONE;
                return Blocks.GREEN_CONCRETE;
            }
            if (r <= 1.04) return Blocks.POLISHED_ANDESITE;
            return Blocks.SMOOTH_STONE;
        }

        // 2) Four towering corner stadium floodlight pylons (y=64..98)
        for (int sx : new int[]{-44, 44}) {
            for (int sz : new int[]{-36, 36}) {
                int px = Math.abs(x - (CX + sx));
                int pz = Math.abs(z - (CZ + sz));
                if (px <= 2 && pz <= 2 && h >= 1 && h <= 35) {
                    if (h >= 32) return (px <= 1 || pz <= 1) ? Blocks.SEA_LANTERN : Blocks.WHITE_CONCRETE;
                    return (px <= 1 && pz <= 1) ? Blocks.IRON_BLOCK : Blocks.AIR;
                }
            }
        }

        // 3) Armored North & South Quarantine Gatehouses + full through-tunnels opening onto the central pitch
        boolean gateOuter = Math.abs(x - CX) <= 7 && (z <= NORTH + 16 || z >= SOUTH - 16);
        boolean gateTunnel = Math.abs(x - CX) <= 5 && (z <= NORTH + 30 || z >= SOUTH - 30);
        if (isGateTunnelClear(x, y, z)) return Blocks.AIR;
        if (gateOuter && h <= 8) {
            if (Math.abs(x - CX) == 7) return Blocks.POLISHED_DEEPSLATE;
            if (h == 8) return Blocks.GRAY_CONCRETE;
            if ((z == NORTH + 6 || z == SOUTH - 6) && h >= 5 && h <= 7) return Blocks.IRON_BARS;
            if (h <= 4) return Blocks.AIR;
        }
        if (gateTunnel && h >= 1 && h <= 5) {
            if (h == 5) return Blocks.SMOOTH_STONE;
            if (Math.abs(x - CX) == 5) return Blocks.POLISHED_DEEPSLATE;
            return Blocks.AIR;
        }

        // 4) Elliptical Stadium Bowl: Exterior facade, stepped tiered seating & cantilevered roof canopy
        if (r >= 0.60 && r <= 1.00) {
            // Sweeping cantilevered roof canopy overhanging the stands (r in [0.64, 1.00], h=24..28)
            int roofH = 24 + (int) Math.round(4.0 * Math.sin((r - 0.60) / 0.40 * Math.PI));
            if (r >= 0.63 && (h == roofH || h == roofH + 1)) {
                return (Math.abs(x - CX) % 10 == 0 || Math.abs(z - CZ) % 10 == 0)
                        ? Blocks.WHITE_CONCRETE : Blocks.LIGHT_GRAY_CONCRETE;
            }
            // Outer architectural colonnade & glass concourse facade (r in [0.93, 1.00])
            if (r >= 0.93 && h <= roofH) {
                if (gateOuter && h <= 7) return Blocks.AIR;
                boolean rib = ((x + z) % 6 == 0) || (h == 1 || h == 12 || h == 23);
                return rib ? Blocks.WHITE_CONCRETE : Blocks.LIGHT_BLUE_STAINED_GLASS;
            }
            // Stepped concrete seating tiers sloping upward from inner field edge (r=0.60 -> h=2) to outer rim (r=0.93 -> h=19)
            if (r < 0.93) {
                if (gateTunnel && h <= 5) return Blocks.AIR;
                int tierTop = 2 + (int) Math.floor((r - 0.60) / 0.33 * 17.0);
                if (h <= tierTop) {
                    if (h == tierTop) return ((tierTop % 2) == 0) ? Blocks.LIGHT_GRAY_CONCRETE : Blocks.SMOOTH_STONE;
                    return Blocks.GRAY_CONCRETE;
                }
            }
            return Blocks.AIR;
        }

        // 5) Central Refugee Shelter Settlement Camp & Medical Triage Pavilion inside the pitch (r < 0.56)
        if (r < 0.56 && h >= 1 && h <= 6) {
            // Central Field Medical Triage Pavilion (around CX, CZ) with bold red medical cross on white roof
            int mdx = Math.abs(x - CX);
            int mdz = Math.abs(z - CZ);
            if (mdx <= 7 && mdz <= 5) {
                if (h == 5) {
                    boolean cross = (mdx <= 1 && mdz <= 3) || (mdz <= 1 && mdx <= 3);
                    return cross ? Blocks.RED_CONCRETE : Blocks.WHITE_CONCRETE;
                }
                if (h <= 4 && (mdx == 7 || mdz == 5)) {
                    boolean door = (mdx <= 1 || mdz <= 1) && h <= 3;
                    return door ? Blocks.AIR : Blocks.WHITE_CONCRETE;
                }
                if (h == 4 && mdx == 0 && mdz == 0) return Blocks.SEA_LANTERN;
                return Blocks.AIR;
            }
            // Rows of olive/white emergency refugee shelter tents flanking the walkways
            if (Math.abs(x - CX) >= 10 && Math.abs(z - CZ) >= 7) {
                int tx = Math.floorMod(x - (CX - 30), 10);
                int tz = Math.floorMod(z - (CZ - 22), 8);
                if (tx >= 1 && tx <= 7 && tz >= 1 && tz <= 5) {
                    boolean ridge = (tz == 3);
                    if (h == 4 && ridge) return Blocks.GREEN_WOOL;
                    if (h == 3 && tz >= 2 && tz <= 4) return Blocks.GREEN_WOOL;
                    if (h <= 2 && (tx == 1 || tx == 7 || tz == 1 || tz == 5)) {
                        if (tz == 1 && tx >= 3 && tx <= 5) return Blocks.AIR;
                        return Blocks.LIGHT_GRAY_WOOL;
                    }
                }
            }
        }

        // 6) Outer perimeter security fence around stadium grounds
        if ((x == WEST + 2 || x == EAST - 3 || z == NORTH + 2 || z == SOUTH - 3) && h >= 1 && h <= 4) {
            if (Math.abs(x - CX) <= 6) return Blocks.AIR;
            return h == 4 ? Blocks.IRON_BARS : Blocks.GRAY_CONCRETE;
        }

        return Blocks.AIR;
    }
}
