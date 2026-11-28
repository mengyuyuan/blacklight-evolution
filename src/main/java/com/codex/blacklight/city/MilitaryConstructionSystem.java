package com.codex.blacklight.city;

import com.codex.blacklight.city.EngineerBlueprintCatalog.BlockStep;
import com.codex.blacklight.city.EngineerBlueprintCatalog.BlueprintKind;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.military.MilitaryRole;
import com.codex.blacklight.registry.ModEntities;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;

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
        public int placedCount;
        public final int totalBlocks;
        public long lastStepTick;
        public final List<UUID> engineers = new ArrayList<>();

        public ConstructionSite(UUID id, BlueprintKind kind, BlockPos origin, boolean crisisManaged, boolean autoRepair) {
            this.id = id;
            this.kind = kind;
            this.origin = origin.immutable();
            this.crisisManaged = crisisManaged;
            this.autoRepair = autoRepair;
            this.totalBlocks = EngineerBlueprintCatalog.steps(kind).size();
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
        if (kind == null || origin == null) return null;
        for (var existing : sites.values()) {
            if (existing.kind == kind && existing.origin.distSqr(origin) <= 16) {
                return existing;
            }
        }
        if (sites.size() >= MAX_SITES) {
            UUID oldestDone = null;
            for (var e : sites.entrySet()) {
                if (e.getValue().isComplete()) { oldestDone = e.getKey(); break; }
            }
            if (oldestDone != null) sites.remove(oldestDone);
            else return null;
        }
        var site = new ConstructionSite(UUID.randomUUID(), kind, origin, crisisManaged, autoRepair);
        sites.put(site.id, site);
        setDirty();
        return site;
    }

    /**
     * Automatically plans crisis-driven Futian Civic Stadium & South Gate open-plaza fortifications as Outbreak escalates.
     * Verified strictly clear of northern skyscrapers (uses clean open ground south of CivicStadiumLayout.SOUTH = 1088).
     */
    public int autoPlanForCrisis(int crisisStage) {
        var desired = desiredKindsForCrisisStage(crisisStage);
        if (desired.isEmpty()) return 0;
        int added = 0;
        // 1) Central Field Hospital dead-center on the clean 208x168 Civic Stadium football pitch
        if (desired.contains(BlueprintKind.FIELD_HOSPITAL)) {
            int before = sites.size();
            scheduleSite(BlueprintKind.FIELD_HOSPITAL,
                    new BlockPos(CivicStadiumLayout.CX - 8, CivicStadiumLayout.GROUND + 1, CivicStadiumLayout.CZ - 6),
                    true, true);
            if (sites.size() > before) added++;
        }
        // 2) Twin Evacuation Refugee Tent Camps flanking West & East wings of the Stadium pitch
        if (desired.contains(BlueprintKind.EVAC_TENT_CAMP)) {
            int before = sites.size();
            scheduleSite(BlueprintKind.EVAC_TENT_CAMP,
                    new BlockPos(CivicStadiumLayout.CX - 38, CivicStadiumLayout.GROUND + 1, CivicStadiumLayout.CZ - 7),
                    true, true);
            scheduleSite(BlueprintKind.EVAC_TENT_CAMP,
                    new BlockPos(CivicStadiumLayout.CX + 18, CivicStadiumLayout.GROUND + 1, CivicStadiumLayout.CZ - 7),
                    true, true);
            added += sites.size() - before;
        }
        // 3) Armored South Gate Avenue Checkpoint Line on flat open plaza right outside Stadium South Gate (z=1090..1097)
        if (desired.contains(BlueprintKind.CHECKPOINT_LINE)) {
            int before = sites.size();
            scheduleSite(BlueprintKind.CHECKPOINT_LINE,
                    new BlockPos(CivicStadiumLayout.CX - 7, CivicStadiumLayout.GROUND + 1, CivicStadiumLayout.SOUTH + 2),
                    true, true);
            if (sites.size() > before) added++;
        }
        // 4) Reinforced Heavy MG Bunker Watchtower guarding the South-West Stadium approach on flat open plaza (z=1090..1101)
        if (desired.contains(BlueprintKind.MG_BUNKER_TOWER)) {
            int before = sites.size();
            scheduleSite(BlueprintKind.MG_BUNKER_TOWER,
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
                sys.autoPlanForCrisis(crisisStage);
            }
        }
        if (sys == null || sys.sites.isEmpty()) return;
        if (!level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING)) return;

        long now = level.getGameTime();
        for (var site : List.copyOf(sys.sites.values())) {
            if (!level.hasChunkAt(site.origin) || !level.isPositionEntityTicking(site.origin)) continue;
            long interval = site.isComplete() ? COMPLETE_REPAIR_INTERVAL : ACTIVE_STEP_INTERVAL;
            if (now - site.lastStepTick < interval) continue;
            sys.stepSite(level, site, now);
        }
    }

    /** Directly steps a single construction site — also invoked by commands/tests/showcases. */
    public int stepSite(ServerLevel level, ConstructionSite site, long now) {
        if (level == null || site == null) return 0;
        if (!level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING)) return 0;
        var steps = EngineerBlueprintCatalog.steps(site.kind);
        if (steps.isEmpty()) return 0;

        // Recompute true placed count and gather pending/damaged block steps (strictly air or replaceable non-fluid without BlockEntities)
        int currentBuilt = 0;
        int loadedSteps = 0;
        var missing = new ArrayList<BlockStep>();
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
            } else if ((existing.isAir() || (existing.canBeReplaced() && existing.getFluidState().isEmpty()))
                    && !existing.hasBlockEntity()) {
                missing.add(step);
            }
        }
        if (currentBuilt != site.placedCount) {
            site.placedCount = currentBuilt;
            setDirty();
        }
        if (missing.isEmpty()) {
            // Never falsely report 100% if blocks were unloaded or blocked by solid foreign structures!
            int trueCount = (loadedSteps == steps.size()) ? currentBuilt : site.placedCount;
            if (trueCount != site.placedCount) {
                site.placedCount = trueCount;
                setDirty();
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
        int quota = Math.max(1, blocksPerStep);
        boolean[] marched = new boolean[squad.size()];
        for (int i = 0; i < missing.size() && placedNow < quota; i++) {
            BlockStep step = missing.get(i);
            BlockPos worldPos = site.origin.offset(step.offset());
            int engIdx = i % squad.size();
            MilitarySoldier eng = squad.get(engIdx);
            if (!EventHooks.canEntityGrief(level, eng)) continue;

            double distSq = eng.distanceToSqr(worldPos.getX() + 0.5, worldPos.getY(), worldPos.getZ() + 0.5);
            if (distSq > 7.5 * 7.5 && !marched[engIdx]) {
                eng.marchForDistrict(worldPos, 1);
                marched[engIdx] = true;
            }
            if (distSq > 18.0 * 18.0) continue;
            if (!level.getEntities(null, new AABB(worldPos)).isEmpty()) continue;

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
            site.placedCount = Math.min(site.totalBlocks, site.placedCount + 1);
        }
        site.lastStepTick = now;
        if (placedNow > 0) setDirty();
        return placedNow;
    }

    /** Re-adopts existing tagged site engineers, recruits safe idle troopers, or spawns bounded engineers cleanly. */
    private List<MilitarySoldier> ensureEngineers(ServerLevel level, ConstructionSite site) {
        var active = new ArrayList<MilitarySoldier>();
        BlockPos center = site.center();
        boolean neighborhoodLoaded = level.hasChunkAt(center)
                && level.hasChunkAt(center.offset(-24, 0, -24))
                && level.hasChunkAt(center.offset(24, 0, 24));

        // 1) First re-adopt any nearby alive soldiers already tagged with THIS site.id (prevents duplicate spawns after reload!)
        var taggedHere = level.getEntitiesOfClass(MilitarySoldier.class, new AABB(center).inflate(48.0),
                s -> s.isAlive() && !BlacklightInfectionSystem.isInfected(s)
                        && s.getPersistentData().hasUUID(ENGINEER_TAG)
                        && site.id.equals(s.getPersistentData().getUUID(ENGINEER_TAG)));
        for (var s : taggedHere) {
            if (!site.engineers.contains(s.getUUID())) {
                site.engineers.add(s.getUUID());
                setDirty();
            }
        }

        // 2) Resolve tracked UUIDs; only prune missing UUIDs when the full work neighborhood is loaded (never on chunk unload!)
        var it = site.engineers.iterator();
        boolean pruned = false;
        while (it.hasNext()) {
            UUID uuid = it.next();
            var e = level.getEntity(uuid);
            if (e instanceof MilitarySoldier s && s.isAlive() && !BlacklightInfectionSystem.isInfected(s)) {
                if (!active.contains(s)) active.add(s);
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

        // 3) Recruit safe, uninfected, unencumbered nearby idle troopers (never hijacking occupied/garrison workers!)
        if (active.size() < ENGINEERS_PER_SITE) {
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
                if (active.size() >= ENGINEERS_PER_SITE) break;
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
            st.putInt("Placed", site.placedCount);
            st.putLong("LastStep", site.lastStepTick);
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
            site.lastStepTick = st.getLong("LastStep");
            var engList = st.getList("Engineers", Tag.TAG_COMPOUND);
            for (int j = 0; j < engList.size(); j++) {
                var ut = engList.getCompound(j);
                if (ut.hasUUID("U")) site.engineers.add(ut.getUUID("U"));
            }
            sys.sites.put(site.id, site);
        }
        return sys;
    }
}
