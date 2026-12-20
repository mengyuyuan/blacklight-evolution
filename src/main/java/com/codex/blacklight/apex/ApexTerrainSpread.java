package com.codex.blacklight.apex;

import com.codex.blacklight.infection.TerrainWards;
import com.codex.blacklight.city.CityEcology;
import com.codex.blacklight.city.DistrictThreat;
import com.codex.blacklight.compat.ParasiteSupremacy;
import com.codex.blacklight.infection.BuildingInfectionConfig;
import com.codex.blacklight.infection.BuildingInfectionData;
import com.codex.blacklight.infection.BuildingInfectionSystem;
import com.codex.blacklight.infection.NaturalInfectionPlacement;
import com.codex.blacklight.infection.WorldOutbreakSystem;
import com.codex.blacklight.registry.ModBlocks;
import com.codex.blacklight.world.TissueAttachmentBlock;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * High-speed every-tick Blacklight counter-invasion wavefront engine.
 * Outpaces rival parasite mods (mutationcraft, epca, spore, sculkhorde, srpsystem, phayriosisreborn)
 * using bounded BFS waves with priority front-queueing for rival parasite terrain and auto building seeding.
 */
@EventBusSubscriber(modid = "blacklight")
public final class ApexTerrainSpread {
    private static final int MAX_QUEUE = 4096;
    private static final long MAX_TICK_NANOS = 8_000_000L; // 8.0 ms TPS safety ceiling (out of 50 ms)
    private static final Direction[] DIRECTIONS = Direction.values();
    private static final Direction[] HORIZONTAL_DIRECTIONS = {Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};
    private static final java.util.Map<net.minecraft.world.level.block.Block, Boolean> OWN_BLOCK_CACHE = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<net.minecraft.world.level.block.Block, Boolean> RIVAL_BLOCK_CACHE = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<ServerLevel, WaveState> WAVES = new WeakHashMap<>();
    private static final ThreadLocal<Boolean> COUNTER_DEVOURING = ThreadLocal.withInitial(() -> Boolean.FALSE);

    private static final class WaveState {
        final ArrayDeque<BlockPos> frontier = new ArrayDeque<>();
        final it.unimi.dsi.fastutil.longs.LongOpenHashSet queued = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        final Map<Long, Long> overwriteThrottle = new java.util.LinkedHashMap<>();
        long lastRemoteCoreTick;
        boolean hasRival;

        boolean hasRivalPending() {
            return hasRival && !frontier.isEmpty();
        }

        void push(BlockPos pos) {
            BlockPos immutable = pos.immutable();
            long key = immutable.asLong();
            if (!queued.add(key)) return;
            while (frontier.size() >= MAX_QUEUE) {
                BlockPos dropped = frontier.pollFirst();
                if (dropped != null) queued.remove(dropped.asLong());
            }
            frontier.addLast(immutable);
        }

        void pushFront(BlockPos pos) {
            BlockPos immutable = pos.immutable();
            long key = immutable.asLong();
            if (!queued.add(key)) return;
            while (frontier.size() >= MAX_QUEUE) {
                BlockPos dropped = frontier.pollLast();
                if (dropped != null) queued.remove(dropped.asLong());
            }
            frontier.addFirst(immutable);
        }

        void pushFrontRival(BlockPos pos) {
            hasRival = true;
            pushFront(pos);
        }

        BlockPos poll() {
            BlockPos next = frontier.pollFirst();
            if (next != null) queued.remove(next.asLong());
            if (frontier.isEmpty()) hasRival = false;
            return next;
        }
    }

    public static boolean isProtectedGreenZone(ServerLevel level, BlockPos pos, boolean rival) {
        if (TerrainWards.protects(level, pos) || WorldOutbreakSystem.sanctuary(level, pos)) return true;
        if (rival) return false;
        if (!WorldOutbreakSystem.active(level)) return true;
        if (CityEcology.zone(level, pos) == DistrictThreat.Zone.GREEN) return true;
        if (level.dimension().equals(Level.OVERWORLD)) {
            BlockPos spawn = level.getSharedSpawnPos();
            long dx = (long) pos.getX() - spawn.getX();
            long dz = (long) pos.getZ() - spawn.getZ();
            if (dx * dx + dz * dz <= 48L * 48L) return true;
        }
        return false;
    }

