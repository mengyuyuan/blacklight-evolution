package com.codex.blacklight.city;

import com.codex.blacklight.city.EngineerBlueprintCatalog.BlockStep;
import com.codex.blacklight.city.EngineerBlueprintCatalog.BlueprintKind;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.military.MilitaryFaction;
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
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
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
        /** Deferred stage-entry prebuild completion target (0 = build live from 0%, 1..100 = materialize up to target when loaded). */
        public int prebuiltTargetPercent;
        /** Highest prebuild percentage already materialized (prevents regeneration while allowing stage upgrades 35% -> 100%). */
        public int prebuiltAppliedPercent;
        public boolean garrisonSpawned;
        public int remainingRepairs;
        /** Unconditional lifetime block-placement budget (initial build + finite repair reserve) defeating all TNT/creeper/fire/mining farms. */
        public int remainingPlacements;
        /** Anti-clone-farm cooldown & finite lifetime engineer spawn budget per construction site. */
        public long nextEngineerSpawnTick;
        public int remainingEngineerSpawns;
        public long nextAmbulanceSpawnTick;
        public int remainingAmbulanceSpawns;
        public long nextBarracksMusterTick;
        public int remainingBarracksTroops;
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
            this.remainingEngineerSpawns = ENGINEERS_PER_SITE * 2;
            this.remainingAmbulanceSpawns = kind == BlueprintKind.FIELD_HOSPITAL ? 2 : 0;
            this.remainingBarracksTroops = kind == BlueprintKind.MILITARY_BARRACKS ? 16 : 0;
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

    private static final int MAX_LOCAL_FORWARD_BASES = 3;
    private static final int MAX_PENDING_LOCAL_ANCHORS = 4;

    private record PendingLocalAnchor(int stage, BlockPos anchor) {}

    private final Map<UUID, ConstructionSite> sites = new LinkedHashMap<>();
    /** Tracks 128x128 sectors that already received a crisis-managed local forward base (anti-farming cap). */
    private final Set<Long> deployedLocalSectors = new HashSet<>();
    /** Deferred local forward base anchors queued during asynchronous dimension travel until chunks become ticking. */
    private final Map<Long, PendingLocalAnchor> pendingLocalAnchors = new LinkedHashMap<>();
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

    /** Pure headless-testable stage-entry strategic base specification (Stage 0..5 differentiated world state!). */
    public record StageSiteSpec(BlueprintKind kind, BlockPos origin, int prebuiltPercent, boolean blackwatchSite) {}

    /** True in every dimension where Army / Blackwatch Combat Engineers are allowed to construct & repair bases. */
    public static boolean supportedDimension(ServerLevel level) {
        return level != null && (MilitaryCampaignSystem.supported(level) || CrisisDistrict.lab(level.dimension()));
    }

    /** True in Futian-mapped theaters (main warzone blacklight:city + crisis_story + crisis_sandbox). */
    public static boolean isFutianTheater(ServerLevel level) {
        return level != null && ((level.dimension().equals(CityTravel.CITY) && CitySystem.futian(level))
                || CrisisDistrict.lab(level.dimension()));
    }

    /** Pure headless-testable crisis-stage auto-construction policy (Stage 1 = clean empty stadium; Stage 4 adds Barracks; Stage 5 adds Blackwatch Bio-Outpost!). */
    public static List<BlueprintKind> desiredKindsForCrisisStage(int crisisStage) {
        if (crisisStage <= 1) return List.of();
        if (crisisStage == 2) return List.of(BlueprintKind.FIELD_HOSPITAL, BlueprintKind.CHECKPOINT_LINE);
        if (crisisStage == 3) return List.of(BlueprintKind.FIELD_HOSPITAL, BlueprintKind.EVAC_TENT_CAMP, BlueprintKind.CHECKPOINT_LINE);
        if (crisisStage == 4) return List.of(BlueprintKind.FIELD_HOSPITAL, BlueprintKind.EVAC_TENT_CAMP, BlueprintKind.CHECKPOINT_LINE, BlueprintKind.MG_BUNKER_TOWER, BlueprintKind.MILITARY_BARRACKS);
        return List.of(BlueprintKind.FIELD_HOSPITAL, BlueprintKind.EVAC_TENT_CAMP, BlueprintKind.CHECKPOINT_LINE, BlueprintKind.MG_BUNKER_TOWER, BlueprintKind.MILITARY_BARRACKS, BlueprintKind.BLACKWATCH_OUTPOST);
    }

    /**
     * Pure headless-testable differentiated pre-built base matrix for the 6 Crisis Stages (0=calm .. 5=outbreak):
     * - Stage 0 (calm) & Stage 1 (police): zero military bases — pure civilian Futian & clean Stadium pitch.
     * - Stage 2 (constabulary): South Gate S-curve Checkpoint 100% built & manned; Stadium Field Hospital 35% under live construction.
     * - Stage 3 (militia): Checkpoint + Field Hospital + West Evac Camp 100% built; East Evac Camp 40% actively expanding.
     * - Stage 4 (army): All 4 above + Heavy Sloped-Armor MG Bunker Watchtower + Stadium Forward Barracks 100% built & garrisoned.
     * - Stage 5 (outbreak): Full Army fortress + Barracks + Blackwatch Crimson Bio-Containment Outpost 100% built & garrisoned!
     */
    public static List<StageSiteSpec> stageHubSpecs(int stageIndex) {
        if (stageIndex <= 1) return List.of();
        BlockPos hospitalPos = new BlockPos(CivicStadiumLayout.CX - 8, CivicStadiumLayout.GROUND + 1, CivicStadiumLayout.CZ - 6);
        BlockPos campWestPos = new BlockPos(CivicStadiumLayout.CX - 38, CivicStadiumLayout.GROUND + 1, CivicStadiumLayout.CZ - 7);
        BlockPos campEastPos = new BlockPos(CivicStadiumLayout.CX + 18, CivicStadiumLayout.GROUND + 1, CivicStadiumLayout.CZ - 7);
        BlockPos barracksPos = new BlockPos(CivicStadiumLayout.CX - 7, CivicStadiumLayout.GROUND + 1, CivicStadiumLayout.CZ + 18);
        BlockPos checkpointPos = new BlockPos(CivicStadiumLayout.CX - 7, CivicStadiumLayout.GROUND + 1, CivicStadiumLayout.SOUTH + 2);
        BlockPos bunkerPos = new BlockPos(CivicStadiumLayout.CX - 25, CivicStadiumLayout.GROUND + 1, CivicStadiumLayout.SOUTH + 2);
        BlockPos blackwatchPos = new BlockPos(CivicStadiumLayout.CX + 12, CivicStadiumLayout.GROUND + 1, CivicStadiumLayout.SOUTH + 2);
        if (stageIndex == 2) {
            return List.of(
                    new StageSiteSpec(BlueprintKind.CHECKPOINT_LINE, checkpointPos, 100, false),
                    new StageSiteSpec(BlueprintKind.FIELD_HOSPITAL, hospitalPos, 35, false));
        }
        if (stageIndex == 3) {
            return List.of(
                    new StageSiteSpec(BlueprintKind.CHECKPOINT_LINE, checkpointPos, 100, false),
                    new StageSiteSpec(BlueprintKind.FIELD_HOSPITAL, hospitalPos, 100, false),
                    new StageSiteSpec(BlueprintKind.EVAC_TENT_CAMP, campWestPos, 100, false),
                    new StageSiteSpec(BlueprintKind.EVAC_TENT_CAMP, campEastPos, 40, false));
        }
        if (stageIndex == 4) {
            return List.of(
                    new StageSiteSpec(BlueprintKind.CHECKPOINT_LINE, checkpointPos, 100, false),
                    new StageSiteSpec(BlueprintKind.FIELD_HOSPITAL, hospitalPos, 100, false),
                    new StageSiteSpec(BlueprintKind.EVAC_TENT_CAMP, campWestPos, 100, false),
                    new StageSiteSpec(BlueprintKind.EVAC_TENT_CAMP, campEastPos, 100, false),
                    new StageSiteSpec(BlueprintKind.MG_BUNKER_TOWER, bunkerPos, 100, false),
                    new StageSiteSpec(BlueprintKind.MILITARY_BARRACKS, barracksPos, 100, false));
        }
        return List.of(
                new StageSiteSpec(BlueprintKind.CHECKPOINT_LINE, checkpointPos, 100, false),
                new StageSiteSpec(BlueprintKind.FIELD_HOSPITAL, hospitalPos, 100, false),
                new StageSiteSpec(BlueprintKind.EVAC_TENT_CAMP, campWestPos, 100, false),
                new StageSiteSpec(BlueprintKind.EVAC_TENT_CAMP, campEastPos, 100, false),
                new StageSiteSpec(BlueprintKind.MG_BUNKER_TOWER, bunkerPos, 100, false),
                new StageSiteSpec(BlueprintKind.MILITARY_BARRACKS, barracksPos, 100, false),
                new StageSiteSpec(BlueprintKind.BLACKWATCH_OUTPOST, blackwatchPos, 100, true));
    }

    /** Pure headless-testable local forward base kind placed near the player's stage-entry district when open plaza exists. */
    public static BlueprintKind localForwardKindForStage(int stageIndex) {
        if (stageIndex <= 1) return null;
        if (stageIndex <= 3) return BlueprintKind.CHECKPOINT_LINE;
        if (stageIndex == 4) return BlueprintKind.MG_BUNKER_TOWER;
        return BlueprintKind.BLACKWATCH_OUTPOST;
    }

    /**
     * Deploys differentiated pre-built strategic bases (and a strictly capped, non-destructive local forward base near
     * {@code playerOrigin}) when entering or switching to a specific Crisis Stage. Never force-loads distant chunks;
     * unloaded hub sites and asynchronous travel anchors defer cleanly until their chunks become entity-ticking.
     */
    public int deployStagePreset(ServerLevel level, int stageIndex, BlockPos playerOrigin) {
        var specs = stageHubSpecs(stageIndex);
        if (specs.isEmpty()) return 0;
        int addedOrUpdated = 0;
        long now = level != null ? level.getGameTime() : 0L;
        for (var spec : specs) {
            int before = sites.size();
            var site = scheduleSite(level, spec.kind(), spec.origin(), true, true);
            if (site == null) continue;
            boolean changed = sites.size() > before;
            if (spec.prebuiltPercent() > site.prebuiltTargetPercent) {
                site.prebuiltTargetPercent = spec.prebuiltPercent();
                changed = true;
            }
            if (changed) {
                addedOrUpdated++;
                setDirty();
            }
            if (level != null && site.prebuiltAppliedPercent < site.prebuiltTargetPercent && isFootprintLoadedAndTicking(level, site)) {
                materializePrebuilt(level, site, now);
            }
        }
        // Strictly capped local forward base (max 1 per 128x128 sector, max 3 total per dimension — zero block-farming exploit!)
        BlueprintKind localKind = localForwardKindForStage(stageIndex);
        if (level != null && localKind != null && playerOrigin != null
                && playerOrigin.distSqr(CivicStadiumLayout.HUB_CENTER) > 160.0 * 160.0) {
            long sectorKey = CrisisDistrict.sector(playerOrigin);
            if (!deployedLocalSectors.contains(sectorKey) && deployedLocalSectors.size() < MAX_LOCAL_FORWARD_BASES) {
                if (level.hasChunkAt(playerOrigin) && level.isPositionEntityTicking(playerOrigin)) {
                    if (tryDeployLocalForwardBase(level, stageIndex, playerOrigin, now)) {
                        addedOrUpdated++;
                    }
                } else if (!pendingLocalAnchors.containsKey(sectorKey)
                        && pendingLocalAnchors.size() < MAX_PENDING_LOCAL_ANCHORS) {
                    pendingLocalAnchors.put(sectorKey, new PendingLocalAnchor(stageIndex, playerOrigin.immutable()));
                    setDirty();
                }
            }
        }
        return addedOrUpdated;
    }

    private boolean tryDeployLocalForwardBase(ServerLevel level, int stageIndex, BlockPos anchor, long now) {
        long sectorKey = CrisisDistrict.sector(anchor);
        if (deployedLocalSectors.contains(sectorKey) || deployedLocalSectors.size() >= MAX_LOCAL_FORWARD_BASES) {
            return false;
        }
        BlueprintKind localKind = localForwardKindForStage(stageIndex);
        if (localKind == null) return false;
        BlockPos localPos = findClearLocalSite(level, anchor, localKind);
        if (localPos == null) return false;
        int before = sites.size();
        var localSite = scheduleSite(level, localKind, localPos, true, true);
        if (localSite == null) return false;
        deployedLocalSectors.add(sectorKey);
        if (localSite.prebuiltTargetPercent < 100) {
            localSite.prebuiltTargetPercent = 100;
        }
        setDirty();
        if (localSite.prebuiltAppliedPercent < localSite.prebuiltTargetPercent && isFootprintLoadedAndTicking(level, localSite)) {
            materializePrebuilt(level, localSite, now);
        }
        return sites.size() > before;
    }

    /** Validates build height, world border, and EVERY overlapping chunk (not only 4 corners!) before atomic materialization. */
    private boolean isFootprintLoadedAndTicking(ServerLevel level, ConstructionSite site) {
        int minX = site.origin.getX();
        int minY = site.origin.getY();
        int minZ = site.origin.getZ();
        int maxX = minX + site.kind.widthX - 1;
        int maxY = minY + site.kind.heightY - 1;
        int maxZ = minZ + site.kind.depthZ - 1;
        if (level.isOutsideBuildHeight(site.origin) || level.isOutsideBuildHeight(new BlockPos(maxX, maxY, maxZ))) {
            return false;
        }
        if (!level.getWorldBorder().isWithinBounds(site.origin)
                || !level.getWorldBorder().isWithinBounds(new BlockPos(maxX, minY, minZ))
                || !level.getWorldBorder().isWithinBounds(new BlockPos(minX, minY, maxZ))
                || !level.getWorldBorder().isWithinBounds(new BlockPos(maxX, minY, maxZ))) {
            return false;
        }
        for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
            for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) {
                if (!level.hasChunk(cx, cz)) return false;
                int sampleX = Math.clamp((cx << 4) + 8, minX, maxX);
                int sampleZ = Math.clamp((cz << 4) + 8, minZ, maxZ);
                if (!level.isPositionEntityTicking(new BlockPos(sampleX, minY, sampleZ))) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Scans loaded street/plaza space near {@code near} without forcing chunks or overwriting buildings or Stadium. */
    private BlockPos findClearLocalSite(ServerLevel level, BlockPos near, BlueprintKind kind) {
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {-1, 1}, {1, -1}, {-1, -1}};
        for (int dist : new int[]{18, 26, 34, 42}) {
            for (int[] d : dirs) {
                int cx = near.getX() + d[0] * dist;
                int cz = near.getZ() + d[1] * dist;
                int ox = cx - kind.widthX / 2;
                int oz = cz - kind.depthZ / 2;
                int oxMax = ox + kind.widthX - 1;
                int ozMax = oz + kind.depthZ - 1;
                // Strictly reject any overlap with CivicStadiumLayout across ALL 4 footprint corners + center
                if (CivicStadiumLayout.bounds(cx, cz)
                        || CivicStadiumLayout.bounds(ox, oz) || CivicStadiumLayout.bounds(oxMax, oz)
                        || CivicStadiumLayout.bounds(ox, ozMax) || CivicStadiumLayout.bounds(oxMax, ozMax)) {
                    continue;
                }
                if (!level.hasChunk(cx >> 4, cz >> 4)) continue;
                int surfY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, cx, cz);
                int baseY = Math.abs(surfY - near.getY()) <= 4 ? surfY : near.getY();
                BlockPos origin = new BlockPos(ox, baseY, oz);
                boolean overlapsExisting = false;
                for (var ex : sites.values()) {
                    if (ex.center().distSqr(new BlockPos(cx, baseY, cz)) < 24 * 24) {
                        overlapsExisting = true;
                        break;
                    }
                }
                if (overlapsExisting) continue;
                var probeSite = new ConstructionSite(UUID.randomUUID(), kind, origin, true, false);
                if (!isFootprintLoadedAndTicking(level, probeSite)) continue;
                int total = 0, clear = 0;
                boolean blockedFatal = false;
                for (int dx = 0; dx < kind.widthX && !blockedFatal; dx += 2) {
                    for (int dz = 0; dz < kind.depthZ && !blockedFatal; dz += 2) {
                        total++;
                        BlockPos groundPos = origin.offset(dx, -1, dz);
                        var groundState = level.getBlockState(groundPos);
                        if (!groundState.isFaceSturdy(level, groundPos, Direction.UP) || !groundState.getFluidState().isEmpty()) {
                            blockedFatal = true;
                            break;
                        }
                        boolean colClear = true;
                        for (int dy = 0; dy <= 3; dy++) {
                            BlockPos p = origin.offset(dx, dy, dz);
                            var s = level.getBlockState(p);
                            if (s.hasBlockEntity() || !s.getFluidState().isEmpty()) {
                                blockedFatal = true;
                                colClear = false;
                                break;
                            }
                            if (!s.isAir() && (!s.canBeReplaced() || s.getBlock() instanceof DoublePlantBlock)) {
                                colClear = false;
                                break;
                            }
                        }
                        if (colClear) clear++;
                    }
                }
                if (!blockedFatal && total > 0 && clear * 100 >= total * 92) {
                    return origin;
                }
            }
        }
        return null;
    }

    /** Atomically materializes up to {@code prebuiltTargetPercent%} of a stage-entry site (supports clean stage upgrades!). */
    public int materializePrebuilt(ServerLevel level, ConstructionSite site, long now) {
        if (level == null || site == null || site.prebuiltAppliedPercent >= site.prebuiltTargetPercent
                || site.prebuiltTargetPercent <= 0) {
            return 0;
        }
        if (!level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING)) return 0;
        if (!isFootprintLoadedAndTicking(level, site)) return 0;

        var steps = EngineerBlueprintCatalog.steps(site.kind);
        if (steps.isEmpty()) {
            site.prebuiltAppliedPercent = site.prebuiltTargetPercent;
            setDirty();
            return 0;
        }
        int targetCount = Math.clamp(Math.round(steps.size() * (site.prebuiltTargetPercent / 100.0F)), 0, steps.size());
        int placedNow = 0;
        int alreadyOrPlaced = 0;
        for (int i = 0; i < targetCount; i++) {
            var step = steps.get(i);
            BlockPos worldPos = site.origin.offset(step.offset());
            if (level.isOutsideBuildHeight(worldPos) || !level.getWorldBorder().isWithinBounds(worldPos)) continue;
            BlockState targetState = step.resolveState();
            BlockState existing = level.getBlockState(worldPos);
            if (existing.is(targetState.getBlock())) {
                alreadyOrPlaced++;
                continue;
            }
            if (placedNow >= site.remainingPlacements) continue;
            if (site.lockedPositions.contains(worldPos.asLong())
                    || existing.hasBlockEntity()
                    || (!existing.isAir() && (!existing.canBeReplaced() || !existing.getFluidState().isEmpty()
                    || existing.getBlock() instanceof DoublePlantBlock))) {
                continue;
            }
            if (!level.getEntitiesOfClass(Player.class, new AABB(worldPos)).isEmpty()) continue;
            if (!targetState.canSurvive(level, worldPos)) continue;
            if (level.setBlockAndUpdate(worldPos, targetState)) {
                placedNow++;
                alreadyOrPlaced++;
            }
        }
        site.placedCount = Math.min(site.totalBlocks, Math.max(site.placedCount, alreadyOrPlaced));
        site.remainingPlacements = Math.max(0, site.remainingPlacements - placedNow);
        site.prebuiltAppliedPercent = site.prebuiltTargetPercent;
        site.lastStepTick = now;
        if (site.prebuiltTargetPercent >= 100 && site.placedCount >= site.totalBlocks) {
            site.everCompleted = true;
        }
        if (site.prebuiltTargetPercent >= 100) {
            maybeSpawnWaitingGarrison(level, site);
        }
        setDirty();
        return placedNow;
    }

    /** Pure headless-testable waiting garrison relative spawn coordinates (verified 2.0m air clearance + solid support below!). */
    public static List<BlockPos> guardSpawnOffsets(BlueprintKind kind) {
        return switch (kind) {
            case BLACKWATCH_OUTPOST -> List.of(new BlockPos(7, 0, 14), new BlockPos(7, 6, 7), new BlockPos(3, 0, 13));
            case MG_BUNKER_TOWER -> List.of(new BlockPos(5, 5, 5), new BlockPos(4, 0, 10), new BlockPos(6, 0, 10));
            case CHECKPOINT_LINE -> List.of(new BlockPos(2, 0, 3), new BlockPos(13, 0, 3));
            case FIELD_HOSPITAL -> List.of(new BlockPos(7, 1, 12), new BlockPos(9, 1, 12));
            case EVAC_TENT_CAMP -> List.of(new BlockPos(10, 1, 13), new BlockPos(10, 1, 1));
            case MILITARY_BARRACKS -> List.of(new BlockPos(6, 0, 0), new BlockPos(8, 0, 0), new BlockPos(7, 1, 6));
            case HELIPAD -> List.of(new BlockPos(1, 1, 1), new BlockPos(11, 1, 1));
        };
    }

    /** Pure headless-testable barracks reinforcement plan (replenish existing site vacancies first, then muster patrol; 0 if damaged <65% or depleted!). */
    public record BarracksDispatchPlan(String mode, int count) {}

    public static BarracksDispatchPlan planBarracksReinforcement(
            boolean operational, int missingGarrisonSlots, int nearbyFriendly,
            int maxFriendlyCap, int remainingBudget, int theaterReserve) {
        if (!operational || remainingBudget <= 0 || nearbyFriendly >= maxFriendlyCap) {
            return new BarracksDispatchPlan("HALTED", 0);
        }
        if (theaterReserve == 0) {
            return new BarracksDispatchPlan("DEPLETED", 0);
        }
        int room = maxFriendlyCap - nearbyFriendly;
        int avail = Math.min(remainingBudget, room);
        if (theaterReserve > 0) {
            avail = Math.min(avail, theaterReserve);
        }
        if (avail <= 0) {
            return new BarracksDispatchPlan("HALTED", 0);
        }
        if (missingGarrisonSlots > 0) {
            return new BarracksDispatchPlan("REPLENISH_GARRISON", Math.min(2, Math.min(missingGarrisonSlots, avail)));
        }
        if (avail >= 2) {
            return new BarracksDispatchPlan("MUSTER_PATROL", 2);
        }
        return new BarracksDispatchPlan("HALTED", 0);
    }

    /** Spawns a bounded, one-time waiting Army or Blackwatch garrison at a completed stage-entry pre-built base. */
    private void maybeSpawnWaitingGarrison(ServerLevel level, ConstructionSite site) {
        if (site.garrisonSpawned || site.prebuiltAppliedPercent < 100) return;
        if (level.getDifficulty() == Difficulty.PEACEFUL
                || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)
                || !isFootprintLoadedAndTicking(level, site)) {
            return;
        }
        int maxLocal = Math.min(32, CityConfig.MILITARY_GARRISON_LIMIT.get());
        int nearbySoldiers = level.getEntitiesOfClass(MilitarySoldier.class, new AABB(site.center()).inflate(96.0),
                s -> s.isAlive() && !s.isTrafficCrew() && !BlacklightInfectionSystem.isInfected(s)).size();
        if (nearbySoldiers >= maxLocal) {
            site.garrisonSpawned = true;
            setDirty();
            return;
        }
        List<BlockPos> offsets = guardSpawnOffsets(site.kind);
        for (int i = 0; i < offsets.size() && nearbySoldiers < maxLocal; i++) {
            BlockPos pos = site.origin.offset(offsets.get(i));
            if (level.isOutsideBuildHeight(pos) || !level.getWorldBorder().isWithinBounds(pos)
                    || !level.hasChunkAt(pos) || !level.isPositionEntityTicking(pos)) {
                continue;
            }
            EntityType<? extends MilitarySoldier> guardType = switch (site.kind) {
                case BLACKWATCH_OUTPOST -> i == 0 ? ModEntities.BLACKWATCH_TEAM_LEADER.get()
                        : (i == 1 ? ModEntities.BLACKWATCH_HEAVY.get() : ModEntities.BLACKWATCH_SOLDIER.get());
                case MG_BUNKER_TOWER -> i == 0 ? ModEntities.MILITARY_HEAVY.get() : ModEntities.MILITARY_SOLDIER.get();
                case MILITARY_BARRACKS -> i == 0 ? ModEntities.MILITARY_TEAM_LEADER.get() : ModEntities.MILITARY_SOLDIER.get();
                default -> ModEntities.MILITARY_SOLDIER.get();
            };
            var soldier = guardType.create(level);
            if (soldier == null) continue;
            soldier.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 180.0F, 0.0F);
            if (!level.noCollision(soldier)) continue;
            soldier.setPersistenceRequired();
            soldier.initializeWeapon();
            soldier.holdDistrictSlot(pos, false);
            if (level.addFreshEntity(soldier)) {
                nearbySoldiers++;
            }
        }
        site.garrisonSpawned = true;
        setDirty();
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
                // Never evict crisisManaged strategic hub sites (preserves lockedPositions anti-farming locks!)
                if (!e.getValue().crisisManaged && (e.getValue().isComplete() || e.getValue().everCompleted)) {
                    oldestDone = e.getKey();
                    break;
                }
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
        deployedLocalSectors.clear();
        pendingLocalAnchors.clear();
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
        // 5) Forward Modular Military Barracks inside southern Stadium pitch backing the South Gate tunnel (z=1022..1034)
        if (desired.contains(BlueprintKind.MILITARY_BARRACKS)) {
            int before = sites.size();
            scheduleSite(level, BlueprintKind.MILITARY_BARRACKS,
                    new BlockPos(CivicStadiumLayout.CX - 7, CivicStadiumLayout.GROUND + 1, CivicStadiumLayout.CZ + 18),
                    true, true);
            if (sites.size() > before) added++;
        }
        // 6) Blackwatch High-Security Dark-Red Bio-Containment Outpost deployed at Stage 5 Red Zone on South-East Plaza (z=1090..1105)
        if (desired.contains(BlueprintKind.BLACKWATCH_OUTPOST)) {
            int before = sites.size();
            scheduleSite(level, BlueprintKind.BLACKWATCH_OUTPOST,
                    new BlockPos(CivicStadiumLayout.CX + 12, CivicStadiumLayout.GROUND + 1, CivicStadiumLayout.SOUTH + 2),
                    true, true);
            if (sites.size() > before) added++;
        }
        return added;
    }

    /** Server tick entry point called every 20 ticks from MilitaryCampaignSystem across all supported levels. */
    public static void tick(ServerLevel level) {
        if (level == null || level.players().isEmpty()) return;
        boolean futianTheater = isFutianTheater(level);
        var sys = futianTheater ? get(level) : getIfPresent(level);

        if (futianTheater) {
            int crisisStage = resolveCrisisStage(level);
            if (crisisStage >= 2 && level.getGameTime() % 100 == 0) {
                sys.autoPlanForCrisis(level, crisisStage);
            }
        }
        if (sys == null) return;
        long now = level.getGameTime();
        // Run live Fortification Functional Auras & Smart Post-Battle CASEVAC Coordinator on completed sites even if mobGriefing=false!
        if (!sys.sites.isEmpty() && now % 40L == 0L) {
            sys.tickFortificationAuras(level, now);
            com.codex.blacklight.military.FieldMedicalEvacSystem.tickTriageCoordinator(level, sys, now);
        }
        if (!level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING)) return;

        if (!sys.pendingLocalAnchors.isEmpty()) {
            var it = sys.pendingLocalAnchors.entrySet().iterator();
            while (it.hasNext()) {
                var entry = it.next();
                var req = entry.getValue();
                if (level.hasChunkAt(req.anchor()) && level.isPositionEntityTicking(req.anchor())) {
                    sys.tryDeployLocalForwardBase(level, req.stage(), req.anchor(), now);
                    it.remove();
                    sys.setDirty();
                }
            }
        }
        if (sys.sites.isEmpty()) return;

        for (var site : List.copyOf(sys.sites.values())) {
            if (!level.hasChunkAt(site.origin) || !level.isPositionEntityTicking(site.origin)) continue;
            if (site.prebuiltAppliedPercent < site.prebuiltTargetPercent) {
                if (sys.isFootprintLoadedAndTicking(level, site)) {
                    sys.materializePrebuilt(level, site, now);
                }
                continue;
            }
            if (site.prebuiltAppliedPercent >= 100 && !site.garrisonSpawned) {
                sys.maybeSpawnWaitingGarrison(level, site);
            }
            if (site.remainingPlacements <= 0) continue;
            if (site.everCompleted && (!site.autoRepair || site.remainingRepairs <= 0)) continue;
            if (now < site.blockedCooldownUntil) continue;
            long interval = (site.everCompleted || site.isComplete()) ? COMPLETE_REPAIR_INTERVAL : ACTIVE_STEP_INTERVAL;
            if (now - site.lastStepTick < interval) continue;
            sys.stepSite(level, site, now);
        }
    }

    /** True when a completed fortification retains >= 65% of its blueprint blocks (stops healing/radar if core is destroyed!). */
    public boolean isSiteOperational(ServerLevel level, ConstructionSite site) {
        if (level == null || site == null || (!site.isComplete() && !site.everCompleted && site.prebuiltAppliedPercent < 100)) {
            return false;
        }
        if (!level.hasChunkAt(site.origin) || !level.isPositionEntityTicking(site.origin)) return false;
        var steps = EngineerBlueprintCatalog.steps(site.kind);
        if (steps.isEmpty()) return false;
        int checked = 0, intact = 0;
        // Sample every 3rd step for ultra-fast O(1) structural integrity verification
        for (int i = 0; i < steps.size(); i += 3) {
            var step = steps.get(i);
            BlockPos wp = site.origin.offset(step.offset());
            if (!level.hasChunkAt(wp)) continue;
            checked++;
            if (level.getBlockState(wp).is(step.resolveState().getBlock())) intact++;
        }
        return checked > 0 && intact * 100 >= checked * 65;
    }

    /**
     * Brings all 5 Combat Engineer fortifications to life with tactical battlefield functionality:
     * - FIELD_HOSPITAL: 18m active triage healing for wounded soldiers/civilians + Cepheus bio-screening alarm for latent infected!
     * - BLACKWATCH_OUTPOST: 48m active viral biosignature radar pulse auto-publishing infected/hives onto ReconFireNet!
     * - CHECKPOINT_LINE & MG_BUNKER_TOWER: 14m garrison ammo resupply point + fortified cover Resistance cohesion!
     * - EVAC_TENT_CAMP: 18m refugee shelter recovery + calm civilian rally!
     */
    private void tickFortificationAuras(ServerLevel level, long now) {
        for (var site : List.copyOf(sites.values())) {
            if (!isSiteOperational(level, site)) continue;
            BlockPos center = site.center();
            switch (site.kind) {
                case FIELD_HOSPITAL -> {
                    AABB ward = new AABB(center).inflate(18.0, 8.0, 18.0);
                    for (var s : level.getEntitiesOfClass(MilitarySoldier.class, ward,
                            e -> e.isAlive() && !e.isTrafficCrew() && !BlacklightInfectionSystem.isInfected(e)
                                    && !com.codex.blacklight.military.CasualtyRescueSystem.isDowned(e)
                                    && e.getHealth() < e.getMaxHealth())) {
                        float before = s.getHealth();
                        s.heal(3.0F);
                        if (s.getHealth() > before + 0.1F) {
                            level.sendParticles(ParticleTypes.HEART, s.getX(), s.getY() + 1.9, s.getZ(), 2, 0.22, 0.18, 0.22, 0.01);
                        }
                    }
                    boolean alarmPlayed = false;
                    for (var c : level.getEntitiesOfClass(CityResident.class, ward, CityResident::isAlive)) {
                        if (BlacklightInfectionSystem.isInfected(c)) {
                            // Cepheus Protocol bio-screening alarm: flag latent-infected intruder onto ReconFireNet!
                            com.codex.blacklight.military.ReconFireNet.publish(level, c, true, site.id, 92);
                            level.sendParticles(ParticleTypes.FLAME, c.getX(), c.getY() + 2.0, c.getZ(), 4, 0.25, 0.2, 0.25, 0.02);
                            if (!alarmPlayed) {
                                alarmPlayed = true;
                                level.playSound(null, c.blockPosition(), SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.BLOCKS, 0.7F, 0.65F);
                            }
                        } else if (c.getHealth() < c.getMaxHealth()) {
                            c.heal(2.5F);
                            level.sendParticles(ParticleTypes.HEART, c.getX(), c.getY() + 1.7, c.getZ(), 1, 0.2, 0.15, 0.2, 0.01);
                        }
                    }
                }
                case BLACKWATCH_OUTPOST -> {
                    if (now % 120L != 0L) continue;
                    // Rooftop crimson bio-radar sweep pulse (48m automatic ReconFireNet viral contact detection!)
                    BlockPos spire = site.origin.offset(9, 10, 9);
                    var crimson = new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(0.95F, 0.16F, 0.22F), 1.45F);
                    for (int i = 0; i < 12; i++) {
                        double a = (Math.PI * 2.0 * i) / 12.0;
                        level.sendParticles(crimson, spire.getX() + 0.5 + Math.cos(a) * 3.0, spire.getY() + 0.4,
                                spire.getZ() + 0.5 + Math.sin(a) * 3.0, 1, 0.0, 0.05, 0.0, 0.0);
                    }
                    AABB radar = new AABB(center).inflate(48.0, 24.0, 48.0);
                    int spotted = 0;
                    for (var hostile : level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, radar,
                            e -> e.isAlive() && !e.isRemoved()
                                    && (BlacklightInfectionSystem.isInfected(e) || e instanceof com.codex.blacklight.entity.BlacklightHive)
                                    && !(e instanceof Player))) {
                        com.codex.blacklight.military.ReconFireNet.publish(level, hostile, true, site.id,
                                hostile instanceof com.codex.blacklight.entity.BlacklightHive ? 95 : 86);
                        if (++spotted >= 12) break;
                    }
                }
                case CHECKPOINT_LINE, MG_BUNKER_TOWER -> {
                    if (now % 80L != 0L) continue;
                    AABB postBox = new AABB(center).inflate(14.0, 8.0, 14.0);
                    for (var s : level.getEntitiesOfClass(MilitarySoldier.class, postBox,
                            e -> e.isAlive() && !e.isTrafficCrew() && !BlacklightInfectionSystem.isInfected(e)
                                    && !com.codex.blacklight.military.CasualtyRescueSystem.isDowned(e))) {
                        // Fortified sandbag/bunker cover cohesion
                        s.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                                net.minecraft.world.effect.MobEffects.DAMAGE_RESISTANCE, 100, 0, true, false));
                        if (s.ammoDeficit() > 0 && s.reserveAmmo() < 30) {
                            int want = Math.min(24, s.ammoDeficit());
                            var ledger = com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.getIfPresent(level);
                            String[] sourceNode = new String[1];
                            int authorized = (ledger != null && ledger.hasNodes())
                                    ? ledger.drawNearestInRadius(center, 260.0, s.faction(),
                                            com.codex.blacklight.military.logistics.OrdnanceType.INFANTRY_AMMO, want, sourceNode)
                                    : want;
                            int granted = authorized > 0 ? s.receiveAmmo(authorized) : 0;
                            if (ledger != null && sourceNode[0] != null && granted < authorized) {
                                ledger.refundToNode(sourceNode[0],
                                        com.codex.blacklight.military.logistics.OrdnanceType.INFANTRY_AMMO,
                                        authorized - granted);
                            }
                            if (granted > 0) {
                                level.sendParticles(ParticleTypes.HAPPY_VILLAGER, s.getX(), s.getY() + 1.5, s.getZ(), 2, 0.2, 0.2, 0.2, 0.01);
                            }
                        }
                    }
                }
                case EVAC_TENT_CAMP -> {
                    if (now % 80L != 0L) continue;
                    AABB camp = new AABB(center).inflate(18.0, 6.0, 18.0);
                    for (var c : level.getEntitiesOfClass(CityResident.class, camp,
                            e -> e.isAlive() && !BlacklightInfectionSystem.isInfected(e) && e.getHealth() < e.getMaxHealth())) {
                        c.heal(2.0F);
                    }
                }
                case MILITARY_BARRACKS -> tickBarracksReinforcement(level, site, now);
                case HELIPAD -> {
                    var ledger = com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.get(level);
                    String padId = "eng_helipad_" + site.origin.getX() + "_" + site.origin.getZ();
                    AABB padBox = new AABB(center).inflate(10.0, 5.0, 10.0);
                    for (var heli : level.getEntitiesOfClass(com.codex.blacklight.entity.BlackwatchHelicopter.class, padBox,
                            h -> h.isAlive() && h.health() > 0 && h.getDeltaMovement().horizontalDistanceSqr() < 0.01)) {
                        if (heli.combat().needsRearm()) {
                            int loaded = heli.combat().rearmFromLedger(ledger, padId);
                            if (loaded > 0) {
                                level.sendParticles(ParticleTypes.HAPPY_VILLAGER, heli.getX(), heli.getY() + 1.8, heli.getZ(),
                                        6, 0.9, 0.4, 0.9, 0.02);
                                level.playSound(null, heli.blockPosition(), SoundEvents.IRON_DOOR_CLOSE, SoundSource.BLOCKS, 1.0F, 1.25F);
                                var msg = net.minecraft.network.chat.Component.translatable("message.blacklight.air.rearmed_at_base",
                                        com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.nodeDisplayName(padId), loaded);
                                for (var p : heli.getPassengers()) {
                                    if (p instanceof net.minecraft.server.level.ServerPlayer sp) sp.displayClientMessage(msg, true);
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Live Forward Barracks reinforcement loop (strictly gated on >=65% structural integrity, TheaterArmy reserve
     * conservation `living + fallen == totalAuthorized`, and finite per-site troop budget):
     * 1) Priority 1: Replenish missing garrison vacancies in nearby operational bases (Checkpoint/Bunker/Hospital/Outpost).
     * 2) Priority 2: When existing garrisons are full strength, muster a fresh 2-trooper patrol fireteam out the porch.
     */
    private void tickBarracksReinforcement(ServerLevel level, ConstructionSite barracks, long now) {
        if (now < barracks.nextBarracksMusterTick || barracks.remainingBarracksTroops <= 0) return;
        if (level.getDifficulty() == Difficulty.PEACEFUL
                || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) {
            return;
        }
        barracks.nextBarracksMusterTick = now + 420L;

        int maxLocal = Math.min(32, CityConfig.MILITARY_GARRISON_LIMIT.get());
        BlockPos bCenter = barracks.center();
        int nearbyFriendly = level.getEntitiesOfClass(MilitarySoldier.class, new AABB(bCenter).inflate(96.0),
                s -> s.isAlive() && !s.isTrafficCrew() && !BlacklightInfectionSystem.isInfected(s)).size();

        var campaign = MilitaryCampaignData.get(level);
        // Scan nearby operational bases for missing garrison slots first (tight 12m radius + faction match + skip depleted branch!)
        ConstructionSite depletedSite = null;
        int missingSlots = 0;
        for (var other : sites.values()) {
            if (other == barracks || other.kind == BlueprintKind.EVAC_TENT_CAMP || other.kind == BlueprintKind.MILITARY_BARRACKS) {
                continue;
            }
            if (other.center().distSqr(bCenter) > 115.0 * 115.0 || !isSiteOperational(level, other)) continue;
            boolean siteWatch = other.kind == BlueprintKind.BLACKWATCH_OUTPOST;
            TheaterArmy branchTheater = campaign.theaters.get(siteWatch);
            if (branchTheater != null && branchTheater.ready() <= 0) continue;
            MilitaryFaction siteFaction = siteWatch ? MilitaryFaction.BLACKWATCH : MilitaryFaction.MILITARY;
            int expected = guardSpawnOffsets(other.kind).size();
            int present = level.getEntitiesOfClass(MilitarySoldier.class, new AABB(other.center()).inflate(12.0),
                    s -> s.isAlive() && !s.isTrafficCrew() && s.faction() == siteFaction && !BlacklightInfectionSystem.isInfected(s)).size();
            if (present < expected) {
                depletedSite = other;
                missingSlots = expected - present;
                break;
            }
        }

        boolean watchBranch = depletedSite != null && depletedSite.kind == BlueprintKind.BLACKWATCH_OUTPOST;
        TheaterArmy theater = campaign.theaters.get(watchBranch);
        int theaterReserve = theater != null ? theater.ready() : -1;

        var plan = planBarracksReinforcement(true, missingSlots, nearbyFriendly, maxLocal,
                barracks.remainingBarracksTroops, theaterReserve);
        if (plan.count() <= 0) return;

        int deployed = 0;
        BlockPos porchBase = barracks.origin.offset(7, 0, 0);
        for (int i = 0; i < plan.count(); i++) {
            int poolIdx = -1;
            if (theater != null) {
                for (int p = 0; p < theater.reserve.length; p++) {
                    if (theater.reserve[p] > 0) {
                        poolIdx = p;
                        break;
                    }
                }
                if (poolIdx < 0) break;
            }
            BlockPos spawnPos = porchBase.offset((i % 2 == 0) ? -1 : 1, 0, 0);
            if (level.isOutsideBuildHeight(spawnPos) || !level.getWorldBorder().isWithinBounds(spawnPos)
                    || !level.hasChunkAt(spawnPos) || !level.isPositionEntityTicking(spawnPos)) {
                continue;
            }
            EntityType<? extends MilitarySoldier> soldierType;
            if (watchBranch) {
                soldierType = ModEntities.BLACKWATCH_SOLDIER.get();
            } else if ("MUSTER_PATROL".equals(plan.mode()) && i == 0) {
                soldierType = ModEntities.MILITARY_TEAM_LEADER.get();
            } else {
                soldierType = ModEntities.MILITARY_SOLDIER.get();
            }
            var soldier = soldierType.create(level);
            if (soldier == null) break;
            soldier.moveTo(spawnPos.getX() + 0.5, spawnPos.getY(), spawnPos.getZ() + 0.5, 180.0F, 0.0F);
            if (!level.noCollision(soldier)) continue;
            soldier.setPersistenceRequired();
            soldier.initializeWeapon();
            if (depletedSite != null) {
                var guardOffsets = guardSpawnOffsets(depletedSite.kind);
                BlockPos postPos = depletedSite.origin.offset(guardOffsets.get(i % guardOffsets.size()));
                soldier.orderRtsSlot(postPos, 1, true, 600);
            } else {
                boolean inStadium = CivicStadiumLayout.bounds(bCenter.getX(), bCenter.getZ());
                BlockPos rawRally = inStadium
                        ? new BlockPos(CivicStadiumLayout.CX, CivicStadiumLayout.GROUND + 1, CivicStadiumLayout.SOUTH - 2)
                        : barracks.origin.offset(7, 0, -14);
                BlockPos rally = (level.hasChunkAt(rawRally) && level.getWorldBorder().isWithinBounds(rawRally))
                        ? (inStadium ? rawRally
                        : new BlockPos(rawRally.getX(), com.codex.blacklight.military.MilitaryRtsServer.resolveGroundY(level, rawRally), rawRally.getZ()))
                        : porchBase;
                soldier.orderRtsSlot(rally, 2, false, 600);
            }
            if (level.addFreshEntity(soldier)) {
                if (theater != null && poolIdx >= 0) {
                    theater.reserve[poolIdx]--;
                    theater.field.put(soldier.getUUID(), poolIdx);
                    theater.seated++;
                    campaign.setDirty();
                }
                barracks.remainingBarracksTroops = Math.max(0, barracks.remainingBarracksTroops - 1);
                deployed++;
            }
        }
        if (deployed > 0) {
            level.sendParticles(ParticleTypes.HAPPY_VILLAGER, porchBase.getX() + 0.5, porchBase.getY() + 1.8,
                    porchBase.getZ() + 0.5, 8, 0.8, 0.4, 0.8, 0.02);
            level.playSound(null, porchBase, SoundEvents.BELL_BLOCK, SoundSource.BLOCKS, 0.75F, 1.15F);
            setDirty();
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

        // 3) Recruit safe, uninfected, unencumbered nearby idle troopers matching site faction (Blackwatch builds Blackwatch outposts!)
        boolean isBlackwatchSite = site.kind == BlueprintKind.BLACKWATCH_OUTPOST;
        MilitaryFaction wantedFaction = isBlackwatchSite ? MilitaryFaction.BLACKWATCH : MilitaryFaction.MILITARY;
        if (active.size() < ENGINEERS_PER_SITE && site.engineers.size() < ENGINEERS_PER_SITE) {
            var nearby = level.getEntitiesOfClass(MilitarySoldier.class, new AABB(center).inflate(36.0),
                    s -> s.isAlive()
                            && !s.isTrafficCrew()
                            && s.tacticsAvailable()
                            && s.faction() == wantedFaction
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

        // 4) Spawn dedicated faction-matched combat engineers only when fully loaded, doMobSpawning is true,
        //    under MILITARY_GARRISON_LIMIT, off respawn cooldown (600t), and within finite per-site lifetime budget!
        long now = level.getGameTime();
        int maxLocalGarrison = Math.min(32, CityConfig.MILITARY_GARRISON_LIMIT.get());
        int nearbyFriendly = active.size() < ENGINEERS_PER_SITE && site.engineers.size() < ENGINEERS_PER_SITE
                ? level.getEntitiesOfClass(MilitarySoldier.class, new AABB(center).inflate(64.0),
                        s -> s.isAlive() && !s.isTrafficCrew() && !BlacklightInfectionSystem.isInfected(s)).size()
                : maxLocalGarrison;
        int attempts = 0;
        boolean spawnedAny = false;
        while (active.size() < ENGINEERS_PER_SITE && site.engineers.size() < ENGINEERS_PER_SITE
                && site.remainingEngineerSpawns > 0 && now >= site.nextEngineerSpawnTick
                && nearbyFriendly < maxLocalGarrison && attempts < ENGINEERS_PER_SITE) {
            attempts++;
            if (!neighborhoodLoaded || level.getDifficulty() == net.minecraft.world.Difficulty.PEACEFUL
                    || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) break;
            BlockPos spawnPos = new BlockPos(site.origin.getX() - 1 + (attempts * 3), site.origin.getY(), site.origin.getZ() - 2);
            if (level.isOutsideBuildHeight(spawnPos) || !level.getWorldBorder().isWithinBounds(spawnPos) || !level.hasChunkAt(spawnPos)) {
                continue;
            }
            var soldier = (isBlackwatchSite ? ModEntities.BLACKWATCH_SOLDIER.get() : ModEntities.MILITARY_SOLDIER.get()).create(level);
            if (soldier == null) break;
            soldier.moveTo(spawnPos.getX() + 0.5, spawnPos.getY(), spawnPos.getZ() + 0.5, 0.0F, 0.0F);
            if (!level.noCollision(soldier)) continue;
            soldier.setPersistenceRequired();
            soldier.initializeWeapon();
            if (level.addFreshEntity(soldier)) {
                assignEngineer(soldier, site);
                active.add(soldier);
                nearbyFriendly++;
                site.remainingEngineerSpawns = Math.max(0, site.remainingEngineerSpawns - 1);
                spawnedAny = true;
            }
        }
        if (spawnedAny) {
            site.nextEngineerSpawnTick = now + 600L;
            setDirty();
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
        if (CrisisDistrict.lab(level.dimension())) {
            int maxWard = CrisisDistrict.get(level).highestActiveStage();
            return Math.clamp(maxWard <= 1 ? 1 : maxWard, 1, 5);
        }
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
            st.putInt("PrebuiltTarget", site.prebuiltTargetPercent);
            st.putInt("PrebuiltAppliedPct", site.prebuiltAppliedPercent);
            st.putBoolean("GarrisonSpawned", site.garrisonSpawned);
            st.putInt("RemainingRepairs", site.remainingRepairs);
            st.putInt("RemainingPlacements", site.remainingPlacements);
            st.putLong("NextEngSpawn", site.nextEngineerSpawnTick);
            st.putInt("RemainingEngSpawns", site.remainingEngineerSpawns);
            st.putLong("NextAmbSpawn", site.nextAmbulanceSpawnTick);
            st.putInt("RemainingAmbSpawns", site.remainingAmbulanceSpawns);
            st.putLong("NextBarracksMuster", site.nextBarracksMusterTick);
            st.putInt("RemainingBarracksTroops", site.remainingBarracksTroops);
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
        if (!deployedLocalSectors.isEmpty()) {
            long[] sectors = new long[deployedLocalSectors.size()];
            int si = 0;
            for (Long sk : deployedLocalSectors) sectors[si++] = sk;
            tag.put("LocalSectors", new LongArrayTag(sectors));
        }
        if (!pendingLocalAnchors.isEmpty()) {
            var pList = new ListTag();
            for (var p : pendingLocalAnchors.values()) {
                var pt = new CompoundTag();
                pt.putInt("Stage", p.stage());
                pt.putLong("Anchor", p.anchor().asLong());
                pList.add(pt);
            }
            tag.put("PendingAnchors", pList);
        }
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
            site.prebuiltTargetPercent = Math.clamp(st.getInt("PrebuiltTarget"), 0, 100);
            if (st.contains("PrebuiltAppliedPct")) {
                site.prebuiltAppliedPercent = Math.clamp(st.getInt("PrebuiltAppliedPct"), 0, 100);
            } else {
                site.prebuiltAppliedPercent = st.getBoolean("PrebuiltApplied") ? site.prebuiltTargetPercent : 0;
            }
            site.garrisonSpawned = st.getBoolean("GarrisonSpawned");
            if (st.contains("RemainingRepairs")) {
                site.remainingRepairs = Math.clamp(st.getInt("RemainingRepairs"), 0, 64);
            }
            if (st.contains("RemainingPlacements")) {
                site.remainingPlacements = Math.clamp(st.getInt("RemainingPlacements"), 0, site.totalBlocks + 64);
            } else {
                site.remainingPlacements = Math.max(0, site.totalBlocks - site.placedCount)
                        + (site.autoRepair ? site.remainingRepairs : 0);
            }
            site.nextEngineerSpawnTick = st.getLong("NextEngSpawn");
            if (st.contains("RemainingEngSpawns")) {
                site.remainingEngineerSpawns = Math.clamp(st.getInt("RemainingEngSpawns"), 0, ENGINEERS_PER_SITE * 2);
            }
            site.nextAmbulanceSpawnTick = st.getLong("NextAmbSpawn");
            if (st.contains("RemainingAmbSpawns")) {
                site.remainingAmbulanceSpawns = Math.clamp(st.getInt("RemainingAmbSpawns"), 0, 4);
            }
            site.nextBarracksMusterTick = st.getLong("NextBarracksMuster");
            if (st.contains("RemainingBarracksTroops")) {
                site.remainingBarracksTroops = Math.clamp(st.getInt("RemainingBarracksTroops"), 0, 24);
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
        if (tag.contains("LocalSectors", Tag.TAG_LONG_ARRAY)) {
            for (long sk : tag.getLongArray("LocalSectors")) sys.deployedLocalSectors.add(sk);
        }
        var pList = tag.getList("PendingAnchors", Tag.TAG_COMPOUND);
        for (int i = 0; i < pList.size() && sys.pendingLocalAnchors.size() < MAX_PENDING_LOCAL_ANCHORS; i++) {
            var pt = pList.getCompound(i);
            BlockPos anchor = BlockPos.of(pt.getLong("Anchor"));
            sys.pendingLocalAnchors.put(CrisisDistrict.sector(anchor), new PendingLocalAnchor(Math.clamp(pt.getInt("Stage"), 0, 5), anchor));
        }
        return sys;
    }
}
