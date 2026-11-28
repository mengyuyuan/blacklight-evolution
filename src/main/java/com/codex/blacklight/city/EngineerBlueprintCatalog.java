package com.codex.blacklight.city;

import com.codex.blacklight.registry.MilitaryFacilityBlocks;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Bottom-up sorted architectural blueprints physically built block-by-block by Military Combat Engineers
 * ({@link MilitaryConstructionSystem}) as the Futian Blacklight outbreak escalates.
 *
 * Inspired by Project Cepheus & Ebbtide dynamic military fortification:
 * 1) {@link BlueprintKind#CHECKPOINT_LINE} — Street Jersey-barrier chicane, twin sandbag nests, twin searchlights & guard booth
 * 2) {@link BlueprintKind#FIELD_HOSPITAL}  — White Red-Cross field medical pavilion with triage doors, interior beds, lanterns & roof cross
 * 3) {@link BlueprintKind#EVAC_TENT_CAMP}  — Symmetrical military evacuation tent camp with triage avenue, ration crates & quarantine wire
 * 4) {@link BlueprintKind#MG_BUNKER_TOWER} — 2-story reinforced deepslate heavy MG pillbox, firing slits, observation turret & dragon's teeth
 */
public final class EngineerBlueprintCatalog {

    public enum BlueprintKind {
        CHECKPOINT_LINE("checkpoint", 15, 7, 6),
        FIELD_HOSPITAL("hospital", 17, 13, 7),
        EVAC_TENT_CAMP("camp", 21, 15, 6),
        MG_BUNKER_TOWER("bunker", 11, 11, 9);

        public final String commandId;
        public final int widthX;
        public final int depthZ;
        public final int heightY;

        BlueprintKind(String commandId, int widthX, int depthZ, int heightY) {
            this.commandId = commandId;
            this.widthX = widthX;
            this.depthZ = depthZ;
            this.heightY = heightY;
        }

        public static BlueprintKind fromCommand(String name) {
            if (name == null) return null;
            String n = name.trim().toLowerCase(Locale.ROOT);
            for (BlueprintKind k : values()) {
                if (k.commandId.equals(n) || k.name().toLowerCase(Locale.ROOT).equals(n)) return k;
            }
            return null;
        }
    }

    /**
     * Single structural placement step relative to the construction site's origin (minX, groundY+1, minZ).
     * {@code blockTag} provides a pure string identifier for headless unit verification even when NeoForge
     * DeferredBlocks are unbound outside a bootstrapped Minecraft server.
     */
    public record BlockStep(BlockPos offset, String blockTag, Supplier<BlockState> stateSupplier) {
        public BlockState resolveState() {
            return stateSupplier.get();
        }
    }

    private static final Map<BlueprintKind, List<BlockStep>> CATALOG = new EnumMap<>(BlueprintKind.class);
    private static final Map<BlueprintKind, Set<BlockPos>> OFFSETS = new EnumMap<>(BlueprintKind.class);

    static {
        CATALOG.put(BlueprintKind.CHECKPOINT_LINE, sortBottomUp(buildCheckpointLine()));
        CATALOG.put(BlueprintKind.FIELD_HOSPITAL, sortBottomUp(buildFieldHospital()));
        CATALOG.put(BlueprintKind.EVAC_TENT_CAMP, sortBottomUp(buildEvacTentCamp()));
        CATALOG.put(BlueprintKind.MG_BUNKER_TOWER, sortBottomUp(buildMgBunkerTower()));
        for (var e : CATALOG.entrySet()) {
            var set = new HashSet<BlockPos>(e.getValue().size() * 2);
            for (var s : e.getValue()) set.add(s.offset());
            OFFSETS.put(e.getKey(), Set.copyOf(set));
        }
    }

    private EngineerBlueprintCatalog() {}

    public static List<BlockStep> steps(BlueprintKind kind) {
        return CATALOG.getOrDefault(kind, List.of());
    }

    /** True iff {@code rel} is an actual blueprint step offset for {@code kind} (prevents air-cell lock saturation). */
    public static boolean containsOffset(BlueprintKind kind, BlockPos rel) {
        if (kind == null || rel == null) return false;
        return OFFSETS.getOrDefault(kind, Set.of()).contains(rel);
    }

    private static List<BlockStep> sortBottomUp(List<BlockStep> raw) {
        var copy = new ArrayList<>(raw);
        // Place solid support blocks before wall-attached blocks (like ladders) on the same Y layer!
        copy.sort(Comparator.comparingInt((BlockStep s) -> s.offset().getY())
                .thenComparingInt(s -> "ladder".equals(s.blockTag()) ? 1 : 0)
                .thenComparingInt(s -> s.offset().getZ())
                .thenComparingInt(s -> s.offset().getX()));
        return List.copyOf(copy);
    }

    private static BlockStep vanilla(int x, int y, int z, String tag, Supplier<BlockState> state) {
        return new BlockStep(new BlockPos(x, y, z), tag, state);
    }

    private static BlockStep facility(int x, int y, int z, String tag, Direction facing,
                                      Supplier<BlockState> modBlock, Supplier<BlockState> fallback) {
        return new BlockStep(new BlockPos(x, y, z), tag, () -> {
            try {
                BlockState st = modBlock.get();
                if (st != null && st.hasProperty(HorizontalDirectionalBlock.FACING)) {
                    return st.setValue(HorizontalDirectionalBlock.FACING, facing);
                }
                if (st != null) return st;
            } catch (Throwable ignored) {
                // Safe headless JUnit fallback when DeferredRegister is not bound
            }
            return fallback.get();
        });
    }

    /** 1) Street Checkpoint Fortification Line (15 x 7): Jersey barriers, twin sandbag MG nests, guard booth & searchlights. */
    private static List<BlockStep> buildCheckpointLine() {
        var list = new ArrayList<BlockStep>();
        // Front Jersey barrier chicane along z=0 & z=2 leaving a vehicle inspection lane at x=5..9 (gantry pillars at x=4,10)
        for (int x = 0; x < 15; x++) {
            if (x == 4 || (x >= 6 && x <= 8) || x == 10) continue;
            list.add(facility(x, 0, 0, "field_barrier", Direction.NORTH,
                    () -> MilitaryFacilityBlocks.FIELD_BARRIER.get().defaultBlockState(),
                    () -> Blocks.SMOOTH_STONE_SLAB.defaultBlockState()));
            if (x <= 3 || x >= 11) {
                list.add(vanilla(x, 1, 0, "iron_bars", () -> Blocks.IRON_BARS.defaultBlockState()));
            }
        }
        // Center chicane offset barrier at z=2 (x=5..9) forcing slow vehicle entry
        for (int x = 5; x <= 9; x++) {
            list.add(facility(x, 0, 2, "field_barrier", Direction.SOUTH,
                    () -> MilitaryFacilityBlocks.FIELD_BARRIER.get().defaultBlockState(),
                    () -> Blocks.SMOOTH_STONE_SLAB.defaultBlockState()));
        }
        // Twin flanked sandbag MG firing nests (west x=1..4, east x=10..13, z=2..4)
        for (int baseX : new int[]{1, 10}) {
            for (int dx = 0; dx < 4; dx++) {
                list.add(facility(baseX + dx, 0, 2, "sandbag_cover", Direction.NORTH,
                        () -> MilitaryFacilityBlocks.SANDBAG_COVER.get().defaultBlockState(),
                        () -> Blocks.COBBLESTONE_WALL.defaultBlockState()));
            }
            list.add(facility(baseX, 0, 3, "sandbag_cover", Direction.WEST,
                    () -> MilitaryFacilityBlocks.SANDBAG_COVER.get().defaultBlockState(),
                    () -> Blocks.COBBLESTONE_WALL.defaultBlockState()));
            list.add(facility(baseX + 3, 0, 3, "sandbag_cover", Direction.EAST,
                    () -> MilitaryFacilityBlocks.SANDBAG_COVER.get().defaultBlockState(),
                    () -> Blocks.COBBLESTONE_WALL.defaultBlockState()));
            list.add(facility(baseX + 1, 0, 4, "military_crate", Direction.NORTH,
                    () -> MilitaryFacilityBlocks.MILITARY_CRATE.get().defaultBlockState(),
                    () -> Blocks.SPRUCE_PLANKS.defaultBlockState()));
            // Searchlight mast behind each nest
            for (int y = 0; y <= 2; y++) {
                list.add(vanilla(baseX + 2, y, 4, "iron_bars", () -> Blocks.IRON_BARS.defaultBlockState()));
            }
            list.add(facility(baseX + 2, 3, 4, "military_searchlight", Direction.NORTH,
                    () -> MilitaryFacilityBlocks.MILITARY_SEARCHLIGHT.get().defaultBlockState(),
                    () -> Blocks.SEA_LANTERN.defaultBlockState()));
        }
        // Overhead vehicle inspection checkpoint gantry arch spanning x=4..10 at z=0 (pillars y=0..3, crossbar y=4)
        for (int gx : new int[]{4, 10}) {
            for (int y = 0; y <= 3; y++) {
                list.add(vanilla(gx, y, 0, "polished_deepslate", () -> Blocks.POLISHED_DEEPSLATE.defaultBlockState()));
            }
        }
        for (int x = 4; x <= 10; x++) {
            list.add(vanilla(x, 4, 0, "gray_concrete", () -> Blocks.GRAY_CONCRETE.defaultBlockState()));
            if (x == 5 || x == 9) {
                list.add(vanilla(x, 5, 0, "sea_lantern", () -> Blocks.SEA_LANTERN.defaultBlockState()));
            } else {
                list.add(vanilla(x, 5, 0, "iron_bars", () -> Blocks.IRON_BARS.defaultBlockState()));
            }
        }
        // Tactical checkpoint command desk + comms mast at rear right (x=11..13, z=5..6)
        list.add(vanilla(12, 0, 5, "gray_concrete", () -> Blocks.GRAY_CONCRETE.defaultBlockState()));
        list.add(facility(12, 1, 5, "command_terminal", Direction.NORTH,
                () -> MilitaryFacilityBlocks.COMMAND_TERMINAL.get().defaultBlockState(),
                () -> Blocks.POLISHED_DEEPSLATE.defaultBlockState()));
        list.add(facility(13, 0, 5, "military_crate", Direction.NORTH,
                () -> MilitaryFacilityBlocks.MILITARY_CRATE.get().defaultBlockState(),
                () -> Blocks.SPRUCE_PLANKS.defaultBlockState()));
        for (int y = 0; y <= 3; y++) {
            list.add(facility(14, y, 5, "communications_antenna", Direction.NORTH,
                    () -> MilitaryFacilityBlocks.COMMUNICATIONS_ANTENNA.get().defaultBlockState(),
                    () -> Blocks.IRON_BARS.defaultBlockState()));
        }
        return list;
    }

    /** 2) Military Field Hospital Pavilion (17 x 13 x 6): White sanitized medical pavilion with bold aerial Red Cross roof! */
    private static List<BlockStep> buildFieldHospital() {
        var list = new ArrayList<BlockStep>();
        int w = 17, d = 13;
        int cx = w / 2, cz = d / 2;

        // Layer 0: Sanitized perimeter foundation & perimeter walls + triage interior furniture
        for (int x = 0; x < w; x++) {
            for (int z = 0; z < d; z++) {
                boolean border = (x == 0 || x == w - 1 || z == 0 || z == d - 1);
                boolean doorN = (z == 0 && Math.abs(x - cx) <= 1);
                boolean doorS = (z == d - 1 && Math.abs(x - cx) <= 1);
                boolean doorW = (x == 0 && Math.abs(z - cz) <= 1);
                boolean doorE = (x == w - 1 && Math.abs(z - cz) <= 1);
                boolean anyDoor = doorN || doorS || doorW || doorE;

                if (border) {
                    for (int y = 0; y <= 3; y++) {
                        if (anyDoor && y <= 2) continue;
                        boolean window = (y == 1 || y == 2) && !anyDoor
                                && ((z == 0 || z == d - 1) && (x == 3 || x == 4 || x == w - 5 || x == w - 4)
                                || (x == 0 || x == w - 1) && (z == 2 || z == 3 || z == d - 4 || z == d - 3));
                        if (window) {
                            list.add(vanilla(x, y, z, "light_blue_stained_glass", () -> Blocks.LIGHT_BLUE_STAINED_GLASS.defaultBlockState()));
                        } else if (y == 0 && (x == 0 || x == w - 1) && (z == 0 || z == d - 1)) {
                            list.add(vanilla(x, y, z, "light_gray_concrete", () -> Blocks.LIGHT_GRAY_CONCRETE.defaultBlockState()));
                        } else {
                            list.add(vanilla(x, y, z, "white_concrete", () -> Blocks.WHITE_CONCRETE.defaultBlockState()));
                        }
                    }
                }
            }
        }

        // Interior field cots (white wool pallets + light gray pillows) + medical crates + triage desk + ceiling lights
        for (int bx : new int[]{2, 4, 12, 14}) {
            for (int bz : new int[]{2, 9}) {
                list.add(vanilla(bx, 0, bz, "white_wool", () -> Blocks.WHITE_WOOL.defaultBlockState()));
                list.add(vanilla(bx, 0, bz + 1, "red_wool", () -> Blocks.RED_WOOL.defaultBlockState()));
            }
        }
        list.add(facility(cx, 0, cz, "command_terminal", Direction.NORTH,
                () -> MilitaryFacilityBlocks.COMMAND_TERMINAL.get().defaultBlockState(),
                () -> Blocks.POLISHED_DEEPSLATE.defaultBlockState()));
        list.add(facility(cx - 2, 0, cz, "military_crate", Direction.NORTH,
                () -> MilitaryFacilityBlocks.MILITARY_CRATE.get().defaultBlockState(),
                () -> Blocks.SPRUCE_PLANKS.defaultBlockState()));
        list.add(facility(cx + 2, 0, cz, "military_crate", Direction.NORTH,
                () -> MilitaryFacilityBlocks.MILITARY_CRATE.get().defaultBlockState(),
                () -> Blocks.SPRUCE_PLANKS.defaultBlockState()));

        // Layer 4: Crisp White Roof Deck with bold unmistakable RED CROSS emblem visible from aerial/stadium views!
        for (int x = 0; x < w; x++) {
            for (int z = 0; z < d; z++) {
                boolean cross = (Math.abs(x - cx) <= 1 && Math.abs(z - cz) <= 4)
                        || (Math.abs(z - cz) <= 1 && Math.abs(x - cx) <= 4);
                if (cross) {
                    list.add(vanilla(x, 4, z, "red_concrete", () -> Blocks.RED_CONCRETE.defaultBlockState()));
                } else if ((x == 3 || x == w - 4) && (z == 3 || z == d - 4)) {
                    list.add(vanilla(x, 4, z, "sea_lantern", () -> Blocks.SEA_LANTERN.defaultBlockState()));
                } else {
                    list.add(vanilla(x, 4, z, "white_concrete", () -> Blocks.WHITE_CONCRETE.defaultBlockState()));
                }
            }
        }
        // Layer 5: Rooftop medical comms antenna & perimeter beacons at corners
        list.add(facility(1, 5, 1, "military_searchlight", Direction.NORTH,
                () -> MilitaryFacilityBlocks.MILITARY_SEARCHLIGHT.get().defaultBlockState(),
                () -> Blocks.SEA_LANTERN.defaultBlockState()));
        list.add(facility(w - 2, 5, d - 2, "military_searchlight", Direction.SOUTH,
                () -> MilitaryFacilityBlocks.MILITARY_SEARCHLIGHT.get().defaultBlockState(),
                () -> Blocks.SEA_LANTERN.defaultBlockState()));
        list.add(facility(w - 2, 5, 1, "communications_antenna", Direction.NORTH,
                () -> MilitaryFacilityBlocks.COMMUNICATIONS_ANTENNA.get().defaultBlockState(),
                () -> Blocks.IRON_BARS.defaultBlockState()));
        return list;
    }

    /** 3) Military Evacuation Refugee Tent Camp (21 x 15): 4 pitched olive/canvas tents + ration hub + quarantine barrier. */
    private static List<BlockStep> buildEvacTentCamp() {
        var list = new ArrayList<BlockStep>();
        // Four pitched refugee tents arranged in a clean 2x2 military grid around a central supply aisle
        int[][] tentOrigins = {{1, 1}, {12, 1}, {1, 9}, {12, 9}};
        for (int[] t : tentOrigins) {
            int ox = t[0], oz = t[1];
            // Tent footprint: 8 wide (dx=0..7) x 5 deep (dz=0..4)
            for (int dx = 0; dx < 8; dx++) {
                for (int dz = 0; dz < 5; dz++) {
                    boolean endWall = (dx == 0 || dx == 7);
                    boolean sideWall = (dz == 0 || dz == 4);
                    boolean door = (dx == 0 && (dz == 2));
                    // Lower canvas walls (y=0..1)
                    if ((endWall || sideWall) && !door) {
                        list.add(vanilla(ox + dx, 0, oz + dz, "light_gray_wool", () -> Blocks.LIGHT_GRAY_WOOL.defaultBlockState()));
                        list.add(vanilla(ox + dx, 1, oz + dz, "light_gray_wool", () -> Blocks.LIGHT_GRAY_WOOL.defaultBlockState()));
                    }
                    // Sloped olive tent roof (y=2 on dz=1..3, y=3 ridge on dz=2)
                    if (dz >= 1 && dz <= 3) {
                        list.add(vanilla(ox + dx, 2, oz + dz, "green_wool", () -> Blocks.GREEN_WOOL.defaultBlockState()));
                    }
                    if (dz == 2) {
                        list.add(vanilla(ox + dx, 3, oz + dz, "green_wool", () -> Blocks.GREEN_WOOL.defaultBlockState()));
                    }
                }
            }
            // Interior refugee cots along back side of each tent
            list.add(vanilla(ox + 2, 0, oz + 3, "white_wool", () -> Blocks.WHITE_WOOL.defaultBlockState()));
            list.add(vanilla(ox + 5, 0, oz + 3, "white_wool", () -> Blocks.WHITE_WOOL.defaultBlockState()));
        }
        // Central supply & triage hub (x=10, z=6..8) + twin camp floodlight poles
        list.add(facility(10, 0, 7, "military_crate", Direction.NORTH,
                () -> MilitaryFacilityBlocks.MILITARY_CRATE.get().defaultBlockState(),
                () -> Blocks.SPRUCE_PLANKS.defaultBlockState()));
        list.add(facility(9, 0, 7, "military_crate", Direction.NORTH,
                () -> MilitaryFacilityBlocks.MILITARY_CRATE.get().defaultBlockState(),
                () -> Blocks.SPRUCE_PLANKS.defaultBlockState()));
        list.add(facility(11, 0, 7, "command_terminal", Direction.NORTH,
                () -> MilitaryFacilityBlocks.COMMAND_TERMINAL.get().defaultBlockState(),
                () -> Blocks.POLISHED_DEEPSLATE.defaultBlockState()));
        for (int lx : new int[]{10}) {
            for (int lz : new int[]{1, 13}) {
                for (int y = 0; y <= 2; y++) {
                    list.add(vanilla(lx, y, lz, "iron_bars", () -> Blocks.IRON_BARS.defaultBlockState()));
                }
                list.add(facility(lx, 3, lz, "military_searchlight", lz == 1 ? Direction.SOUTH : Direction.NORTH,
                        () -> MilitaryFacilityBlocks.MILITARY_SEARCHLIGHT.get().defaultBlockState(),
                        () -> Blocks.SEA_LANTERN.defaultBlockState()));
            }
        }
        return list;
    }

    /** 4) Reinforced Heavy MG Bunker & Searchlight Watchtower (11 x 11 x 8) with outer anti-horde barriers. */
    private static List<BlockStep> buildMgBunkerTower() {
        var list = new ArrayList<BlockStep>();
        // Outer anti-horde field barriers along perimeter corners (0, 10)
        for (int i : new int[]{0, 1, 9, 10}) {
            list.add(facility(i, 0, 0, "field_barrier", Direction.NORTH,
                    () -> MilitaryFacilityBlocks.FIELD_BARRIER.get().defaultBlockState(),
                    () -> Blocks.SMOOTH_STONE_SLAB.defaultBlockState()));
            list.add(facility(i, 0, 10, "field_barrier", Direction.SOUTH,
                    () -> MilitaryFacilityBlocks.FIELD_BARRIER.get().defaultBlockState(),
                    () -> Blocks.SMOOTH_STONE_SLAB.defaultBlockState()));
        }
        // Core 7x7 reinforced concrete/deepslate bunker (x=2..8, z=2..8, y=0..4)
        for (int x = 2; x <= 8; x++) {
            for (int z = 2; z <= 8; z++) {
                boolean wall = (x == 2 || x == 8 || z == 2 || z == 8);
                boolean rearDoor = (z == 8 && x == 5);
                if (wall) {
                    for (int y = 0; y <= 3; y++) {
                        if (rearDoor && y <= 1) continue;
                        // Narrow horizontal MG firing embrasure slits at y=2 on North/East/West walls
                        boolean firingSlit = (y == 2) && !rearDoor && ((x == 2 || x == 8) && (z >= 4 && z <= 6)
                                || (z == 2) && (x >= 4 && x <= 6));
                        if (firingSlit) continue;
                        int yy = y;
                        list.add(vanilla(x, yy, z, yy == 0 ? "polished_deepslate" : "gray_concrete",
                                () -> yy == 0 ? Blocks.POLISHED_DEEPSLATE.defaultBlockState() : Blocks.GRAY_CONCRETE.defaultBlockState()));
                    }
                }
                // Reinforced concrete roof deck at y=4 (leave interior ladder hatch at x=6, z=7 backed by solid wall at x=6, z=8!)
                if (!(x == 6 && z == 7)) {
                    list.add(vanilla(x, 4, z, "polished_deepslate", () -> Blocks.POLISHED_DEEPSLATE.defaultBlockState()));
                }
            }
        }
        // Interior ammo crates, terminal & wall-supported ladder climb shaft (backed by solid wall x=6, z=8 for all y=0..4)
        list.add(facility(3, 0, 3, "military_crate", Direction.SOUTH,
                () -> MilitaryFacilityBlocks.MILITARY_CRATE.get().defaultBlockState(),
                () -> Blocks.SPRUCE_PLANKS.defaultBlockState()));
        list.add(facility(7, 0, 3, "command_terminal", Direction.SOUTH,
                () -> MilitaryFacilityBlocks.COMMAND_TERMINAL.get().defaultBlockState(),
                () -> Blocks.POLISHED_DEEPSLATE.defaultBlockState()));
        for (int y = 0; y <= 4; y++) {
            list.add(vanilla(6, y, 7, "ladder",
                    () -> Blocks.LADDER.defaultBlockState().setValue(net.minecraft.world.level.block.LadderBlock.FACING, Direction.NORTH)));
        }
        // Upper observation deck parapet (y=5 sandbags + corner concrete pillars + roof canopy y=7)
        for (int x = 2; x <= 8; x++) {
            for (int z = 2; z <= 8; z++) {
                boolean wall = (x == 2 || x == 8 || z == 2 || z == 8);
                boolean corner = (x == 2 || x == 8) && (z == 2 || z == 8);
                if (corner) {
                    list.add(vanilla(x, 5, z, "polished_deepslate", () -> Blocks.POLISHED_DEEPSLATE.defaultBlockState()));
                    list.add(vanilla(x, 6, z, "iron_bars", () -> Blocks.IRON_BARS.defaultBlockState()));
                } else if (wall) {
                    Direction face = z == 2 ? Direction.NORTH : z == 8 ? Direction.SOUTH : x == 2 ? Direction.WEST : Direction.EAST;
                    list.add(facility(x, 5, z, "sandbag_cover", face,
                            () -> MilitaryFacilityBlocks.SANDBAG_COVER.get().defaultBlockState(),
                            () -> Blocks.COBBLESTONE_WALL.defaultBlockState()));
                }
            }
        }
        // Elevated searchlight & tactical comms spire on upper deck
        list.add(facility(5, 5, 3, "military_searchlight", Direction.NORTH,
                () -> MilitaryFacilityBlocks.MILITARY_SEARCHLIGHT.get().defaultBlockState(),
                () -> Blocks.SEA_LANTERN.defaultBlockState()));
        for (int y = 5; y <= 7; y++) {
            list.add(facility(7, y, 7, "communications_antenna", Direction.NORTH,
                    () -> MilitaryFacilityBlocks.COMMUNICATIONS_ANTENNA.get().defaultBlockState(),
                    () -> Blocks.IRON_BARS.defaultBlockState()));
        }
        return list;
    }
}
