package com.codex.blacklight.city;

import com.codex.blacklight.city.EngineerBlueprintCatalog.BlueprintKind;
import com.codex.blacklight.city.WardSimRules.WardState;
import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.entity.BlacklightHunter;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.infection.BuildingInfectionData;
import com.codex.blacklight.infection.WorldOutbreakSystem;
import com.codex.blacklight.registry.ModEntities;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * Offscreen 128x128 Urban Sector Simulation Ledger (R13-B) & Prototype-Grade Infection Ecology Director (R13-C):
 * - Advances unloaded urban sectors in lightweight budgeted round-robin steps without force-loading chunks.
 * - Reconciles live entity observations when players return, preserving CityHouseholds, EvacuationRoll, and TheaterArmy conservation.
 * - Orchestrates 4-tier Hive lifecycle, biomass food-chain feeding, Leader Hunter raiding packs, night/rain dynamics,
 *   and persistent Outbreak Day tracking.
 */
@EventBusSubscriber(modid = "blacklight")
public final class WardSimLedger extends SavedData {
    private static final String DATA_NAME = "blacklight_ward_sim_ledger";
    private static final int MAX_SECTORS = 256;
    public static final String TAG_LEADER_HUNTER = "BlacklightLeaderHunter";

    private final Map<Long, WardState> sectors = new LinkedHashMap<>();
    private long outbreakStartTick = -1L;
    private int roundRobinCursor;
    private long lastLeaderSpawnTick;
    private boolean futianDistrictsSeeded;

    public WardSimLedger() {}

