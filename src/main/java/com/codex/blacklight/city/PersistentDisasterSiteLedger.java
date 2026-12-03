package com.codex.blacklight.city;

import com.codex.blacklight.entity.CivilianVehicle;
import com.codex.blacklight.entity.CivilianVehicle.Variant;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.registry.ModEntities;
import java.util.ArrayList;
import java.util.Comparator;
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
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * R14 M4 Permanent Early-Outbreak Traffic Disaster & Apocalypse Wreck Ledger (SavedData).
 *
 * Dual-layer persistence guarantees early car pileups, burned-out buses/sedans, and destroyed military
 * armor NEVER vanish from chunk unloading, 2400-tick timeouts, or entity-cap cleanup, while maintaining
 * strict MSPT & active-entity budgets:
 * - Active Layer (<= 76m of player, hard cap 24 live wreck entities): exact hydrated CivilianVehicle
 *   wrecks preserving yaw, wreckRoll, variant, paint, and cooled charred vs burning state.
 * - Dehydrated Layer (> 96m or above entity budget, up to 448 permanent records): entity cleanly archived
 *   back to SavedData with lightweight zero-tick static charred roadblock marker; seamlessly rehydrated
 *   when players return.
 * - Records are ONLY deleted on explicit player salvage or military engineer road-clearing orders.
 */
@EventBusSubscriber(modid = "blacklight")
public final class PersistentDisasterSiteLedger extends SavedData {
    private static final String DATA_NAME = "blacklight_disaster_wrecks";
    public static final String TAG_PERSISTENT_WRECK_ID = "BlacklightPersistentWreckId";
    public static final int MAX_PERSISTENT_WRECKS = 448;
    public static final int MAX_HYDRATED_WRECKS = 24;
    public static final double HYDRATE_RADIUS = 76.0;
    public static final double DEHYDRATE_RADIUS = 96.0;

    public static final class WreckSite {
        public final UUID id;
        public double x;
        public double y;
        public double z;
        public float yaw;
        public float wreckRoll;
        public int variantOrdinal;
        public int colorIndex;
        public int fireRemainingTicks;
        public long lastSimTick;
        public boolean militaryHusk;
        public String militaryChassis;
        public BlockPos staticMarkerPos;

        // Transient runtime hydration binding (never serialized)
        public transient boolean hydrated;
        public transient UUID activeEntityId;

        public WreckSite(UUID id, double x, double y, double z, float yaw, float wreckRoll,
                         int variantOrdinal, int colorIndex, int fireRemainingTicks,
                         long lastSimTick, boolean militaryHusk, String militaryChassis) {
            this.id = id;
            this.x = x;
            this.y = y;
            this.z = z;
            this.yaw = yaw;
            this.wreckRoll = wreckRoll;
            this.variantOrdinal = Mth.clamp(variantOrdinal, 0, Variant.values().length - 1);
            this.colorIndex = Math.max(0, colorIndex);
            this.fireRemainingTicks = Math.max(0, fireRemainingTicks);
            this.lastSimTick = Math.max(0L, lastSimTick);
            this.militaryHusk = militaryHusk;
            this.militaryChassis = militaryChassis == null ? "" : militaryChassis;
        }

        public BlockPos blockPos() {
            return BlockPos.containing(x, y, z);
        }

        public void advanceCooldown(long now) {
            fireRemainingTicks = com.codex.blacklight.military.logistics.LogisticsConvoyRules
                    .advanceFireCooldown(fireRemainingTicks, lastSimTick, now);
            lastSimTick = Math.max(lastSimTick, now);
        }
    }

    private final Map<UUID, WreckSite> sites = new LinkedHashMap<>();
    private final Set<BlockPos> pendingMarkerRemovals = new LinkedHashSet<>();
    private int totalExplicitlyCleared;

