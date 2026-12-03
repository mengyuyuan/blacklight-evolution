package com.codex.blacklight.city;

import com.codex.blacklight.city.UrbanApocalypseRules.VariantMix;
import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.entity.BlacklightHunter;
import com.codex.blacklight.entity.BlacklightMutant;
import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.swarm.SwarmController;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * R14 M5 Macro-Horde Proxy <-> Embodied Entity Seamless Hydration Bridge (SavedData).
 * - Maintains strictly population-conserving MacroPools per high-infection urban sector:
 *     pool.reserve + pool.hydrated + pool.killed == pool.totalSeeded (ALWAYS!)
 * - Feeds HordeFrontHud / HordeVistaPayload for distant 56..140m CrowdProxySimulation visuals at 0 server entity cost.
 * - Seamlessly hydrates exact Common/Hunter/Brute ratios within <56m of viewers under BattlefieldBudget & local entity cap (<=20).
 * - Real player/military kills permanently decrement the macro horde (zero phantom respawn!).
 * - When players depart (>84m), surviving tagged mobs cleanly dehydrate back into pool.reserve with 100% conservation!
 */
@EventBusSubscriber(modid = "blacklight")
public final class HordeHydrationBridge extends SavedData {
    private static final String DATA_NAME = "blacklight_macro_horde_bridge";
    public static final String TAG_MACRO_SECTOR = "BlacklightMacroHordeSector";
    public static final int MAX_POOLS = 64;
    public static final int MAX_SEEDED_PER_SECTOR = 48;
    public static final int LOCAL_HYDRATION_CAP = 20;
    public static final double HYDRATE_RANGE = 56.0;
    public static final double DEHYDRATE_RANGE = 84.0;
    public static final double VISTA_MAX_RANGE = 144.0;

    public static final class MacroPool {
        public final long sectorKey;
        public BlockPos anchor;
        public int totalSeeded;
        public int reserve;
        public int hydrated;
        public int killed;
        public int infectionLevel;
        public final transient Set<UUID> activeMobIds = new LinkedHashSet<>();

        public MacroPool(long sectorKey, BlockPos anchor, int totalSeeded, int infectionLevel) {
            this.sectorKey = sectorKey;
            this.anchor = anchor.immutable();
            this.totalSeeded = Mth.clamp(totalSeeded, 0, MAX_SEEDED_PER_SECTOR);
            this.reserve = this.totalSeeded;
            this.infectionLevel = Mth.clamp(infectionLevel, 0, 1000);
        }

        public int livingTotal() {
            return reserve + hydrated;
        }
    }

    private final Map<Long, MacroPool> pools = new LinkedHashMap<>();
    private final transient Set<UUID> selfDehydratingIds = new HashSet<>();

    public HordeHydrationBridge() {}