    public static WardSimLedger get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                new Factory<>(WardSimLedger::new, WardSimLedger::load),
                DATA_NAME);
    }

    public static WardSimLedger getIfPresent(ServerLevel level) {
        return level.getDataStorage().get(
                new Factory<>(WardSimLedger::new, WardSimLedger::load),
                DATA_NAME);
    }

    public int outbreakDay(ServerLevel level) {
        if (outbreakStartTick < 0L) return 1;
        return WardSimRules.outbreakDayNumber(Math.max(0L, level.getGameTime() - outbreakStartTick));
    }

    public WardState stateOf(BlockPos pos, long now) {
        long key = CrisisDistrict.sector(pos);
        WardState existing = sectors.get(key);
        if (existing != null) return existing;
        WardState fresh = WardState.calmDefault(now);
        if (sectors.size() >= MAX_SECTORS) {
            return fresh;
        }
        sectors.put(key, fresh);
        setDirty();
        return fresh;
    }

    public void recordShelteredArrival(BlockPos pos, int count, long now) {
        if (pos == null || count <= 0) return;
        long key = CrisisDistrict.sector(pos);
        WardState cur = stateOf(pos, now);
        int nextCiv = Math.max(cur.civilians(), cur.sheltered() + count);
        int nextSheltered = Math.min(nextCiv, cur.sheltered() + count);
        updateSector(key, new WardState(
                cur.infection(), cur.hiveLevel(), cur.biomass(), nextCiv, nextSheltered,
                cur.garrison(), cur.ammo(), cur.food(),
                Math.min(100, cur.morale() + count * 2),
                Math.min(100, cur.order() + count * 3),
                cur.heat(), cur.power(), cur.lastSimTick()));
    }

    public WardState peek(long sectorKey) {
        return sectors.get(sectorKey);
    }

    public Map<Long, WardState> allSectors() {
        return Map.copyOf(sectors);
    }

    public void updateSector(long sectorKey, WardState next) {
        if (sectors.size() >= MAX_SECTORS && !sectors.containsKey(sectorKey)) return;
        sectors.put(sectorKey, next);
        setDirty();
    }

    public void addHeat(BlockPos pos, int delta, long now) {
        long key = CrisisDistrict.sector(pos);
        WardState cur = stateOf(pos, now);
        int nextHeat = Mth.clamp(cur.heat() + delta, 0, 100);
        if (nextHeat != cur.heat()) {
            updateSector(key, new WardState(
                    cur.infection(), cur.hiveLevel(), cur.biomass(), cur.civilians(), cur.sheltered(),
                    cur.garrison(), cur.ammo(), cur.food(), cur.morale(), cur.order(), nextHeat, cur.power(),
                    cur.lastSimTick()));
        }
    }

    public void addFood(BlockPos pos, int delta, long now) {
        long key = CrisisDistrict.sector(pos);
        WardState cur = stateOf(pos, now);
        int nextFood = Mth.clamp(cur.food() + delta, 0, 1000);
        if (nextFood != cur.food()) {
            updateSector(key, new WardState(
                    cur.infection(), cur.hiveLevel(), cur.biomass(), cur.civilians(), cur.sheltered(),
                    cur.garrison(), cur.ammo(), nextFood, cur.morale(), cur.order(), cur.heat(), cur.power(),
                    cur.lastSimTick()));
        }
    }

    public void addAmmo(BlockPos pos, int delta, long now) {
        long key = CrisisDistrict.sector(pos);
        WardState cur = stateOf(pos, now);
        int nextAmmo = Mth.clamp(cur.ammo() + delta, 0, 1000);
        if (nextAmmo != cur.ammo()) {
            updateSector(key, new WardState(
                    cur.infection(), cur.hiveLevel(), cur.biomass(), cur.civilians(), cur.sheltered(),
                    cur.garrison(), nextAmmo, cur.food(), cur.morale(), cur.order(), cur.heat(), cur.power(),
                    cur.lastSimTick()));
        }
    }

    public static void onHiveDestroyedIfPresent(ServerLevel level, BlockPos hiveOrigin) {
        if (level == null || hiveOrigin == null || !UrbanTrafficDisasterSystem.supportsTraffic(level)) return;
        if (!FutianMap.inside(hiveOrigin.getX(), hiveOrigin.getZ())) return;
        var ledger = getIfPresent(level);
        if (ledger != null) {
            ledger.onHiveDestroyed(level, hiveOrigin);
        }
    }

    public void onHiveDestroyed(ServerLevel level, BlockPos hiveOrigin) {
        long key = CrisisDistrict.sector(hiveOrigin);
        long now = level.getGameTime();
        WardState cur = stateOf(hiveOrigin, now);
        updateSector(key, WardSimRules.onHiveDestroyed(cur, now));
        CityEcology.cleared(level, hiveOrigin);
    }

    /** Prototype food-chain feeding: infected kills feed local sector biomass & drive hive/leader evolution. */
    @SubscribeEvent
    public static void onLivingDeath(LivingDeathEvent event) {
        if (!(event.getEntity().level() instanceof ServerLevel level)) return;
        if (!UrbanTrafficDisasterSystem.supportsTraffic(level)) return;
        var victim = event.getEntity();
        if (!FutianMap.inside(victim.getBlockX(), victim.getBlockZ())) return;
        if (UrbanTrafficDisasterSystem.isTrafficSoldier(victim)) return;
        if (victim instanceof CityResident r && r.isTrafficCrew()
                && !r.getPersistentData().getBoolean(UrbanTrafficDisasterSystem.TAG_STADIUM_SHELTERED)) return;
        var attacker = event.getSource().getEntity();
        boolean victimHuman = (victim instanceof CityResident || victim instanceof MilitarySoldier)
                && !BlacklightInfectionSystem.isInfected(victim);
        boolean killerInfected = attacker != null && (attacker instanceof BlacklightCommonInfected
                || attacker instanceof BlacklightHunter
                || (attacker instanceof net.minecraft.world.entity.LivingEntity le && BlacklightInfectionSystem.isInfected(le)));
        if (victimHuman && killerInfected) {
            var ledger = get(level);
            long now = level.getGameTime();
            if (ledger.outbreakStartTick < 0L) ledger.outbreakStartTick = now;
            long key = CrisisDistrict.sector(victim.blockPosition());
            WardState cur = ledger.stateOf(victim.blockPosition(), now);
            int nextBio = Math.min(1000, cur.biomass() + 24);
            int nextInf = Math.min(1000, cur.infection() + 18);
            int nextMorale = victim instanceof MilitarySoldier ? Math.max(0, cur.morale() - 8) : cur.morale();
            int nextOrder = victim instanceof CityResident ? Math.max(0, cur.order() - 6) : cur.order();
            int nextCiv = victim instanceof CityResident ? Math.max(0, cur.civilians() - 1) : cur.civilians();
            boolean wasSheltered = victim instanceof CityResident r
                    && (r.sheltering() || r.getPersistentData().getBoolean(UrbanTrafficDisasterSystem.TAG_STADIUM_SHELTERED));
            int nextSheltered = Math.min(nextCiv, wasSheltered ? Math.max(0, cur.sheltered() - 1) : cur.sheltered());
            // Do NOT mint phantom hiveLevel >= 1 from street kills alone — only real colonies/hives elevate hiveLevel!
            int nextHive = cur.hiveLevel() > 0 ? Math.max(cur.hiveLevel(), WardSimRules.hiveLevelForBiomass(nextBio)) : 0;
            ledger.updateSector(key, new WardState(
                    nextInf, nextHive, nextBio,
                    nextCiv,
                    nextSheltered,
                    victim instanceof MilitarySoldier ? Math.max(0, cur.garrison() - 1) : cur.garrison(),
                    cur.ammo(), cur.food(), nextMorale, nextOrder,
                    Math.min(100, cur.heat() + 6), cur.power(), cur.lastSimTick()));
        }
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!UrbanTrafficDisasterSystem.supportsTraffic(level) || level.players().isEmpty()) return;
        long now = level.getGameTime();
        if (now % 40L != 13L) return;

        var ledger = get(level);
        // Pre-seed all 10 inside-Futian urban district hub sectors once outbreak activates (persisted flag so peacetime visits never skip!)
        if (!ledger.futianDistrictsSeeded
                && WorldOutbreakSystem.active(level)
                && level.dimension().equals(CityTravel.CITY) && CitySystem.futian(level)) {
            ledger.seedFutianDistrictSectors(now);
        }
        boolean night = WardSimRules.nightSpawnMultiplier(level.getDayTime()) > 1.0F;
        boolean raining = level.isRaining();

        // 1. Reconcile ALL entity-ticking loaded sectors around players (3x3 neighborhood, deduplicated per sectorKey)
        Set<Long> reconciledSectors = new HashSet<>();
        for (ServerPlayer player : level.players()) {
            if (!player.isAlive() || player.isSpectator()) continue;
            BlockPos pPos = player.blockPosition();
            if (!FutianMap.inside(pPos.getX(), pPos.getZ())) continue;
            long baseKey = CrisisDistrict.sector(pPos);
            int bsx = ChunkPos.getX(baseKey);
            int bsz = ChunkPos.getZ(baseKey);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    long nbKey = ChunkPos.asLong(bsx + dx, bsz + dz);
                    BlockPos nbCenter = sectorCenter(nbKey);
                    if (!FutianMap.inside(nbCenter.getX(), nbCenter.getZ())) continue;
                    if (!level.isPositionEntityTicking(nbCenter)) continue;
                    if (reconciledSectors.add(nbKey)) {
                        ledger.reconcileLoadedSector(level, nbCenter, now, night);
                    }
                }
            }
        }

        // 2. Budgeted offscreen advancement (configurable sectors per 40-tick pulse -> <0.1ms/tick, ZERO chunk loads!)
        int offscreenBudget = CityConfig.offscreenSimBudget();
        if (offscreenBudget > 0 && !ledger.sectors.isEmpty()) {
            List<Long> keys = new ArrayList<>(ledger.sectors.keySet());
            int processed = 0;
            int total = keys.size();
            for (int i = 0; i < total && processed < offscreenBudget; i++) {
                int idx = Math.floorMod(ledger.roundRobinCursor++, total);
                long key = keys.get(idx);
                BlockPos center = sectorCenter(key);
                if (level.isPositionEntityTicking(center)) continue; // Loaded sector handled live above
                WardState cur = ledger.sectors.get(key);
                if (cur == null || now - cur.lastSimTick() < WardSimRules.SUBSTEP_TICKS) continue;
                int neighborMaxInf = ledger.maxNeighborInfection(key);
                WardState next = WardSimRules.advance(cur, neighborMaxInf, now - cur.lastSimTick(), night, raining);
                if (!next.equals(cur)) {
                    ledger.sectors.put(key, next);
                    ledger.setDirty();
                }
                processed++;
            }
        }

        // 3. Prototype Ecology Director: Leader Hunter raiding packs on loaded high-biomass sectors (every 200 ticks)
        if (now % 200L == 13L && level.getDifficulty() != Difficulty.PEACEFUL
                && level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) {
            ledger.tickEcologyRaidingPacks(level, now, night);
        }
    }

    private void reconcileLoadedSector(ServerLevel level, BlockPos nearPos, long now, boolean night) {
        long key = CrisisDistrict.sector(nearPos);
        BlockPos center = sectorCenter(key);
        WardState cur = stateOf(nearPos, now);

        // Cover ground streets up to Futian skyscraper rooftops (Y = 56..244)
        AABB box = new AABB(
                center.getX() - 68.0, 56.0, center.getZ() - 68.0,
                center.getX() + 68.0, 244.0, center.getZ() + 68.0);
        int infectedCount = 0;
        int liveHives = 0;
        int civCount = 0;
        int shelteredCount = 0;
        int soldierCount = 0;
        for (Mob m : level.getEntitiesOfClass(Mob.class, box, Mob::isAlive)) {
            if (m instanceof com.codex.blacklight.entity.BlacklightHive) {
                liveHives++;
                infectedCount++;
            } else if (m instanceof BlacklightCommonInfected || m instanceof BlacklightHunter || BlacklightInfectionSystem.isInfected(m)) {
                infectedCount++;
            } else if (m instanceof CityResident r) {
                if (!r.isTrafficCrew()) {
                    civCount++;
                    if (r.sheltering()) shelteredCount++;
                } else if (r.getPersistentData().getBoolean(UrbanTrafficDisasterSystem.TAG_STADIUM_SHELTERED)) {
                    civCount++;
                    shelteredCount++;
                }
            } else if (m instanceof MilitarySoldier && !UrbanTrafficDisasterSystem.isTrafficSoldier(m)) {
                soldierCount++;
            }
        }

        // Sync BuildingInfectionData active colonies & live BlacklightHive entities (never invent phantom hives!)
        int maxColonyStage = liveHives > 0 ? 1 : 0;
        var bData = BuildingInfectionData.get(level);
        for (var col : bData.colonies) {
            if (CrisisDistrict.sector(col.origin) != key) continue;
            if (!col.dead) {
                maxColonyStage = Math.max(maxColonyStage, col.stage + 1);
            }
        }
        boolean fullSectorLoaded = level.isPositionEntityTicking(center.offset(-60, 0, -60))
                && level.isPositionEntityTicking(center.offset(60, 0, -60))
                && level.isPositionEntityTicking(center.offset(-60, 0, 60))
                && level.isPositionEntityTicking(center.offset(60, 0, 60));
        if (cur.hiveLevel() > 0 && maxColonyStage == 0 && fullSectorLoaded) {
            // Hive was destroyed in this sector! Trigger one-shot regional downgrade (biomass capped <40, lastSimTick=now)
            updateSector(key, WardSimRules.onHiveDestroyed(cur, now));
            return;
        }
        int nextHive = maxColonyStage > 0 ? Math.max(cur.hiveLevel(), maxColonyStage) : (fullSectorLoaded ? 0 : cur.hiveLevel());

        if (infectedCount > 0 && outbreakStartTick < 0L) {
            outbreakStartTick = now;
            setDirty();
        }

        // Blend live observations cleanly with ledger state
        int observedInf = Mth.clamp(infectedCount * 28 + maxColonyStage * 160, 0, 1000);
        int blendedInf = infectedCount > 0
                ? Math.max(cur.infection(), observedInf)
                : Math.max(0, cur.infection() - (soldierCount >= 2 ? 12 : 4));
        int nextBio = infectedCount > 0
                ? Math.min(1000, cur.biomass() + (night ? 4 : 2))
                : Math.max(0, cur.biomass() - 2);
        int nextCiv = Math.max(civCount, cur.civilians());
        int nextSheltered = shelteredCount > 0
                ? Math.min(nextCiv, Math.max(shelteredCount, cur.sheltered() - 1))
                : Math.min(nextCiv, Math.max(0, cur.sheltered() - 2));
        int nextGar = Math.max(soldierCount, 0);
        int nextHeat = infectedCount >= 6 ? Math.min(100, cur.heat() + 4) : Math.max(0, cur.heat() - 1);
        int resolvedHive = maxColonyStage > 0
                ? Math.max(nextHive, WardSimRules.hiveLevelForBiomass(nextBio))
                : nextHive;

        // Apply loaded-sector electrical grid & order strain every 200t (matching WardSimRules.SUBSTEP_TICKS) so active warzones organically brownout/blackout!
        int nextPower = cur.power();
        int nextOrder = cur.order();
        if (now % 200L == 13L) {
            if (blendedInf >= 600 || cur.order() < 20) {
                nextPower = Math.max(0, cur.power() - 5);
                nextOrder = Math.max(0, cur.order() - 4);
            } else if (blendedInf >= 420) {
                nextPower = Math.max(0, cur.power() - 3);
                nextOrder = Math.max(0, cur.order() - 2);
            } else if (blendedInf < 160 && soldierCount >= 2) {
                nextPower = Math.min(100, cur.power() + 2);
                nextOrder = Math.min(100, cur.order() + 2);
            }
        }

        WardState updated = new WardState(
                blendedInf,
                resolvedHive,
                nextBio,
                nextCiv,
                nextSheltered,
                nextGar,
                cur.ammo(),
                cur.food(),
                cur.morale(),
                nextOrder,
                nextHeat,
                nextPower,
                now
        );
        if (!updated.equals(cur)) {
            updateSector(key, updated);
        }
    }

    private void tickEcologyRaidingPacks(ServerLevel level, long now, boolean night) {
        if (now - lastLeaderSpawnTick < 600L) return;
        int activeLeaders = 0;
        for (var e : level.getAllEntities()) {
            if (e instanceof BlacklightHunter h && h.isAlive() && h.getPersistentData().getBoolean(TAG_LEADER_HUNTER)) {
                activeLeaders++;
            }
        }
        for (ServerPlayer player : level.players()) {
            if (!player.isAlive() || player.isSpectator() || player.isCreative()) continue;
            BlockPos pPos = player.blockPosition();
            if (!FutianMap.inside(pPos.getX(), pPos.getZ())) continue;
            if (!WorldOutbreakSystem.populationRoom(level, pPos)) continue;
            WardState st = stateOf(pPos, now);
            if (!WardSimRules.shouldEvolveLeaderHunter(st.biomass(), activeLeaders, night)) continue;

            // Find a raid target (nearest operational checkpoint, barracks, or camp within 96m)
            BlockPos raidGoal = findNearestMilitaryTarget(level, pPos, 96.0);
            if (raidGoal == null) continue;

            // Spawn Leader Hunter + escorts 32..48m from the player on probed solid ground within WorldBorder
            double ang = level.random.nextDouble() * Math.PI * 2.0;
            int sx = Mth.floor(pPos.getX() + Math.cos(ang) * 36.0);
            int sz = Mth.floor(pPos.getZ() + Math.sin(ang) * 36.0);
            BlockPos spawnPos = findSolidSurface(level, sx, sz, pPos.getY());
            if (spawnPos == null) continue;
            var leader = ModEntities.BLACKLIGHT_HUNTER.get().create(level);
            if (leader == null) continue;
            leader.moveTo(spawnPos.getX() + 0.5, spawnPos.getY(), spawnPos.getZ() + 0.5, 0F, 0F);
            if (!level.noCollision(leader)) continue;
            leader.getPersistentData().putBoolean(TAG_LEADER_HUNTER, true);
            leader.setCustomName(Component.translatable("entity.blacklight.alpha_leader_hunter"));
            var maxHp = leader.getAttribute(Attributes.MAX_HEALTH);
            if (maxHp != null) {
                maxHp.setBaseValue(maxHp.getBaseValue() * 1.45);
                leader.setHealth(leader.getMaxHealth());
            }
            if (level.addFreshEntity(leader)) {
                leader.getNavigation().moveTo(raidGoal.getX() + 0.5, raidGoal.getY(), raidGoal.getZ() + 0.5, 1.25);
                level.sendParticles(ParticleTypes.CRIMSON_SPORE,
                        spawnPos.getX() + 0.5, spawnPos.getY() + 1.5, spawnPos.getZ() + 0.5, 16, 1.2, 0.8, 1.2, 0.05);
                // Escort infected pack (each validated for FutianMap, WorldBorder, ticking chunk & solid surface)
                int escorts = night ? 5 : 3;
                for (int j = 0; j < escorts; j++) {
                    if (!WorldOutbreakSystem.populationRoom(level, spawnPos)) break;
                    int ex = spawnPos.getX() + ((j % 3) - 1) * 2;
                    int ez = spawnPos.getZ() + (j / 3) * 2;
                    BlockPos escortPos = findSolidSurface(level, ex, ez, spawnPos.getY());
                    if (escortPos == null) continue;
                    var mob = ModEntities.COMMON_INFECTED.get().create(level);
                    if (mob != null) {
                        mob.moveTo(escortPos.getX() + 0.5, escortPos.getY(), escortPos.getZ() + 0.5, 0F, 0F);
                        if (level.noCollision(mob) && level.addFreshEntity(mob)) {
                            mob.getNavigation().moveTo(raidGoal.getX() + 0.5, raidGoal.getY(), raidGoal.getZ() + 0.5, 1.2);
                        }
                    }
                }
                // Consume sector biomass spent on evolving the raiding pack
                long key = CrisisDistrict.sector(pPos);
                updateSector(key, new WardState(
                        st.infection(), st.hiveLevel(), Math.max(0, st.biomass() - 90),
                        st.civilians(), st.sheltered(), st.garrison(), st.ammo(), st.food(),
                        st.morale(), st.order(), Math.min(100, st.heat() + 12), st.power(), st.lastSimTick()));
                lastLeaderSpawnTick = now;
                return;
            }
        }
    }

    private static BlockPos findSolidSurface(ServerLevel level, int x, int z, int refY) {
        if (!FutianMap.inside(x, z)) return null;
        int[] probes = refY > 74
                ? new int[]{refY, 64, 65, 63, 66, 62, refY + 1, refY - 1}
                : new int[]{refY, refY + 1, refY - 1, refY + 2, refY - 2, refY + 3, refY + 4, 64, 63};
        for (int y : probes) {
            BlockPos p = new BlockPos(x, y, z);
            if (level.isOutsideBuildHeight(p) || !level.getWorldBorder().isWithinBounds(p)
                    || !level.isPositionEntityTicking(p)) {
                continue;
            }
            if (!level.getBlockState(p.below()).getCollisionShape(level, p.below()).isEmpty()
                    && level.getBlockState(p).getCollisionShape(level, p).isEmpty()
                    && level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty()) {
                return p;
            }
        }
        return null;
    }

    private static BlockPos findNearestMilitaryTarget(ServerLevel level, BlockPos from, double maxRange) {
        var mcs = MilitaryConstructionSystem.getIfPresent(level);
        if (mcs == null) return null;
        BlockPos best = null;
        double bestSq = maxRange * maxRange;
        for (var site : mcs.allSites()) {
            if ((site.kind == BlueprintKind.CHECKPOINT_LINE
                    || site.kind == BlueprintKind.MILITARY_BARRACKS
                    || site.kind == BlueprintKind.EVAC_TENT_CAMP
                    || site.kind == BlueprintKind.MG_BUNKER_TOWER)
                    && site.percentComplete() >= 65) {
                double d2 = site.center().distSqr(from);
                if (d2 < bestSq) {
                    bestSq = d2;
                    best = site.center();
                }
            }
        }
        return best;
    }

    private int maxNeighborInfection(long key) {
        int sx = ChunkPos.getX(key);
        int sz = ChunkPos.getZ(key);
        int best = 0;
        for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            WardState nb = sectors.get(ChunkPos.asLong(sx + d[0], sz + d[1]));
            if (nb != null && nb.infection() > best) best = nb.infection();
        }
        return best;
    }

    /** Pre-seeds all 10 inside-Futian urban district hub sectors so offscreen spread, blackouts & macro-hordes run citywide. */
    public void seedFutianDistrictSectors(long now) {
        boolean changed = !futianDistrictsSeeded;
        futianDistrictsSeeded = true;
        for (var d : FutianDistricts.all()) {
            if (sectors.size() >= MAX_SECTORS) break;
            if (!FutianMap.inside(d.hubX(), d.hubZ())) continue;
            long key = CrisisDistrict.sector(new BlockPos(d.hubX(), 64, d.hubZ()));
            if (!sectors.containsKey(key)) {
                sectors.put(key, WardState.calmDefault(now));
                changed = true;
            }
        }
        if (changed) setDirty();
    }

    public static BlockPos sectorCenter(long key) {
        return new BlockPos(ChunkPos.getX(key) * 128 + 64, 64, ChunkPos.getZ(key) * 128 + 64);
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putLong("OutbreakStartTick", outbreakStartTick);
        if (futianDistrictsSeeded) tag.putBoolean("FutianDistrictsSeeded", true);
        ListTag list = new ListTag();
        for (var entry : sectors.entrySet()) {
            WardState s = entry.getValue();
            CompoundTag n = new CompoundTag();
            n.putLong("Key", entry.getKey());
            n.putIntArray("Vals", new int[]{
                    s.infection(), s.hiveLevel(), s.biomass(), s.civilians(), s.sheltered(),
                    s.garrison(), s.ammo(), s.food(), s.morale(), s.order(), s.heat(), s.power()
            });
            n.putLong("Tick", s.lastSimTick());
            list.add(n);
        }
        tag.put("Sectors", list);
        return tag;
    }

    public static WardSimLedger load(CompoundTag tag, HolderLookup.Provider registries) {
        WardSimLedger ledger = new WardSimLedger();
        ledger.outbreakStartTick = tag.contains("OutbreakStartTick") ? tag.getLong("OutbreakStartTick") : -1L;
        ledger.futianDistrictsSeeded = tag.getBoolean("FutianDistrictsSeeded");
        ListTag list = tag.getList("Sectors", Tag.TAG_COMPOUND);
        for (int i = 0; i < Math.min(MAX_SECTORS, list.size()); i++) {
            CompoundTag n = list.getCompound(i);
            int[] v = n.getIntArray("Vals");
            if (v.length != 12) continue;
            int civs = Math.max(0, v[3]);
            ledger.sectors.put(n.getLong("Key"), new WardState(
                    Mth.clamp(v[0], 0, 1000),
                    Mth.clamp(v[1], 0, 4),
                    Mth.clamp(v[2], 0, 1000),
                    civs,
                    Mth.clamp(v[4], 0, civs),
                    Math.max(0, v[5]),
                    Mth.clamp(v[6], 0, 1000),
                    Mth.clamp(v[7], 0, 1000),
                    Mth.clamp(v[8], 0, 100),
                    Mth.clamp(v[9], 0, 100),
                    Mth.clamp(v[10], 0, 100),
                    Mth.clamp(v[11], 0, 100),
                    Math.max(0L, n.getLong("Tick"))
            ));
        }
        return ledger;
    }
}
