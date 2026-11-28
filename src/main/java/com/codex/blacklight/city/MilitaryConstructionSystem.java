package com.codex.blacklight.city;

import com.codex.blacklight.city.EngineerBlueprintCatalog.BlockStep;
import com.codex.blacklight.city.EngineerBlueprintCatalog.BlueprintKind;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.military.MilitaryRole;
import com.codex.blacklight.registry.ModEntities;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.PistonEvent;

/**
 * Dynamic Military Combat Engineer Construction & Repair System (inspired by Project Cepheus / Ebbtide).
 *
 * Instead of spawning static hospitals, refugee camps, checkpoints, or bunkers during worldgen:
 * - At Crisis Stage 1 (peaceful / early), the enlarged 208x168 Futian Civic Stadium stays a clean sports arena.
 * - As Crisis escalates (Stage 2 -> 5), Military Command automatically schedules strategic field works
 *   (Field Hospital + Evac Tent Camps inside the Stadium pitch, South Gate Avenue Checkpoint & MG Bunker on open plaza),
 *   and officers can also dispatch custom build sites via {@code /blacklightcity engineer build <kind>} in any supported dimension.
 * - Real {@link MilitarySoldier} Combat Engineers physically walk to each site, swing offhand tools, emit
 *   dust + welding spark particles & construction audio, lay blocks layer-by-layer (bottom-up), and repair
 *   damaged blocks if combat breaches their fortifications — strictly respecting {@code mobGriefing},
 *   {@code doMobSpawning}, {@code WorldBorder}, non-griefing air/replaceable placement, and {@link BlockSnapshot}.
 */
@EventBusSubscriber(modid = "blacklight")
public final class MilitaryConstructionSystem extends SavedData {
    private static final String DATA_NAME = "blacklight_military_construction";
    public static final String ENGINEER_TAG = "BlacklightCombatEngineerSite";
    private static final int MAX_SITES = 24;
    private static final int ENGINEERS_PER_SITE = 3;
    private static final long ACTIVE_STEP_INTERVAL = 20L;
    private static final long COMPLETE_REPAIR_INTERVAL = 120L;

    public static final class ConstructionSite {
        public final UUID id;
        public final BlueprintKind kind;
        public final BlockPos origin;
        public final boolean crisisManaged;
        public boolean autoRepair;
        public boolean everCompleted;
        public int remainingRepairs;
        /** Unconditional lifetime block-placement budget (initial build + finite repair reserve) defeating all TNT/creeper/fire/mining farms. */
        public int remainingPlacements;
        public int placedCount;
        public final int totalBlocks;
        public long lastStepTick;
        public long blockedCooldownUntil;
        public final List<UUID> engineers = new ArrayList<>();
        /** Actual blueprint step coordinates mined by players — never regenerated for free (anti-farming lock). */
        public final Set<Long> lockedPositions = new HashSet<>();

        public ConstructionSite(UUID id, BlueprintKind kind, BlockPos origin, boolean crisisManaged, boolean autoRepair) {
            this.id = id;
            this.kind = kind;
            this.origin = origin.immutable();
            this.crisisManaged = crisisManaged;
            this.autoRepair = autoRepair;
            this.totalBlocks = EngineerBlueprintCatalog.steps(kind).size();
            this.remainingRepairs = autoRepair ? Math.clamp(totalBlocks / 4, 8, 32) : 0;
            this.remainingPlacements = this.totalBlocks + this.remainingRepairs;
        }

        public boolean isComplete() {
            return totalBlocks > 0 && placedCount >= totalBlocks;
        }

        public int percentComplete() {
            return completionPercent(placedCount, totalBlocks);
        }

        public BlockPos center() {
            return origin.offset(kind.widthX / 2, 0, kind.depthZ / 2);
        }

        public boolean containsFootprint(BlockPos pos) {
            return pos.getX() >= origin.getX() && pos.getX() < origin.getX() + kind.widthX
                    && pos.getY() >= origin.getY() && pos.getY() < origin.getY() + kind.heightY
                    && pos.getZ() >= origin.getZ() && pos.getZ() < origin.getZ() + kind.depthZ;
        }
    }

