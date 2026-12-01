package com.codex.blacklight.city;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * R11 Enlarged Futian Civic Stadium (208m x 168m — 2.44x larger than R10!) located on an open flat urban zone
 * (x in [1064, 1272), z in [920, 1088)), verified strictly disjoint from all 8 Futian hives (z <= 825),
 * Dual-Use Airport (z >= 1344), HarborLayout, FortressBastionLayout, and MotherPlazaStructure on blacklight:world.
 *
 * Generates as a CLEAN, authentic international sports stadium at world creation (FIFA-scale striped green
 * football pitch with white markings & goalposts, 400m terracotta athletics track, double-deck tiered seating
 * with skybox concourse, cantilevered steel-truss roof canopy, 4 towering 44m corner floodlight masts, and
 * wide vehicle-grade North/South tunnels). Field hospitals, evacuation tents, checkpoints, and MG bunkers are
 * NO LONGER pre-spawned by terrain generation — they are dynamically constructed block-by-block by live
 * Military Combat Engineers ({@link MilitaryConstructionSystem}) as the crisis escalates!
 */
public final class CivicStadiumLayout {
    public static final int WEST = 1064;
    public static final int EAST = 1272;
    public static final int NORTH = 920;
    public static final int SOUTH = 1088;
    public static final int CX = 1168;
    public static final int CZ = 1004;
    public static final int RX = 98;
    public static final int RZ = 78;
    public static final int GROUND = 63;
    public static final int TOP = 108;

    /** Inner edge of the North/South grandstands along x == CX (r == 0.65 => 50.7 blocks from CZ). */
    public static final int INNER_NORTH_Z = CZ - 50; // 954
    public static final int INNER_SOUTH_Z = CZ + 50; // 1054
    public static final int TUNNEL_REACH = 35;       // NORTH+35 = 955 > 954; SOUTH-35 = 1053 < 1054 (flush with inner bowl!)

    public static final BlockPos HUB_CENTER = new BlockPos(CX, 64, CZ);
    public static final BlockPos NORTH_GATE = new BlockPos(CX, 64, NORTH + 6);
    public static final BlockPos SOUTH_GATE = new BlockPos(CX, 64, SOUTH - 6);

    private CivicStadiumLayout() {}

    public static final int SOUTH_APRON_WEST = CX - 34;
    public static final int SOUTH_APRON_EAST = CX + 34;
    public static final int SOUTH_APRON_SOUTH = SOUTH + 20;

    public static boolean bounds(int x, int z) {
        return x >= WEST && x < EAST && z >= NORTH && z < SOUTH;
    }

    /** True if (x, z) lies on the South Gate tactical staging apron where Checkpoint, MG Bunker & Blackwatch Outpost deploy. */
    public static boolean inSouthTacticalApron(int x, int z) {
        return x >= SOUTH_APRON_WEST && x < SOUTH_APRON_EAST && z >= SOUTH && z < SOUTH_APRON_SOUTH;
    }

    /** Paves continuous weathered reinforced concrete under South Gate fortifications (never overwrites roads/buildings). */
    public static BlockState southApronGround(int x, int y, int z, BlockState base) {
        if (y != GROUND || !inSouthTacticalApron(x, z) || base == null) return base;
        if (!base.is(Blocks.GRASS_BLOCK) && !base.is(Blocks.DIRT) && !base.is(Blocks.COARSE_DIRT)
                && !base.is(Blocks.SAND) && !base.is(Blocks.GRAVEL) && !base.is(Blocks.PODZOL)
                && !base.is(Blocks.MOSS_BLOCK)) {
            return base;
        }
        int ax = Math.abs(x - CX);
        if (ax == 7 && (z % 2 == 0)) return Blocks.YELLOW_CONCRETE.defaultBlockState();
        if (ax <= 6) return Blocks.GRAY_CONCRETE.defaultBlockState();
        boolean seam = (x % 8 == 0) || (z % 8 == 0);
        return seam ? Blocks.POLISHED_ANDESITE.defaultBlockState() : Blocks.GRAY_CONCRETE.defaultBlockState();
    }

    public static int top(int x, int z) {
        return bounds(x, z) ? TOP : GROUND;
    }

