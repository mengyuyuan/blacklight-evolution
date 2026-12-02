package com.codex.blacklight.city;

import com.codex.blacklight.registry.MilitaryFacilityBlocks;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Bottom-up sorted architectural blueprints physically built block-by-block by Military Combat Engineers
 * ({@link MilitaryConstructionSystem}) as the Futian Blacklight outbreak escalates, or deployed live
 * via Military 3D RTS ({@code O} key) / {@code /blacklightcity engineer build <kind>}.
 *
 * R12 Architectural Overhaul — 5 detailed military & Blackwatch field fortifications:
 * 1) {@link BlueprintKind#CHECKPOINT_LINE}    — Tight S-curve Jersey chicane, steel truss gantry w/ yellow-black hazard chevrons,
 *                                               red/green signals, boom gate, armored glass guardhouse, twin sandbag MG nests & floodlights
 * 2) {@link BlueprintKind#FIELD_HOSPITAL}     — Full concrete foundation apron (zero turf bleed), ribbed DRASH/ISO trauma pavilion,
 *                                               protruding decon airlock porch, clerestory glass, parapet Red Cross, HVAC & tiled interior
 * 3) {@link BlueprintKind#EVAC_TENT_CAMP}     — Raised wooden duckboard decks, olive pitched A-frame canvas tents w/ overhanging eaves,
 *                                               chain guy-ropes, gravel walkways, Hesco perimeter, diesel generator & 4 floodlight masts
 * 4) {@link BlueprintKind#MG_BUNKER_TOWER}    — 45-deg sloped deepslate glacis skirt, wide dual-tier horizontal MG firing slits w/ barrels,
 *                                               cantilevered blast eyebrow canopy, hazard stripes, razor wire & roof searchlight
 * 5) {@link BlueprintKind#BLACKWATCH_OUTPOST} — Blackwatch dark-obsidian & crimson high-security bio-containment outpost: chamfered armor,
 *                                               UV decon airlock, crimson-slit autocannon pillbox, drone/Switchblade pad & viral radar mast
 * 6) {@link BlueprintKind#MILITARY_BARRACKS}  — Reinforced Army/Blackwatch forward modular barracks with solid tiled deck, bunk quarters,
 *                                               armory crates, muster desk, sandbagged apron, roof parapet & comms mast (ties into TheaterArmy!)
 */
public final class EngineerBlueprintCatalog {

    public enum BlueprintKind {
        CHECKPOINT_LINE("checkpoint", 15, 7, 7),
        FIELD_HOSPITAL("hospital", 17, 13, 8),
        EVAC_TENT_CAMP("camp", 21, 15, 7),
        MG_BUNKER_TOWER("bunker", 11, 11, 12),
        BLACKWATCH_OUTPOST("blackwatch", 15, 15, 11),
        MILITARY_BARRACKS("barracks", 15, 13, 9),
        HELIPAD("helipad", 13, 13, 5);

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
        CATALOG.put(BlueprintKind.CHECKPOINT_LINE, finalizeSteps(buildCheckpointLine()));
        CATALOG.put(BlueprintKind.FIELD_HOSPITAL, finalizeSteps(buildFieldHospital()));
        CATALOG.put(BlueprintKind.EVAC_TENT_CAMP, finalizeSteps(buildEvacTentCamp()));
        CATALOG.put(BlueprintKind.MG_BUNKER_TOWER, finalizeSteps(buildMgBunkerTower()));
        CATALOG.put(BlueprintKind.BLACKWATCH_OUTPOST, finalizeSteps(buildBlackwatchOutpost()));
        CATALOG.put(BlueprintKind.MILITARY_BARRACKS, finalizeSteps(buildMilitaryBarracks()));
        CATALOG.put(BlueprintKind.HELIPAD, finalizeSteps(buildHelipad()));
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

    /** Deduplicate (last write wins so architectural details override base shells cleanly) and sort bottom-up. */
    private static List<BlockStep> finalizeSteps(List<BlockStep> raw) {
        Map<BlockPos, BlockStep> dedup = new LinkedHashMap<>();
        for (BlockStep s : raw) {
            dedup.put(s.offset(), s);
        }
        var copy = new ArrayList<>(dedup.values());
        copy.sort(Comparator.comparingInt((BlockStep s) -> s.offset().getY())
                .thenComparingInt(s -> "ladder".equals(s.blockTag()) || "cobweb".equals(s.blockTag()) ? 1 : 0)
                .thenComparingInt(s -> s.offset().getZ())
                .thenComparingInt(s -> s.offset().getX()));
        return List.copyOf(copy);
    }

    private static BlockStep vanilla(int x, int y, int z, String tag, Supplier<BlockState> state) {
        return new BlockStep(new BlockPos(x, y, z), tag, state);
    }

    private static BlockStep stairs(int x, int y, int z, String tag, Direction facing, Supplier<BlockState> base) {
        return new BlockStep(new BlockPos(x, y, z), tag, () -> {
            BlockState st = base.get();
            if (st.hasProperty(StairBlock.FACING)) {
                return st.setValue(StairBlock.FACING, facing);
            }
            return st;
        });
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

    /**
     * 1) Armored Street Checkpoint Line (15 x 7 x 7):
     *    Tight S-curve Jersey-barrier chicane (no walk-through gaps!), razor wire, steel truss inspection gantry
     *    with yellow-black clearance hazard chevrons, red/green signals, red-white boom gate, armored glass
     *    guardhouse booth, twin sandbag heavy MG nests & floodlight masts.
     */
    private static List<BlockStep> buildCheckpointLine() {
        var list = new ArrayList<BlockStep>();

        // Tight front Jersey-barrier wall (z=0): closed on x=0..4 and x=10..14, vehicle bay x=5..9 with motorized boom gate!
        for (int x = 0; x < 15; x++) {
            if (x >= 5 && x <= 9) {
                // Spike strip / rumble threshold across vehicle lane
                list.add(vanilla(x, 0, 0, "iron_trapdoor", () -> Blocks.IRON_TRAPDOOR.defaultBlockState()));
                continue;
            }
            if (x == 4 || x == 10) continue; // Gantry main pillars
            list.add(facility(x, 0, 0, "field_barrier", Direction.NORTH,
                    () -> MilitaryFacilityBlocks.FIELD_BARRIER.get().defaultBlockState(),
                    () -> Blocks.POLISHED_DEEPSLATE_SLAB.defaultBlockState()));
            boolean evenWire = (x % 2 == 0);
            list.add(vanilla(x, 1, 0, evenWire ? "iron_bars" : "cobweb",
                    () -> evenWire ? Blocks.IRON_BARS.defaultBlockState() : Blocks.COBWEB.defaultBlockState()));
        }

        // Overlapping S-curve chicane barriers at z=2 (x=5..8) & z=4 (x=6..9) forcing slow zig-zag inspection
        for (int x = 5; x <= 8; x++) {
            list.add(facility(x, 0, 2, "field_barrier", Direction.SOUTH,
                    () -> MilitaryFacilityBlocks.FIELD_BARRIER.get().defaultBlockState(),
                    () -> Blocks.SMOOTH_STONE_SLAB.defaultBlockState()));
        }
        for (int x = 6; x <= 9; x++) {
            list.add(facility(x, 0, 4, "field_barrier", Direction.NORTH,
                    () -> MilitaryFacilityBlocks.FIELD_BARRIER.get().defaultBlockState(),
                    () -> Blocks.SMOOTH_STONE_SLAB.defaultBlockState()));
        }

        // Raised clearance boom-gate arm at y=2 (so infantry & vehicles pass under cleanly!) + control post at (5,0..1,1)
        list.add(vanilla(5, 0, 1, "yellow_concrete", () -> Blocks.YELLOW_CONCRETE.defaultBlockState()));
        list.add(vanilla(5, 1, 1, "polished_deepslate", () -> Blocks.POLISHED_DEEPSLATE.defaultBlockState()));
        for (int x = 5; x <= 9; x++) {
            boolean red = (x % 2 == 0);
            list.add(vanilla(x, 2, 0, red ? "red_concrete" : "white_concrete",
                    () -> red ? Blocks.RED_CONCRETE.defaultBlockState() : Blocks.WHITE_CONCRETE.defaultBlockState()));
        }

        // Twin flanked sandbagged MG firing nests (west x=0..3, east x=11..14, z=2..4; east crate/mast strictly clear of guardhouse z=4..6!)
        for (int baseX : new int[]{0, 11}) {
            for (int dx = 0; dx < 4; dx++) {
                list.add(facility(baseX + dx, 0, 2, "sandbag_cover", Direction.NORTH,
                        () -> MilitaryFacilityBlocks.SANDBAG_COVER.get().defaultBlockState(),
                        () -> Blocks.COBBLESTONE_WALL.defaultBlockState()));
                if (dx == 1 || dx == 2) {
                    list.add(vanilla(baseX + dx, 1, 2, "iron_bars", () -> Blocks.IRON_BARS.defaultBlockState()));
                }
            }
            list.add(facility(baseX, 0, 3, "sandbag_cover", Direction.WEST,
                    () -> MilitaryFacilityBlocks.SANDBAG_COVER.get().defaultBlockState(),
                    () -> Blocks.COBBLESTONE_WALL.defaultBlockState()));
            list.add(facility(baseX + 3, 0, 3, "sandbag_cover", Direction.EAST,
                    () -> MilitaryFacilityBlocks.SANDBAG_COVER.get().defaultBlockState(),
                    () -> Blocks.COBBLESTONE_WALL.defaultBlockState()));
            int crateZ = baseX == 0 ? 4 : 3;
            list.add(facility(baseX + 1, 0, crateZ, "military_crate", Direction.NORTH,
                    () -> MilitaryFacilityBlocks.MILITARY_CRATE.get().defaultBlockState(),
                    () -> Blocks.SPRUCE_PLANKS.defaultBlockState()));
            // Tall floodlight mast (west at (2,0..4,5), east at (14,0..4,4) clear of sandbag z=3, guardhouse x=11..13 & spire z=5!)
            int mastX = baseX == 0 ? 2 : 14;
            int mastZ = baseX == 0 ? 5 : 4;
            for (int y = 0; y <= 3; y++) {
                list.add(vanilla(mastX, y, mastZ, "iron_bars", () -> Blocks.IRON_BARS.defaultBlockState()));
            }
            list.add(facility(mastX, 4, mastZ, "military_searchlight", Direction.NORTH,
                    () -> MilitaryFacilityBlocks.MILITARY_SEARCHLIGHT.get().defaultBlockState(),
                    () -> Blocks.SEA_LANTERN.defaultBlockState()));
        }

        // Armored glass guardhouse inspection booth on east flank (x=11..13, z=4..6, y=0..3)
        for (int x = 11; x <= 13; x++) {
            for (int z = 4; z <= 6; z++) {
                boolean wall = (x == 11 || x == 13 || z == 4 || z == 6);
                boolean door = (x == 12 && z == 6);
                if (wall) {
                    for (int y = 0; y <= 2; y++) {
                        if (door && y <= 1) continue;
                        if (y == 1 && !door) {
                            list.add(vanilla(x, y, z, "gray_stained_glass", () -> Blocks.GRAY_STAINED_GLASS.defaultBlockState()));
                        } else {
                            list.add(vanilla(x, y, z, "polished_deepslate", () -> Blocks.POLISHED_DEEPSLATE.defaultBlockState()));
                        }
                    }
                }
                list.add(vanilla(x, 3, z, "smooth_stone_slab", () -> Blocks.SMOOTH_STONE_SLAB.defaultBlockState()));
            }
        }
        list.add(facility(12, 0, 5, "command_terminal", Direction.WEST,
                () -> MilitaryFacilityBlocks.COMMAND_TERMINAL.get().defaultBlockState(),
                () -> Blocks.POLISHED_DEEPSLATE.defaultBlockState()));

        // Steel lattice truss vehicle inspection gantry arch spanning x=4..10 at z=0 (pillars y=0..4, hazard lintel y=4, truss+lights y=5..6)
        for (int gx : new int[]{4, 10}) {
            for (int y = 0; y <= 4; y++) {
                boolean yStripe = (y == 1 || y == 3);
                list.add(vanilla(gx, y, 0, yStripe ? "yellow_concrete" : "polished_deepslate",
                        () -> yStripe ? Blocks.YELLOW_CONCRETE.defaultBlockState() : Blocks.POLISHED_DEEPSLATE.defaultBlockState()));
            }
            list.add(vanilla(gx, 0, 1, "deepslate_brick_wall", () -> Blocks.DEEPSLATE_BRICK_WALL.defaultBlockState()));
            list.add(vanilla(gx, 1, 1, "deepslate_brick_wall", () -> Blocks.DEEPSLATE_BRICK_WALL.defaultBlockState()));
        }
        for (int x = 4; x <= 10; x++) {
            // Yellow-black hazard clearance chevron beam at y=4
            boolean hazard = (x % 2 == 1);
            list.add(vanilla(x, 4, 0, hazard ? "yellow_concrete" : "black_concrete",
                    () -> hazard ? Blocks.YELLOW_CONCRETE.defaultBlockState() : Blocks.BLACK_CONCRETE.defaultBlockState()));
            // Overhead steel truss + red/green traffic clearance lamps + downward spotlights at y=5
            if (x == 5) {
                list.add(vanilla(x, 5, 0, "red_concrete", () -> Blocks.RED_CONCRETE.defaultBlockState()));
            } else if (x == 9) {
                list.add(vanilla(x, 5, 0, "lime_concrete", () -> Blocks.LIME_CONCRETE.defaultBlockState()));
            } else if (x == 7) {
                list.add(facility(x, 5, 0, "military_searchlight", Direction.NORTH,
                        () -> MilitaryFacilityBlocks.MILITARY_SEARCHLIGHT.get().defaultBlockState(),
                        () -> Blocks.SEA_LANTERN.defaultBlockState()));
            } else {
                list.add(vanilla(x, 5, 0, "iron_bars", () -> Blocks.IRON_BARS.defaultBlockState()));
            }
            if (x >= 5 && x <= 9) {
                list.add(vanilla(x, 6, 0, "polished_deepslate_slab", () -> Blocks.POLISHED_DEEPSLATE_SLAB.defaultBlockState()));
            }
        }
        // Rear tactical comms spire
        for (int y = 0; y <= 5; y++) {
            list.add(facility(14, y, 5, "communications_antenna", Direction.NORTH,
                    () -> MilitaryFacilityBlocks.COMMUNICATIONS_ANTENNA.get().defaultBlockState(),
                    () -> Blocks.IRON_BARS.defaultBlockState()));
        }
        return list;
    }

    /**
     * 2) Modular Military Trauma Field Hospital (17 x 13 x 8):
     *    Full tiled concrete foundation (ZERO soccer turf lines bleeding indoors!), external deepslate structural ribs,
     *    protruding decon entrance canopy + sandbag blast chicane, clerestory recessed glass, raised roof parapet,
     *    unmistakable aerial RED CROSS at y=4 (>=36 red_concrete blocks), rooftop HVAC & sterile triage interior.
     */
    private static List<BlockStep> buildFieldHospital() {
        var list = new ArrayList<BlockStep>();
        int w = 17, d = 13;
        int cx = w / 2, cz = d / 2;

        // Layer 0: Solid sterile floor pad across ENTIRE interior (kills green grass / white soccer line bleed!)
        for (int x = 1; x < w - 1; x++) {
            for (int z = 1; z < d - 1; z++) {
                boolean aisle = Math.abs(x - cx) <= 1 || Math.abs(z - cz) <= 1;
                list.add(vanilla(x, 0, z, aisle ? "polished_andesite" : "smooth_stone",
                        () -> aisle ? Blocks.POLISHED_ANDESITE.defaultBlockState() : Blocks.SMOOTH_STONE.defaultBlockState()));
            }
        }

        // Perimeter modular walls (y=0..3) with external dark structural pilasters & recessed clerestory glass bands
        for (int x = 0; x < w; x++) {
            for (int z = 0; z < d; z++) {
                boolean border = (x == 0 || x == w - 1 || z == 0 || z == d - 1);
                if (!border) continue;
                boolean doorN = (z == 0 && Math.abs(x - cx) <= 1);
                boolean doorS = (z == d - 1 && Math.abs(x - cx) <= 1);
                boolean doorW = (x == 0 && Math.abs(z - cz) <= 1);
                boolean doorE = (x == w - 1 && Math.abs(z - cz) <= 1);
                boolean anyDoor = doorN || doorS || doorW || doorE;
                boolean rib = (x == 0 || x == 4 || x == 12 || x == w - 1) && (z == 0 || z == d - 1)
                        || (z == 0 || z == 4 || z == 8 || z == d - 1) && (x == 0 || x == w - 1);

                for (int y = 0; y <= 3; y++) {
                    if (anyDoor && y <= 2) {
                        if (y == 0) {
                            // Hazard entrance threshold strip
                            boolean yel = ((x + z) % 2 == 0);
                            list.add(vanilla(x, 0, z, yel ? "yellow_concrete" : "gray_concrete",
                                    () -> yel ? Blocks.YELLOW_CONCRETE.defaultBlockState() : Blocks.GRAY_CONCRETE.defaultBlockState()));
                        }
                        continue;
                    }
                    boolean clerestory = (y == 2) && !anyDoor && !rib;
                    if (clerestory) {
                        list.add(vanilla(x, y, z, "light_blue_stained_glass", () -> Blocks.LIGHT_BLUE_STAINED_GLASS.defaultBlockState()));
                    } else if (rib) {
                        boolean baseY = (y == 0);
                        list.add(vanilla(x, y, z, baseY ? "polished_deepslate" : "gray_concrete",
                                () -> baseY ? Blocks.POLISHED_DEEPSLATE.defaultBlockState() : Blocks.GRAY_CONCRETE.defaultBlockState()));
                    } else if (y == 0) {
                        list.add(vanilla(x, y, z, "light_gray_concrete", () -> Blocks.LIGHT_GRAY_CONCRETE.defaultBlockState()));
                    } else if (y == 3 && anyDoor) {
                        list.add(vanilla(x, y, z, "red_concrete", () -> Blocks.RED_CONCRETE.defaultBlockState()));
                    } else {
                        list.add(vanilla(x, y, z, "white_concrete", () -> Blocks.WHITE_CONCRETE.defaultBlockState()));
                    }
                }
            }
        }

        // Interior elevated field cots (y=1 on tiled floor!), privacy dividers, IV stands, triage terminal & sterile ceiling lights
        for (int bx : new int[]{2, 5, 11, 14}) {
            for (int bz : new int[]{2, 9}) {
                list.add(vanilla(bx, 1, bz, "white_wool", () -> Blocks.WHITE_WOOL.defaultBlockState()));
                list.add(vanilla(bx, 1, bz + 1, "red_wool", () -> Blocks.RED_WOOL.defaultBlockState()));
                list.add(vanilla(bx + (bx < cx ? 1 : -1), 1, bz, "iron_bars", () -> Blocks.IRON_BARS.defaultBlockState()));
            }
        }
        // Privacy glass/iron dividers separating East & West wards
        for (int z : new int[]{2, 3, 9, 10}) {
            list.add(vanilla(4, 1, z, "white_stained_glass_pane", () -> Blocks.WHITE_STAINED_GLASS_PANE.defaultBlockState()));
            list.add(vanilla(12, 1, z, "white_stained_glass_pane", () -> Blocks.WHITE_STAINED_GLASS_PANE.defaultBlockState()));
        }
        // Central triage nursing station (y=1)
        list.add(facility(cx, 1, cz, "command_terminal", Direction.NORTH,
                () -> MilitaryFacilityBlocks.COMMAND_TERMINAL.get().defaultBlockState(),
                () -> Blocks.POLISHED_DEEPSLATE.defaultBlockState()));
        list.add(facility(cx - 2, 1, cz, "military_crate", Direction.NORTH,
                () -> MilitaryFacilityBlocks.MILITARY_CRATE.get().defaultBlockState(),
                () -> Blocks.SPRUCE_PLANKS.defaultBlockState()));
        list.add(facility(cx + 2, 1, cz, "military_crate", Direction.NORTH,
                () -> MilitaryFacilityBlocks.MILITARY_CRATE.get().defaultBlockState(),
                () -> Blocks.SPRUCE_PLANKS.defaultBlockState()));

        // Layer 4: Crisp White Roof Deck with bold unmistakable RED CROSS emblem (>=36 blocks!) + sterile corner skylights
        for (int x = 0; x < w; x++) {
            for (int z = 0; z < d; z++) {
                boolean cross = (Math.abs(x - cx) <= 1 && Math.abs(z - cz) <= 5)
                        || (Math.abs(z - cz) <= 1 && Math.abs(x - cx) <= 5);
                if (cross) {
                    list.add(vanilla(x, 4, z, "red_concrete", () -> Blocks.RED_CONCRETE.defaultBlockState()));
                } else if ((x == 3 || x == w - 4) && (z == 3 || z == d - 4)) {
                    list.add(vanilla(x, 4, z, "sea_lantern", () -> Blocks.SEA_LANTERN.defaultBlockState()));
                } else {
                    list.add(vanilla(x, 4, z, "white_concrete", () -> Blocks.WHITE_CONCRETE.defaultBlockState()));
                }
            }
        }

        // Layer 5: Raised beveled roof parapet trim + rooftop HVAC chiller units + searchlights + twin comms masts!
        for (int x = 0; x < w; x++) {
            list.add(vanilla(x, 5, 0, "smooth_stone_slab", () -> Blocks.SMOOTH_STONE_SLAB.defaultBlockState()));
            list.add(vanilla(x, 5, d - 1, "smooth_stone_slab", () -> Blocks.SMOOTH_STONE_SLAB.defaultBlockState()));
        }
        for (int z = 1; z < d - 1; z++) {
            list.add(vanilla(0, 5, z, "smooth_stone_slab", () -> Blocks.SMOOTH_STONE_SLAB.defaultBlockState()));
            list.add(vanilla(w - 1, 5, z, "smooth_stone_slab", () -> Blocks.SMOOTH_STONE_SLAB.defaultBlockState()));
        }
        // Rooftop HVAC mechanical skids (NW & SE pads)
        for (int hx : new int[]{2, 3}) {
            list.add(vanilla(hx, 5, 2, "iron_block", () -> Blocks.IRON_BLOCK.defaultBlockState()));
            list.add(vanilla(hx, 6, 2, "iron_trapdoor", () -> Blocks.IRON_TRAPDOOR.defaultBlockState()));
        }
        for (int hx : new int[]{w - 4, w - 3}) {
            list.add(vanilla(hx, 5, d - 3, "iron_block", () -> Blocks.IRON_BLOCK.defaultBlockState()));
            list.add(vanilla(hx, 6, d - 3, "iron_trapdoor", () -> Blocks.IRON_TRAPDOOR.defaultBlockState()));
        }
        list.add(facility(1, 5, 1, "military_searchlight", Direction.NORTH,
                () -> MilitaryFacilityBlocks.MILITARY_SEARCHLIGHT.get().defaultBlockState(),
                () -> Blocks.SEA_LANTERN.defaultBlockState()));
        list.add(facility(w - 2, 5, d - 2, "military_searchlight", Direction.SOUTH,
                () -> MilitaryFacilityBlocks.MILITARY_SEARCHLIGHT.get().defaultBlockState(),
                () -> Blocks.SEA_LANTERN.defaultBlockState()));
        for (int y = 5; y <= 7; y++) {
            list.add(facility(w - 2, y, 1, "communications_antenna", Direction.NORTH,
                    () -> MilitaryFacilityBlocks.COMMUNICATIONS_ANTENNA.get().defaultBlockState(),
                    () -> Blocks.IRON_BARS.defaultBlockState()));
        }
        return list;
    }

    /**
     * 3) Upgraded Military Evacuation Tent Camp (21 x 15 x 7):
     *    Eliminates blocky stone-coffin walls! Uses raised dark-oak duckboard floors, true olive-drab pitched A-frame
     *    canvas tents with angled stair eaves, wooden/iron external frame poles, chain guy-ropes, interior lanterns & cots,
     *    gravel central supply walkway, Hesco sandbag barriers, diesel generator skid & 4 corner camp light towers.
     */
    private static List<BlockStep> buildEvacTentCamp() {
        var list = new ArrayList<BlockStep>();

        // Gravel triage avenue down center (x=9..11, z=0..14) & cross aisle (z=6..8, x=0..20)
        for (int z = 0; z < 15; z++) {
            for (int x = 9; x <= 11; x++) {
                list.add(vanilla(x, 0, z, "gravel", () -> Blocks.GRAVEL.defaultBlockState()));
            }
        }
        for (int x = 0; x < 21; x++) {
            for (int z = 6; z <= 8; z++) {
                list.add(vanilla(x, 0, z, "gravel", () -> Blocks.GRAVEL.defaultBlockState()));
            }
        }

        // Four pitched olive-drab military GP-Medium canvas tents arranged in clean 2x2 grid
        int[][] tentOrigins = {{1, 1}, {12, 1}, {1, 9}, {12, 9}};
        for (int[] t : tentOrigins) {
            int ox = t[0], oz = t[1];
            // Tent footprint: 8 wide (dx=0..7) x 5 deep (dz=0..4)
            for (int dx = 0; dx < 8; dx++) {
                for (int dz = 0; dz < 5; dz++) {
                    boolean endWall = (dx == 0 || dx == 7);
                    boolean sideWall = (dz == 0 || dz == 4);
                    boolean corner = endWall && sideWall;
                    boolean door = (dx == 0 && dz == 2) || (dx == 7 && dz == 2);

                    // Full solid wooden duckboard floor (y=0 inside tent -> cots & standing lantern sit flush with 0 floating!)
                    if (!endWall && !sideWall) {
                        list.add(vanilla(ox + dx, 0, oz + dz, "spruce_planks", () -> Blocks.SPRUCE_PLANKS.defaultBlockState()));
                    }
                    // External wooden/steel corner tent poles + olive-drab canvas walls (full 2.0m standing headroom above y=0 floor!)
                    if (corner) {
                        list.add(vanilla(ox + dx, 0, oz + dz, "spruce_fence", () -> Blocks.SPRUCE_FENCE.defaultBlockState()));
                        list.add(vanilla(ox + dx, 1, oz + dz, "spruce_fence", () -> Blocks.SPRUCE_FENCE.defaultBlockState()));
                        list.add(vanilla(ox + dx, 2, oz + dz, "spruce_fence", () -> Blocks.SPRUCE_FENCE.defaultBlockState()));
                    } else if ((endWall || sideWall) && !door) {
                        // Low khaki base skirt (y=0) + 2-block-tall olive canvas side wall (y=1..2)
                        list.add(vanilla(ox + dx, 0, oz + dz, "green_terracotta", () -> Blocks.GREEN_TERRACOTTA.defaultBlockState()));
                        list.add(vanilla(ox + dx, 1, oz + dz, "green_wool", () -> Blocks.GREEN_WOOL.defaultBlockState()));
                        list.add(vanilla(ox + dx, 2, oz + dz, "green_wool", () -> Blocks.GREEN_WOOL.defaultBlockState()));
                    }
                    // Angled A-frame pitched canvas roof at y=3..5 (leaves y=1..2 = 2.0m clear interior headroom & doorway!)
                    if (dz == 0) {
                        list.add(stairs(ox + dx, 3, oz + dz, "spruce_stairs", Direction.SOUTH, () -> Blocks.SPRUCE_STAIRS.defaultBlockState()));
                    } else if (dz == 4) {
                        list.add(stairs(ox + dx, 3, oz + dz, "spruce_stairs", Direction.NORTH, () -> Blocks.SPRUCE_STAIRS.defaultBlockState()));
                    } else if (dz >= 1 && dz <= 3) {
                        list.add(vanilla(ox + dx, 3, oz + dz, "green_wool", () -> Blocks.GREEN_WOOL.defaultBlockState()));
                        if (dz == 2) {
                            list.add(vanilla(ox + dx, 4, oz + dz, "green_wool", () -> Blocks.GREEN_WOOL.defaultBlockState()));
                            list.add(vanilla(ox + dx, 5, oz + dz, "green_carpet", () -> Blocks.GREEN_CARPET.defaultBlockState()));
                        }
                    }
                }
            }
            // Interior field cots & standing warm floor lantern directly on full spruce_planks (100% canSurvive safe!)
            list.add(vanilla(ox + 2, 1, oz + 1, "white_wool", () -> Blocks.WHITE_WOOL.defaultBlockState()));
            list.add(vanilla(ox + 5, 1, oz + 1, "white_wool", () -> Blocks.WHITE_WOOL.defaultBlockState()));
            list.add(vanilla(ox + 2, 1, oz + 3, "white_wool", () -> Blocks.WHITE_WOOL.defaultBlockState()));
            list.add(vanilla(ox + 5, 1, oz + 3, "white_wool", () -> Blocks.WHITE_WOOL.defaultBlockState()));
            list.add(vanilla(ox + 4, 1, oz + 2, "lantern", () -> Blocks.LANTERN.defaultBlockState()));
        }

        // Central diesel generator skid, ration crates, command terminal & Hesco sandbag check barriers
        list.add(vanilla(10, 0, 7, "polished_blackstone", () -> Blocks.POLISHED_BLACKSTONE.defaultBlockState()));
        list.add(vanilla(10, 1, 7, "iron_bars", () -> Blocks.IRON_BARS.defaultBlockState()));
        list.add(facility(9, 0, 7, "military_crate", Direction.NORTH,
                () -> MilitaryFacilityBlocks.MILITARY_CRATE.get().defaultBlockState(),
                () -> Blocks.SPRUCE_PLANKS.defaultBlockState()));
        list.add(facility(11, 0, 7, "command_terminal", Direction.NORTH,
                () -> MilitaryFacilityBlocks.COMMAND_TERMINAL.get().defaultBlockState(),
                () -> Blocks.POLISHED_DEEPSLATE.defaultBlockState()));
        list.add(facility(9, 0, 6, "sandbag_cover", Direction.NORTH,
                () -> MilitaryFacilityBlocks.SANDBAG_COVER.get().defaultBlockState(),
                () -> Blocks.COBBLESTONE_WALL.defaultBlockState()));
        list.add(facility(11, 0, 8, "sandbag_cover", Direction.SOUTH,
                () -> MilitaryFacilityBlocks.SANDBAG_COVER.get().defaultBlockState(),
                () -> Blocks.COBBLESTONE_WALL.defaultBlockState()));

        // Four tall corner camp portable floodlight masts
        for (int[] lp : new int[][]{{0, 0}, {20, 0}, {0, 14}, {20, 14}}) {
            for (int y = 0; y <= 3; y++) {
                list.add(vanilla(lp[0], y, lp[1], "iron_bars", () -> Blocks.IRON_BARS.defaultBlockState()));
            }
            list.add(facility(lp[0], 4, lp[1], "military_searchlight", lp[1] == 0 ? Direction.SOUTH : Direction.NORTH,
                    () -> MilitaryFacilityBlocks.MILITARY_SEARCHLIGHT.get().defaultBlockState(),
                    () -> Blocks.SEA_LANTERN.defaultBlockState()));
        }
        return list;
    }

    /**
     * 4) Hardened Dual-Tier Sloped-Armor Heavy MG Bunker Watchtower (11 x 11 x 12):
     *    45-deg sloped lower glacis apron, outer razor wire & dragon's teeth, wide 3-block horizontal firing slits
     *    with sandbag sills & protruding iron-bar MG barrels on ALL THREE combat faces (N/E/W!), yellow-black hazard
     *    stripes on rear blast door, cantilevered reinforced concrete blast eyebrow canopy over upper sandbagged
     *    observation parapet, ladder at (6, 0..4, 7) backed by solid wall (6, 0..4, 8), roof searchlight & comms spire.
     */
    private static List<BlockStep> buildMgBunkerTower() {
        var list = new ArrayList<BlockStep>();

        // Outer anti-horde dragon's teeth + concertina barbed wire perimeter (x=0,10 / z=0,10)
        for (int i : new int[]{0, 1, 9, 10}) {
            list.add(facility(i, 0, 0, "field_barrier", Direction.NORTH,
                    () -> MilitaryFacilityBlocks.FIELD_BARRIER.get().defaultBlockState(),
                    () -> Blocks.SMOOTH_STONE_SLAB.defaultBlockState()));
            list.add(facility(i, 0, 10, "field_barrier", Direction.SOUTH,
                    () -> MilitaryFacilityBlocks.FIELD_BARRIER.get().defaultBlockState(),
                    () -> Blocks.SMOOTH_STONE_SLAB.defaultBlockState()));
        }
        for (int i = 2; i <= 8; i += 2) {
            list.add(vanilla(i, 0, 0, "cobweb", () -> Blocks.COBWEB.defaultBlockState()));
            list.add(vanilla(0, 0, i, "iron_bars", () -> Blocks.IRON_BARS.defaultBlockState()));
            list.add(vanilla(10, 0, i, "iron_bars", () -> Blocks.IRON_BARS.defaultBlockState()));
        }

        // 45-degree sloped lower armored glacis skirt ringing the 7x7 bunker core (x=1..9, z=1..9 at y=0)
        for (int x = 2; x <= 8; x++) {
            list.add(stairs(x, 0, 1, "deepslate_tile_stairs", Direction.SOUTH, () -> Blocks.DEEPSLATE_TILE_STAIRS.defaultBlockState()));
            if (x != 5) {
                list.add(stairs(x, 0, 9, "deepslate_tile_stairs", Direction.NORTH, () -> Blocks.DEEPSLATE_TILE_STAIRS.defaultBlockState()));
            }
        }
        for (int z = 2; z <= 8; z++) {
            list.add(stairs(1, 0, z, "deepslate_tile_stairs", Direction.EAST, () -> Blocks.DEEPSLATE_TILE_STAIRS.defaultBlockState()));
            list.add(stairs(9, 0, z, "deepslate_tile_stairs", Direction.WEST, () -> Blocks.DEEPSLATE_TILE_STAIRS.defaultBlockState()));
        }

        // Core 7x7 reinforced concrete/deepslate bunker (x=2..8, z=2..8, y=0..4) with solid floor & 3-sided wide MG firing slits
        for (int x = 2; x <= 8; x++) {
            for (int z = 2; z <= 8; z++) {
                boolean wall = (x == 2 || x == 8 || z == 2 || z == 8);
                boolean corner = (x == 2 || x == 8) && (z == 2 || z == 8);
                boolean rearDoor = (z == 8 && x == 5);
                if (!wall) {
                    list.add(vanilla(x, 0, z, "polished_andesite", () -> Blocks.POLISHED_ANDESITE.defaultBlockState()));
                } else {
                    for (int y = 0; y <= 3; y++) {
                        if (rearDoor && y <= 2) continue;
                        if (rearDoor && y == 3) {
                            // Yellow blast door lintel warning at (5,3,8) — preserves full 2.0m walk-in doorway above y=0 floor!
                            list.add(vanilla(x, 3, z, "yellow_concrete", () -> Blocks.YELLOW_CONCRETE.defaultBlockState()));
                            continue;
                        }
                        // Wide horizontal 3-block MG firing slits at y=2 on North/East/West walls + South flank slit!
                        boolean slitN = (z == 2 && x >= 4 && x <= 6);
                        boolean slitW = (x == 2 && z >= 4 && z <= 6);
                        boolean slitE = (x == 8 && z >= 4 && z <= 6);
                        boolean firingSlit = (y == 2) && (slitN || slitW || slitE);
                        if (firingSlit) {
                            // Center heavy MG gun barrel protruding from firing embrasure
                            if ((slitN && x == 5) || (slitW && z == 5) || (slitE && z == 5)) {
                                list.add(vanilla(x, y, z, "iron_bars", () -> Blocks.IRON_BARS.defaultBlockState()));
                            }
                            continue;
                        }
                        // Yellow-black caution stripes flanking left side of rear blast doorway (x=4 at z=8, y=0..1; x=6 stays solid ladder backing!)
                        if (z == 8 && x == 4 && y <= 1) {
                            boolean y0 = (y == 0);
                            list.add(vanilla(x, y, z, y0 ? "yellow_concrete" : "black_concrete",
                                    () -> y0 ? Blocks.YELLOW_CONCRETE.defaultBlockState() : Blocks.BLACK_CONCRETE.defaultBlockState()));
                            continue;
                        }
                        int yy = y;
                        boolean darkBand = (yy == 0 || yy == 3 || corner);
                        list.add(vanilla(x, yy, z, darkBand ? "polished_deepslate" : "gray_concrete",
                                () -> darkBand ? Blocks.POLISHED_DEEPSLATE.defaultBlockState() : Blocks.GRAY_CONCRETE.defaultBlockState()));
                    }
                }
                // Reinforced concrete roof deck at y=4 (leave interior ladder hatch at x=6, z=7 backed by solid wall x=6, z=8!)
                if (!(x == 6 && z == 7)) {
                    list.add(vanilla(x, 4, z, "polished_deepslate", () -> Blocks.POLISHED_DEEPSLATE.defaultBlockState()));
                }
            }
        }

        // Interior ammo crates, tactical terminal, ceiling lamp & wall-supported ladder climb shaft (x=6, y=1..4, z=7 above solid y=0 floor!)
        list.add(facility(3, 1, 3, "military_crate", Direction.SOUTH,
                () -> MilitaryFacilityBlocks.MILITARY_CRATE.get().defaultBlockState(),
                () -> Blocks.SPRUCE_PLANKS.defaultBlockState()));
        list.add(facility(7, 1, 3, "command_terminal", Direction.SOUTH,
                () -> MilitaryFacilityBlocks.COMMAND_TERMINAL.get().defaultBlockState(),
                () -> Blocks.POLISHED_DEEPSLATE.defaultBlockState()));
        list.add(vanilla(5, 3, 5, "sea_lantern", () -> Blocks.SEA_LANTERN.defaultBlockState()));
        for (int y = 1; y <= 4; y++) {
            list.add(vanilla(6, y, 7, "ladder",
                    () -> Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.NORTH)));
        }

        // Upper observation fighting deck (y=5 sandbags + y=5..7 corner steel pillars + y=8 cantilevered armored blast canopy!)
        for (int x = 2; x <= 8; x++) {
            for (int z = 2; z <= 8; z++) {
                boolean wall = (x == 2 || x == 8 || z == 2 || z == 8);
                boolean corner = (x == 2 || x == 8) && (z == 2 || z == 8);
                if (corner) {
                    list.add(vanilla(x, 5, z, "polished_deepslate", () -> Blocks.POLISHED_DEEPSLATE.defaultBlockState()));
                    list.add(vanilla(x, 6, z, "iron_bars", () -> Blocks.IRON_BARS.defaultBlockState()));
                    list.add(vanilla(x, 7, z, "polished_deepslate", () -> Blocks.POLISHED_DEEPSLATE.defaultBlockState()));
                } else if (wall) {
                    Direction face = z == 2 ? Direction.NORTH : z == 8 ? Direction.SOUTH : x == 2 ? Direction.WEST : Direction.EAST;
                    list.add(facility(x, 5, z, "sandbag_cover", face,
                            () -> MilitaryFacilityBlocks.SANDBAG_COVER.get().defaultBlockState(),
                            () -> Blocks.COBBLESTONE_WALL.defaultBlockState()));
                }
            }
        }
        // Cantilevered overhanging reinforced blast roof canopy (x=1..9, z=1..9 at y=8) leaving shaded 360-deg firing slit at y=6..7!
        for (int x = 1; x <= 9; x++) {
            for (int z = 1; z <= 9; z++) {
                boolean rim = (x == 1 || x == 9 || z == 1 || z == 9);
                list.add(vanilla(x, 8, z, rim ? "polished_deepslate_slab" : "deepslate_tiles",
                        () -> rim ? Blocks.POLISHED_DEEPSLATE_SLAB.defaultBlockState() : Blocks.DEEPSLATE_TILES.defaultBlockState()));
            }
        }
        // Elevated roof searchlight turret, moss camo-net patch & tall tactical comms spire
        list.add(facility(5, 9, 3, "military_searchlight", Direction.NORTH,
                () -> MilitaryFacilityBlocks.MILITARY_SEARCHLIGHT.get().defaultBlockState(),
                () -> Blocks.SEA_LANTERN.defaultBlockState()));
        list.add(vanilla(3, 9, 4, "moss_carpet", () -> Blocks.MOSS_CARPET.defaultBlockState()));
        list.add(vanilla(4, 9, 4, "moss_carpet", () -> Blocks.MOSS_CARPET.defaultBlockState()));
        // Tall tactical comms spire standing solidly on top of y=8 roof deck (y=9..11, zero floating & zero roof punching!)
        for (int y = 9; y <= 11; y++) {
            list.add(facility(7, y, 7, "communications_antenna", Direction.NORTH,
                    () -> MilitaryFacilityBlocks.COMMUNICATIONS_ANTENNA.get().defaultBlockState(),
                    () -> Blocks.IRON_BARS.defaultBlockState()));
        }
        return list;
    }

    /**
     * 5) NEW R12 Blackwatch High-Security Dark-Red Bio-Containment Outpost (15 x 15 x 11):
     *    Signature Blackwatch obsidian-blackstone stealth-faceted armor + crimson red-nether-brick & red concrete accent
     *    bands, UV cyan bio-decontamination airlock entrance, sloped hexagonal autocannon pillbox with crimson-framed
     *    firing visors, rooftop Switchblade/MQ-9 drone launch pad with red-yellow hazard perimeter & towering viral radar spire!
     */
    private static List<BlockStep> buildBlackwatchOutpost() {
        var list = new ArrayList<BlockStep>();

        // Outer security perimeter: corner blackstone dragon's teeth + razor wire + crimson hazard beacons
        for (int i = 0; i < 15; i++) {
            if (i >= 5 && i <= 9) continue; // Front & rear entry gates
            if (i % 2 == 0) {
                list.add(facility(i, 0, 0, "field_barrier", Direction.NORTH,
                        () -> MilitaryFacilityBlocks.FIELD_BARRIER.get().defaultBlockState(),
                        () -> Blocks.POLISHED_BLACKSTONE_SLAB.defaultBlockState()));
                list.add(facility(i, 0, 14, "field_barrier", Direction.SOUTH,
                        () -> MilitaryFacilityBlocks.FIELD_BARRIER.get().defaultBlockState(),
                        () -> Blocks.POLISHED_BLACKSTONE_SLAB.defaultBlockState()));
            } else {
                list.add(vanilla(i, 0, 0, "iron_bars", () -> Blocks.IRON_BARS.defaultBlockState()));
                list.add(vanilla(i, 0, 14, "iron_bars", () -> Blocks.IRON_BARS.defaultBlockState()));
            }
        }
        for (int z = 2; z <= 12; z += 2) {
            list.add(vanilla(0, 0, z, "iron_bars", () -> Blocks.IRON_BARS.defaultBlockState()));
            list.add(vanilla(14, 0, z, "iron_bars", () -> Blocks.IRON_BARS.defaultBlockState()));
            if (z == 4 || z == 10) {
                list.add(vanilla(0, 1, z, "cobweb", () -> Blocks.COBWEB.defaultBlockState()));
                list.add(vanilla(14, 1, z, "cobweb", () -> Blocks.COBWEB.defaultBlockState()));
            }
        }

        // Front UV Bio-Decontamination Airlock Gantry (x=5..9, z=0..2, y=0..4)
        for (int x = 5; x <= 9; x++) {
            boolean haz = (x % 2 == 1);
            list.add(vanilla(x, 0, 1, haz ? "yellow_concrete" : "black_concrete",
                    () -> haz ? Blocks.YELLOW_CONCRETE.defaultBlockState() : Blocks.BLACK_CONCRETE.defaultBlockState()));
            boolean centerLantern = (x == 7);
            list.add(vanilla(x, 3, 1, centerLantern ? "sea_lantern" : "red_nether_bricks",
                    () -> centerLantern ? Blocks.SEA_LANTERN.defaultBlockState() : Blocks.RED_NETHER_BRICKS.defaultBlockState()));
            list.add(vanilla(x, 4, 1, "polished_blackstone_slab", () -> Blocks.POLISHED_BLACKSTONE_SLAB.defaultBlockState()));
        }
        for (int gx : new int[]{5, 9}) {
            for (int y = 0; y <= 3; y++) {
                boolean deconGlass = (y == 2);
                list.add(vanilla(gx, y, 1, deconGlass ? "cyan_stained_glass" : "polished_blackstone",
                        () -> deconGlass ? Blocks.CYAN_STAINED_GLASS.defaultBlockState() : Blocks.POLISHED_BLACKSTONE.defaultBlockState()));
            }
        }

        // 45-degree sloped obsidian glacis apron strictly flush against non-chamfered core walls (x=4..10, z=4..10)
        for (int x = 4; x <= 10; x++) {
            if (x < 6 || x > 8) {
                list.add(stairs(x, 0, 2, "polished_blackstone_stairs", Direction.SOUTH, () -> Blocks.POLISHED_BLACKSTONE_STAIRS.defaultBlockState()));
                list.add(stairs(x, 0, 12, "polished_blackstone_stairs", Direction.NORTH, () -> Blocks.POLISHED_BLACKSTONE_STAIRS.defaultBlockState()));
            }
        }
        for (int z = 4; z <= 10; z++) {
            list.add(stairs(2, 0, z, "polished_blackstone_stairs", Direction.EAST, () -> Blocks.POLISHED_BLACKSTONE_STAIRS.defaultBlockState()));
            list.add(stairs(12, 0, z, "polished_blackstone_stairs", Direction.WEST, () -> Blocks.POLISHED_BLACKSTONE_STAIRS.defaultBlockState()));
        }

        // Core 9x9 Chamfered Obsidian-Crimson Fortified Viro-Command Bunker (x=3..11, z=3..11, y=0..5)
        for (int x = 3; x <= 11; x++) {
            for (int z = 3; z <= 11; z++) {
                boolean chamferCorner = (x == 3 || x == 11) && (z == 3 || z == 11);
                if (chamferCorner) continue; // Chamfered octagonal stealth silhouette!
                boolean wall = (x == 3 || x == 11 || z == 3 || z == 11)
                        || ((x == 4 || x == 10) && (z == 4 || z == 10));
                boolean frontDoor = (z == 3 && x == 7);
                boolean rearDoor = (z == 11 && x == 7);

                if (!wall) {
                    list.add(vanilla(x, 0, z, "polished_blackstone", () -> Blocks.POLISHED_BLACKSTONE.defaultBlockState()));
                } else {
                    for (int y = 0; y <= 4; y++) {
                        if ((frontDoor || rearDoor) && y <= 2) continue;
                        // Wide crimson-framed autocannon firing visors at y=2 on West/East & flanks
                        boolean slitW = (x == 3 && z >= 6 && z <= 8);
                        boolean slitE = (x == 11 && z >= 6 && z <= 8);
                        boolean slitN = (z == 3 && (x == 5 || x == 9));
                        if (y == 2 && (slitW || slitE || slitN)) {
                            if ((slitW && z == 7) || (slitE && z == 7)) {
                                list.add(vanilla(x, y, z, "iron_bars", () -> Blocks.IRON_BARS.defaultBlockState()));
                            }
                            continue;
                        }
                        // Signature Blackwatch horizontal crimson tactical stripe at y=3!
                        if (y == 3) {
                            boolean redAccent = ((x + z) % 3 == 0);
                            list.add(vanilla(x, y, z, redAccent ? "red_concrete" : "red_nether_bricks",
                                    () -> redAccent ? Blocks.RED_CONCRETE.defaultBlockState() : Blocks.RED_NETHER_BRICKS.defaultBlockState()));
                        } else {
                            int yy = y;
                            list.add(vanilla(x, yy, z, (yy == 0 || yy == 4) ? "polished_blackstone" : "polished_blackstone_bricks",
                                    () -> (yy == 0 || yy == 4) ? Blocks.POLISHED_BLACKSTONE.defaultBlockState() : Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState()));
                        }
                    }
                }
                // Reinforced Roof / Drone Launch Helipad Deck at y=5 (leave interior ladder hatch at x=8, z=10 backed by solid wall x=8, z=11!)
                if (!(x == 8 && z == 10)) {
                    boolean padEdge = (x == 4 || x == 10 || z == 4 || z == 10);
                    boolean padCross = (x == 7 && z >= 5 && z <= 9) || (z == 7 && x >= 5 && x <= 9);
                    String tag = padCross ? "red_concrete" : padEdge ? "yellow_concrete" : "black_concrete";
                    list.add(vanilla(x, 5, z, tag, () -> padCross ? Blocks.RED_CONCRETE.defaultBlockState()
                            : padEdge ? Blocks.YELLOW_CONCRETE.defaultBlockState() : Blocks.BLACK_CONCRETE.defaultBlockState()));
                }
            }
        }

        // Interior Viro-Command tactical room: twin terminals, containment cyan core, ammo crates & solid-backed ladder at (8, 1..5, 10) above y=0 floor
        list.add(facility(5, 1, 5, "command_terminal", Direction.SOUTH,
                () -> MilitaryFacilityBlocks.COMMAND_TERMINAL.get().defaultBlockState(),
                () -> Blocks.POLISHED_BLACKSTONE.defaultBlockState()));
        list.add(facility(9, 1, 5, "command_terminal", Direction.SOUTH,
                () -> MilitaryFacilityBlocks.COMMAND_TERMINAL.get().defaultBlockState(),
                () -> Blocks.POLISHED_BLACKSTONE.defaultBlockState()));
        list.add(facility(5, 1, 9, "military_crate", Direction.NORTH,
                () -> MilitaryFacilityBlocks.MILITARY_CRATE.get().defaultBlockState(),
                () -> Blocks.SPRUCE_PLANKS.defaultBlockState()));
        list.add(vanilla(7, 1, 7, "sea_lantern", () -> Blocks.SEA_LANTERN.defaultBlockState()));
        list.add(vanilla(7, 2, 7, "cyan_stained_glass", () -> Blocks.CYAN_STAINED_GLASS.defaultBlockState()));
        for (int y = 1; y <= 5; y++) {
            list.add(vanilla(8, y, 10, "ladder",
                    () -> Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.NORTH)));
        }

        // Upper Rooftop Blackwatch Parapet, Downward Searchlights & Towering Viral-Sensor Radar Mast (y=6..10)
        for (int x : new int[]{4, 10}) {
            for (int z : new int[]{4, 10}) {
                list.add(vanilla(x, 6, z, "polished_blackstone", () -> Blocks.POLISHED_BLACKSTONE.defaultBlockState()));
                list.add(vanilla(x, 7, z, "red_stained_glass", () -> Blocks.RED_STAINED_GLASS.defaultBlockState()));
            }
        }
        list.add(facility(7, 6, 4, "military_searchlight", Direction.NORTH,
                () -> MilitaryFacilityBlocks.MILITARY_SEARCHLIGHT.get().defaultBlockState(),
                () -> Blocks.SEA_LANTERN.defaultBlockState()));
        list.add(facility(4, 6, 7, "military_searchlight", Direction.WEST,
                () -> MilitaryFacilityBlocks.MILITARY_SEARCHLIGHT.get().defaultBlockState(),
                () -> Blocks.SEA_LANTERN.defaultBlockState()));
        list.add(facility(10, 6, 7, "military_searchlight", Direction.EAST,
                () -> MilitaryFacilityBlocks.MILITARY_SEARCHLIGHT.get().defaultBlockState(),
                () -> Blocks.SEA_LANTERN.defaultBlockState()));

        // Black-steel viral radar spire inset at (9, 6..10, 9) — preserves 4-corner rooftop red beacon symmetry!
        for (int y = 6; y <= 9; y++) {
            list.add(facility(9, y, 9, "communications_antenna", Direction.NORTH,
                    () -> MilitaryFacilityBlocks.COMMUNICATIONS_ANTENNA.get().defaultBlockState(),
                    () -> Blocks.IRON_BARS.defaultBlockState()));
        }
        list.add(vanilla(9, 10, 9, "redstone_block", () -> Blocks.REDSTONE_BLOCK.defaultBlockState()));
        return list;
    }

    /**
     * 6) Reinforced Army / Blackwatch Forward Modular Barracks (15 x 13 x 9):
     *    Sandbagged muster porch (z=0, wide open center x=5..9), full concrete interior deck (zero grass bleed),
     *    6 soldier bunk bays, armory weapon/ammo crates, duty sergeant muster terminal, armored tinted windows,
     *    rooftop muster chevron deck, corner sandbag watch-nests, searchlights & comms spire.
     */
    private static List<BlockStep> buildMilitaryBarracks() {
        var list = new ArrayList<BlockStep>();
        int w = 15, d = 13;
        int cx = 7, cz = 6;

        // Front sandbagged muster apron on flanks (z=0, x=1..4 & x=10..13; leaves x=5..9 wide open for troop muster & guards!)
        for (int x : new int[]{1, 2, 3, 4, 10, 11, 12, 13}) {
            list.add(facility(x, 0, 0, "sandbag_cover", Direction.NORTH,
                    () -> MilitaryFacilityBlocks.SANDBAG_COVER.get().defaultBlockState(),
                    () -> Blocks.COBBLESTONE_WALL.defaultBlockState()));
            if (x == 2 || x == 12) {
                list.add(vanilla(x, 1, 0, "iron_bars", () -> Blocks.IRON_BARS.defaultBlockState()));
            }
        }
        // Rear corner tactical bollards (z=12)
        for (int x : new int[]{1, 2, 12, 13}) {
            list.add(facility(x, 0, 12, "field_barrier", Direction.SOUTH,
                    () -> MilitaryFacilityBlocks.FIELD_BARRIER.get().defaultBlockState(),
                    () -> Blocks.POLISHED_DEEPSLATE_SLAB.defaultBlockState()));
        }

        // Solid tiled interior floor deck (x=2..12, z=2..10, y=0) — zero turf bleed!
        for (int x = 2; x <= 12; x++) {
            for (int z = 2; z <= 10; z++) {
                boolean aisle = (Math.abs(x - cx) <= 1 || Math.abs(z - cz) <= 1);
                list.add(vanilla(x, 0, z, aisle ? "polished_andesite" : "smooth_stone",
                        () -> aisle ? Blocks.POLISHED_ANDESITE.defaultBlockState() : Blocks.SMOOTH_STONE.defaultBlockState()));
            }
        }

        // Reinforced modular perimeter walls (x=1..13, z=1..11, y=0..4)
        for (int x = 1; x <= 13; x++) {
            for (int z = 1; z <= 11; z++) {
                boolean border = (x == 1 || x == 13 || z == 1 || z == 11);
                if (!border) continue;
                boolean frontDoor = (z == 1 && x >= 6 && x <= 8);
                boolean rearDoor = (z == 11 && x == 7);
                boolean anyDoor = frontDoor || rearDoor;
                boolean pilaster = ((x == 1 || x == 5 || x == 9 || x == 13) && (z == 1 || z == 11))
                        || ((z == 1 || z == 6 || z == 11) && (x == 1 || x == 13));

                for (int y = 0; y <= 4; y++) {
                    if (anyDoor && y <= 3) {
                        if (y == 0) {
                            boolean haz = ((x + z) % 2 == 0);
                            list.add(vanilla(x, 0, z, haz ? "yellow_concrete" : "gray_concrete",
                                    () -> haz ? Blocks.YELLOW_CONCRETE.defaultBlockState() : Blocks.GRAY_CONCRETE.defaultBlockState()));
                        }
                        continue;
                    }
                    if (anyDoor && y == 4) {
                        list.add(vanilla(x, 4, z, "yellow_concrete", () -> Blocks.YELLOW_CONCRETE.defaultBlockState()));
                        continue;
                    }
                    if (y == 2 && !pilaster) {
                        list.add(vanilla(x, 2, z, "gray_stained_glass", () -> Blocks.GRAY_STAINED_GLASS.defaultBlockState()));
                    } else if (pilaster) {
                        int yy = y;
                        list.add(vanilla(x, yy, z, (yy == 0 || yy == 4) ? "polished_deepslate" : "gray_concrete",
                                () -> (yy == 0 || yy == 4) ? Blocks.POLISHED_DEEPSLATE.defaultBlockState() : Blocks.GRAY_CONCRETE.defaultBlockState()));
                    } else if (y == 0 || y == 4) {
                        list.add(vanilla(x, y, z, "polished_deepslate", () -> Blocks.POLISHED_DEEPSLATE.defaultBlockState()));
                    } else {
                        list.add(vanilla(x, y, z, "green_terracotta", () -> Blocks.GREEN_TERRACOTTA.defaultBlockState()));
                    }
                }
            }
        }

        // Interior barracks quarters: 6 soldier bunk beds along West (x=2..3) & East (x=11..12) walls at z=3, 6, 9
        for (int bz : new int[]{3, 6, 9}) {
            list.add(vanilla(2, 1, bz, "white_wool", () -> Blocks.WHITE_WOOL.defaultBlockState()));
            list.add(vanilla(3, 1, bz, "green_wool", () -> Blocks.GREEN_WOOL.defaultBlockState()));
            list.add(vanilla(12, 1, bz, "white_wool", () -> Blocks.WHITE_WOOL.defaultBlockState()));
            list.add(vanilla(11, 1, bz, "green_wool", () -> Blocks.GREEN_WOOL.defaultBlockState()));
        }
        // Armory crates & platoon sergeant muster terminal (leaving center (7,1,6) clear for guard slot!)
        for (int[] cr : new int[][]{{4, 2}, {10, 2}, {4, 10}, {10, 10}}) {
            list.add(facility(cr[0], 1, cr[1], "military_crate", cr[1] == 2 ? Direction.SOUTH : Direction.NORTH,
                    () -> MilitaryFacilityBlocks.MILITARY_CRATE.get().defaultBlockState(),
                    () -> Blocks.SPRUCE_PLANKS.defaultBlockState()));
        }
        list.add(facility(cx, 1, 9, "command_terminal", Direction.NORTH,
                () -> MilitaryFacilityBlocks.COMMAND_TERMINAL.get().defaultBlockState(),
                () -> Blocks.POLISHED_DEEPSLATE.defaultBlockState()));

        // Layer 5: Reinforced concrete roof deck with tactical green/yellow garrison chevron & 4 ceiling skylights
        for (int x = 1; x <= 13; x++) {
            for (int z = 1; z <= 11; z++) {
                boolean skylight = (x == 4 || x == 10) && (z == 4 || z == 8);
                boolean emblem = Math.abs(x - cx) <= 2 && Math.abs(z - cz) <= 2;
                boolean inner = Math.abs(x - cx) <= 1 && Math.abs(z - cz) <= 1;
                if (skylight) {
                    list.add(vanilla(x, 5, z, "sea_lantern", () -> Blocks.SEA_LANTERN.defaultBlockState()));
                } else if (inner) {
                    list.add(vanilla(x, 5, z, "yellow_concrete", () -> Blocks.YELLOW_CONCRETE.defaultBlockState()));
                } else if (emblem) {
                    list.add(vanilla(x, 5, z, "green_concrete", () -> Blocks.GREEN_CONCRETE.defaultBlockState()));
                } else {
                    list.add(vanilla(x, 5, z, "polished_deepslate", () -> Blocks.POLISHED_DEEPSLATE.defaultBlockState()));
                }
            }
        }

        // Layer 6: Beveled parapet rim + rooftop corner sandbag fire positions + searchlights + comms mast (y=6..8)
        for (int x = 1; x <= 13; x++) {
            list.add(vanilla(x, 6, 1, "smooth_stone_slab", () -> Blocks.SMOOTH_STONE_SLAB.defaultBlockState()));
            list.add(vanilla(x, 6, 11, "smooth_stone_slab", () -> Blocks.SMOOTH_STONE_SLAB.defaultBlockState()));
        }
        for (int z = 2; z <= 10; z++) {
            list.add(vanilla(1, 6, z, "smooth_stone_slab", () -> Blocks.SMOOTH_STONE_SLAB.defaultBlockState()));
            list.add(vanilla(13, 6, z, "smooth_stone_slab", () -> Blocks.SMOOTH_STONE_SLAB.defaultBlockState()));
        }
        list.add(facility(2, 6, 2, "military_searchlight", Direction.NORTH,
                () -> MilitaryFacilityBlocks.MILITARY_SEARCHLIGHT.get().defaultBlockState(),
                () -> Blocks.SEA_LANTERN.defaultBlockState()));
        list.add(facility(12, 6, 2, "military_searchlight", Direction.NORTH,
                () -> MilitaryFacilityBlocks.MILITARY_SEARCHLIGHT.get().defaultBlockState(),
                () -> Blocks.SEA_LANTERN.defaultBlockState()));
        for (int y = 6; y <= 8; y++) {
            list.add(facility(12, y, 10, "communications_antenna", Direction.NORTH,
                    () -> MilitaryFacilityBlocks.COMMUNICATIONS_ANTENNA.get().defaultBlockState(),
                    () -> Blocks.IRON_BARS.defaultBlockState()));
        }
        return list;
    }

    /** 7) Forward Combat Helipad & Air-Ordnance Rearm Pad (13x13x5): reinforced apron, bold yellow 'H', corner beacons & ammo crates. */
    private static List<BlockStep> buildHelipad() {
        List<BlockStep> list = new ArrayList<>(220);
        // Layer 0: Full 13x13 reinforced concrete landing pad with yellow 'H' and outer caution ring
        for (int x = 0; x < 13; x++) {
            for (int z = 0; z < 13; z++) {
                boolean rim = x == 0 || x == 12 || z == 0 || z == 12;
                boolean innerRing = (x == 2 || x == 10) && z >= 2 && z <= 10
                        || (z == 2 || z == 10) && x >= 2 && x <= 10;
                boolean letterH = ((x == 4 || x == 8) && z >= 4 && z <= 8)
                        || (z == 6 && x >= 4 && x <= 8);
                if (letterH) {
                    list.add(vanilla(x, 0, z, "yellow_concrete", () -> Blocks.YELLOW_CONCRETE.defaultBlockState()));
                } else if (innerRing) {
                    list.add(vanilla(x, 0, z, "white_concrete", () -> Blocks.WHITE_CONCRETE.defaultBlockState()));
                } else if (rim) {
                    boolean haz = ((x + z) & 1) == 0;
                    list.add(vanilla(x, 0, z, haz ? "polished_deepslate" : "gray_concrete",
                            () -> haz ? Blocks.POLISHED_DEEPSLATE.defaultBlockState() : Blocks.GRAY_CONCRETE.defaultBlockState()));
                } else {
                    list.add(vanilla(x, 0, z, "gray_concrete", () -> Blocks.GRAY_CONCRETE.defaultBlockState()));
                }
            }
        }
        // Layer 1: Four corner approach beacons (sea_lantern) + corner-flanking ordnance crates & low wind markers
        // Strictly clear of both the 14x14 rotor envelope (y>=2.3 above deck) and all 4 cardinal fuselage landings!
        for (int[] corner : new int[][]{{0, 0}, {12, 0}, {0, 12}, {12, 12}}) {
            list.add(vanilla(corner[0], 1, corner[1], "sea_lantern", () -> Blocks.SEA_LANTERN.defaultBlockState()));
        }
        for (int cx : new int[]{1, 2, 10, 11}) {
            list.add(facility(cx, 1, 12, "military_crate", Direction.NORTH,
                    () -> MilitaryFacilityBlocks.MILITARY_CRATE.get().defaultBlockState(),
                    () -> Blocks.BARREL.defaultBlockState()));
        }
        // Low-profile high-visibility approach wind-cone beacons on East corners (y=1 only, zero rotor intrusion)
        list.add(vanilla(12, 1, 1, "orange_concrete", () -> Blocks.ORANGE_CONCRETE.defaultBlockState()));
        list.add(vanilla(12, 1, 11, "orange_concrete", () -> Blocks.ORANGE_CONCRETE.defaultBlockState()));
        return list;
    }
}
