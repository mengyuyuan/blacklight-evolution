package com.codex.blacklight.city;

import com.codex.blacklight.city.EngineerBlueprintCatalog.BlueprintKind;
import com.codex.blacklight.city.UrbanApocalypseRules.PowerState;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EndRodBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.level.PistonEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * R14 M5 Zoned City Electrical Grid, Rolling Blackouts & Military Emergency Generator Islands (SavedData).
 * - Tracks all 10 Futian urban districts' substation integrity & power state (POWERED / BROWNOUT / BLACKOUT).
 * - Feeds TheaterSkylineSync authoritatively so CityMassingRenderer darkens distant blackout skyscrapers at night
 *   without touching external shaderpacks!
 * - Budgeted local lamp toggling (<=16 blocks/pulse around players): switches streetlamps & interior ceiling
 *   SEA_LANTERN blocks to unlit GRAY_STAINED_GLASS during blackout and restores them cleanly when power returns
 *   OR when covered by an operational 44m Military Emergency Power Island (HQ / Airport / Fortress / Field Hospital / Base).
 */
@EventBusSubscriber(modid = "blacklight")
public final class CityPowerGridSystem extends SavedData {
    private static final String DATA_NAME = "blacklight_city_power_grid";
    public static final int DISTRICT_COUNT = 10;
    public static final double MILITARY_ISLAND_RADIUS = 44.0;
    private static final int MAX_TRACKED_LAMPS = 65536;
    private static final int MAX_BLOCK_EDITS_PER_PULSE = 192;
    private static final int RESTORE_CHECK_WINDOW = 1024;
    private static final int FUTIAN_CHUNKS_PER_PULSE = 28;
    private static final int CHUNK_SCAN_RADIUS = 8;
    private static final int NON_FUTIAN_CHUNK_RADIUS = 2;

    public static final int LAMP_SEA_LANTERN = 0;
    public static final int LAMP_GLOWSTONE = 1;
    public static final int LAMP_REDSTONE_LAMP = 2;
    public static final int LAMP_OCHRE_FROGLIGHT = 3;
    public static final int LAMP_PEARLESCENT_FROGLIGHT = 4;
    public static final int LAMP_VERDANT_FROGLIGHT = 5;
    public static final int LAMP_SHROOMLIGHT = 6;
    public static final int LAMP_END_ROD = 7;
    public static final int LAMP_LANTERN_STANDING = 8;
    public static final int LAMP_LANTERN_HANGING = 9;
    public static final int LAMP_KIND_COUNT = 10;

    private static final int[][] FUTIAN_CHUNK_OFFSETS = buildRadialOffsets(CHUNK_SCAN_RADIUS);
    private static final int[][] NON_FUTIAN_CHUNK_OFFSETS = buildRadialOffsets(NON_FUTIAN_CHUNK_RADIUS);

    private static boolean isExtinguishableLight(BlockState st) {
        return encodeLampState(st) >= 0;
    }

    /** Pure headless-testable lamp code packer (low 4 bits = kind 0..9, upper bits = metadata e.g. EndRod facing). */
    public static int encodeLampCode(int kind, int meta) {
        return (kind & 0xF) | ((meta & 0xF) << 4);
    }

    public static int decodeLampKind(int code) {
        return code & 0xF;
    }

    public static int decodeLampMeta(int code) {
        return (code >>> 4) & 0xF;
    }

    /** Encodes any of Futian's 10 municipal/skyscraper light block states into a reversible lamp code, or -1 if not a city light. */
    public static int encodeLampState(BlockState st) {
        if (st == null || st.isAir()) return -1;
        if (st.is(Blocks.SEA_LANTERN)) return encodeLampCode(LAMP_SEA_LANTERN, 0);
        if (st.is(Blocks.GLOWSTONE)) return encodeLampCode(LAMP_GLOWSTONE, 0);
        if (st.is(Blocks.REDSTONE_LAMP)) {
            return (st.hasProperty(RedstoneLampBlock.LIT) && st.getValue(RedstoneLampBlock.LIT))
                    ? encodeLampCode(LAMP_REDSTONE_LAMP, 0) : -1;
        }
        if (st.is(Blocks.OCHRE_FROGLIGHT)) return encodeLampCode(LAMP_OCHRE_FROGLIGHT, 0);
        if (st.is(Blocks.PEARLESCENT_FROGLIGHT)) return encodeLampCode(LAMP_PEARLESCENT_FROGLIGHT, 0);
        if (st.is(Blocks.VERDANT_FROGLIGHT)) return encodeLampCode(LAMP_VERDANT_FROGLIGHT, 0);
        if (st.is(Blocks.SHROOMLIGHT)) return encodeLampCode(LAMP_SHROOMLIGHT, 0);
        if (st.is(Blocks.END_ROD)) {
            int facing = st.hasProperty(EndRodBlock.FACING) ? st.getValue(EndRodBlock.FACING).get3DDataValue() : Direction.UP.get3DDataValue();
            return encodeLampCode(LAMP_END_ROD, facing);
        }
        if (st.is(Blocks.LANTERN)) {
            if (st.hasProperty(LanternBlock.WATERLOGGED) && st.getValue(LanternBlock.WATERLOGGED)) return -1;
            boolean hanging = st.hasProperty(LanternBlock.HANGING) && st.getValue(LanternBlock.HANGING);
            return encodeLampCode(hanging ? LAMP_LANTERN_HANGING : LAMP_LANTERN_STANDING, 0);
        }
        return -1;
    }

