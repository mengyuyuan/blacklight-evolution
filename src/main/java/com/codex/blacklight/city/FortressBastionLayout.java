package com.codex.blacklight.city;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Resident Evil 5-scale Multi-Tier Steel-Concrete Military Fortress Bastion on Futian's
 * southwestern waterfront (x in [104, 216), z in [1544, 1656)), strictly west of x=220 & HarborLayout (x >= 320).
 * Faces NORTH across a 300m-deep unobstructed coastal kill-zone toward dense Futian skyscrapers.
 * Features: outer dragon's-teeth/minefield & wire, 96m-wide 8m-high crenellated curtain wall,
 * 4 projecting heavy MG concrete bastions, 4 towering 22m searchlight towers, 3 tank firing ramps,
 * and a 2-story reinforced Command Bunker HQ topped with a yellow H helipad.
 */
public final class FortressBastionLayout {
    public static final int WEST = 104;
    public static final int EAST = 216;
    public static final int NORTH = 1544;
    public static final int SOUTH = 1656;
    public static final int CX = 160;
    public static final int WALL_Z = 1568;
    public static final int GROUND = 63;
    public static final int TOP = 94;

    public static final BlockPos HUB_CENTER = new BlockPos(CX, 72, WALL_Z + 2);
    public static final BlockPos KILL_ZONE_CENTER = new BlockPos(CX, 64, 1448);
    public static final BlockPos HELIPAD = new BlockPos(CX, 79, 1622);
    public static final int[] MG_BASTION_X = {120, 146, 174, 200};
    public static final int[] SEARCHLIGHT_X = {116, 148, 172, 204};
    public static final int[] TANK_RAMP_X = {132, 160, 188};

    private FortressBastionLayout() {}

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