    public static HordeHydrationBridge get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                new Factory<>(HordeHydrationBridge::new, HordeHydrationBridge::load),
                DATA_NAME);
    }

    public static HordeHydrationBridge getIfPresent(ServerLevel level) {
        return level.getDataStorage().get(
                new Factory<>(HordeHydrationBridge::new, HordeHydrationBridge::load),
                DATA_NAME);
    }

    public int poolCount() { return pools.size(); }
    public MacroPool pool(long sectorKey) { return pools.get(sectorKey); }
    public Map<Long, MacroPool> allPools() { return Map.copyOf(pools); }

    public int totalMacroReserve() {
        int s = 0;
        for (MacroPool p : pools.values()) s += p.reserve;
        return s;
    }

    public int totalHydratedCount() {
        int s = 0;
        for (MacroPool p : pools.values()) s += p.hydrated;
        return s;
    }

    /** Seeds or tops up a finite macro-horde front at {@code anchor} (never exceeds MAX_SEEDED_PER_SECTOR). */
    public MacroPool seedMacroFront(BlockPos anchor, int count, int infectionLevel) {
        if (anchor == null || count <= 0) return null;
        long key = sectorKey(anchor);
        MacroPool existing = pools.get(key);
        if (existing != null) {
            int room = Math.max(0, MAX_SEEDED_PER_SECTOR - existing.totalSeeded);
            int add = Math.min(room, count);
            if (add > 0) {
                existing.totalSeeded += add;
                existing.reserve += add;
                existing.infectionLevel = Math.max(existing.infectionLevel, Mth.clamp(infectionLevel, 0, 1000));
                setDirty();
            }
            return existing;
        }
        if (pools.size() >= MAX_POOLS) return null;
        MacroPool created = new MacroPool(key, anchor, count, infectionLevel);
        pools.put(key, created);
        setDirty();
        return created;
    }

    /** Clears all macro pools for clean test isolation. */
    public void clearAllForTest(ServerLevel level) {
        if (level != null) {
            for (MacroPool p : pools.values()) {
                for (UUID id : List.copyOf(p.activeMobIds)) {
                    Entity e = level.getEntity(id);
                    if (e != null && !e.isRemoved()) {
                        selfDehydratingIds.add(id);
                        e.discard();
                    }
                }
                p.activeMobIds.clear();
            }
        }
        selfDehydratingIds.clear();
        pools.clear();
        setDirty();
    }

    /** Supplies nearest active macro-horde front within 144m to HordeFrontHud -> CrowdProxySimulation! */
    public static MacroPool nearestActiveMacroFront(ServerLevel level, Vec3 viewerPos) {
        if (level == null || viewerPos == null) return null;
        HordeHydrationBridge bridge = getIfPresent(level);
        if (bridge == null || bridge.pools.isEmpty()) return null;
        MacroPool best = null;
        double bestDistSq = VISTA_MAX_RANGE * VISTA_MAX_RANGE;
        for (MacroPool p : bridge.pools.values()) {
            if (p.livingTotal() <= 0) continue;
            double d2 = viewerPos.distanceToSqr(p.anchor.getX() + 0.5, p.anchor.getY() + 0.5, p.anchor.getZ() + 0.5);
            if (d2 < bestDistSq) {
                bestDistSq = d2;
                best = p;
            }
        }
        return best;
    }

    /** Permanently decrements macro pool when a hydrated macro-horde mob is killed in combat (LOWEST priority, strict &&). */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onLivingDeath(LivingDeathEvent event) {
        if (event.isCanceled() || !(event.getEntity().level() instanceof ServerLevel level)) return;
        var entity = event.getEntity();
        var pd = entity.getPersistentData();
        if (!pd.contains(TAG_MACRO_SECTOR, Tag.TAG_LONG)) return;
        long key = pd.getLong(TAG_MACRO_SECTOR);
        HordeHydrationBridge bridge = getIfPresent(level);
        if (bridge == null) return;
        MacroPool pool = bridge.pools.get(key);
        if (pool == null) return;
        if (pool.activeMobIds.remove(entity.getUUID()) && pool.hydrated > 0) {
            pool.hydrated--;
            pool.killed++;
            bridge.setDirty();
            decrementWardInfection(level, pool);
        }
    }

    /**
     * Exact RemovalReason accounting on EntityLeaveLevelEvent:
     * - ConsumeSystem / combat discard() -> permanently counts as pool.killed++ (zero infinite consume farm!)
     * - Natural chunk unload / Peaceful despawn -> losslessly refunds pool.reserve++!
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onEntityLeaveLevel(EntityLeaveLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        Entity entity = event.getEntity();
        if (entity == null || !entity.getPersistentData().contains(TAG_MACRO_SECTOR, Tag.TAG_LONG)) return;
        HordeHydrationBridge bridge = getIfPresent(level);
        if (bridge == null) return;
        if (bridge.selfDehydratingIds.remove(entity.getUUID())) return;
        long key = entity.getPersistentData().getLong(TAG_MACRO_SECTOR);
        MacroPool pool = bridge.pools.get(key);
        if (pool == null) return;
        if (!pool.activeMobIds.remove(entity.getUUID()) || pool.hydrated <= 0) return;

        Entity.RemovalReason reason = entity.getRemovalReason();
        if (reason == Entity.RemovalReason.UNLOADED_TO_CHUNK
                || reason == Entity.RemovalReason.UNLOADED_WITH_PLAYER
                || level.getDifficulty() == Difficulty.PEACEFUL) {
            pool.hydrated--;
            pool.reserve++;
            bridge.setDirty();
        } else if (reason == Entity.RemovalReason.DISCARDED || reason == Entity.RemovalReason.KILLED) {
            pool.hydrated--;
            pool.killed++;
            bridge.setDirty();
            decrementWardInfection(level, pool);
        } else {
            pool.hydrated--;
            pool.reserve++;
            bridge.setDirty();
        }
    }

    private static void decrementWardInfection(ServerLevel level, MacroPool pool) {
        var wardSim = WardSimLedger.getIfPresent(level);
        if (wardSim != null && FutianMap.inside(pool.anchor.getX(), pool.anchor.getZ())) {
            var ws = wardSim.peek(pool.sectorKey);
            if (ws != null && ws.infection() > 0) {
                wardSim.updateSector(pool.sectorKey, new WardSimRules.WardState(
                        Math.max(0, ws.infection() - 6), ws.hiveLevel(), ws.biomass(), ws.civilians(),
                        ws.sheltered(), ws.garrison(), ws.ammo(), ws.food(), ws.morale(), ws.order(),
                        ws.heat(), ws.power(), level.getGameTime()));
            }
        }
    }

    /** Reconciles disk-loaded macro-horde mobs cleanly so chunk reload never leaks or breaks conservation! */
    @SubscribeEvent
    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !event.loadedFromDisk() || !(event.getLevel() instanceof ServerLevel sl)) return;
        Entity e = event.getEntity();
        if (e == null || !e.getPersistentData().contains(TAG_MACRO_SECTOR, Tag.TAG_LONG)) return;
        // Never delete a SwarmController-bound minion on chunk reload — cleanly detach its macro tag instead!
        if (e instanceof Mob m && SwarmController.bound(m)) {
            e.getPersistentData().remove(TAG_MACRO_SECTOR);
            return;
        }
        HordeHydrationBridge bridge = getIfPresent(sl);
        long key = e.getPersistentData().getLong(TAG_MACRO_SECTOR);
        MacroPool pool = bridge == null ? null : bridge.pools.get(key);
        if (pool == null || pool.livingTotal() <= 0) {
            e.discard();
            event.setCanceled(true);
            return;
        }
        // Return disk-saved macro mob cleanly to reserve when its pool was reloaded dehydrated
        if (!pool.activeMobIds.contains(e.getUUID())) {
            if (pool.hydrated < pool.totalSeeded - pool.killed && pool.reserve > 0) {
                pool.reserve--;
                pool.hydrated++;
                pool.activeMobIds.add(e.getUUID());
                bridge.setDirty();
            } else {
                e.discard();
                event.setCanceled(true);
            }
        }
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (level.getGameTime() % 40L != 37L || level.players().isEmpty()) return;
        boolean futian = level.dimension().equals(CityTravel.CITY) && CitySystem.futian(level);
        HordeHydrationBridge bridge = futian ? get(level) : getIfPresent(level);
        if (bridge == null) return;
        if (futian) bridge.syncFromWardSim(level);
        bridge.tickHydrationStep(level, collectViewerAnchors(level));
    }

    /** Seeds macro-horde reserves organically from high-infection Futian WardSimLedger sectors & evicts liberated pools! */
    public void syncFromWardSim(ServerLevel level) {
        var wardSim = WardSimLedger.getIfPresent(level);
        if (wardSim == null) return;
        boolean dirty = false;
        // Evict fully depleted pools once their ward infection drops below 200 (prevents permanent MAX_POOLS saturation!)
        Iterator<Map.Entry<Long, MacroPool>> pit = pools.entrySet().iterator();
        while (pit.hasNext()) {
            var e = pit.next();
            MacroPool p = e.getValue();
            if (p.livingTotal() <= 0) {
                var ws = wardSim.peek(e.getKey());
                if (ws == null || ws.infection() < 200) {
                    pit.remove();
                    dirty = true;
                }
            }
        }
        for (var entry : wardSim.allSectors().entrySet()) {
            long wardKey = entry.getKey();
            var ws = entry.getValue();
            if (ws.infection() < 500) continue;
            // WardSimLedger uses CrisisDistrict.sector -> ChunkPos.asLong(sx, sz) where X is LOW 32 bits & Z is HIGH 32 bits!
            int sx = ChunkPos.getX(wardKey);
            int sz = ChunkPos.getZ(wardKey);
            int wx = sx * 128 + 64;
            int wz = sz * 128 + 64;
            if (!FutianMap.inside(wx, wz)) continue;
            // Snap anchor onto nearest real ReliefRoads street tile instead of blind skyscraper core!
            BlockPos anchor = ReliefRoads.nearestRoadPos(new BlockPos(wx, 65, wz));
            int targetSeeded = Mth.clamp((ws.infection() - 400) / 14, 8, MAX_SEEDED_PER_SECTOR);
            if (!pools.containsKey(wardKey)) {
                // If at MAX_POOLS, evict any depleted pool immediately so active frontline sectors are never starved!
                if (pools.size() >= MAX_POOLS) {
                    Long depletedKey = null;
                    for (var pe : pools.entrySet()) {
                        if (pe.getValue().livingTotal() <= 0) {
                            depletedKey = pe.getKey();
                            break;
                        }
                    }
                    if (depletedKey != null) pools.remove(depletedKey);
                }
                if (pools.size() < MAX_POOLS) {
                    pools.put(wardKey, new MacroPool(wardKey, anchor, targetSeeded, ws.infection()));
                    dirty = true;
                }
            } else {
                MacroPool existing = pools.get(wardKey);
                existing.infectionLevel = ws.infection();
                // Organically scale pool reserve upward as sector infection escalates toward 1000 (preserving conservation!)
                if (targetSeeded > existing.totalSeeded && existing.livingTotal() > 0) {
                    int add = targetSeeded - existing.totalSeeded;
                    existing.totalSeeded += add;
                    existing.reserve += add;
                    dirty = true;
                }
            }
        }
        if (dirty) setDirty();
    }

    /** Public deterministic hydration/dehydration step callable from both live ticks and GameTests! */
    public void tickHydrationStep(ServerLevel level, List<Vec3> viewerAnchors) {
        List<Vec3> anchors = viewerAnchors == null ? List.of() : viewerAnchors;
        boolean canSpawn = level.getDifficulty() != Difficulty.PEACEFUL
                && level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING);
        boolean dirty = false;

        int totalHydratedNow = 0;
        // 1) Reconcile active hydrated mobs & dehydrate mobs whose viewers departed (>84m horizontally) back to pool.reserve!
        for (MacroPool pool : pools.values()) {
            Iterator<UUID> it = pool.activeMobIds.iterator();
            while (it.hasNext()) {
                UUID id = it.next();
                Entity raw = level.getEntity(id);
                if (raw == null) {
                    // Fallback if unloaded without EntityLeaveLevelEvent -> return cleanly to reserve
                    it.remove();
                    if (pool.hydrated > 0) {
                        pool.hydrated--;
                        pool.reserve++;
                        dirty = true;
                    }
                    continue;
                }
                if (!(raw instanceof Mob mob) || !mob.isAlive() || mob.isRemoved()) {
                    it.remove();
                    if (pool.hydrated > 0) {
                        pool.hydrated--;
                        if (level.getDifficulty() == Difficulty.PEACEFUL) pool.reserve++;
                        else pool.killed++;
                        dirty = true;
                    }
                    continue;
                }
                double d2 = nearestHorizDistSq(anchors, mob.getX(), mob.getZ());
                if (d2 > DEHYDRATE_RANGE * DEHYDRATE_RANGE
                        && !mob.isPassenger() && !mob.isLeashed() && !SwarmController.bound(mob)) {
                    UUID mid = mob.getUUID();
                    selfDehydratingIds.add(mid);
                    try {
                        mob.discard();
                    } finally {
                        selfDehydratingIds.remove(mid);
                    }
                    it.remove();
                    if (pool.hydrated > 0) {
                        pool.hydrated--;
                        pool.reserve++;
                        dirty = true;
                    }
                } else {
                    totalHydratedNow++;
                }
            }
        }

        // 2) Hydrate close-range (<56m horizontally) stocked macro pools under strict BattlefieldBudget & local entity cap!
        if (canSpawn && !anchors.isEmpty() && totalHydratedNow < LOCAL_HYDRATION_CAP) {
            int budgetRemaining = BattlefieldBudget.remaining(level.getServer());
            for (MacroPool pool : pools.values()) {
                if (pool.reserve <= 0 || totalHydratedNow >= LOCAL_HYDRATION_CAP || budgetRemaining <= 0) continue;
                double d2 = nearestHorizDistSq(anchors, pool.anchor.getX() + 0.5, pool.anchor.getZ() + 0.5);
                if (d2 > HYDRATE_RANGE * HYDRATE_RANGE) continue;
                if (!level.hasChunkAt(pool.anchor) || !level.isPositionEntityTicking(pool.anchor)) continue;

                int want = UrbanApocalypseRules.computeHydrationAllocation(
                        pool.reserve, totalHydratedNow, LOCAL_HYDRATION_CAP, budgetRemaining, 4);
                if (want <= 0) continue;

                VariantMix mix = UrbanApocalypseRules.splitMacroHydrationMix(want, pool.infectionLevel);
                int spawned = 0;
                spawned += spawnMixBatch(level, pool, mix.common(), 0);
                spawned += spawnMixBatch(level, pool, mix.hunter(), 1);
                spawned += spawnMixBatch(level, pool, mix.brute(), 2);
                if (spawned > 0) {
                    totalHydratedNow += spawned;
                    budgetRemaining = Math.max(0, budgetRemaining - spawned);
                    dirty = true;
                }
            }
        }

        if (dirty) setDirty();
    }

    private static int spawnMixBatch(ServerLevel level, MacroPool pool, int count, int kindCode) {
        int spawned = 0;
        for (int i = 0; i < count; i++) {
            if (pool.reserve <= 0) break;
            for (int attempt = 0; attempt < 3; attempt++) {
                double ang = level.random.nextDouble() * Math.PI * 2.0;
                double rad = 1.5 + level.random.nextDouble() * 5.0;
                int sx = pool.anchor.getX() + Mth.floor(Math.cos(ang) * rad);
                int sz = pool.anchor.getZ() + Mth.floor(Math.sin(ang) * rad);
                BlockPos probe = new BlockPos(sx, pool.anchor.getY(), sz);
                if (!level.hasChunkAt(probe) || !level.isPositionEntityTicking(probe)
                        || !level.getWorldBorder().isWithinBounds(probe)) {
                    continue;
                }
                int gy = findStreetSurfaceY(level, sx, pool.anchor.getY(), sz);
                if (gy == Integer.MIN_VALUE) continue;

                Mob mob;
                if (kindCode == 2) {
                    BlacklightMutant b = ModEntities.BLACKLIGHT_BRUTE.get().create(level);
                    mob = b;
                } else if (kindCode == 1) {
                    BlacklightHunter h = ModEntities.BLACKLIGHT_HUNTER.get().create(level);
                    mob = h;
                } else {
                    BlacklightCommonInfected c = ModEntities.COMMON_INFECTED.get().create(level);
                    mob = c;
                }
                if (mob == null) break;
                mob.moveTo(sx + 0.5, gy, sz + 0.5, level.random.nextFloat() * 360.0F, 0.0F);
                if (!level.noCollision(mob)) continue;
                // Take 1 BattlefieldBudget slot ONLY after placement is validated so failed probes never waste slots!
                if (!BattlefieldBudget.take(level.getServer(), 1)) return spawned;
                mob.setPersistenceRequired();
                mob.getPersistentData().putLong(TAG_MACRO_SECTOR, pool.sectorKey);
                mob.getPersistentData().putBoolean("BlacklightAssimilationSettled", true);
                // Atomically pre-reserve slot BEFORE addFreshEntity so synchronous join/death callbacks stay 100% conserved!
                pool.reserve--;
                pool.hydrated++;
                pool.activeMobIds.add(mob.getUUID());
                if (level.addFreshEntity(mob)) {
                    spawned++;
                    break;
                } else {
                    if (pool.activeMobIds.remove(mob.getUUID()) && pool.hydrated > 0) {
                        pool.hydrated--;
                        pool.reserve++;
                    }
                }
            }
        }
        return spawned;
    }

    /** Finds a solid non-fluid floor within +-16 blocks of anchorY (never snaps street hordes onto Y=160 skyscraper roofs!). */
    private static int findStreetSurfaceY(ServerLevel level, int x, int anchorY, int z) {
        int minY = Math.max(level.getMinBuildHeight() + 1, anchorY - 12);
        int maxY = Math.min(level.getMaxBuildHeight() - 3, anchorY + 14);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int dy = 0; dy <= 14; dy++) {
            for (int sign : dy == 0 ? new int[]{0} : new int[]{1, -1}) {
                int y = anchorY + dy * sign;
                if (y < minY || y > maxY) continue;
                cursor.set(x, y, z);
                if (!level.getFluidState(cursor).isEmpty() || !level.getFluidState(cursor.below()).isEmpty()
                        || !level.getFluidState(cursor.above()).isEmpty()) continue;
                if (!level.getBlockState(cursor).getCollisionShape(level, cursor).isEmpty()) continue;
                if (!level.getBlockState(cursor.above()).getCollisionShape(level, cursor.above()).isEmpty()) continue;
                if (!level.getBlockState(cursor.below()).getCollisionShape(level, cursor.below()).isEmpty()) {
                    return y;
                }
            }
        }
        return Integer.MIN_VALUE;
    }

    private static List<Vec3> collectViewerAnchors(ServerLevel level) {
        List<Vec3> out = new ArrayList<>();
        for (ServerPlayer p : level.players()) {
            if (p.isAlive() && !p.isSpectator()) out.add(p.position());
        }
        return out;
    }

    private static double nearestHorizDistSq(List<Vec3> anchors, double x, double z) {
        double best = Double.MAX_VALUE;
        for (Vec3 a : anchors) {
            double dx = a.x - x, dz = a.z - z;
            double d2 = dx * dx + dz * dz;
            if (d2 < best) best = d2;
        }
        return best;
    }

    private static long sectorKey(BlockPos pos) {
        return CrisisDistrict.sector(pos);
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (MacroPool p : pools.values()) {
            CompoundTag pt = new CompoundTag();
            pt.putLong("Key", p.sectorKey);
            pt.putLong("Anchor", p.anchor.asLong());
            pt.putInt("Seeded", p.totalSeeded);
            // Persist hydrated mobs folded back into reserve cleanly; activeMobIds is transient runtime state!
            pt.putInt("Reserve", Math.min(p.totalSeeded, p.reserve + p.hydrated));
            pt.putInt("Killed", p.killed);
            pt.putInt("Inf", p.infectionLevel);
            list.add(pt);
        }
        tag.put("Pools", list);
        return tag;
    }

    public static HordeHydrationBridge load(CompoundTag tag, HolderLookup.Provider registries) {
        HordeHydrationBridge bridge = new HordeHydrationBridge();
        ListTag list = tag.getList("Pools", Tag.TAG_COMPOUND);
        for (int i = 0; i < Math.min(MAX_POOLS, list.size()); i++) {
            CompoundTag pt = list.getCompound(i);
            long key = pt.getLong("Key");
            BlockPos anchor = BlockPos.of(pt.getLong("Anchor"));
            int seeded = Mth.clamp(pt.getInt("Seeded"), 0, MAX_SEEDED_PER_SECTOR);
            int inf = Mth.clamp(pt.getInt("Inf"), 0, 1000);
            MacroPool pool = new MacroPool(key, anchor, seeded, inf);
            int killed = Mth.clamp(pt.getInt("Killed"), 0, seeded);
            int reserve = Mth.clamp(pt.getInt("Reserve"), 0, seeded - killed);
            pool.killed = killed;
            pool.reserve = reserve;
            pool.hydrated = 0;
            bridge.pools.put(key, pool);
        }
        return bridge;
    }
}