    private ApexTerrainSpread() {}

    private static synchronized WaveState state(ServerLevel level) {
        return WAVES.computeIfAbsent(level, ignored -> new WaveState());
    }

    public static void seedWave(ServerLevel level, BlockPos origin) {
        if (level == null || origin == null || level.isClientSide) return;
        WaveState wave = state(level);
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = -2; dy <= 2; dy++) {
                    BlockPos p = origin.offset(dx, dy, dz);
                    if (level.hasChunkAt(p) && !level.isOutsideBuildHeight(p)) {
                        wave.pushFront(p);
                    }
                }
            }
        }
    }

    public static void onRivalOverwriteBlocked(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null || level.isClientSide || COUNTER_DEVOURING.get()) return;
        if (!BuildingInfectionConfig.value(BuildingInfectionConfig.ENABLED)
                || !com.codex.blacklight.config.InfectionEcologyConfig.naturalDimension(level)
                || com.codex.blacklight.infection.OutbreakData.infectionSpeedMultiplier(level) <= 0.0D) {
            return;
        }
        long now = level.getGameTime();
        long key = pos.asLong();
        WaveState wave = state(level);
        synchronized (ApexTerrainSpread.class) {
            Long prev = wave.overwriteThrottle.get(key);
            if (prev != null && now >= prev && now - prev < 40L) return;
            wave.overwriteThrottle.remove(key);
            wave.overwriteThrottle.put(key, now);
            while (wave.overwriteThrottle.size() > 512) {
                var it = wave.overwriteThrottle.keySet().iterator();
                if (it.hasNext()) it.next();
                it.remove();
            }
        }
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BlockPos nb = pos.offset(dx, dy, dz);
                    if (level.hasChunkAt(nb) && !level.isOutsideBuildHeight(nb)
                            && isRivalParasiteBlock(level.getBlockState(nb))) {
                        wave.pushFrontRival(nb);
                    }
                }
            }
        }
        if (!BuildingInfectionConfig.value(BuildingInfectionConfig.ASSIMILATE_PARASITE)
                || !level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING)) {
            return;
        }
        COUNTER_DEVOURING.set(Boolean.TRUE);
        try {
            int converted = 0;
            for (Direction d : DIRECTIONS) {
                if (converted >= 2) break;
                BlockPos adj = pos.relative(d);
                if (level.hasChunkAt(adj) && !level.isOutsideBuildHeight(adj)
                        && !WorldOutbreakSystem.sanctuary(level, adj)
                        && isRivalParasiteBlock(level.getBlockState(adj))
                        && tryConvertBlock(level, adj, level.getBlockState(adj), wave, ApexWorldData.get(level).stage(), now)) {
                    converted++;
                }
            }
        } finally {
            COUNTER_DEVOURING.set(Boolean.FALSE);
        }
    }

    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel sl) {
            synchronized (ApexTerrainSpread.class) {
                WAVES.remove(sl);
            }
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        synchronized (ApexTerrainSpread.class) {
            WAVES.clear();
        }
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        long now = server.overworld().getGameTime();
        ApexWorldData data = ApexWorldData.get(server);
        if (!data.active() && data.growthSpeedOverride() <= 1) return;

        int speed = data.effectiveGrowthSpeed();

        for (ServerLevel level : server.getAllLevels()) {
            if (level.players().isEmpty()) continue;
            if (!com.codex.blacklight.config.InfectionEcologyConfig.naturalDimension(level)) continue;
            if (!level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING)
                    || !BuildingInfectionConfig.value(BuildingInfectionConfig.ENABLED)) {
                continue;
            }
            double speedMult = com.codex.blacklight.infection.OutbreakData.infectionSpeedMultiplier(level);
            if (speedMult <= 0.0D) continue;
            if ((now % 20L) == 0L) {
                autoSeedAroundPlayersAndColonies(level, data.stage());
            }
            WaveState wave = state(level);
            if (wave.hasRivalPending() && (now % 2L) == 0L) {
                stepWave(level, com.codex.blacklight.infection.OutbreakData.scaleCap(Mth.clamp(speed * 6, 12, 60), speedMult), true, true, true);
            } else if ((now % 10L) == 0L) {
                stepWave(level, com.codex.blacklight.infection.OutbreakData.scaleCap(Mth.clamp(speed * 2, 2, 16), speedMult), true, false, true);
            }
        }
    }

    private static void autoSeedAroundPlayersAndColonies(ServerLevel level, int stage) {
        WaveState wave = state(level);
        var bData = BuildingInfectionData.get(level);
        for (var c : bData.colonies) {
            if (c.dead || !level.hasChunkAt(c.origin) || !level.isPositionEntityTicking(c.origin)
                    || isProtectedGreenZone(level, c.origin, false)) {
                continue;
            }
            wave.push(c.origin);
            if (!c.surfaces.isEmpty()) {
                long raw = c.surfaces.get(level.random.nextInt(c.surfaces.size()));
                wave.push(BlockPos.of(raw));
            }
        }
        if (wave.frontier.size() >= 1024 && stage < 2) return;
        for (ServerPlayer player : level.players()) {
            if (player.isSpectator()) continue;
            for (int i = 0; i < 10; i++) {
                BlockPos sample = player.blockPosition().offset(
                        level.random.nextInt(49) - 24,
                        level.random.nextInt(11) - 4,
                        level.random.nextInt(49) - 24);
                if (!level.hasChunkAt(sample) || level.isOutsideBuildHeight(sample)) continue;
                BlockState st = level.getBlockState(sample);
                if (isRivalParasiteBlock(st)) {
                    wave.pushFrontRival(sample);
                }
            }
        }
    }

    public static int stepWave(ServerLevel level, int maxConversions) {
        return stepWave(level, maxConversions, false, false, false);
    }

    public static int stepWave(ServerLevel level, int maxConversions, boolean timeBounded) {
        return stepWave(level, maxConversions, timeBounded, false, timeBounded);
    }

    private static int stepWave(ServerLevel level, int maxConversions, boolean timeBounded,
                                boolean rivalOnlyCap, boolean enforceGreenZone) {
        if (level == null || level.isClientSide || maxConversions <= 0) return 0;
        if (!com.codex.blacklight.config.InfectionEcologyConfig.naturalDimension(level)) return 0;
        if (!BuildingInfectionConfig.value(BuildingInfectionConfig.ENABLED)
                || !level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING)) {
            return 0;
        }
        WaveState wave = state(level);
        if (wave.frontier.isEmpty()) return 0;

        long deadline = System.nanoTime() + MAX_TICK_NANOS;
        int converted = 0;
        int nonRivalConverted = 0;
        int rivalConverted = 0;
        int pops = 0;
        int maxPops = Math.max(96, maxConversions * 6);
        int stage = ApexWorldData.get(level).stage();
        long now = level.getGameTime();

        while (converted < maxConversions && pops++ < maxPops && !wave.frontier.isEmpty()
                && (!timeBounded || System.nanoTime() < deadline)) {
            BlockPos center = wave.poll();
            if (center == null || level.isOutsideBuildHeight(center)
                    || !level.getWorldBorder().isWithinBounds(center)
                    || !level.hasChunkAt(center)
                    || !level.isPositionEntityTicking(center)
                    || TerrainWards.protects(level, center) || WorldOutbreakSystem.sanctuary(level, center)) {
                continue;
            }

            BlockState centerState = level.getBlockState(center);
            if (!isOwnBlacklightBlock(centerState)) {
                int res = tryConvertBlockEx(level, center, centerState, wave, stage, now, !rivalOnlyCap || nonRivalConverted < 2, enforceGreenZone);
                if (res > 0) {
                    converted++;
                    if (res == 2) rivalConverted++; else nonRivalConverted++;
                    if (converted >= maxConversions) break;
                }
            }

            int offset = level.random.nextInt(6);
            for (int i = 0; i < 6 && converted < maxConversions; i++) {
                Direction dir = DIRECTIONS[(i + offset) % 6];
                BlockPos nb = center.relative(dir);
                int r1 = tryConvertPosEx(level, nb, wave, stage, now, !rivalOnlyCap || nonRivalConverted < 2, enforceGreenZone);
                if (r1 > 0) {
                    converted++;
                    if (r1 == 2) rivalConverted++; else nonRivalConverted++;
                }
                if (dir.getAxis().isHorizontal() && converted < maxConversions) {
                    int r2 = tryConvertPosEx(level, nb.above(), wave, stage, now, !rivalOnlyCap || nonRivalConverted < 2, enforceGreenZone);
                    if (r2 > 0) {
                        converted++;
                        if (r2 == 2) rivalConverted++; else nonRivalConverted++;
                    } else {
                        int r3 = tryConvertPosEx(level, nb.below(), wave, stage, now, !rivalOnlyCap || nonRivalConverted < 2, enforceGreenZone);
                        if (r3 > 0) {
                            converted++;
                            if (r3 == 2) rivalConverted++; else nonRivalConverted++;
                        }
                    }
                }
            }
        }
        if (rivalOnlyCap && rivalConverted == 0) {
            wave.hasRival = false;
        }
        return converted;
    }

    private static int tryConvertPosEx(ServerLevel level, BlockPos pos, WaveState wave, int stage, long now,
                                       boolean allowNonRival, boolean enforceGreenZone) {
        if (level.isOutsideBuildHeight(pos)
                || !level.getWorldBorder().isWithinBounds(pos)
                || !level.hasChunkAt(pos)
                || !level.isPositionEntityTicking(pos)
                || WorldOutbreakSystem.sanctuary(level, pos)) {
            return 0;
        }
        BlockState state = level.getBlockState(pos);
        return tryConvertBlockEx(level, pos, state, wave, stage, now, allowNonRival, enforceGreenZone);
    }

    private static boolean tryConvertBlock(ServerLevel level, BlockPos pos, BlockState state,
                                           WaveState wave, int stage, long now) {
        return tryConvertBlockEx(level, pos, state, wave, stage, now, true, true) > 0;
    }

    private static int tryConvertBlockEx(ServerLevel level, BlockPos pos, BlockState state,
                                         WaveState wave, int stage, long now,
                                         boolean allowNonRival, boolean enforceGreenZone) {
        if (state.isAir() || isOwnBlacklightBlock(state)) return 0;
        if (state.hasBlockEntity() || !state.getFluidState().isEmpty() || state.getDestroySpeed(level, pos) < 0.0F) {
            return 0;
        }
        if (state.is(Blocks.SPAWNER) || state.is(Blocks.TRIAL_SPAWNER) || state.is(Blocks.VAULT)
                || isProtectedUtilityOrPortalBlock(level, pos, state)) {
            return 0;
        }

        boolean rival = isRivalParasiteBlock(state);
        // Fast-forward and rival counter-growth bypass green zones but never a player field.
        if (enforceGreenZone ? isProtectedGreenZone(level, pos, rival)
                : TerrainWards.protects(level, pos) || WorldOutbreakSystem.sanctuary(level, pos)) return 0;
        if (!rival && !allowNonRival) return 0;
        if (!rival) {
            if (!state.is(BlockTags.LEAVES) && !state.isCollisionShapeFullBlock(level, pos)) {
                return 0;
            }
            if (!isExposedToAirOrNonSolid(level, pos)) {
                return 0;
            }
        }

        BlockState next = pickInfectedBlock(level, pos, state, rival);
        boolean placed = NaturalInfectionPlacement.place(level, pos, next);
        if (!placed) {
            return 0;
        }

        if (rival) {
            // Prioritized counter-devour: push rivals & neighbors straight to front of frontier
            wave.pushFrontRival(pos);
            for (Direction d : HORIZONTAL_DIRECTIONS) {
                wave.pushFrontRival(pos.relative(d));
            }
        } else {
            wave.push(pos);
        }

        if (stage >= 3 && now - wave.lastRemoteCoreTick >= 600L && !isProtectedGreenZone(level, pos, false)) {
            BlockPos above = pos.above();
            if (level.isEmptyBlock(above) && BuildingInfectionSystem.trySeedRemoteApexCore(level, above)) {
                wave.lastRemoteCoreTick = now;
            }
        }
        return rival ? 2 : 1;
    }

    private static boolean isProtectedUtilityOrPortalBlock(ServerLevel level, BlockPos pos, BlockState state) {
        if (state.is(BlockTags.WITHER_IMMUNE)
                || state.is(Blocks.OBSIDIAN)
                || state.is(Blocks.CRYING_OBSIDIAN)
                || state.is(Blocks.RESPAWN_ANCHOR)
                || state.is(Blocks.REINFORCED_DEEPSLATE)
                || state.is(Blocks.ANCIENT_DEBRIS)
                || state.is(Blocks.NETHERITE_BLOCK)
                || state.is(Blocks.LODESTONE)) {
            return true;
        }
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (Direction d : DIRECTIONS) {
            cursor.setWithOffset(pos, d);
            if (level.hasChunkAt(cursor) && level.getBlockState(cursor).is(Blocks.NETHER_PORTAL)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isOwnBlacklightBlock(BlockState state) {
        var block = state.getBlock();
        Boolean cached = OWN_BLOCK_CACHE.get(block);
        if (cached != null) return cached;
        ResourceLocation key = BuiltInRegistries.BLOCK.getKey(block);
        boolean res = key != null && "blacklight".equals(key.getNamespace());
        OWN_BLOCK_CACHE.putIfAbsent(block, res);
        return res;
    }

    public static boolean isRivalParasiteBlock(BlockState state) {
        var block = state.getBlock();
        Boolean cached = RIVAL_BLOCK_CACHE.get(block);
        if (cached != null) return cached;
        ResourceLocation key = BuiltInRegistries.BLOCK.getKey(block);
        boolean res = (key != null && ParasiteSupremacy.isParasiteNamespace(key.getNamespace()))
                || state.is(Blocks.SCULK) || state.is(Blocks.SCULK_VEIN);
        RIVAL_BLOCK_CACHE.putIfAbsent(block, res);
        return res;
    }

    private static boolean isExposedToAirOrNonSolid(ServerLevel level, BlockPos pos) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (Direction d : DIRECTIONS) {
            cursor.setWithOffset(pos, d);
            if (!level.hasChunkAt(cursor)) continue;
            BlockState adj = level.getBlockState(cursor);
            if (adj.isAir() || !adj.isCollisionShapeFullBlock(level, cursor) || !adj.getFluidState().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private static BlockState pickInfectedBlock(ServerLevel level, BlockPos pos, BlockState before, boolean rival) {
        int bucket = Math.floorMod(pos.getX() * 73856093 ^ pos.getY() * 19349663 ^ pos.getZ() * 83492791, 100);
        if (rival) {
            if (!before.isCollisionShapeFullBlock(level, pos)) {
                return bucket < 65
                        ? ModBlocks.TISSUE_ATTACHMENT.get().defaultBlockState().setValue(TissueAttachmentBlock.AGE, 2)
                        : Blocks.AIR.defaultBlockState();
            }
            if (bucket < 45) return ModBlocks.HIVE_FLESH.get().defaultBlockState();
            if (bucket < 75) return ModBlocks.HIVE_VEIN.get().defaultBlockState();
            return ModBlocks.INFECTED_STONE.get().defaultBlockState();
        }
        if (before.is(BlockTags.LEAVES)) {
            return bucket < 35 ? Blocks.AIR.defaultBlockState() : ModBlocks.HIVE_MEMBRANE.get().defaultBlockState();
        }
        if (before.is(BlockTags.DIRT) || before.is(BlockTags.SAND) || before.is(BlockTags.SNOW)
                || before.is(Blocks.GRAVEL) || before.is(Blocks.CLAY)) {
            if (bucket < 14) return ModBlocks.HIVE_VEIN.get().defaultBlockState();
            if (bucket < 20) return ModBlocks.HIVE_FLESH.get().defaultBlockState();
            return ModBlocks.INFECTED_SOIL.get().defaultBlockState();
        }
        if (before.is(BlockTags.LOGS) || before.is(BlockTags.PLANKS)) {
            if (bucket < 40) return ModBlocks.HIVE_FLESH.get().defaultBlockState();
            if (bucket < 65) return ModBlocks.HIVE_VEIN.get().defaultBlockState();
            return ModBlocks.HIVE_CARAPACE.get().defaultBlockState();
        }
        if (bucket < 12) return ModBlocks.HIVE_VEIN.get().defaultBlockState();
        if (bucket < 22) return ModBlocks.HIVE_FLESH.get().defaultBlockState();
        if (bucket < 28) return ModBlocks.HIVE_CARAPACE.get().defaultBlockState();
        return ModBlocks.INFECTED_STONE.get().defaultBlockState();
    }
}