    static Block block(int x, int y, int z) {
        if (!bounds(x, z) || y < GROUND || y > TOP) return null;
        int h = y - GROUND;

        // 1) Ground pavement: reinforced military concrete pad inside bastion, compacted war earth outside
        if (y == GROUND) {
            if (z >= 1564 && z <= 1648 && x >= 110 && x <= 210) {
                return ((x + z) % 8 == 0) ? Blocks.POLISHED_ANDESITE : Blocks.GRAY_CONCRETE;
            }
            if (z >= 1546 && z < 1564 && (x % 6 == 0) && (z % 6 == 0)) {
                return Blocks.REDSTONE_BLOCK; // buried anti-personnel mine markers
            }
            return Blocks.COARSE_DIRT;
        }

        // 2) Outer Minefield, Dragon's Teeth & Razor Wire Entanglements (z=1546..1560)
        if (z >= 1546 && z <= 1560 && x >= 108 && x <= 212) {
            // Staggered anti-tank concrete dragon's teeth (z=1548..1553)
            if (z >= 1548 && z <= 1553 && (x % 8 == 2 || x % 8 == 3)) {
                if (h == 1) return Blocks.POLISHED_ANDESITE;
                if (h == 2 && (x % 8 == 2) && (z == 1550 || z == 1551)) return Blocks.SMOOTH_STONE;
            }
            // Triple concertina razor-wire fence line (z=1556..1559)
            if ((z == 1556 || z == 1559) && h >= 1 && h <= 2) {
                return (x % 6 == 0) ? Blocks.IRON_BLOCK : Blocks.IRON_BARS;
            }
        }

        // 3) Four Projecting Heavy MG Concrete Bastions jutting north (z=1559..1568)
        for (int bx : MG_BASTION_X) {
            int dx = Math.abs(x - bx);
            if (dx <= 5 && z >= 1559 && z <= 1568 && h >= 1 && h <= 11) {
                if (h <= 8) {
                    boolean slit = (h == 6 || h == 7) && z == 1559 && dx <= 3;
                    if (slit) return Blocks.AIR;
                    boolean shell = (dx == 5 || z == 1559 || z == 1568 || h == 8);
                    return shell ? Blocks.POLISHED_DEEPSLATE : Blocks.AIR;
                }
                // Top gun parapet + heavy MG shield rim
                if (h == 9 || h == 10) {
                    if (dx == 5 || z == 1559) return (h == 10 && dx % 2 == 0) ? Blocks.AIR : Blocks.GRAY_CONCRETE;
                }
                if (h == 11 && z == 1560 && dx == 0) return Blocks.IRON_BLOCK;
            }
        }

        // 4) 96m-Wide 8m-High Crenellated Reinforced Concrete Curtain Wall (x=112..208, z=1564..1574)
        if (x >= 112 && x <= 208 && z >= 1564 && z <= 1574) {
            // Sloped armored glacis base on north face
            if (h <= 3 && z == 1564) return Blocks.POLISHED_DEEPSLATE;
            if (h <= 8) {
                boolean innerCorridor = (h >= 2 && h <= 5 && z >= 1567 && z <= 1571 && x >= 116 && x <= 204);
                if (innerCorridor) {
                    return (h == 5 && x % 12 == 0 && z == 1569) ? Blocks.SEA_LANTERN : Blocks.AIR;
                }
                return (z == 1564 || z == 1565) ? Blocks.POLISHED_DEEPSLATE : Blocks.GRAY_CONCRETE;
            }
            // Top firing rampart parapet & crenellations (h=9..10)
            if (h == 9 || h == 10) {
                if (z == 1564 || z == 1565) {
                    if (h == 10 && (x % 4 < 2)) return Blocks.AIR; // firing embrasures
                    return Blocks.LIGHT_GRAY_CONCRETE;
                }
                if (z == 1574 && h == 9) return Blocks.IRON_BARS; // rear walkway rail
            }
        }

        // 5) Flanking Side Return Walls & Rear Perimeter (enclosing fortress courtyard)
        boolean sideWall = ((x >= 112 && x <= 117) || (x >= 203 && x <= 208)) && z > 1574 && z <= 1646;
        boolean rearWall = z >= 1642 && z <= 1646 && x >= 112 && x <= 208 && Math.abs(x - CX) > 8;
        if ((sideWall || rearWall) && h >= 1 && h <= 9) {
            if (h == 9) return ((x + z) % 3 == 0) ? Blocks.AIR : Blocks.LIGHT_GRAY_CONCRETE;
            return Blocks.GRAY_CONCRETE;
        }

        // 6) Four Towering 22m Steel Searchlight Towers (y=64..86)
        for (int sx : SEARCHLIGHT_X) {
            int dx = Math.abs(x - sx);
            int dz = Math.abs(z - 1575);
            if (dx <= 2 && dz <= 2 && h >= 1 && h <= 24) {
                // Crows-nest searchlight platform at h=18..22
                if (h == 18 || h == 22) return Blocks.POLISHED_ANDESITE;
                if (h >= 19 && h <= 21) {
                    if (dx <= 1 && dz <= 1 && h == 20) return Blocks.SEA_LANTERN;
                    if (dx == 2 && dz == 2) return Blocks.IRON_BLOCK;
                    return (h == 19 && (dx == 2 || dz == 2)) ? Blocks.IRON_BARS : Blocks.AIR;
                }
                if (h == 23 && dx == 0 && dz == 0) return Blocks.RED_CONCRETE;
                if (h == 24 && dx == 0 && dz == 0) return Blocks.IRON_BARS;
                // Lattice steel tower legs
                if (dx == 2 && dz == 2) return Blocks.IRON_BLOCK;
                if (h % 4 == 0 && (dx == 2 || dz == 2)) return Blocks.IRON_BARS;
                return Blocks.AIR;
            }
        }

        // 7) Three Inclined Concrete Armor Firing Ramps (z=1575..1590, rising from ground to hull-down deck)
        for (int rx : TANK_RAMP_X) {
            int dx = Math.abs(x - rx);
            if (dx <= 4 && z >= 1575 && z <= 1590) {
                int rampH = Math.clamp(8 - (z - 1575) / 2, 1, 8);
                if (h <= rampH) {
                    if (dx == 4 && h == rampH) return Blocks.YELLOW_CONCRETE; // armored curb guide
                    return Blocks.SMOOTH_STONE;
                }
            }
        }

        // 8) 2-Story Reinforced Command Bunker HQ + Rooftop H Helipad (x=138..182, z=1606..1638, y=64..78)
        if (x >= 138 && x <= 182 && z >= 1606 && z <= 1638) {
            // Radio communications tower on south-east corner of HQ roof (h=16..28)
            if (x >= 176 && x <= 180 && z >= 1632 && z <= 1636 && h >= 16 && h <= 28) {
                if (x == 178 && z == 1634) return h == 28 ? Blocks.RED_CONCRETE : Blocks.IRON_BLOCK;
                if ((h == 21 || h == 25) && (x == 178 || z == 1634)) return Blocks.IRON_BARS;
            }
            if (h >= 1 && h <= 15) {
                // Rooftop Helipad deck (h == 15, y == 78) with painted yellow H & corner beacon lights
                if (h == 15) {
                    int hx = x - CX;
                    int hz = z - 1622;
                    boolean letterH = (Math.abs(hx) == 5 && Math.abs(hz) <= 6)
                            || (Math.abs(hx) <= 5 && Math.abs(hz) <= 1);
                    boolean padRing = (Math.abs(hx) == 10 && Math.abs(hz) <= 10)
                            || (Math.abs(hz) == 10 && Math.abs(hx) <= 10);
                    if (letterH) return Blocks.YELLOW_CONCRETE;
                    if (padRing) return (Math.abs(hx) == 10 && Math.abs(hz) == 10) ? Blocks.SEA_LANTERN : Blocks.WHITE_CONCRETE;
                    return Blocks.GRAY_CONCRETE;
                }
                boolean outer = (x == 138 || x == 139 || x == 181 || x == 182 || z == 1606 || z == 1607 || z == 1637 || z == 1638);
                if (outer) {
                    // Armored north & south bunker doors
                    if ((z == 1606 || z == 1607 || z == 1637 || z == 1638) && Math.abs(x - CX) <= 3 && h <= 4) {
                        return Blocks.AIR;
                    }
                    // Second-story armored observation slits
                    if ((h == 10 || h == 11) && (x % 4 != 0) && (z % 4 != 0)) {
                        return Blocks.CYAN_TERRACOTTA;
                    }
                    return (h == 7 || h == 14) ? Blocks.POLISHED_ANDESITE : Blocks.LIGHT_GRAY_CONCRETE;
                }
                // Interior 2nd floor slab (h == 7) + ceiling lighting
                if (h == 7) {
                    boolean stairHole = x >= 168 && x <= 174 && z >= 1618 && z <= 1626;
                    return stairHole ? Blocks.AIR : Blocks.SMOOTH_STONE;
                }
                if ((h == 6 || h == 14) && (x % 10 == 0) && (z % 10 == 0)) return Blocks.SEA_LANTERN;
                return Blocks.AIR;
            }
        }

        return Blocks.AIR;
    }
}