    private final Map<UUID, ConstructionSite> sites = new LinkedHashMap<>();
    private int blocksPerStep = 2;

    public MilitaryConstructionSystem() {}

    public static MilitaryConstructionSystem get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                new Factory<>(MilitaryConstructionSystem::new, MilitaryConstructionSystem::load),
                DATA_NAME);
    }

    /** Non-creating lookup so non-Futian worlds never generate empty SavedData files unless a site is explicitly ordered. */
    public static MilitaryConstructionSystem getIfPresent(ServerLevel level) {
        return level.getDataStorage().get(
                new Factory<>(MilitaryConstructionSystem::new, MilitaryConstructionSystem::load),
                DATA_NAME);
    }

    public List<ConstructionSite> allSites() {
        return Collections.unmodifiableList(new ArrayList<>(sites.values()));
    }

    public int activeSiteCount() {
        int active = 0;
        for (var s : sites.values()) if (!s.isComplete()) active++;
        return active;
    }

    public int blocksPerStep() { return blocksPerStep; }

    public void setBlocksPerStep(int count) {
        int clamped = Math.clamp(count, 1, 16);
        if (clamped != blocksPerStep) {
            blocksPerStep = clamped;
            setDirty();
        }
    }

    /** Pure headless-testable completion percentage helper. */
    public static int completionPercent(int placed, int total) {
        if (total <= 0) return 100;
        return Math.clamp(Math.round(placed * 100.0F / total), 0, 100);
    }

    /** Pure headless-testable crisis-stage auto-construction policy (Stage 1 = clean empty stadium!). */
    public static List<BlueprintKind> desiredKindsForCrisisStage(int crisisStage) {
        if (crisisStage <= 1) return List.of();
        if (crisisStage == 2) return List.of(BlueprintKind.FIELD_HOSPITAL, BlueprintKind.CHECKPOINT_LINE);
        if (crisisStage == 3) return List.of(BlueprintKind.FIELD_HOSPITAL, BlueprintKind.EVAC_TENT_CAMP, BlueprintKind.CHECKPOINT_LINE);
        return List.of(BlueprintKind.FIELD_HOSPITAL, BlueprintKind.EVAC_TENT_CAMP, BlueprintKind.CHECKPOINT_LINE, BlueprintKind.MG_BUNKER_TOWER);
    }

    /** Schedules a new military engineering work order at the specified origin, avoiding exact duplicate overlap. */
    public ConstructionSite scheduleSite(BlueprintKind kind, BlockPos origin, boolean crisisManaged, boolean autoRepair) {
        return scheduleSite(null, kind, origin, crisisManaged, autoRepair);
    }

    /** Level-aware scheduling so evicted sites cleanly untag and release their persistent engineers. */
    public ConstructionSite scheduleSite(ServerLevel level, BlueprintKind kind, BlockPos origin, boolean crisisManaged, boolean autoRepair) {
        if (kind == null || origin == null) return null;
        for (var existing : sites.values()) {
            if (existing.kind == kind && existing.origin.distSqr(origin) <= 16) {
                return existing;
            }
        }
        if (sites.size() >= MAX_SITES) {
            UUID oldestDone = null;
            for (var e : sites.entrySet()) {
                if (e.getValue().isComplete() || e.getValue().everCompleted) { oldestDone = e.getKey(); break; }
            }
            if (oldestDone != null) {
                var removed = sites.remove(oldestDone);
                if (level != null && removed != null) releaseSiteEngineers(level, removed);
            } else {
                return null;
            }
        }
        var site = new ConstructionSite(UUID.randomUUID(), kind, origin, crisisManaged, autoRepair);
        sites.put(site.id, site);
        setDirty();
        return site;
    }

    /** Cancels all engineering sites in this dimension and cleanly releases all persistent site engineers. */
    public int clearAllSites(ServerLevel level) {
        int removed = sites.size();
        if (removed == 0) return 0;
        if (level != null) {
            for (var site : sites.values()) releaseSiteEngineers(level, site);
        }
        sites.clear();
        setDirty();
        return removed;
    }

    private static void releaseSiteEngineers(ServerLevel level, ConstructionSite site) {
        for (UUID id : site.engineers) {
            var e = level.getEntity(id);
            if (e instanceof MilitarySoldier s) releaseEngineer(s);
        }
        var tagged = level.getEntitiesOfClass(MilitarySoldier.class, new AABB(site.center()).inflate(56.0),
                s -> s.getPersistentData().hasUUID(ENGINEER_TAG) && site.id.equals(s.getPersistentData().getUUID(ENGINEER_TAG)));
        for (var s : tagged) releaseEngineer(s);
        site.engineers.clear();
    }

    private static void releaseEngineer(MilitarySoldier s) {
        s.getPersistentData().remove(ENGINEER_TAG);
    }

    /** Anti-farming lock: player-mined actual blueprint blocks inside a military site are locked from free auto-regeneration. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (event.isCanceled()) return;
        if (!(event.getLevel() instanceof ServerLevel level) || event.getPlayer() == null) return;
        var sys = getIfPresent(level);
        if (sys == null || sys.sites.isEmpty()) return;
        BlockPos pos = event.getPos();
        boolean changed = false;
        for (var site : sys.sites.values()) {
            if (!site.containsFootprint(pos)) continue;
            BlockPos rel = pos.subtract(site.origin);
            if (!EngineerBlueprintCatalog.containsOffset(site.kind, rel)) continue;
            if (site.lockedPositions.add(pos.asLong())) {
                changed = true;
            }
        }
        if (changed) sys.setDirty();
    }

    /** Anti-AFK piston duplication guard (including Slime/Honey chains): cancels any piston pushing/destroying site blocks. */
    @SubscribeEvent
    public static void onPistonPre(PistonEvent.Pre event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var sys = getIfPresent(level);
        if (sys == null || sys.sites.isEmpty()) return;
        var helper = event.getStructureHelper();
        if (helper != null && helper.resolve()) {
            for (BlockPos p : helper.getToPush()) {
                for (var site : sys.sites.values()) {
                    if (site.containsFootprint(p)) {
                        event.setCanceled(true);
                        return;
                    }
                }
            }
            for (BlockPos p : helper.getToDestroy()) {
                for (var site : sys.sites.values()) {
                    if (site.containsFootprint(p)) {
                        event.setCanceled(true);
                        return;
                    }
                }
            }
            return;
        }
        BlockPos pistonPos = event.getPos();
        Direction dir = event.getDirection();
        int minX = Math.min(pistonPos.getX(), pistonPos.getX() + dir.getStepX() * 13) - 1;
        int maxX = Math.max(pistonPos.getX(), pistonPos.getX() + dir.getStepX() * 13) + 1;
        int minY = Math.min(pistonPos.getY(), pistonPos.getY() + dir.getStepY() * 13) - 1;
        int maxY = Math.max(pistonPos.getY(), pistonPos.getY() + dir.getStepY() * 13) + 1;
        int minZ = Math.min(pistonPos.getZ(), pistonPos.getZ() + dir.getStepZ() * 13) - 1;
        int maxZ = Math.max(pistonPos.getZ(), pistonPos.getZ() + dir.getStepZ() * 13) + 1;
        for (var site : sys.sites.values()) {
            boolean overlaps = maxX >= site.origin.getX() && minX < site.origin.getX() + site.kind.widthX
                    && maxY >= site.origin.getY() && minY < site.origin.getY() + site.kind.heightY
                    && maxZ >= site.origin.getZ() && minZ < site.origin.getZ() + site.kind.depthZ;
            if (overlaps) {
                event.setCanceled(true);
                return;
            }
        }
    }

    /**
     * Automatically plans crisis-driven Futian Civic Stadium & South Gate open-plaza fortifications as Outbreak escalates.
     * Verified strictly clear of northern skyscrapers (uses clean open ground south of CivicStadiumLayout.SOUTH = 1088).
     */
    public int autoPlanForCrisis(int crisisStage) {
        return autoPlanForCrisis(null, crisisStage);
    }

    public int autoPlanForCrisis(ServerLevel level, int crisisStage) {
        var desired = desiredKindsForCrisisStage(crisisStage);
        if (desired.isEmpty()) return 0;
        int added = 0;
        // 1) Central Field Hospital dead-center on the clean 208x168 Civic Stadium football pitch
        if (desired.contains(BlueprintKind.FIELD_HOSPITAL)) {
            int before = sites.size();
            scheduleSite(level, BlueprintKind.FIELD_HOSPITAL,
                    new BlockPos(CivicStadiumLayout.CX - 8, CivicStadiumLayout.GROUND + 1, CivicStadiumLayout.CZ - 6),
                    true, true);
            if (sites.size() > before) added++;
        }
        // 2) Twin Evacuation Refugee Tent Camps flanking West & East wings of the Stadium pitch
        if (desired.contains(BlueprintKind.EVAC_TENT_CAMP)) {
            int before = sites.size();
            scheduleSite(level, BlueprintKind.EVAC_TENT_CAMP,
                    new BlockPos(CivicStadiumLayout.CX - 38, CivicStadiumLayout.GROUND + 1, CivicStadiumLayout.CZ - 7),
                    true, true);
            scheduleSite(level, BlueprintKind.EVAC_TENT_CAMP,
                    new BlockPos(CivicStadiumLayout.CX + 18, CivicStadiumLayout.GROUND + 1, CivicStadiumLayout.CZ - 7),
                    true, true);
            added += sites.size() - before;
        }
        // 3) Armored South Gate Avenue Checkpoint Line on flat open plaza right outside Stadium South Gate (z=1090..1097)
        if (desired.contains(BlueprintKind.CHECKPOINT_LINE)) {
            int before = sites.size();
            scheduleSite(level, BlueprintKind.CHECKPOINT_LINE,
                    new BlockPos(CivicStadiumLayout.CX - 7, CivicStadiumLayout.GROUND + 1, CivicStadiumLayout.SOUTH + 2),
                    true, true);
            if (sites.size() > before) added++;
        }
        // 4) Reinforced Heavy MG Bunker Watchtower guarding the South-West Stadium approach on flat open plaza (z=1090..1101)
        if (desired.contains(BlueprintKind.MG_BUNKER_TOWER)) {
            int before = sites.size();
            scheduleSite(level, BlueprintKind.MG_BUNKER_TOWER,
                    new BlockPos(CivicStadiumLayout.CX - 25, CivicStadiumLayout.GROUND + 1, CivicStadiumLayout.SOUTH + 2),
                    true, true);
            if (sites.size() > before) added++;
        }
        return added;
    }

    /** Server tick entry point called every 20 ticks from MilitaryCampaignSystem across all supported levels. */
    public static void tick(ServerLevel level) {
        if (level == null || level.players().isEmpty()) return;
        boolean futianCity = level.dimension().equals(CityTravel.CITY) && CitySystem.futian(level);
        var sys = futianCity ? get(level) : getIfPresent(level);

        if (futianCity) {
            int crisisStage = resolveCrisisStage(level);
            if (crisisStage >= 2 && level.getGameTime() % 100 == 0) {
                sys.autoPlanForCrisis(level, crisisStage);
            }
        }
        if (sys == null || sys.sites.isEmpty()) return;
        if (!level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING)) return;

        long now = level.getGameTime();
        for (var site : List.copyOf(sys.sites.values())) {
            if (!level.hasChunkAt(site.origin) || !level.isPositionEntityTicking(site.origin)) continue;
            if (site.remainingPlacements <= 0) continue;
            if (site.everCompleted && (!site.autoRepair || site.remainingRepairs <= 0)) continue;
            if (now < site.blockedCooldownUntil) continue;
            long interval = (site.everCompleted || site.isComplete()) ? COMPLETE_REPAIR_INTERVAL : ACTIVE_STEP_INTERVAL;
            if (now - site.lastStepTick < interval) continue;
            sys.stepSite(level, site, now);
        }
    }

    /** Directly steps a single construction site — also invoked by commands/tests/showcases. */
    public int stepSite(ServerLevel level, ConstructionSite site, long now) {
        if (level == null || site == null) return 0;
        if (!level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING)) return 0;
        if (site.remainingPlacements <= 0 || (site.everCompleted && (!site.autoRepair || site.remainingRepairs <= 0))) {
            site.lastStepTick = now;
            return 0;
        }
        var steps = EngineerBlueprintCatalog.steps(site.kind);
        if (steps.isEmpty()) return 0;

        // Recompute true placed count and gather pending/damaged block steps (strictly air or replaceable non-fluid, non-DoublePlant, non-player-locked)
        int currentBuilt = 0;
        int loadedSteps = 0;
        var missingByY = new TreeMap<Integer, List<BlockStep>>();
        for (var step : steps) {
            BlockPos worldPos = site.origin.offset(step.offset());
            if (level.isOutsideBuildHeight(worldPos) || !level.hasChunkAt(worldPos)
                    || !level.isPositionEntityTicking(worldPos) || !level.getWorldBorder().isWithinBounds(worldPos)) {
                continue;
            }
            loadedSteps++;
            BlockState target = step.resolveState();
            BlockState existing = level.getBlockState(worldPos);
            if (existing.is(target.getBlock())) {
                currentBuilt++;
            } else if (!site.lockedPositions.contains(worldPos.asLong())
                    && (existing.isAir() || (existing.canBeReplaced() && existing.getFluidState().isEmpty()
                    && !(existing.getBlock() instanceof DoublePlantBlock)))
                    && !existing.hasBlockEntity()) {
                missingByY.computeIfAbsent(step.offset().getY(), k -> new ArrayList<>()).add(step);
            }
        }
        if (currentBuilt != site.placedCount) {
            site.placedCount = currentBuilt;
            setDirty();
        }
        if (missingByY.isEmpty()) {
            if (loadedSteps == steps.size()) {
                if (currentBuilt >= site.totalBlocks && !site.everCompleted) {
                    site.everCompleted = true;
                    setDirty();
                } else if (currentBuilt < site.totalBlocks) {
                    // Remaining steps are permanently blocked by foreign solid blocks or player-locked: back off rescan!
                    site.blockedCooldownUntil = now + COMPLETE_REPAIR_INTERVAL;
                }
            }
            site.lastStepTick = now;
            return 0;
        }

        var squad = ensureEngineers(level, site);
        if (squad.isEmpty()) {
            site.lastStepTick = now;
            return 0;
        }

        int placedNow = 0;
        int quota = Math.min(Math.max(1, blocksPerStep), site.remainingPlacements);
        if (site.everCompleted) {
            quota = Math.min(quota, site.remainingRepairs);
        }
        boolean[] marched = new boolean[squad.size()];
        boolean anyWaitingTransient = false;

        // Bottom-up ascending Y-layers: hold at the lowest layer while blocks are being built or waiting on transient movement/occupancy;
        // only advance past a layer if every remaining step on it is permanently unsatisfiable (e.g. ladder missing a player-mined support wall)!
        for (var layerEntry : missingByY.entrySet()) {
            if (placedNow >= quota) break;
            var currentLayer = layerEntry.getValue();
            int placedOnLayer = 0;
            boolean waitingTransientOnLayer = false;

            for (int i = 0; i < currentLayer.size() && placedNow < quota; i++) {
                BlockStep step = currentLayer.get(i);
                BlockPos worldPos = site.origin.offset(step.offset());

                int engIdx = -1;
                double bestDistSq = Double.MAX_VALUE;
                for (int eIdx = 0; eIdx < squad.size(); eIdx++) {
                    double d2 = squad.get(eIdx).distanceToSqr(worldPos.getX() + 0.5, worldPos.getY(), worldPos.getZ() + 0.5);
                    if (d2 < bestDistSq) {
                        bestDistSq = d2;
                        engIdx = eIdx;
                    }
                }
                if (engIdx < 0) continue;
                MilitarySoldier eng = squad.get(engIdx);
                if (!EventHooks.canEntityGrief(level, eng)) continue;

                if (bestDistSq > 7.5 * 7.5 && !marched[engIdx]) {
                    eng.marchForDistrict(worldPos, 1);
                    marched[engIdx] = true;
                }
                if (bestDistSq > 18.0 * 18.0) {
                    waitingTransientOnLayer = true;
                    continue;
                }
                var occupants = level.getEntities(null, new AABB(worldPos));
                if (!occupants.isEmpty()) {
                    waitingTransientOnLayer = true;
                    for (var occ : occupants) {
                        if (occ instanceof MilitarySoldier ms && squad.contains(ms)) {
                            ms.marchForDistrict(site.origin.offset(-2, 0, -2), 1);
                        }
                    }
                    continue;
                }

                BlockState targetState = step.resolveState();
                if (!targetState.canSurvive(level, worldPos)) continue;
                var snapshot = BlockSnapshot.create(level.dimension(), level, worldPos);
                if (!level.setBlockAndUpdate(worldPos, targetState)) continue;
                if (EventHooks.onBlockPlace(eng, snapshot, Direction.UP)) {
                    if (level.getBlockState(worldPos).is(targetState.getBlock())) {
                        level.setBlockAndUpdate(worldPos, snapshot.getState());
                    }
                    continue;
                }
                eng.swing(InteractionHand.OFF_HAND, true);
                eng.getLookControl().setLookAt(worldPos.getX() + 0.5, worldPos.getY() + 0.5, worldPos.getZ() + 0.5);
                level.sendParticles(ParticleTypes.CLOUD, worldPos.getX() + 0.5, worldPos.getY() + 0.6, worldPos.getZ() + 0.5,
                        4, 0.28, 0.22, 0.28, 0.02);
                level.sendParticles(ParticleTypes.CRIT, worldPos.getX() + 0.5, worldPos.getY() + 0.7, worldPos.getZ() + 0.5,
                        3, 0.22, 0.20, 0.22, 0.06);
                level.playSound(null, worldPos,
                        (placedNow & 1) == 0 ? SoundEvents.STONE_PLACE : SoundEvents.ANVIL_PLACE,
                        SoundSource.BLOCKS, 0.55F, 0.95F + (placedNow % 3) * 0.08F);
                placedNow++;
                placedOnLayer++;
                site.remainingPlacements = Math.max(0, site.remainingPlacements - 1);
                site.placedCount = Math.min(site.totalBlocks, site.placedCount + 1);
                if (site.everCompleted) {
                    site.remainingRepairs = Math.max(0, site.remainingRepairs - 1);
                } else if (site.placedCount >= site.totalBlocks) {
                    site.everCompleted = true;
                }
            }
            if (waitingTransientOnLayer) anyWaitingTransient = true;
            if (placedOnLayer > 0 || waitingTransientOnLayer) {
                // Hold at this Y-layer until it completes or engineers step clear (prevents midair floating blocks!)
                break;
            }
        }
        if (placedNow == 0 && !anyWaitingTransient) {
            site.blockedCooldownUntil = now + COMPLETE_REPAIR_INTERVAL;
        }
        site.lastStepTick = now;
        if (placedNow > 0) setDirty();
        return placedNow;
    }

    /** Re-adopts existing tagged site engineers (strictly capped), recruits safe idle troopers, or spawns bounded engineers cleanly. */
    private List<MilitarySoldier> ensureEngineers(ServerLevel level, ConstructionSite site) {
        var active = new ArrayList<MilitarySoldier>();
        BlockPos center = site.center();
        boolean neighborhoodLoaded = level.areEntitiesLoaded(ChunkPos.asLong(center))
                && level.areEntitiesLoaded(ChunkPos.asLong(center.offset(-24, 0, -24)))
                && level.areEntitiesLoaded(ChunkPos.asLong(center.offset(24, 0, -24)))
                && level.areEntitiesLoaded(ChunkPos.asLong(center.offset(-24, 0, 24)))
                && level.areEntitiesLoaded(ChunkPos.asLong(center.offset(24, 0, 24)));

        // 1) Re-adopt nearby alive soldiers tagged with THIS site.id, strictly enforcing ENGINEERS_PER_SITE cap!
        var taggedHere = level.getEntitiesOfClass(MilitarySoldier.class, new AABB(center).inflate(48.0),
                s -> s.isAlive() && !BlacklightInfectionSystem.isInfected(s)
                        && s.getPersistentData().hasUUID(ENGINEER_TAG)
                        && site.id.equals(s.getPersistentData().getUUID(ENGINEER_TAG)));
        for (var s : taggedHere) {
            if (!site.engineers.contains(s.getUUID())) {
                if (site.engineers.size() < ENGINEERS_PER_SITE) {
                    site.engineers.add(s.getUUID());
                    setDirty();
                } else {
                    releaseEngineer(s);
                }
            }
        }

        // 2) Resolve tracked UUIDs; only prune missing UUIDs when ALL 4 neighborhood corners have entities loaded
        var it = site.engineers.iterator();
        boolean pruned = false;
        while (it.hasNext()) {
            UUID uuid = it.next();
            var e = level.getEntity(uuid);
            if (e instanceof MilitarySoldier s && s.isAlive() && !BlacklightInfectionSystem.isInfected(s)) {
                if (active.size() < ENGINEERS_PER_SITE && !active.contains(s)) {
                    active.add(s);
                } else {
                    releaseEngineer(s);
                    it.remove();
                    pruned = true;
                }
            } else if (e != null || neighborhoodLoaded) {
                it.remove();
                pruned = true;
            }
        }
        if (pruned) setDirty();

        // If chunks around the site aren't fully loaded yet and we already have tracked engineers, wait instead of spawning extras!
        if (!neighborhoodLoaded && site.engineers.size() >= ENGINEERS_PER_SITE) {
            return active;
        }

        // 3) Recruit safe, uninfected, unencumbered nearby idle troopers (strictly bounded by ENGINEERS_PER_SITE!)
        if (active.size() < ENGINEERS_PER_SITE && site.engineers.size() < ENGINEERS_PER_SITE) {
            var nearby = level.getEntitiesOfClass(MilitarySoldier.class, new AABB(center).inflate(36.0),
                    s -> s.isAlive()
                            && s.tacticsAvailable()
                            && !BlacklightInfectionSystem.isInfected(s)
                            && !s.isPassenger()
                            && s.commandRole() == MilitaryRole.TROOPER
                            && s.getTarget() == null
                            && !MilitaryHomeSystem.ordered(s)
                            && !MilitaryCampaignSystem.active(s)
                            && !s.getPersistentData().hasUUID(DistrictEngineers.DETAIL)
                            && !s.getPersistentData().hasUUID(ENGINEER_TAG)
                            && !site.engineers.contains(s.getUUID()));
            for (var s : nearby) {
                if (active.size() >= ENGINEERS_PER_SITE || site.engineers.size() >= ENGINEERS_PER_SITE) break;
                assignEngineer(s, site);
                active.add(s);
            }
        }

        // 4) Spawn dedicated combat engineers only when fully loaded, doMobSpawning is true, and spawn spot is collision-free
        int attempts = 0;
        while (active.size() < ENGINEERS_PER_SITE && site.engineers.size() < ENGINEERS_PER_SITE && attempts < ENGINEERS_PER_SITE) {
            attempts++;
            if (!neighborhoodLoaded || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) break;
            BlockPos spawnPos = new BlockPos(site.origin.getX() - 1 + (attempts * 3), site.origin.getY(), site.origin.getZ() - 2);
            if (level.isOutsideBuildHeight(spawnPos) || !level.getWorldBorder().isWithinBounds(spawnPos) || !level.hasChunkAt(spawnPos)) {
                continue;
            }
            var soldier = ModEntities.MILITARY_SOLDIER.get().create(level);
            if (soldier == null) break;
            soldier.moveTo(spawnPos.getX() + 0.5, spawnPos.getY(), spawnPos.getZ() + 0.5, 0.0F, 0.0F);
            if (!level.noCollision(soldier)) continue;
            soldier.setPersistenceRequired();
            soldier.initializeWeapon();
            if (level.addFreshEntity(soldier)) {
                assignEngineer(soldier, site);
                active.add(soldier);
            }
        }
        return active;
    }

    private void assignEngineer(MilitarySoldier soldier, ConstructionSite site) {
        soldier.getPersistentData().putUUID(ENGINEER_TAG, site.id);
        if (soldier.getOffhandItem().isEmpty()) {
            soldier.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(
                    (site.engineers.size() & 1) == 0 ? Items.IRON_SHOVEL : Items.BRICKS));
            soldier.setDropChance(EquipmentSlot.OFFHAND, 0.0F);
        }
        if (!site.engineers.contains(soldier.getUUID())) {
            site.engineers.add(soldier.getUUID());
            setDirty();
        }
    }

    private static int resolveCrisisStage(ServerLevel level) {
        var outbreak = com.codex.blacklight.infection.OutbreakData.get(level.getServer());
        int stage = 1;
        if (outbreak.active()) {
            long ageMin = outbreak.elapsed(level.getServer().overworld().getGameTime()) / 1200L;
            stage = Math.clamp(1 + (int) (ageMin / 8L), 1, 5);
        }
        var hubs = StrategicHubSystem.get(level);
        if (hubs.isFortressUnderMegaSiege()) stage = Math.max(stage, 4);
        return stage;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("BlocksPerStep", blocksPerStep);
        var list = new ListTag();
        for (var site : sites.values()) {
            var st = new CompoundTag();
            st.putUUID("Id", site.id);
            st.putString("Kind", site.kind.name());
            st.putInt("X", site.origin.getX());
            st.putInt("Y", site.origin.getY());
            st.putInt("Z", site.origin.getZ());
            st.putBoolean("CrisisManaged", site.crisisManaged);
            st.putBoolean("AutoRepair", site.autoRepair);
            st.putBoolean("EverCompleted", site.everCompleted);
            st.putInt("RemainingRepairs", site.remainingRepairs);
            st.putInt("RemainingPlacements", site.remainingPlacements);
            st.putInt("Placed", site.placedCount);
            st.putLong("LastStep", site.lastStepTick);
            if (!site.lockedPositions.isEmpty()) {
                long[] locked = new long[site.lockedPositions.size()];
                int li = 0;
                for (Long lp : site.lockedPositions) locked[li++] = lp;
                st.put("Locked", new LongArrayTag(locked));
            }
            var engList = new ListTag();
            for (UUID u : site.engineers) {
                var ut = new CompoundTag();
                ut.putUUID("U", u);
                engList.add(ut);
            }
            st.put("Engineers", engList);
            list.add(st);
        }
        tag.put("Sites", list);
        return tag;
    }

    public static MilitaryConstructionSystem load(CompoundTag tag, HolderLookup.Provider registries) {
        var sys = new MilitaryConstructionSystem();
        if (tag.contains("BlocksPerStep")) {
            sys.blocksPerStep = Math.clamp(tag.getInt("BlocksPerStep"), 1, 16);
        }
        var list = tag.getList("Sites", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            var st = list.getCompound(i);
            BlueprintKind kind;
            try {
                kind = BlueprintKind.valueOf(st.getString("Kind"));
            } catch (IllegalArgumentException ignored) {
                continue;
            }
            UUID id = st.hasUUID("Id") ? st.getUUID("Id") : UUID.randomUUID();
            BlockPos origin = new BlockPos(st.getInt("X"), st.getInt("Y"), st.getInt("Z"));
            var site = new ConstructionSite(id, kind, origin, st.getBoolean("CrisisManaged"), st.getBoolean("AutoRepair"));
            site.placedCount = Math.clamp(st.getInt("Placed"), 0, site.totalBlocks);
            site.everCompleted = st.getBoolean("EverCompleted") || site.isComplete();
            if (st.contains("RemainingRepairs")) {
                site.remainingRepairs = Math.clamp(st.getInt("RemainingRepairs"), 0, 64);
            }
            if (st.contains("RemainingPlacements")) {
                site.remainingPlacements = Math.clamp(st.getInt("RemainingPlacements"), 0, site.totalBlocks + 64);
            } else {
                site.remainingPlacements = Math.max(0, site.totalBlocks - site.placedCount)
                        + (site.autoRepair ? site.remainingRepairs : 0);
            }
            site.lastStepTick = st.getLong("LastStep");
            if (st.contains("Locked", Tag.TAG_LONG_ARRAY)) {
                for (long lp : st.getLongArray("Locked")) site.lockedPositions.add(lp);
            }
            var engList = st.getList("Engineers", Tag.TAG_COMPOUND);
            for (int j = 0; j < engList.size() && site.engineers.size() < ENGINEERS_PER_SITE; j++) {
                var ut = engList.getCompound(j);
                if (ut.hasUUID("U")) site.engineers.add(ut.getUUID("U"));
            }
            sys.sites.put(site.id, site);
        }
        return sys;
    }
}