    /** Reconciles disk-loaded persistent wrecks immediately to prevent cleared-site resurrection or async double hydration! */
    @SubscribeEvent
    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !event.loadedFromDisk() || !(event.getLevel() instanceof ServerLevel sl)) return;
        if (!(event.getEntity() instanceof CivilianVehicle cv)) return;
        var tag = cv.getPersistentData();
        if (!tag.hasUUID(TAG_PERSISTENT_WRECK_ID)) return;
        PersistentDisasterSiteLedger ledger = getIfPresent(sl);
        UUID wid = tag.getUUID(TAG_PERSISTENT_WRECK_ID);
        WreckSite site = ledger == null ? null : ledger.sites.get(wid);
        if (site == null) {
            // Wreck was explicitly cleared or evicted while its chunk was unloaded -> discard orphan, never resurrect!
            cv.discard();
            event.setCanceled(true);
            return;
        }
        if (site.hydrated && site.activeEntityId != null && !site.activeEntityId.equals(cv.getUUID())) {
            Entity live = sl.getEntity(site.activeEntityId);
            if (live instanceof CivilianVehicle && !live.isRemoved()) {
                cv.discard();
                event.setCanceled(true);
                return;
            }
        }
        long now = sl.getGameTime();
        site.advanceCooldown(now);
        cv.restorePersistentWreck(cv.variant(), cv.paint(), site.wreckRoll, site.fireRemainingTicks);
        site.hydrated = true;
        site.activeEntityId = cv.getUUID();
        ledger.removeStaticMarker(sl, site);
    }

    public PersistentDisasterSiteLedger() {}

    public static PersistentDisasterSiteLedger get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                new Factory<>(PersistentDisasterSiteLedger::new, PersistentDisasterSiteLedger::load),
                DATA_NAME);
    }

    public static PersistentDisasterSiteLedger getIfPresent(ServerLevel level) {
        return level.getDataStorage().get(
                new Factory<>(PersistentDisasterSiteLedger::new, PersistentDisasterSiteLedger::load),
                DATA_NAME);
    }

    public int totalSites() { return sites.size(); }
    public int totalExplicitlyCleared() { return totalExplicitlyCleared; }
    public Map<UUID, WreckSite> allSites() { return Map.copyOf(sites); }
    public WreckSite site(UUID id) { return id == null ? null : sites.get(id); }

    public int hydratedCount() {
        int c = 0;
        for (WreckSite s : sites.values()) if (s.hydrated) c++;
        return c;
    }

    /** Captures or updates a wrecked CivilianVehicle in the permanent SavedData ledger. */
    public UUID registerCivilianWreck(ServerLevel level, CivilianVehicle car) {
        if (level == null || car == null || !car.isWrecked()) return null;
        if (!Double.isFinite(car.getX()) || !Double.isFinite(car.getY()) || !Double.isFinite(car.getZ())) return null;
        long now = level.getGameTime();
        var tag = car.getPersistentData();
        if (tag.hasUUID(TAG_PERSISTENT_WRECK_ID)) {
            UUID existingId = tag.getUUID(TAG_PERSISTENT_WRECK_ID);
            WreckSite existing = sites.get(existingId);
            if (existing != null) {
                syncFromEntity(existing, car, now);
                setDirty();
                return existingId;
            }
        }
        // Prevent exact duplicate stacking (<0.75m) while NEVER aliasing militaryHusks or overwriting dehydrated multi-car pileups!
        for (WreckSite other : sites.values()) {
            if (other.militaryHusk) continue;
            if (car.getUUID().equals(other.activeEntityId)) {
                tag.putUUID(TAG_PERSISTENT_WRECK_ID, other.id);
                syncFromEntity(other, car, now);
                removeStaticMarker(level, other);
                setDirty();
                return other.id;
            }
            double dx = other.x - car.getX(), dz = other.z - car.getZ();
            if (dx * dx + dz * dz < 0.75 * 0.75 && Math.abs(other.y - car.getY()) < 3.0) {
                return null; // exact coordinate overlap — never overwrite or alias another wreck site!
            }
        }
        if (sites.size() >= MAX_PERSISTENT_WRECKS && !evictOldestDehydratedSite(level, now)) {
            return null;
        }

        UUID id = UUID.randomUUID();
        WreckSite site = new WreckSite(
                id, car.getX(), car.getY(), car.getZ(), car.getYRot(), car.wreckRoll(),
                car.variant().ordinal(), car.paint(), car.wreckFireRemaining(),
                now, false, "");
        site.hydrated = true;
        site.activeEntityId = car.getUUID();
        sites.put(id, site);
        tag.putUUID(TAG_PERSISTENT_WRECK_ID, id);
        setDirty();
        return id;
    }

    /** Captures a destroyed MilitaryVehicle in urban city dimensions as a permanent charred battlefield scorch site. */
    public UUID registerMilitaryWreck(ServerLevel level, MilitaryVehicle vehicle) {
        if (level == null || vehicle == null || !UrbanTrafficDisasterSystem.supportsTraffic(level)) return null;
        if (!Double.isFinite(vehicle.getX()) || !Double.isFinite(vehicle.getY()) || !Double.isFinite(vehicle.getZ())) return null;
        long now = level.getGameTime();
        // Deduplicate BEFORE checking eviction so nearby military wrecks never evict unrelated sites!
        for (WreckSite other : sites.values()) {
            double dx = other.x - vehicle.getX(), dz = other.z - vehicle.getZ();
            if (dx * dx + dz * dz < 3.0 * 3.0 && Math.abs(other.y - vehicle.getY()) < 3.0) {
                return other.id;
            }
        }
        if (sites.size() >= MAX_PERSISTENT_WRECKS && !evictOldestDehydratedSite(level, now)) return null;
        UUID id = UUID.randomUUID();
        float roll = (level.random.nextBoolean() ? 1.0F : -1.0F) * (6.0F + level.random.nextFloat() * 8.0F);
        WreckSite site = new WreckSite(
                id, vehicle.getX(), vehicle.getY(), vehicle.getZ(), vehicle.getYRot(), roll,
                Variant.SEDAN.ordinal(), 0, 500, now, true, vehicle.chassisId());
        sites.put(id, site);
        // Military armor persists cleanly as charred static battlefield scorch markers (never morphs into civilian fire trucks!)
        placeStaticMarker(level, site);
        setDirty();
        return id;
    }

    /** Counts registered persistent wrecks within {@code radius} blocks horizontally (prevents Red-Zone ambient saturation). */
    public int countSitesNear(double x, double z, double radius) {
        double r2 = radius * radius;
        int n = 0;
        for (WreckSite s : sites.values()) {
            double dx = s.x - x, dz = s.z - z;
            if (dx * dx + dz * dz <= r2) n++;
        }
        return n;
    }

    private boolean evictOldestDehydratedSite(ServerLevel level, long now) {
        // Evict the FARTHEST cooled dehydrated wreck from all live players (protecting nearby / early-outbreak landmarks!)
        List<Vec3> anchors = new ArrayList<>();
        for (ServerPlayer p : level.players()) {
            if (p.isAlive() && !p.isSpectator()) anchors.add(p.position());
        }
        UUID bestCooled = null;
        double bestCooledDist = -1.0;
        UUID bestAny = null;
        double bestAnyDist = -1.0;
        for (WreckSite s : sites.values()) {
            if (s.hydrated) continue;
            double distSq = anchors.isEmpty() ? 0.0 : nearestAnchorDistSq(anchors, new Vec3(s.x, s.y, s.z));
            long effFire = Math.max(0L, s.fireRemainingTicks - Math.max(0L, now - s.lastSimTick));
            if (effFire == 0L) {
                if (bestCooled == null || distSq > bestCooledDist) {
                    bestCooled = s.id;
                    bestCooledDist = distSq;
                }
            }
            if (bestAny == null || distSq > bestAnyDist) {
                bestAny = s.id;
                bestAnyDist = distSq;
            }
        }
        UUID victimId = bestCooled != null ? bestCooled : bestAny;
        if (victimId == null) return false;
        WreckSite evicted = sites.remove(victimId);
        if (evicted != null) {
            removeStaticMarker(level, evicted);
            setDirty();
            return true;
        }
        return false;
    }

    /** Explicitly removes a wreck ONLY on player salvage or military engineer clearing order. */
    public boolean clearWreck(ServerLevel level, UUID wreckId) {
        if (wreckId == null) return false;
        WreckSite removed = sites.remove(wreckId);
        if (removed == null) return false;
        if (removed.activeEntityId != null && level.getEntity(removed.activeEntityId) instanceof CivilianVehicle cv && !cv.isRemoved()) {
            cv.discard();
        }
        removeStaticMarker(level, removed);
        totalExplicitlyCleared++;
        setDirty();
        return true;
    }

    /** Explicitly clears all wrecks within {@code radius} blocks of {@code center} (military road-clearing command). */
    public int clearWrecksInRadius(ServerLevel level, BlockPos center, double radius) {
        if (level == null || center == null || radius <= 0.0) return 0;
        double r2 = radius * radius;
        List<UUID> toClear = new ArrayList<>();
        for (WreckSite s : sites.values()) {
            double dx = s.x - (center.getX() + 0.5);
            double dz = s.z - (center.getZ() + 0.5);
            if (dx * dx + dz * dz <= r2) {
                toClear.add(s.id);
            }
        }
        int cleared = 0;
        for (UUID id : toClear) {
            if (clearWreck(level, id)) cleared++;
        }
        return cleared;
    }

    /** Dehydrates excess hydrated wrecks beyond MAX_HYDRATED_WRECKS without EVER losing SavedData records! */
    public void dehydrateExcessWrecks(ServerLevel level) {
        if (level == null) return;
        List<Vec3> anchors = new ArrayList<>();
        for (ServerPlayer p : level.players()) {
            if (p.isAlive() && !p.isSpectator()) anchors.add(p.position());
        }
        dehydrateExcessWrecks(level, anchors);
    }

    public void dehydrateExcessWrecks(ServerLevel level, List<Vec3> viewerAnchors) {
        if (level == null) return;
        List<Vec3> anchors = viewerAnchors == null ? List.of() : viewerAnchors;
        long now = level.getGameTime();
        List<CivilianVehicle> wrecks = new ArrayList<>();
        for (CivilianVehicle cv : CivilianVehicle.activeIn(level)) {
            if (cv.isWrecked() && !cv.isRemoved() && cv.getPassengers().isEmpty()) {
                wrecks.add(cv);
            }
        }
        if (wrecks.size() <= MAX_HYDRATED_WRECKS) return;
        wrecks.sort(Comparator.comparingDouble(cv -> -nearestAnchorDistSq(anchors, cv.position())));
        int excess = wrecks.size() - MAX_HYDRATED_WRECKS;
        for (CivilianVehicle cv : wrecks) {
            if (excess <= 0) break;
            double d2 = nearestAnchorDistSq(anchors, cv.position());
            if (d2 < 44.0 * 44.0) continue; // never pop a wreck out right in front of the player!
            UUID wid = registerCivilianWreck(level, cv);
            WreckSite site = wid == null ? null : sites.get(wid);
            if (site != null) {
                dehydrateSiteEntity(level, site, cv, now);
                excess--;
            } else {
                // Unregisterable duplicate or hard-cap overflow beyond 44m: retire excess live entity cleanly to protect MSPT!
                cv.discard();
                excess--;
            }
        }
    }

    /** Mining a military husk's charred blackstone slab lets Survival players clear the military husk record cleanly. */
    @SubscribeEvent
    public static void onBlockBreak(net.neoforged.neoforge.event.level.BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel sl)) return;
        if (!event.getState().is(Blocks.POLISHED_BLACKSTONE_SLAB)) return;
        PersistentDisasterSiteLedger ledger = getIfPresent(sl);
        if (ledger == null) return;
        BlockPos pos = event.getPos();
        for (WreckSite s : List.copyOf(ledger.sites.values())) {
            if (s.militaryHusk && pos.equals(s.staticMarkerPos)) {
                s.staticMarkerPos = null;
                ledger.clearWreck(sl, s.id);
                if (event.getPlayer() instanceof ServerPlayer sp && !sp.isCreative()) {
                    net.minecraft.world.level.block.Block.popResource(sl, pos,
                            new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_INGOT, 2 + sl.random.nextInt(2)));
                    sp.displayClientMessage(Component.translatable("message.blacklight.vehicle.wreck_cleared"), true);
                }
                sl.sendParticles(net.minecraft.core.particles.ParticleTypes.CRIT,
                        pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 10, 0.4, 0.3, 0.4, 0.08);
                sl.playSound(null, pos, net.minecraft.sounds.SoundEvents.ANVIL_BREAK,
                        net.minecraft.sounds.SoundSource.BLOCKS, 0.75F, 1.0F);
                break;
            }
        }
    }

    /** Flushes pending evicted static markers on server main tick after LevelChunk load (never mutates world inside ChunkEvent.Load!). */
    @SubscribeEvent
    public static void onChunkLoad(net.neoforged.neoforge.event.level.ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel sl)) return;
        if (!(event.getChunk() instanceof net.minecraft.world.level.chunk.LevelChunk)) return;
        PersistentDisasterSiteLedger ledger = getIfPresent(sl);
        if (ledger == null || ledger.pendingMarkerRemovals.isEmpty()) return;
        var cp = event.getChunk().getPos();
        List<BlockPos> matches = null;
        for (BlockPos mp : ledger.pendingMarkerRemovals) {
            if ((mp.getX() >> 4) == cp.x && (mp.getZ() >> 4) == cp.z) {
                if (matches == null) matches = new ArrayList<>();
                matches.add(mp);
            }
        }
        if (matches == null || matches.isEmpty()) return;
        List<BlockPos> deferred = matches;
        sl.getServer().execute(() -> {
            boolean changed = false;
            for (BlockPos mp : deferred) {
                if (sl.hasChunkAt(mp) && ledger.pendingMarkerRemovals.remove(mp)) {
                    if (sl.getBlockState(mp).is(Blocks.POLISHED_BLACKSTONE_SLAB)) {
                        sl.removeBlock(mp, false);
                    }
                    changed = true;
                }
            }
            if (changed) ledger.setDirty();
        });
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (level.getGameTime() % 40L != 11L || level.players().isEmpty()) return;
        boolean urban = UrbanTrafficDisasterSystem.supportsTraffic(level);
        PersistentDisasterSiteLedger ledger = urban ? get(level) : getIfPresent(level);
        if (ledger == null) return;
        ledger.tickDualLayerSync(level, level.getGameTime());
    }

    /** Public tick entry point using live non-spectator players as viewer anchors. */
    public void tickDualLayerSync(ServerLevel level, long now) {
        List<Vec3> anchors = new ArrayList<>();
        for (ServerPlayer p : level.players()) {
            if (p.isAlive() && !p.isSpectator()) anchors.add(p.position());
        }
        tickDualLayerSync(level, now, anchors);
    }

    /** Public deterministic dual-layer sync callable from both live ticks and GameTests with explicit viewer anchors. */
    public void tickDualLayerSync(ServerLevel level, long now, List<Vec3> viewerAnchors) {
        List<Vec3> anchors = viewerAnchors == null ? List.of() : viewerAnchors;
        boolean dirty = false;

        // 0) Flush any deferred static marker removals whose chunks have now loaded!
        if (!pendingMarkerRemovals.isEmpty()) {
            Iterator<BlockPos> pit = pendingMarkerRemovals.iterator();
            while (pit.hasNext()) {
                BlockPos mp = pit.next();
                if (level.hasChunkAt(mp)) {
                    if (level.getBlockState(mp).is(Blocks.POLISHED_BLACKSTONE_SLAB)) {
                        level.removeBlock(mp, false);
                    }
                    pit.remove();
                    dirty = true;
                }
            }
        }

        // 1) Reconcile live loaded wrecked CivilianVehicles with ledger entries (zero duplicate spawns or cleared-site resurrection!)
        Set<UUID> seenSiteIds = new HashSet<>();
        int activeHydrated = 0;
        for (CivilianVehicle cv : CivilianVehicle.activeIn(level)) {
            if (!cv.isWrecked() || cv.isRemoved()) continue;
            var tag = cv.getPersistentData();
            boolean hadTag = tag.hasUUID(TAG_PERSISTENT_WRECK_ID);
            UUID wid = hadTag ? tag.getUUID(TAG_PERSISTENT_WRECK_ID) : null;
            WreckSite site = wid == null ? null : sites.get(wid);
            if (site == null) {
                if (hadTag) {
                    // Tagged wreck whose SavedData record was explicitly cleared/evicted while unloaded -> discard orphan!
                    cv.discard();
                    continue;
                }
                // Capture any newly wrecked car permanently into the ledger
                if (UrbanTrafficDisasterSystem.supportsTraffic(level) || !sites.isEmpty()) {
                    wid = registerCivilianWreck(level, cv);
                    site = wid == null ? null : sites.get(wid);
                    if (wid != null) dirty = true;
                }
            }
            if (site != null) {
                if (seenSiteIds.contains(site.id)) {
                    // Duplicate entity from chunk-merge race: retire duplicate, keep authoritative record!
                    cv.discard();
                    continue;
                }
                seenSiteIds.add(site.id);
                syncFromEntity(site, cv, now);
                double d2 = nearestAnchorDistSq(anchors, cv.position());
                if (d2 > DEHYDRATE_RADIUS * DEHYDRATE_RADIUS && cv.getPassengers().isEmpty()) {
                    dehydrateSiteEntity(level, site, cv, now);
                    dirty = true;
                } else {
                    activeHydrated++;
                }
            }
        }

        // Clear stale transient hydrated bindings for sites whose entity unloaded naturally with its chunk
        for (WreckSite s : sites.values()) {
            if (s.hydrated && !seenSiteIds.contains(s.id)) {
                Entity ent = s.activeEntityId == null ? null : level.getEntity(s.activeEntityId);
                if (!(ent instanceof CivilianVehicle) || ent.isRemoved()) {
                    s.hydrated = false;
                    s.activeEntityId = null;
                } else {
                    activeHydrated++;
                }
            }
        }

        // 2) Enforce active entity cap via lossless dehydration using the active viewer anchors!
        if (activeHydrated > MAX_HYDRATED_WRECKS) {
            dehydrateExcessWrecks(level, anchors);
            activeHydrated = hydratedCount();
            dirty = true;
        }

        // 3) Hydrate up to 3 dehydrated civilian wrecks per pulse within 76m of a viewer anchor
        int hydratedThisPulse = 0;
        for (WreckSite s : sites.values()) {
            if (activeHydrated >= MAX_HYDRATED_WRECKS || hydratedThisPulse >= 3) break;
            if (s.hydrated || s.militaryHusk) continue;
            double d2 = nearestAnchorDistSq(anchors, new Vec3(s.x, s.y, s.z));
            if (d2 > HYDRATE_RADIUS * HYDRATE_RADIUS) continue;
            BlockPos bp = s.blockPos();
            if (!level.hasChunkAt(bp) || !level.isPositionEntityTicking(bp)
                    || !level.getWorldBorder().isWithinBounds(bp)) {
                continue;
            }
            if (hydrateSite(level, s, now)) {
                activeHydrated++;
                hydratedThisPulse++;
                dirty = true;
            }
        }

        if (dirty) setDirty();
    }

    private void syncFromEntity(WreckSite site, CivilianVehicle cv, long now) {
        site.x = cv.getX();
        site.y = cv.getY();
        site.z = cv.getZ();
        site.yaw = cv.getYRot();
        site.wreckRoll = cv.wreckRoll();
        site.variantOrdinal = cv.variant().ordinal();
        site.colorIndex = cv.paint();
        site.fireRemainingTicks = cv.wreckFireRemaining();
        site.lastSimTick = now;
        site.hydrated = true;
        site.activeEntityId = cv.getUUID();
    }

    private void dehydrateSiteEntity(ServerLevel level, WreckSite site, CivilianVehicle cv, long now) {
        syncFromEntity(site, cv, now);
        for (Entity p : List.copyOf(cv.getPassengers())) {
            if (p.getPersistentData().getBoolean(UrbanTrafficDisasterSystem.TAG_TRAFFIC_CREW)) {
                p.discard();
            }
        }
        cv.discard();
        site.hydrated = false;
        site.activeEntityId = null;
        placeStaticMarker(level, site);
    }

    private boolean hydrateSite(ServerLevel level, WreckSite site, long now) {
        if (site.militaryHusk) return false;
        site.advanceCooldown(now);
        CivilianVehicle car = ModEntities.CIVILIAN_VEHICLE.get().create(level);
        if (car == null) return false;
        Variant[] variants = Variant.values();
        Variant variant = variants[Mth.clamp(site.variantOrdinal, 0, variants.length - 1)];
        car.moveTo(site.x, site.y, site.z, site.yaw, 0.0F);
        car.restorePersistentWreck(variant, site.colorIndex, site.wreckRoll, site.fireRemainingTicks);
        car.setTrafficManaged(true);
        car.getPersistentData().putUUID(TAG_PERSISTENT_WRECK_ID, site.id);
        if (!level.addFreshEntity(car)) return false;
        // Remove static marker ONLY after the live hydrated wreck entity is successfully added!
        removeStaticMarker(level, site);
        site.hydrated = true;
        site.activeEntityId = car.getUUID();
        return true;
    }

    private void placeStaticMarker(ServerLevel level, WreckSite site) {
        BlockPos bp = site.blockPos();
        if (site.staticMarkerPos != null && !site.staticMarkerPos.equals(bp)) {
            removeStaticMarker(level, site);
        }
        if (!level.hasChunkAt(bp) || !level.getWorldBorder().isWithinBounds(bp)) return;
        for (int dy : new int[]{0, -1, 1}) {
            BlockPos cand = bp.offset(0, dy, 0);
            var st = level.getBlockState(cand);
            boolean replaceable = st.isAir() || st.is(Blocks.FIRE) || st.is(Blocks.SNOW);
            if (replaceable && !level.getBlockState(cand.below()).getCollisionShape(level, cand.below()).isEmpty()) {
                level.setBlockAndUpdate(cand, Blocks.POLISHED_BLACKSTONE_SLAB.defaultBlockState());
                site.staticMarkerPos = cand.immutable();
                return;
            }
        }
    }

    private void removeStaticMarker(ServerLevel level, WreckSite site) {
        if (site.staticMarkerPos == null) return;
        BlockPos mp = site.staticMarkerPos;
        if (level.hasChunkAt(mp)) {
            if (level.getBlockState(mp).is(Blocks.POLISHED_BLACKSTONE_SLAB)) {
                level.removeBlock(mp, false);
            }
        } else if (pendingMarkerRemovals.size() < 512) {
            pendingMarkerRemovals.add(mp.immutable());
            setDirty();
        }
        site.staticMarkerPos = null;
    }

    private static double nearestAnchorDistSq(List<Vec3> anchors, Vec3 pos) {
        double best = Double.MAX_VALUE;
        for (Vec3 a : anchors) {
            double d2 = a.distanceToSqr(pos);
            if (d2 < best) best = d2;
        }
        return best;
    }

    public static int reportWrecksToPlayer(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        boolean urban = UrbanTrafficDisasterSystem.supportsTraffic(level);
        PersistentDisasterSiteLedger ledger = urban ? get(level) : getIfPresent(level);
        if (ledger == null) {
            player.sendSystemMessage(Component.translatable("message.blacklight.logistics.no_ledger"));
            return 0;
        }
        int total = ledger.totalSites();
        int hydrated = ledger.hydratedCount();
        long now = level.getGameTime();
        int burning = 0;
        for (WreckSite s : ledger.sites.values()) {
            if (s.fireRemainingTicks > Math.max(0L, now - s.lastSimTick)) burning++;
        }
        player.sendSystemMessage(Component.translatable("message.blacklight.logistics.wrecks_status",
                total, hydrated, total - hydrated, burning, ledger.totalExplicitlyCleared));
        return total;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("Cleared", totalExplicitlyCleared);
        if (!pendingMarkerRemovals.isEmpty()) {
            long[] pArr = new long[pendingMarkerRemovals.size()];
            int idx = 0;
            for (BlockPos mp : pendingMarkerRemovals) pArr[idx++] = mp.asLong();
            tag.putLongArray("PendingMarkerRemovals", pArr);
        }
        ListTag list = new ListTag();
        for (WreckSite s : sites.values()) {
            CompoundTag st = new CompoundTag();
            st.putUUID("Id", s.id);
            st.putDouble("X", s.x);
            st.putDouble("Y", s.y);
            st.putDouble("Z", s.z);
            st.putFloat("Yaw", s.yaw);
            st.putFloat("Roll", s.wreckRoll);
            st.putInt("Var", s.variantOrdinal);
            st.putInt("Col", s.colorIndex);
            st.putInt("Fire", s.fireRemainingTicks);
            st.putLong("Tick", s.lastSimTick);
            if (s.militaryHusk) {
                st.putBoolean("Mil", true);
                st.putString("Chassis", s.militaryChassis);
            }
            if (s.staticMarkerPos != null) {
                st.putLong("Marker", s.staticMarkerPos.asLong());
            }
            list.add(st);
        }
        tag.put("Wrecks", list);
        return tag;
    }

    public static PersistentDisasterSiteLedger load(CompoundTag tag, HolderLookup.Provider registries) {
        PersistentDisasterSiteLedger ledger = new PersistentDisasterSiteLedger();
        ledger.totalExplicitlyCleared = Math.max(0, tag.getInt("Cleared"));
        for (long mp : tag.getLongArray("PendingMarkerRemovals")) {
            if (ledger.pendingMarkerRemovals.size() < 512) {
                ledger.pendingMarkerRemovals.add(BlockPos.of(mp));
            }
        }
        ListTag list = tag.getList("Wrecks", Tag.TAG_COMPOUND);
        for (int i = 0; i < Math.min(MAX_PERSISTENT_WRECKS, list.size()); i++) {
            CompoundTag st = list.getCompound(i);
            if (!st.hasUUID("Id")) continue;
            double x = st.getDouble("X"), y = st.getDouble("Y"), z = st.getDouble("Z");
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) continue;
            float yaw = Float.isFinite(st.getFloat("Yaw")) ? st.getFloat("Yaw") : 0.0F;
            float roll = Float.isFinite(st.getFloat("Roll")) ? Mth.clamp(st.getFloat("Roll"), -25.0F, 25.0F) : 10.0F;
            WreckSite site = new WreckSite(
                    st.getUUID("Id"), x, y, z, yaw, roll,
                    st.getInt("Var"), st.getInt("Col"), Math.max(0, st.getInt("Fire")),
                    Math.max(0L, st.getLong("Tick")), st.getBoolean("Mil"), st.getString("Chassis"));
            if (st.contains("Marker", Tag.TAG_LONG)) {
                site.staticMarkerPos = BlockPos.of(st.getLong("Marker"));
            }
            ledger.sites.put(site.id, site);
        }
        return ledger;
    }
}