    public static BlockState state(int x, int y, int z) {
        Block block = block(x, y, z);
        return block == null ? null : block.defaultBlockState();
    }

    /** Pure headless-verifiable predicate matching the unobstructed North/South vehicle tunnels onto the pitch. */
    public static boolean isGateTunnelClear(int x, int y, int z) {
        if (!bounds(x, z)) return false;
        int h = y - GROUND;
        return Math.abs(x - CX) <= 5 && (z <= NORTH + TUNNEL_REACH || z >= SOUTH - TUNNEL_REACH) && h >= 1 && h <= 5;
    }

    /** True if (x, z) lies on the open interior arena floor (football pitch + running track) where engineers can build. */
    public static boolean isOpenArenaPitch(int x, int z) {
        if (!bounds(x, z)) return false;
        double r = Math.hypot((x - CX) / (double) RX, (z - CZ) / (double) RZ);
        return r < 0.64;
    }

    /** Pure headless-testable structural role matching {@link #block(int, int, int)} voxel-for-voxel with zero Bootstrap requirement. */
    public enum Part {
        OUT_OF_BOUNDS, AIR, PITCH_TURF, PITCH_LINE, TRACK, TRACK_LINE, PLAZA,
        GOALPOST, FLOODLIGHT, GATE, BOWL, ROOF, PERIMETER
    }

    public static Part partAt(int x, int y, int z) {
        if (!bounds(x, z) || y < GROUND || y > TOP) return Part.OUT_OF_BOUNDS;
        int ax = Math.abs(x - CX);
        int az = Math.abs(z - CZ);
        double r = Math.hypot((x - CX) / (double) RX, (z - CZ) / (double) RZ);
        int h = y - GROUND;

        if (y == GROUND) {
            if (ax <= 48 && az <= 32) {
                boolean outerLine = (ax == 48 || az == 32);
                boolean halfway = (ax == 0);
                double centerDist = Math.hypot(ax, az);
                boolean centerCircle = Math.abs(centerDist - 9.0) <= 0.65 || (ax == 0 && az == 0);
                boolean penaltyBox = (ax >= 34 && az <= 16) && (ax == 34 || az == 16);
                boolean goalBox = (ax >= 43 && az <= 7) && (ax == 43 || az == 7);
                return (outerLine || halfway || centerCircle || penaltyBox || goalBox) ? Part.PITCH_LINE : Part.PITCH_TURF;
            }
            if (r < 0.65) {
                if (r >= 0.56) {
                    boolean laneStripe = Math.abs(r - 0.585) < 0.006 || Math.abs(r - 0.615) < 0.006 || Math.abs(r - 0.645) < 0.006;
                    return laneStripe ? Part.TRACK_LINE : Part.TRACK;
                }
                return Part.PITCH_TURF;
            }
            return Part.PLAZA;
        }

        if (ax == 48 && az <= 4 && h >= 1 && h <= 3) {
            return (az == 4 || h == 3) ? Part.GOALPOST : Part.AIR;
        }

        for (int sx : new int[]{-76, 76}) {
            for (int sz : new int[]{-60, 60}) {
                int px = Math.abs(x - (CX + sx));
                int pz = Math.abs(z - (CZ + sz));
                if (px <= 3 && pz <= 3 && h >= 1 && h <= 44) {
                    if (h >= 39 || (px <= 1 && pz <= 1)) return Part.FLOODLIGHT;
                }
            }
        }

        boolean gateOuter = ax <= 8 && (z <= NORTH + 20 || z >= SOUTH - 20);
        boolean gateTunnel = ax <= 6 && r >= 0.65 && (z <= NORTH + TUNNEL_REACH || z >= SOUTH - TUNNEL_REACH);
        if (isGateTunnelClear(x, y, z)) return Part.AIR;
        if (gateTunnel && h >= 1 && h <= 6) {
            if (h == 6 || ax == 6) return Part.GATE;
            return Part.AIR;
        }
        if (gateOuter && h <= 10) {
            if (ax == 8 || h == 9 || h == 10) return Part.GATE;
            if ((z == NORTH + 6 || z == SOUTH - 6) && h >= 6 && h <= 8) return Part.GATE;
            if (h <= 5) return Part.AIR;
        }

        if (r >= 0.65 && r <= 1.00) {
            int roofH = 32 + (int) Math.round(5.0 * Math.sin((r - 0.65) / 0.35 * Math.PI));
            if (r >= 0.68 && (h == roofH || h == roofH + 1)) return Part.ROOF;
            if (r >= 0.94 && h <= roofH) {
                if (gateOuter && h <= 9) return Part.AIR;
                return Part.BOWL;
            }
            if (r < 0.94) {
                if (r >= 0.80 && r < 0.83) {
                    return h <= 18 ? Part.BOWL : Part.AIR;
                }
                int tierTop = r < 0.80
                        ? 2 + (int) Math.floor((r - 0.65) / 0.15 * 12.0)
                        : 18 + (int) Math.floor((r - 0.83) / 0.11 * 10.0);
                return h <= tierTop ? Part.BOWL : Part.AIR;
            }
            return Part.AIR;
        }

        if ((x == WEST + 2 || x == EAST - 3 || z == NORTH + 2 || z == SOUTH - 3) && h >= 1 && h <= 3) {
            return ax <= 8 ? Part.AIR : Part.PERIMETER;
        }
        return Part.AIR;
    }