    /** Returns the unlit physical replacement block for an extinguished city light code. */
    public static BlockState replacementForCode(int code) {
        return switch (decodeLampKind(code)) {
            case LAMP_REDSTONE_LAMP -> decodeLampMeta(code) == 1
                    ? Blocks.GRAY_STAINED_GLASS.defaultBlockState()
                    : Blocks.REDSTONE_LAMP.defaultBlockState().setValue(RedstoneLampBlock.LIT, false);
            case LAMP_END_ROD -> Blocks.IRON_BARS.defaultBlockState();
            case LAMP_LANTERN_STANDING, LAMP_LANTERN_HANGING -> Blocks.CHAIN.defaultBlockState();
            default -> Blocks.GRAY_STAINED_GLASS.defaultBlockState();
        };
    }

    /** Anti-dupe guard: confirms the world block still matches the exact unlit replacement we placed. */
    public static boolean matchesReplacement(int code, BlockState cur) {
        if (cur == null) return false;
        return switch (decodeLampKind(code)) {
            case LAMP_REDSTONE_LAMP -> decodeLampMeta(code) == 1
                    ? cur.is(Blocks.GRAY_STAINED_GLASS)
                    : cur.is(Blocks.REDSTONE_LAMP);
            case LAMP_END_ROD -> cur.is(Blocks.IRON_BARS);
            case LAMP_LANTERN_STANDING, LAMP_LANTERN_HANGING -> cur.is(Blocks.CHAIN);
            default -> cur.is(Blocks.GRAY_STAINED_GLASS);
        };
    }