    static Block block(int x, int y, int z) {
        if (!bounds(x, z) || y < GROUND) return null;
        if (y > TOP) return Blocks.AIR;

        int ax = Math.abs(x - CX);
        int az = Math.abs(z - CZ);
        double dx = (x - CX) / (double) RX;
        double dz = (z - CZ) / (double) RZ;
        double r = Math.hypot(dx, dz);
        int h = y - GROUND;

        // 1) Ground surface layer (y == 63): FIFA football pitch + white touchlines + 400m terracotta athletics track
        if (y == GROUND) {
            if (ax <= 48 && az <= 32) {
                boolean outerLine = (ax == 48 || az == 32);
                boolean halfway = (ax == 0);
                double centerDist = Math.hypot(ax, az);
                boolean centerCircle = Math.abs(centerDist - 9.0) <= 0.65 || (ax == 0 && az == 0);
                boolean penaltyBox = (ax >= 34 && az <= 16) && (ax == 34 || az == 16);
                boolean goalBox = (ax >= 43 && az <= 7) && (ax == 43 || az == 7);
                if (outerLine || halfway || centerCircle || penaltyBox || goalBox) {
                    return Blocks.WHITE_CONCRETE;
                }
                return (((x - WEST) / 6) & 1) == 0 ? Blocks.GREEN_CONCRETE : Blocks.LIME_TERRACOTTA;
            }
            if (r < 0.65) {
                if (r >= 0.56) {
                    boolean laneStripe = Math.abs(r - 0.585) < 0.006 || Math.abs(r - 0.615) < 0.006 || Math.abs(r - 0.645) < 0.006;
                    return laneStripe ? Blocks.WHITE_CONCRETE : Blocks.TERRACOTTA;
                }
                return Blocks.GREEN_CONCRETE;
            }
            if (r <= 1.04) return Blocks.POLISHED_ANDESITE;
            return ((x + z) % 8 == 0) ? Blocks.POLISHED_ANDESITE : Blocks.SMOOTH_STONE;
        }

        // 2) Clean football goal frames at East & West ends (only y=64..67 — zero hospital/tents!)
        if (ax == 48 && az <= 4 && h >= 1 && h <= 3) {
            if (az == 4 || h == 3) return Blocks.WHITE_CONCRETE;
            return Blocks.AIR;
        }

        // 3) Four Towering Corner Floodlight Masts (y=64..107, h=1..44) illuminating the entire 208x168 arena
        for (int sx : new int[]{-76, 76}) {
            for (int sz : new int[]{-60, 60}) {
                int px = Math.abs(x - (CX + sx));
                int pz = Math.abs(z - (CZ + sz));
                if (px <= 3 && pz <= 3 && h >= 1 && h <= 44) {
                    if (h >= 39) {
                        if (h == 44 || px == 3 || pz == 3) return Blocks.WHITE_CONCRETE;
                        return Blocks.SEA_LANTERN;
                    }
                    if (px <= 1 && pz <= 1) {
                        return (px == 0 && pz == 0) ? Blocks.IRON_BLOCK
                                : (h % 4 == 0 ? Blocks.WHITE_CONCRETE : Blocks.IRON_BARS);
                    }
                }
            }
        }

        // 4) Wide Vehicle-Grade North & South Stadium Gatehouses + Flush Bowl Tunnels (zero track protrusion!)
        boolean gateOuter = ax <= 8 && (z <= NORTH + 20 || z >= SOUTH - 20);
        boolean gateTunnel = ax <= 6 && r >= 0.65 && (z <= NORTH + TUNNEL_REACH || z >= SOUTH - TUNNEL_REACH);
        if (isGateTunnelClear(x, y, z)) return Blocks.AIR;
        if (gateTunnel && h >= 1 && h <= 6) {
            if (h == 6) return Blocks.SMOOTH_STONE;
            if (ax == 6) return Blocks.POLISHED_DEEPSLATE;
            return Blocks.AIR;
        }
        if (gateOuter && h <= 10) {
            if (ax == 8) return Blocks.POLISHED_DEEPSLATE;
            if (h == 10 || h == 9) return Blocks.GRAY_CONCRETE;
            if ((z == NORTH + 6 || z == SOUTH - 6) && h >= 6 && h <= 8) return Blocks.IRON_BARS;
            if (h <= 5) return Blocks.AIR;
        }

        // 5) Elliptical Double-Deck Stadium Bowl, VIP Skybox Ring & Cantilevered Steel-Truss Roof Canopy
        if (r >= 0.65 && r <= 1.00) {
            int roofH = 32 + (int) Math.round(5.0 * Math.sin((r - 0.65) / 0.35 * Math.PI));
            if (r >= 0.68 && (h == roofH || h == roofH + 1)) {
                if (r < 0.72) return Blocks.LIGHT_BLUE_STAINED_GLASS;
                boolean truss = (ax % 12 == 0 || az % 12 == 0);
                return truss ? Blocks.WHITE_CONCRETE : Blocks.LIGHT_GRAY_CONCRETE;
            }
            if (r >= 0.94 && h <= roofH) {
                if (gateOuter && h <= 9) return Blocks.AIR;
                boolean rib = ((x + z) % 8 == 0) || (h == 1 || h == 15 || h == 28 || h == roofH - 1);
                return rib ? Blocks.WHITE_CONCRETE : Blocks.LIGHT_BLUE_STAINED_GLASS;
            }
            if (r < 0.94) {
                if (r >= 0.80 && r < 0.83) {
                    if (h <= 14) return Blocks.GRAY_CONCRETE;
                    if (h == 15) return Blocks.SEA_LANTERN;
                    if (h == 16 || h == 17) return Blocks.LIGHT_BLUE_STAINED_GLASS;
                    if (h == 18) return Blocks.WHITE_CONCRETE;
                    return Blocks.AIR;
                }
                int tierTop;
                if (r < 0.80) {
                    tierTop = 2 + (int) Math.floor((r - 0.65) / 0.15 * 12.0);
                } else {
                    tierTop = 18 + (int) Math.floor((r - 0.83) / 0.11 * 10.0);
                }
                if (h <= tierTop) {
                    if (h == tierTop) {
                        boolean aisle = (ax % 14 <= 1 || az % 14 <= 1);
                        if (aisle) return Blocks.SMOOTH_STONE;
                        return ((tierTop & 1) == 0) ? Blocks.CYAN_CONCRETE : Blocks.LIGHT_GRAY_CONCRETE;
                    }
                    return Blocks.GRAY_CONCRETE;
                }
            }
            return Blocks.AIR;
        }

        // 6) Clean Low Architectural Perimeter Plaza Bollards / Fence (with wide North/South vehicle entrances)
        if ((x == WEST + 2 || x == EAST - 3 || z == NORTH + 2 || z == SOUTH - 3) && h >= 1 && h <= 3) {
            if (ax <= 8) return Blocks.AIR;
            return h == 3 ? Blocks.IRON_BARS : Blocks.SMOOTH_STONE;
        }

        return Blocks.AIR;
    }
}