    /** Decodes an extinguished lamp code back to its exact original lit BlockState (preserving EndRod facing & Lantern hanging). */
    public static BlockState restoreStateForCode(int code) {
        return switch (decodeLampKind(code)) {
            case LAMP_GLOWSTONE -> Blocks.GLOWSTONE.defaultBlockState();
            case LAMP_REDSTONE_LAMP -> Blocks.REDSTONE_LAMP.defaultBlockState().setValue(RedstoneLampBlock.LIT, true);
            case LAMP_OCHRE_FROGLIGHT -> Blocks.OCHRE_FROGLIGHT.defaultBlockState();
            case LAMP_PEARLESCENT_FROGLIGHT -> Blocks.PEARLESCENT_FROGLIGHT.defaultBlockState();
            case LAMP_VERDANT_FROGLIGHT -> Blocks.VERDANT_FROGLIGHT.defaultBlockState();
            case LAMP_SHROOMLIGHT -> Blocks.SHROOMLIGHT.defaultBlockState();
            case LAMP_END_ROD -> Blocks.END_ROD.defaultBlockState()
                    .setValue(EndRodBlock.FACING, Direction.from3DDataValue(Mth.clamp(decodeLampMeta(code), 0, 5)));
            case LAMP_LANTERN_STANDING -> Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, false);
            case LAMP_LANTERN_HANGING -> Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true);
            default -> Blocks.SEA_LANTERN.defaultBlockState();
        };
    }

    private static int[][] buildRadialOffsets(int radius) {
        List<int[]> list = new ArrayList<>((2 * radius + 1) * (2 * radius + 1));
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx * dx + dz * dz <= radius * radius) {
                    list.add(new int[]{dx, dz, dx * dx + dz * dz});
                }
            }
        }
        list.sort(java.util.Comparator.comparingInt(a -> a[2]));
        return list.toArray(new int[0][]);
    }

    private final int[] substationIntegrity = new int[DISTRICT_COUNT];
    private final PowerState[] districtPower = new PowerState[DISTRICT_COUNT];
    private final PowerState[] manualOverrides = new PowerState[DISTRICT_COUNT];
    /** Reversible ledger of extinguished municipal & skyscraper lights: BlockPos.asLong() -> encoded lamp code. */
    private final Map<Long, Integer> extinguishedLamps = new LinkedHashMap<>();
    private int scanCursor;
    private int restoreCursor;
    private transient int cachedEmergencyIslandCount;
    private transient long lastIslandScanTick = Long.MIN_VALUE;

    public CityPowerGridSystem() {
        for (int i = 0; i < DISTRICT_COUNT; i++) {
            substationIntegrity[i] = 100;
            districtPower[i] = PowerState.POWERED;
            manualOverrides[i] = null;
        }
    }

    public static CityPowerGridSystem get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                new Factory<>(CityPowerGridSystem::new, CityPowerGridSystem::load),
                DATA_NAME);
    }

    public static CityPowerGridSystem getIfPresent(ServerLevel level) {
        return level.getDataStorage().get(
                new Factory<>(CityPowerGridSystem::new, CityPowerGridSystem::load),
                DATA_NAME);
    }

    public PowerState districtState(int districtIndexZeroBased) {
        if (districtIndexZeroBased < 0 || districtIndexZeroBased >= DISTRICT_COUNT) return PowerState.POWERED;
        return districtPower[districtIndexZeroBased];
    }

    public int substationIntegrity(int districtIndexZeroBased) {
        if (districtIndexZeroBased < 0 || districtIndexZeroBased >= DISTRICT_COUNT) return 100;
        return substationIntegrity[districtIndexZeroBased];
    }

    public int extinguishedLampCount() {
        return extinguishedLamps.size();
    }

    public boolean hasManualOverride(int districtIndexZeroBased) {
        if (districtIndexZeroBased < 0 || districtIndexZeroBased >= DISTRICT_COUNT) return false;
        return manualOverrides[districtIndexZeroBased] != null;
    }

    public boolean isBlackoutAt(BlockPos pos) {
        if (pos == null) return false;
        var d = FutianDistricts.at(pos.getX(), pos.getZ());
        if (d == null) return false;
        int idx = d.id() - 1;
        return idx >= 0 && idx < DISTRICT_COUNT && districtPower[idx] == PowerState.BLACKOUT;
    }

    /** Sets or clears a manual grid override (e.g. BLACKOUT or POWERED) for a 1-based district ID (or 0 for all 10). */
    public void setManualOverride(int districtIdOneBased, PowerState state) {
        if (districtIdOneBased == 0) {
            for (int i = 0; i < DISTRICT_COUNT; i++) {
                manualOverrides[i] = state;
                if (state != null) {
                    districtPower[i] = state;
                    if (state == PowerState.POWERED) substationIntegrity[i] = 100;
                    else if (state == PowerState.BLACKOUT) substationIntegrity[i] = 10;
                }
            }
        } else {
            int idx = districtIdOneBased - 1;
            if (idx < 0 || idx >= DISTRICT_COUNT) return;
            manualOverrides[idx] = state;
            if (state != null) {
                districtPower[idx] = state;
                if (state == PowerState.POWERED) substationIntegrity[idx] = 100;
                else if (state == PowerState.BLACKOUT) substationIntegrity[idx] = 10;
            }
        }
        // Reset radial sweep cursor so nearby lamps around the viewer immediately reflect the state change!
        scanCursor = 0;
        setDirty();
    }

    /** Removes tracked lamp entry at LOWEST priority (post-cancellation) so restoration never regenerates mined blocks. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (event.isCanceled() || !(event.getLevel() instanceof ServerLevel sl)) return;
        CityPowerGridSystem grid = getIfPresent(sl);
        if (grid == null) return;
        if (grid.extinguishedLamps.remove(event.getPos().asLong()) != null) {
            grid.setDirty();
        }
    }

    /** Purges tracked entry whenever a player/entity places a block over a cook-off/bullet-shattered blackout lamp slot (anti-dupe!). */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBlockPlace(BlockEvent.EntityPlaceEvent event) {
        if (event.isCanceled() || !(event.getLevel() instanceof ServerLevel sl)) return;
        CityPowerGridSystem grid = getIfPresent(sl);
        if (grid == null || grid.extinguishedLamps.isEmpty()) return;
        if (grid.extinguishedLamps.remove(event.getPos().asLong()) != null) {
            grid.setDirty();
        }
    }

    /** Purges lamps destroyed by explosions so players cannot place cheap glass and get free SEA_LANTERN on restore. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onExplosionDetonate(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel sl)) return;
        CityPowerGridSystem grid = getIfPresent(sl);
        if (grid == null || grid.extinguishedLamps.isEmpty()) return;
        boolean changed = false;
        for (BlockPos p : event.getAffectedBlocks()) {
            if (grid.extinguishedLamps.remove(p.asLong()) != null) changed = true;
        }
        if (changed) grid.setDirty();
    }

    /** Purges lamps pushed/pulled by pistons (both extend and sticky retract, source & destination) to prevent block duping. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPistonPre(PistonEvent.Pre event) {
        if (event.isCanceled() || !(event.getLevel() instanceof ServerLevel sl)) return;
        CityPowerGridSystem grid = getIfPresent(sl);
        if (grid == null || grid.extinguishedLamps.isEmpty()) return;
        boolean changed = false;
        BlockPos pistonPos = event.getPos();
        Direction facing = event.getDirection();
        if (grid.extinguishedLamps.remove(pistonPos.relative(facing).asLong()) != null) changed = true;

        var helper = event.getStructureHelper();
        if (helper != null && helper.resolve()) {
            Direction moveDir = helper.getPushDirection();
            for (BlockPos p : helper.getToPush()) {
                if (grid.extinguishedLamps.remove(p.asLong()) != null) changed = true;
                if (grid.extinguishedLamps.remove(p.relative(moveDir).asLong()) != null) changed = true;
            }
            for (BlockPos p : helper.getToDestroy()) {
                if (grid.extinguishedLamps.remove(p.asLong()) != null) changed = true;
            }
        } else if (event.getPistonMoveType() == PistonEvent.PistonMoveType.RETRACT) {
            // NeoForge fires PistonEvent.Pre before PISTON_HEAD is removed on retract, causing helper.resolve() to return false;
            // trace the pulled block (and any sticky slime/honey cluster up to vanilla's 12-block piston limit) in facing.getOpposite().
            Direction pullDir = facing.getOpposite();
            BlockPos pulledStart = pistonPos.relative(facing, 2);
            java.util.ArrayDeque<BlockPos> queue = new java.util.ArrayDeque<>();
            java.util.HashSet<BlockPos> visited = new java.util.HashSet<>();
            if (sl.hasChunkAt(pulledStart) && !sl.getBlockState(pulledStart).isAir()) {
                queue.add(pulledStart);
                visited.add(pulledStart);
            }
            while (!queue.isEmpty() && visited.size() <= 16) {
                BlockPos cur = queue.poll();
                if (grid.extinguishedLamps.remove(cur.asLong()) != null) changed = true;
                if (grid.extinguishedLamps.remove(cur.relative(pullDir).asLong()) != null) changed = true;
                BlockState curState = sl.getBlockState(cur);
                if (curState.isStickyBlock()) {
                    for (Direction d : Direction.values()) {
                        BlockPos next = cur.relative(d);
                        if (visited.size() >= 16 || next.equals(pistonPos) || next.equals(pistonPos.relative(facing))) continue;
                        if (sl.hasChunkAt(next) && !sl.getBlockState(next).isAir() && visited.add(next)) {
                            queue.add(next);
                        }
                    }
                }
            }
        }
        if (changed) grid.setDirty();
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (level.getGameTime() % 20L != 7L || level.players().isEmpty()) return;
        if (!level.dimension().equals(CityTravel.CITY) || !CitySystem.futian(level)) return;
        CityPowerGridSystem grid = get(level);
        grid.syncOrganicGridStates(level);
        grid.tickLocalLamps(level, collectPlayerAnchors(level));
    }

    /** Syncs all 10 Futian district power states from WardSimLedger & StrategicHubSystem with rolling neighbor cascade. */
    public void syncOrganicGridStates(ServerLevel level) {
        boolean dirty = false;
        var wardSim = WardSimLedger.getIfPresent(level);
        var districts = FutianDistricts.all();
        int[] infByDistrict = new int[DISTRICT_COUNT];
        int[] minPowerByDistrict = new int[DISTRICT_COUNT];
        boolean[] hasSectorData = new boolean[DISTRICT_COUNT];
        java.util.Arrays.fill(minPowerByDistrict, 100);

        // Aggregate across ALL WardSimLedger sectors belonging to each Futian district (not just 1 hub sector!)
        if (wardSim != null) {
            for (var entry : wardSim.allSectors().entrySet()) {
                BlockPos center = WardSimLedger.sectorCenter(entry.getKey());
                var d = FutianDistricts.at(center.getX(), center.getZ());
                if (d == null) continue;
                int idx = d.id() - 1;
                if (idx < 0 || idx >= DISTRICT_COUNT) continue;
                var ws = entry.getValue();
                hasSectorData[idx] = true;
                minPowerByDistrict[idx] = Math.min(minPowerByDistrict[idx], ws.power());
                infByDistrict[idx] = Math.max(infByDistrict[idx], ws.infection());
            }
        }

        for (int i = 0; i < Math.min(DISTRICT_COUNT, districts.size()); i++) {
            var d = districts.get(i);
            int targetIntegrity = hasSectorData[i] ? minPowerByDistrict[i] : 100;
            if (!hasSectorData[i] && wardSim != null) {
                var ws = wardSim.peek(CrisisDistrict.sector(new BlockPos(d.hubX(), 64, d.hubZ())));
                if (ws != null) {
                    targetIntegrity = ws.power();
                    infByDistrict[i] = ws.infection();
                }
            }
            if (manualOverrides[i] == null && substationIntegrity[i] != targetIntegrity) {
                substationIntegrity[i] = Mth.clamp(targetIntegrity, 0, 100);
                dirty = true;
            }
        }

        // Evaluate cascading blackouts from a snapshot so district index order 0..9 never skews propagation!
        PowerState[] prevStates = districtPower.clone();
        for (int i = 0; i < Math.min(DISTRICT_COUNT, districts.size()); i++) {
            var di = districts.get(i);
            int adjOutages = 0;
            for (int j = 0; j < Math.min(DISTRICT_COUNT, districts.size()); j++) {
                if (i == j) continue;
                if (prevStates[j] == PowerState.BLACKOUT && FutianDistricts.adjacent(di, districts.get(j))) {
                    adjOutages++;
                }
            }
            PowerState next = UrbanApocalypseRules.evaluateDistrictPower(
                    substationIntegrity[i], infByDistrict[i], adjOutages, manualOverrides[i]);
            if (districtPower[i] != next) {
                PowerState before = districtPower[i];
                if (next != PowerState.POWERED) scanCursor = 0;
                districtPower[i] = next;
                dirty = true;
                // Transformer power-down acoustic & actionbar feedback for players inside the blacking-out district!
                if (next == PowerState.BLACKOUT && before != PowerState.BLACKOUT && manualOverrides[i] == null) {
                    for (ServerPlayer sp : level.players()) {
                        var pd = FutianDistricts.at(sp.getBlockX(), sp.getBlockZ());
                        if (pd != null && pd.id() == di.id()) {
                            level.playSound(null, sp.blockPosition(),
                                    net.minecraft.sounds.SoundEvents.BEACON_DEACTIVATE,
                                    net.minecraft.sounds.SoundSource.AMBIENT, 1.35F, 0.55F);
                            sp.displayClientMessage(Component.translatable(
                                    "message.blacklight.power.district_blackout", FutianDistricts.name(di)), true);
                        }
                    }
                }
            }
        }
        if (dirty) setDirty();
    }

    /** Public budgeted lamp pass callable from both live ticks and GameTests (fast LevelChunkSection palette sweep up to 128m!). */
    public int tickLocalLamps(ServerLevel level, List<BlockPos> anchors) {
        if (level == null || anchors == null || anchors.isEmpty()) return 0;
        List<BlockPos> islands = collectEmergencyPowerIslands(level);
        int edits = 0;
        boolean dirty = false;

        // Pass 1: Rotating bounded restoration window so unloaded districts never starve loaded chunks!
        if (!extinguishedLamps.isEmpty()) {
            int total = extinguishedLamps.size();
            int start = total <= RESTORE_CHECK_WINDOW ? 0 : Math.floorMod(restoreCursor, total);
            Iterator<Map.Entry<Long, Integer>> it = extinguishedLamps.entrySet().iterator();
            int skipped = 0;
            while (skipped < start && it.hasNext()) {
                it.next();
                skipped++;
            }
            int checked = 0;
            while (it.hasNext() && edits < MAX_BLOCK_EDITS_PER_PULSE && checked < RESTORE_CHECK_WINDOW) {
                var entry = it.next();
                checked++;
                BlockPos lp = BlockPos.of(entry.getKey());
                if (level.getChunkSource().getChunkNow(lp.getX() >> 4, lp.getZ() >> 4) == null) continue;
                if (isCoveredByIsland(lp, islands) || !shouldExtinguishAt(level, lp)) {
                    int code = entry.getValue();
                    BlockState cur = level.getBlockState(lp);
                    if (matchesReplacement(code, cur)) {
                        BlockState restored = restoreStateForCode(code);
                        int kind = decodeLampKind(code);
                        if ((kind != LAMP_LANTERN_STANDING && kind != LAMP_LANTERN_HANGING) || restored.canSurvive(level, lp)) {
                            level.setBlock(lp, restored, Block.UPDATE_CLIENTS);
                            edits++;
                        }
                    }
                    it.remove();
                    dirty = true;
                }
            }
            restoreCursor = extinguishedLamps.isEmpty() ? 0 : Math.floorMod(start + checked, extinguishedLamps.size());
        }

        // Pass 2: Fast LevelChunkSection palette sweep across loaded chunks (up to 128m radius & Y=63..256 in Futian!)
        boolean futian = level.dimension().equals(CityTravel.CITY) && CitySystem.futian(level);
        int[][] chunkOffsets = futian ? FUTIAN_CHUNK_OFFSETS : NON_FUTIAN_CHUNK_OFFSETS;
        int chunksPerPulse = futian ? FUTIAN_CHUNKS_PER_PULSE : chunkOffsets.length;
        BlockPos.MutableBlockPos mpos = new BlockPos.MutableBlockPos();
        var worldBorder = level.getWorldBorder();
        for (BlockPos anchor : anchors) {
            if (edits >= MAX_BLOCK_EDITS_PER_PULSE || extinguishedLamps.size() >= MAX_TRACKED_LAMPS) break;
            if (futian) {
                var d = FutianDistricts.at(anchor.getX(), anchor.getZ());
                int idx = d == null ? -1 : d.id() - 1;
                if (idx >= 0 && idx < DISTRICT_COUNT && districtPower[idx] == PowerState.POWERED
                        && !hasAdjacentUnpoweredDistrict(d)) {
                    continue; // fast-path skip only when neither current nor adjacent border districts are darkened!
                }
            }
            int ax = anchor.getX();
            int az = anchor.getZ();
            int acx = ax >> 4;
            int acz = az >> 4;
            int minY = futian ? Math.max(level.getMinBuildHeight(), 62) : Math.max(level.getMinBuildHeight(), anchor.getY() - 4);
            int maxY = futian ? Math.min(level.getMaxBuildHeight() - 1, 256) : Math.min(level.getMaxBuildHeight() - 1, anchor.getY() + 6);
            for (int c = 0; c < chunksPerPulse && edits < MAX_BLOCK_EDITS_PER_PULSE && extinguishedLamps.size() < MAX_TRACKED_LAMPS; c++) {
                int[] off = chunkOffsets[Math.floorMod(scanCursor, chunkOffsets.length)];
                int cx = acx + off[0];
                int cz = acz + off[1];
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) {
                    scanCursor++;
                    continue;
                }
                int baseX = cx << 4;
                int baseZ = cz << 4;
                if (futian && !chunkNeedsExtinguish(level, baseX, baseZ)) {
                    scanCursor++;
                    continue;
                }
                LevelChunkSection[] sections = chunk.getSections();
                int minSec = Math.max(0, chunk.getSectionIndex(minY));
                int maxSec = Math.min(sections.length - 1, chunk.getSectionIndex(maxY));
                boolean chunkCompleted = true;
                outerChunk:
                for (int sIdx = minSec; sIdx <= maxSec; sIdx++) {
                    LevelChunkSection sec = sections[sIdx];
                    if (sec == null || sec.hasOnlyAir() || !sec.maybeHas(CityPowerGridSystem::isExtinguishableLight)) {
                        continue;
                    }
                    int baseSecY = chunk.getSectionYFromSectionIndex(sIdx) << 4;
                    int lyStart = Math.max(0, minY - baseSecY);
                    int lyEnd = Math.min(15, maxY - baseSecY);
                    for (int ly = lyStart; ly <= lyEnd; ly++) {
                        int wy = baseSecY + ly;
                        for (int lz = 0; lz < 16; lz++) {
                            int wz = baseZ + lz;
                            if (!futian && Math.abs(wz - az) > 28) continue;
                            for (int lx = 0; lx < 16; lx++) {
                                int wx = baseX + lx;
                                if (!futian && Math.abs(wx - ax) > 28) continue;
                                BlockState st = sec.getBlockState(lx, ly, lz);
                                int code = encodeLampState(st);
                                if (code < 0) continue;
                                mpos.set(wx, wy, wz);
                                if (!worldBorder.isWithinBounds(mpos)) continue;
                                if (isCoveredByIsland(mpos, islands) || !shouldExtinguishAt(level, mpos)) continue;
                                long lkey = mpos.asLong();
                                if (extinguishedLamps.containsKey(lkey)) continue;
                                // Daylight-detector / redstone-powered lamps use meta=1 -> GRAY_STAINED_GLASS so redstone cannot re-light them!
                                if (decodeLampKind(code) == LAMP_REDSTONE_LAMP && level.hasNeighborSignal(mpos)) {
                                    code = encodeLampCode(LAMP_REDSTONE_LAMP, 1);
                                }
                                level.setBlock(mpos.immutable(), replacementForCode(code), Block.UPDATE_CLIENTS);
                                extinguishedLamps.put(lkey, code);
                                edits++;
                                dirty = true;
                                if (edits >= MAX_BLOCK_EDITS_PER_PULSE || extinguishedLamps.size() >= MAX_TRACKED_LAMPS) {
                                    chunkCompleted = false;
                                    break outerChunk;
                                }
                            }
                        }
                    }
                }
                if (chunkCompleted) {
                    scanCursor++;
                }
            }
        }
        if (dirty) setDirty();
        return edits;
    }

    private boolean chunkNeedsExtinguish(ServerLevel level, int baseX, int baseZ) {
        BlockPos.MutableBlockPos corner = new BlockPos.MutableBlockPos();
        if (shouldExtinguishAt(level, corner.set(baseX, 64, baseZ))) return true;
        if (shouldExtinguishAt(level, corner.set(baseX + 15, 64, baseZ))) return true;
        if (shouldExtinguishAt(level, corner.set(baseX, 64, baseZ + 15))) return true;
        return shouldExtinguishAt(level, corner.set(baseX + 15, 64, baseZ + 15));
    }

    private boolean shouldExtinguishAt(ServerLevel level, BlockPos pos) {
        if (level.dimension().equals(CityTravel.CITY) && CitySystem.futian(level)) {
            var d = FutianDistricts.at(pos.getX(), pos.getZ());
            if (d == null) return false;
            int idx = d.id() - 1;
            if (idx < 0 || idx >= DISTRICT_COUNT) return false;
            PowerState st = districtPower[idx];
            if (st == PowerState.BLACKOUT) return true;
            if (st == PowerState.BROWNOUT) {
                // Deterministic 50% brownout pattern (every alternate streetlamp/ceiling row goes dark!)
                return ((pos.getX() >> 3) + (pos.getZ() >> 3)) % 2 == 0;
            }
            return false;
        }
        // Non-Futian test dimensions honor manualOverrides[0] for deterministic GameTests!
        return districtPower[0] == PowerState.BLACKOUT;
    }

    private boolean hasAdjacentUnpoweredDistrict(FutianDistricts.District d) {
        if (d == null) return false;
        var all = FutianDistricts.all();
        for (int j = 0; j < Math.min(DISTRICT_COUNT, all.size()); j++) {
            if (districtPower[j] != PowerState.POWERED && FutianDistricts.adjacent(d, all.get(j))) {
                return true;
            }
        }
        return false;
    }

    /** Collects all operational military emergency generator power islands (44m lit zones even in total blackout!). */
    public static List<BlockPos> collectEmergencyPowerIslands(ServerLevel level) {
        List<BlockPos> islands = new ArrayList<>();
        boolean futian = level.dimension().equals(CityTravel.CITY) && CitySystem.futian(level);
        if (futian) {
            var hubs = StrategicHubSystem.get(level);
            if (hubs.state(StrategicHubSystem.Hub.STADIUM) != StrategicHubSystem.ControlState.INFECTED) {
                islands.add(CivicStadiumLayout.HUB_CENTER);
            }
            if (hubs.state(StrategicHubSystem.Hub.FORTRESS) != StrategicHubSystem.ControlState.INFECTED) {
                islands.add(FortressBastionLayout.HUB_CENTER);
            }
            if (hubs.state(StrategicHubSystem.Hub.AIRPORT) != StrategicHubSystem.ControlState.INFECTED) {
                islands.add(DualUseAirportLayout.HUB_CENTER);
            }
            if (!HarborCondition.isShipLost(level, false)) {
                islands.add(HarborLayout.pad(true, 0));
            }
            var ledger = com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.getIfPresent(level);
            var shoreAir = ledger == null ? null : ledger.node(com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.NODE_HARBOR_AIRFIELD);
            if (shoreAir == null || (shoreAir.operational && !shoreAir.destroyed)) {
                islands.add(HarborLayout.pad(false, 0));
            }
        }
        var mcs = MilitaryConstructionSystem.getIfPresent(level);
        if (mcs != null) {
            for (var site : mcs.allSites()) {
                boolean op = level.isPositionEntityTicking(site.origin)
                        ? mcs.isSiteOperational(level, site)
                        : (site.isComplete() || site.everCompleted || site.prebuiltAppliedPercent >= 100);
                if (!op) continue;
                if (site.kind == BlueprintKind.FIELD_HOSPITAL
                        || site.kind == BlueprintKind.MILITARY_BARRACKS
                        || site.kind == BlueprintKind.BLACKWATCH_OUTPOST
                        || site.kind == BlueprintKind.HELIPAD
                        || site.kind == BlueprintKind.EVAC_TENT_CAMP) {
                    islands.add(site.center());
                }
            }
        }
        return islands;
    }

    private static boolean isCoveredByIsland(BlockPos pos, List<BlockPos> islands) {
        for (BlockPos c : islands) {
            double dx = pos.getX() - c.getX();
            double dz = pos.getZ() - c.getZ();
            if (UrbanApocalypseRules.isInsideEmergencyPowerIsland(dx * dx + dz * dz, MILITARY_ISLAND_RADIUS)) {
                return true;
            }
        }
        return false;
    }

    private static List<BlockPos> collectPlayerAnchors(ServerLevel level) {
        List<BlockPos> out = new ArrayList<>();
        for (ServerPlayer p : level.players()) {
            if (p.isAlive() && !p.isSpectator()) out.add(p.blockPosition());
        }
        return out;
    }

    public static int reportPowerToPlayer(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        boolean futian = level.dimension().equals(CityTravel.CITY) && CitySystem.futian(level);
        CityPowerGridSystem grid = futian ? get(level) : getIfPresent(level);
        if (grid == null) {
            player.sendSystemMessage(Component.translatable("message.blacklight.logistics.no_ledger"));
            return 0;
        }
        int blackoutCount = 0;
        int brownoutCount = 0;
        for (PowerState s : grid.districtPower) {
            if (s == PowerState.BLACKOUT) blackoutCount++;
            else if (s == PowerState.BROWNOUT) brownoutCount++;
        }
        long now = level.getGameTime();
        if (grid.lastIslandScanTick == Long.MIN_VALUE || now < grid.lastIslandScanTick || now - grid.lastIslandScanTick >= 40L) {
            grid.cachedEmergencyIslandCount = collectEmergencyPowerIslands(level).size();
            grid.lastIslandScanTick = now;
        }
        int islands = grid.cachedEmergencyIslandCount;
        player.sendSystemMessage(Component.translatable("message.blacklight.logistics.power_header",
                DISTRICT_COUNT - blackoutCount - brownoutCount, brownoutCount, blackoutCount,
                grid.extinguishedLamps.size(), islands));
        var districts = FutianDistricts.all();
        int count = Math.min(DISTRICT_COUNT, districts.size());
        for (int i = 0; i < count; i += 2) {
            net.minecraft.network.chat.MutableComponent row = formatDistrictPowerCell(districts.get(i), grid.districtPower[i],
                    grid.substationIntegrity[i], grid.manualOverrides[i] != null);
            if (i + 1 < count) {
                row.append(Component.literal("  |  "))
                        .append(formatDistrictPowerCell(districts.get(i + 1), grid.districtPower[i + 1],
                                grid.substationIntegrity[i + 1], grid.manualOverrides[i + 1] != null));
            }
            player.sendSystemMessage(row);
        }
        return DISTRICT_COUNT;
    }

    private static net.minecraft.network.chat.MutableComponent formatDistrictPowerCell(
            FutianDistricts.District d, PowerState state, int integrity, boolean override) {
        String stateKey = switch (state) {
            case BLACKOUT -> "desk.blacklight.power_blackout_tag";
            case BROWNOUT -> "desk.blacklight.power_brownout_tag";
            default -> "desk.blacklight.power_ok_tag";
        };
        net.minecraft.network.chat.MutableComponent c = Component.literal("  #" + d.id() + " ")
                .append(FutianDistricts.name(d))
                .append(Component.literal(": "))
                .append(Component.translatable(stateKey))
                .append(Component.literal(" (" + integrity + "%)"));
        if (override) {
            c.append(Component.literal(" ")).append(Component.translatable("message.blacklight.logistics.power_override_tag"));
        }
        return c;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putIntArray("Integrity", substationIntegrity.clone());
        int[] states = new int[DISTRICT_COUNT];
        int[] ov = new int[DISTRICT_COUNT];
        for (int i = 0; i < DISTRICT_COUNT; i++) {
            states[i] = districtPower[i].ordinal();
            ov[i] = manualOverrides[i] == null ? -1 : manualOverrides[i].ordinal();
        }
        tag.putIntArray("States", states);
        tag.putIntArray("Overrides", ov);
        if (!extinguishedLamps.isEmpty()) {
            int n = Math.min(MAX_TRACKED_LAMPS, extinguishedLamps.size());
            long[] posArr = new long[n];
            int[] kindArr = new int[n];
            int idx = 0;
            for (var e : extinguishedLamps.entrySet()) {
                if (idx >= n) break;
                posArr[idx] = e.getKey();
                kindArr[idx] = e.getValue();
                idx++;
            }
            tag.putLongArray("ExtinguishedLamps", posArr);
            tag.putIntArray("ExtinguishedLampKinds", kindArr);
        }
        return tag;
    }

    public static CityPowerGridSystem load(CompoundTag tag, HolderLookup.Provider registries) {
        CityPowerGridSystem grid = new CityPowerGridSystem();
        int[] integ = tag.getIntArray("Integrity");
        int[] states = tag.getIntArray("States");
        int[] ov = tag.getIntArray("Overrides");
        PowerState[] vals = PowerState.values();
        for (int i = 0; i < DISTRICT_COUNT; i++) {
            if (i < integ.length) grid.substationIntegrity[i] = Mth.clamp(integ[i], 0, 100);
            if (i < states.length) grid.districtPower[i] = vals[Mth.clamp(states[i], 0, vals.length - 1)];
            if (i < ov.length && ov[i] >= 0 && ov[i] < vals.length) grid.manualOverrides[i] = vals[ov[i]];
        }
        long[] posArr = tag.getLongArray("ExtinguishedLamps");
        int[] kindArr = tag.getIntArray("ExtinguishedLampKinds");
        for (int i = 0; i < posArr.length; i++) {
            if (grid.extinguishedLamps.size() >= MAX_TRACKED_LAMPS) break;
            int code = i < kindArr.length ? kindArr[i] : LAMP_SEA_LANTERN;
            int kind = decodeLampKind(code);
            if (kind < 0 || kind >= LAMP_KIND_COUNT) code = LAMP_SEA_LANTERN;
            grid.extinguishedLamps.put(posArr[i], code);
        }
        return grid;
    }
}
