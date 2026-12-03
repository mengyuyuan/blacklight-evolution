package com.codex.blacklight.city;

import com.codex.blacklight.city.EngineerBlueprintCatalog.BlueprintKind;
import com.codex.blacklight.city.UrbanApocalypseRules.HospitalEval;
import com.codex.blacklight.city.UrbanApocalypseRules.ShelterPressure;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.infection.BuildingInfectionData;
import com.codex.blacklight.infection.InfectionEcology;
import com.codex.blacklight.infection.NaturalInfectionEvent;
import com.codex.blacklight.infection.WorldOutbreakSystem;
import com.codex.blacklight.military.CasualtyRescueSystem;
import com.codex.blacklight.military.logistics.OrdnanceType;
import com.codex.blacklight.military.logistics.TheaterLogisticsNetwork;
import com.codex.blacklight.military.logistics.TheaterOrdnanceLedger;
import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.world.GreeneHiveCave;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.StainedGlassPaneBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.joml.Vector3f;

/**
 * R14 M5 Organic Urban Outbreak Deepening System (SavedData):
 * 1) Latent Infection Incubation on CityResidents (2400..4800t silent window; preserves CityHouseholds & EvacuationRoll
 *    conservation strictly by delegating conversion to BlacklightInfectionSystem.infectNaturally and isolating traffic crew!).
 * 2) Field Hospital Bed Overload & Degraded Bio-Screening Collapse: overloaded hospitals (>85% load) miss latent carriers,
 *    triggering organic internal outbreak breaches until military squads clear the facility!
 * 3) Shelter Defense Pressure (Stadium HQ & Evac Camps) synced with WardSimLedger & TheaterOrdnanceLedger.
 * 4) 3D Vertical Clearing Orders: idle tactical military squads ascend infected high-rise BuildingInfectionData colonies
 *    and descend into GreeneHiveCave subterranean chambers organically!
 */
@EventBusSubscriber(modid = "blacklight")
public final class UrbanOutbreakDeepeningSystem extends SavedData {
    private static final String DATA_NAME = "blacklight_urban_outbreak";
    public static final String TAG_LATENT_TICKS = "BlacklightLatentTicks";
    public static final String TAG_TRIAGE_IMMUNITY_UNTIL = "BlacklightTriageImmunityUntil";
    public static final String TAG_NEXT_SCREEN_TICK = "BlacklightHospitalNextScreen";
    public static final String TAG_VERT_TARGET_X = "BlacklightVertTargetX";
    public static final String TAG_VERT_TARGET_Y = "BlacklightVertTargetY";
    public static final String TAG_VERT_TARGET_Z = "BlacklightVertTargetZ";
    public static final String TAG_VERT_GATE_X = "BlacklightVertGateX";
    public static final String TAG_VERT_GATE_Z = "BlacklightVertGateZ";
    public static final String TAG_VERT_STALL = "BlacklightVertStall";
    public static final String TAG_VERT_LAST_Y = "BlacklightVertLastY";
    public static final String TAG_VERT_UNTIL = "BlacklightVertUntil";
    public static final int DEFAULT_HOSPITAL_BEDS = 12;
    private static final int MAX_HOSPITALS = 32;
    private static final long ROOFTOP_COOLDOWN_TICKS = 1200L;

    private static final DustParticleOptions BIO_ALARM_CRIMSON =
            new DustParticleOptions(new Vector3f(0.95F, 0.12F, 0.16F), 1.55F);
    private static final DustParticleOptions SUB_FLARE_AMBER =
            new DustParticleOptions(new Vector3f(1.0F, 0.52F, 0.14F), 1.75F);

    public static final class HospitalRecord {
        public final BlockPos pos;
        public int bedCapacity;
        public int currentPatients;
        public int latentInside;
        public boolean collapsed;
        public int totalScreened;
        public int totalBreaches;

        public HospitalRecord(BlockPos pos, int bedCapacity) {
            this.pos = pos.immutable();
            this.bedCapacity = Math.max(4, bedCapacity);
        }
    }

    private final Map<Long, HospitalRecord> hospitals = new LinkedHashMap<>();
    private final Map<Long, Long> rooftopInsertCooldown = new LinkedHashMap<>();
    private ShelterPressure stadiumPressure = ShelterPressure.STABLE;
    private int activeLatentObserved;
    private int activeVerticalClearOrders;
    private int totalLatentEruptions;
    private int totalHospitalCollapses;
    private int totalRooftopInsertions;
    private int totalVerticalBreaches;
    private transient long lastSubFlareSoundTick = Long.MIN_VALUE;

    /** True for regular civilians AND Civic Stadium evac-bus refugees (who retain TAG_TRAFFIC_CREW). */
    public static boolean isEligibleShelterCivilian(CityResident e) {
        if (e == null || !e.isAlive() || e.isRemoved() || BlacklightInfectionSystem.isInfected(e)) return false;
        return !e.isTrafficCrew() || e.getPersistentData().getBoolean(UrbanTrafficDisasterSystem.TAG_STADIUM_SHELTERED);
    }

    public UrbanOutbreakDeepeningSystem() {}

    public static UrbanOutbreakDeepeningSystem get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                new Factory<>(UrbanOutbreakDeepeningSystem::new, UrbanOutbreakDeepeningSystem::load),
                DATA_NAME);
    }

    public static UrbanOutbreakDeepeningSystem getIfPresent(ServerLevel level) {
        return level.getDataStorage().get(
                new Factory<>(UrbanOutbreakDeepeningSystem::new, UrbanOutbreakDeepeningSystem::load),
                DATA_NAME);
    }

    public Map<Long, HospitalRecord> hospitals() { return Map.copyOf(hospitals); }
    public ShelterPressure stadiumPressure() { return stadiumPressure; }
    public int activeLatentObserved() { return activeLatentObserved; }
    public int activeVerticalClearOrders() { return activeVerticalClearOrders; }
    public int totalLatentEruptions() { return totalLatentEruptions; }
    public int totalHospitalCollapses() { return totalHospitalCollapses; }
    public int totalRooftopInsertions() { return totalRooftopInsertions; }
    public int totalVerticalBreaches() { return totalVerticalBreaches; }

    public int collapsedHospitalCount() {
        int c = 0;
        for (HospitalRecord r : hospitals.values()) if (r.collapsed) c++;
        return c;
    }

    /** Marks a non-infected civilian resident with a latent incubation timer (visually normal until screened or erupted). */
    public static boolean exposeResidentLatent(CityResident resident, int incubationTicks) {
        if (resident == null || !resident.isAlive() || resident.isRemoved() || resident.isTrafficCrew()) return false;
        if (BlacklightInfectionSystem.isInfected(resident) || BlacklightInfectionSystem.infectionImmune(resident)) return false;
        var pd = resident.getPersistentData();
        long now = resident.level().getGameTime();
        if (pd.getInt(TAG_LATENT_TICKS) > 0 || pd.getLong(TAG_TRIAGE_IMMUNITY_UNTIL) > now) return false;
        pd.putInt(TAG_LATENT_TICKS, Mth.clamp(incubationTicks, 40, 9600));
        return true;
    }

    /** Erupts an already-incubating latent carrier inside a clean hospital/shelter without re-requiring external hasSource! */
    private static boolean eruptLatentCarrier(ServerLevel level, CityResident r) {
        if (!InfectionEcology.naturalEligible(r)) return false;
        return WorldOutbreakSystem.infectScheduled(level, r, () -> {
            var event = new NaturalInfectionEvent(r, null);
            NeoForge.EVENT_BUS.post(event);
            return !event.isCanceled() && InfectionEcology.naturalEligible(r) && BlacklightInfectionSystem.infect(r, null);
        });
    }

    public static boolean isLatentCarrier(CityResident resident) {
        return resident != null && resident.getPersistentData().getInt(TAG_LATENT_TICKS) > 0;
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (level.getDifficulty() == Difficulty.PEACEFUL || level.players().isEmpty()) return;
        long now = level.getGameTime();
        if (now % 40L != 29L) return;
        boolean futian = level.dimension().equals(CityTravel.CITY) && CitySystem.futian(level);
        UrbanOutbreakDeepeningSystem sys = futian ? get(level) : getIfPresent(level);
        if (sys == null) return;
        sys.tickOutbreakStep(level, now);
    }

    /** Deterministic 40-tick simulation step (callable from both live ticks and server GameTests!). */
    public void tickOutbreakStep(ServerLevel level, long now) {
        boolean dirty = false;
        if (tickLatentIncubation(level, 40)) dirty = true;
        if (tickHospitalsAndScreening(level, now)) dirty = true;
        if (tickShelterPressure(level, now)) dirty = true;
        if (tickActiveVerticalBreachers(level, now) > 0) dirty = true;
        if (now % 80L == 29L || level.players().isEmpty()) {
            tickVerticalClearingSquads(level);
        }
        if (dirty) setDirty();
    }

    private boolean tickLatentIncubation(ServerLevel level, int stepTicks) {
        boolean dirty = false;
        int latentCount = 0;
        Set<UUID> visited = new HashSet<>();
        for (ServerPlayer player : level.players()) {
            if (!player.isAlive() || player.isSpectator()) continue;
            int[] res = tickResidentIncubationInBox(level, player.getBoundingBox().inflate(72.0, 24.0, 72.0), stepTicks, visited);
            latentCount += res[0];
            if (res[1] > 0) dirty = true;
        }
        activeLatentObserved = latentCount;
        return dirty;
    }

    /** Public bounded incubation step callable from live player scans and deterministic server GameTests. */
    public int[] tickResidentIncubationInBox(ServerLevel level, AABB scan, int stepTicks) {
        return tickResidentIncubationInBox(level, scan, stepTicks, new HashSet<>());
    }

    private int[] tickResidentIncubationInBox(ServerLevel level, AABB scan, int stepTicks, Set<UUID> visited) {
        int latentCount = 0;
        int erupted = 0;
        long now = level.getGameTime();
        for (CityResident r : level.getEntitiesOfClass(CityResident.class, scan,
                UrbanOutbreakDeepeningSystem::isEligibleShelterCivilian)) {
            if (!visited.add(r.getUUID())) continue;
            var pd = r.getPersistentData();
            int rem = pd.getInt(TAG_LATENT_TICKS);
            if (rem > 0) {
                int next = rem - stepTicks;
                if (next <= 0) {
                    if (eruptLatentCarrier(level, r)) {
                        pd.remove(TAG_LATENT_TICKS);
                        totalLatentEruptions++;
                        erupted++;
                        level.sendParticles(BIO_ALARM_CRIMSON, r.getX(), r.getY() + 1.4, r.getZ(), 10, 0.4, 0.5, 0.4, 0.03);
                    } else {
                        // Population room transiently full or canceled: defer by 40t instead of giving a silent free cure!
                        pd.putInt(TAG_LATENT_TICKS, 40);
                        latentCount++;
                    }
                } else {
                    pd.putInt(TAG_LATENT_TICKS, next);
                    latentCount++;
                }
            } else if (pd.getLong(TAG_TRIAGE_IMMUNITY_UNTIL) <= now
                    && WorldOutbreakSystem.active(level)
                    && InfectionEcology.naturalEligible(r)
                    && level.random.nextFloat() < 0.03F) {
                // Organic exposure from non-player infected mobs only (never passive aura from disguised/Spectator players!)
                boolean nearInfected = !level.getEntitiesOfClass(LivingEntity.class,
                        r.getBoundingBox().inflate(9.0, 4.0, 9.0),
                        e -> e != r && !(e instanceof Player) && !e.isSpectator()
                                && e.isAlive() && BlacklightInfectionSystem.isInfected(e)).isEmpty();
                if (nearInfected && exposeResidentLatent(r, 2400 + level.random.nextInt(2400))) {
                    latentCount++;
                }
            }
        }
        if (erupted > 0) setDirty();
        return new int[]{latentCount, erupted};
    }

    /** Deterministic single-hospital triage & collapse evaluator (also used directly in GameTests!). */
    public HospitalEval evaluateHospitalAt(ServerLevel level, BlockPos center, int bedCapacity) {
        long key = center.asLong();
        int clampedCap = Math.max(4, bedCapacity);
        if (!level.isPositionEntityTicking(center)) {
            HospitalRecord existing = hospitals.get(key);
            return existing == null
                    ? UrbanApocalypseRules.evaluateHospital(0, clampedCap, 0, 3)
                    : UrbanApocalypseRules.evaluateHospital(existing.currentPatients, existing.bedCapacity, existing.latentInside, 3);
        }
        if (!hospitals.containsKey(key) && hospitals.size() >= MAX_HOSPITALS) {
            return UrbanApocalypseRules.evaluateHospital(0, clampedCap, 0, 3);
        }
        boolean created = !hospitals.containsKey(key);
        HospitalRecord rec = hospitals.computeIfAbsent(key, k -> new HospitalRecord(center, clampedCap));

        long now = level.getGameTime();
        int prevPatients = rec.currentPatients;
        int prevLatent = rec.latentInside;
        boolean prevCollapsed = rec.collapsed;
        int prevScreened = rec.totalScreened;
        boolean changed = created || rec.bedCapacity != clampedCap;
        rec.bedCapacity = clampedCap;

        AABB hospBox = new AABB(center).inflate(18.0, 8.0, 18.0);
        List<CityResident> civilians = level.getEntitiesOfClass(CityResident.class, hospBox,
                UrbanOutbreakDeepeningSystem::isEligibleShelterCivilian);
        List<MilitarySoldier> allSoldiers = level.getEntitiesOfClass(MilitarySoldier.class, hospBox,
                e -> e.isAlive() && !e.isRemoved() && !e.isTrafficCrew() && !BlacklightInfectionSystem.isInfected(e));
        int standingGuards = 0;
        int woundedSoldiers = 0;
        for (MilitarySoldier s : allSoldiers) {
            boolean downed = CasualtyRescueSystem.isDowned(s);
            if (!downed) standingGuards++;
            if (downed || s.getHealth() < s.getMaxHealth() * 0.9F) woundedSoldiers++;
        }

        int latentFound = 0;
        for (CityResident c : civilians) {
            if (isLatentCarrier(c)) latentFound++;
        }
        int patients = civilians.size() + woundedSoldiers;
        rec.currentPatients = patients;
        rec.latentInside = latentFound;

        HospitalEval eval = UrbanApocalypseRules.evaluateHospital(patients, rec.bedCapacity, latentFound, standingGuards);

        // Timed bio-screening triage: accurate when healthy, degraded when overloaded; re-screens cleanly after 30s!
        if (!rec.collapsed && latentFound > 0) {
            for (CityResident c : civilians) {
                if (!isLatentCarrier(c)) continue;
                var pd = c.getPersistentData();
                if (pd.getLong(TAG_NEXT_SCREEN_TICK) > now) continue;
                pd.putLong(TAG_NEXT_SCREEN_TICK, now + 600L);
                rec.totalScreened++;
                if (level.random.nextDouble() < eval.screeningAccuracy()) {
                    // Caught early by bio-scanner & treated/quarantined with bounded 5-minute prophylaxis!
                    pd.remove(TAG_LATENT_TICKS);
                    pd.putLong(TAG_TRIAGE_IMMUNITY_UNTIL, now + 6000L);
                    rec.latentInside = Math.max(0, rec.latentInside - 1);
                    level.sendParticles(ParticleTypes.HAPPY_VILLAGER, c.getX(), c.getY() + 1.5, c.getZ(), 5, 0.3, 0.3, 0.3, 0.02);
                }
            }
            eval = UrbanApocalypseRules.evaluateHospital(rec.currentPatients, rec.bedCapacity, rec.latentInside, standingGuards);
        }

        // Organic Hospital Collapse when overloaded + missed latent carriers + low security (commit only if real eruptions occur!)
        if (!rec.collapsed && eval.collapseTriggered()) {
            int erupted = 0;
            for (CityResident c : civilians) {
                if (isLatentCarrier(c)) {
                    if (eruptLatentCarrier(level, c)) {
                        c.getPersistentData().remove(TAG_LATENT_TICKS);
                        erupted++;
                        totalLatentEruptions++;
                    }
                }
            }
            if (erupted > 0) {
                rec.collapsed = true;
                rec.totalBreaches++;
                totalHospitalCollapses++;
                rec.latentInside = Math.max(0, rec.latentInside - erupted);
                level.sendParticles(BIO_ALARM_CRIMSON, center.getX() + 0.5, center.getY() + 2.5, center.getZ() + 0.5,
                        24, 2.2, 1.2, 2.2, 0.04);
                level.playSound(null, center, SoundEvents.RAID_HORN.value(), SoundSource.BLOCKS, 1.8F, 0.75F);
                var wardSim = WardSimLedger.getIfPresent(level);
                if (wardSim != null && FutianMap.inside(center.getX(), center.getZ())) {
                    wardSim.addHeat(center, 25, now);
                }
                for (ServerPlayer sp : level.players()) {
                    if (sp.blockPosition().distSqr(center) <= 180.0 * 180.0) {
                        sp.displayClientMessage(Component.translatable("message.blacklight.logistics.hospital_collapse"), true);
                    }
                }
                changed = true;
            }
        } else if (rec.collapsed) {
            // Hospital recovers organically once military clears all active non-player infected mobs inside!
            boolean anyInfectedInside = !level.getEntitiesOfClass(LivingEntity.class, hospBox,
                    e -> !(e instanceof Player) && !e.isSpectator()
                            && e.isAlive() && BlacklightInfectionSystem.isInfected(e)).isEmpty();
            if (!anyInfectedInside && standingGuards >= 2) {
                rec.collapsed = false;
                changed = true;
            }
        }
        if (changed || rec.currentPatients != prevPatients || rec.latentInside != prevLatent
                || rec.collapsed != prevCollapsed || rec.totalScreened != prevScreened) {
            setDirty();
        }
        return eval;
    }

    private boolean tickHospitalsAndScreening(ServerLevel level, long now) {
        var mcs = MilitaryConstructionSystem.getIfPresent(level);
        if (mcs == null) return false;
        Set<Long> liveSiteKeys = new HashSet<>();
        for (var site : mcs.allSites()) {
            if (site.kind != BlueprintKind.FIELD_HOSPITAL) continue;
            boolean op = level.isPositionEntityTicking(site.origin)
                    ? mcs.isSiteOperational(level, site)
                    : (site.isComplete() || site.everCompleted || site.prebuiltAppliedPercent >= 100);
            if (!op) continue;
            long k = site.center().asLong();
            liveSiteKeys.add(k);
            if (hospitals.size() >= MAX_HOSPITALS && !hospitals.containsKey(k)) continue;
            evaluateHospitalAt(level, site.center(), DEFAULT_HOSPITAL_BEDS);
        }
        // Prune demolished/removed Field Hospitals so stale entries never leak toward MAX_HOSPITALS!
        boolean pruned = hospitals.keySet().removeIf(k -> !liveSiteKeys.contains(k));
        return pruned;
    }

    private boolean tickShelterPressure(ServerLevel level, long now) {
        if (!level.dimension().equals(CityTravel.CITY) || !CitySystem.futian(level)) return false;
        BlockPos hq = CivicStadiumLayout.HUB_CENTER;
        var wardSim = WardSimLedger.getIfPresent(level);
        int inf = 0;
        int sheltered = 0;
        int gar = 0;
        if (wardSim != null) {
            var wsCenter = wardSim.peek(CrisisDistrict.sector(hq));
            var wsSouthGate = wardSim.peek(CrisisDistrict.sector(
                    new BlockPos(CivicStadiumLayout.CX, 64, CivicStadiumLayout.SOUTH + 12)));
            if (wsCenter != null) {
                inf = wsCenter.infection();
                sheltered = wsCenter.sheltered();
                gar = wsCenter.garrison();
            }
            if (wsSouthGate != null) {
                inf = Math.max(inf, wsSouthGate.infection());
                sheltered = Math.max(sheltered, wsSouthGate.sheltered());
                gar = Math.max(gar, wsSouthGate.garrison());
            }
        }
        var ledger = TheaterOrdnanceLedger.getIfPresent(level);
        var hqNode = ledger == null ? null : ledger.node(TheaterOrdnanceLedger.NODE_STADIUM_HQ);
        int ammo = hqNode == null ? 600 : hqNode.get(OrdnanceType.INFANTRY_AMMO);
        ShelterPressure next = UrbanApocalypseRules.evaluateShelterPressure(sheltered, inf, gar, ammo);
        if (next == ShelterPressure.CRITICAL || next == ShelterPressure.BREACHED) {
            var net = TheaterLogisticsNetwork.getIfPresent(level);
            if (net != null && !net.hasInboundShipment(TheaterOrdnanceLedger.NODE_STADIUM_HQ)
                    && level.getDifficulty() != Difficulty.PEACEFUL
                    && level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) {
                net.requestUrgentResupply(level, TheaterOrdnanceLedger.NODE_STADIUM_HQ);
            }
        }
        if (stadiumPressure != next) {
            stadiumPressure = next;
            return true;
        }
        return false;
    }

    /** Issues sustained 3D vertical high-rise (ground + rooftop fast-rope) & subterranean cave clearing orders! */
    public int tickVerticalClearingSquads(ServerLevel level) {
        int ordered = 0;
        long now = level.getGameTime();
        Set<UUID> dispatched = new HashSet<>();
        var bData = BuildingInfectionData.getIfPresent(level);
        // 1) High-rise interior colonies (highest infected surface Y >= 70) + rooftop fast-rope insertion (Y >= 80)
        if (bData != null) {
            for (var col : bData.colonies) {
                if (col.dead || ordered >= 6) continue;
                BlockPos highPos = resolveHighestColonyPos(col);
                if (highPos.getY() < 70) continue;
                if (!level.isPositionEntityTicking(highPos)) continue;
                ordered += dispatchVerticalFireteam(level, highPos, highPos, 6 - ordered, dispatched);
                if (highPos.getY() >= 80 && ordered < 6
                        && level.getDifficulty() != Difficulty.PEACEFUL
                        && level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) {
                    long key = col.origin.asLong();
                    long nextAllowed = rooftopInsertCooldown.getOrDefault(key, 0L);
                    if (now >= nextAllowed) {
                        int existingNearby = level.getEntitiesOfClass(MilitarySoldier.class,
                                new AABB(highPos).inflate(28.0, 24.0, 28.0),
                                e -> e.isAlive() && !e.isRemoved() && !BlacklightInfectionSystem.isInfected(e)
                                        && e.getPersistentData().getLong(TAG_VERT_UNTIL) >= now).size();
                        if (existingNearby < 2) {
                            int inserted = insertRooftopAssaultTeam(level, highPos, Math.min(2, 6 - ordered));
                            if (inserted > 0) {
                                ordered += inserted;
                                if (rooftopInsertCooldown.size() >= 64) {
                                    rooftopInsertCooldown.values().removeIf(until -> until <= now);
                                    if (rooftopInsertCooldown.size() >= 64) {
                                        var oldest = rooftopInsertCooldown.keySet().iterator();
                                        if (oldest.hasNext()) { oldest.next(); oldest.remove(); }
                                    }
                                }
                                rooftopInsertCooldown.put(key, now + ROOFTOP_COOLDOWN_TICKS);
                            }
                        }
                    }
                }
            }
        }
        // 2) Subterranean GreeneHiveCave chambers (Y <= 48) in Futian: scan surface entrance & stage down tunnel!
        if (ordered < 6 && level.dimension().equals(CityTravel.CITY) && CitySystem.futian(level)) {
            long seed = level.getSeed();
            for (int idx = 0; idx < 2 && ordered < 6; idx++) {
                BlockPos cave = GreeneHiveCave.site(seed, idx);
                BlockPos entrance = cave.offset(62, 56, 2);
                if (!level.isPositionEntityTicking(entrance)) continue;
                boolean hasHiveThreat = !level.getEntitiesOfClass(LivingEntity.class,
                        new AABB(cave).inflate(54.0, 32.0, 54.0),
                        e -> !(e instanceof Player) && !e.isSpectator()
                                && e.isAlive() && BlacklightInfectionSystem.isInfected(e)).isEmpty();
                if (hasHiveThreat) {
                    ordered += dispatchVerticalFireteam(level, entrance, cave.above(4), 6 - ordered, dispatched);
                }
            }
        }
        // Also count active live vertical assault soldiers currently breaching/in combat so UI telemetry stays honest!
        Set<UUID> liveVert = new HashSet<>(dispatched);
        for (ServerPlayer player : level.players()) {
            if (!player.isAlive() || player.isSpectator()) continue;
            for (MilitarySoldier s : level.getEntitiesOfClass(MilitarySoldier.class,
                    player.getBoundingBox().inflate(76.0, 48.0, 76.0),
                    e -> e.isAlive() && !e.isRemoved() && !BlacklightInfectionSystem.isInfected(e)
                            && e.getPersistentData().getLong(TAG_VERT_UNTIL) >= now)) {
                liveVert.add(s.getUUID());
            }
        }
        activeVerticalClearOrders = Math.max(ordered, liveVert.size());
        return ordered;
    }

    /** Resolves the highest active infected surface BlockPos on a colony so ground-seeded skyscraper colonies trigger 3D breach. */
    private static BlockPos resolveHighestColonyPos(BuildingInfectionData.Colony col) {
        BlockPos best = col.origin;
        int bestY = best.getY();
        int n = col.surfaces.size();
        if (n > 0) {
            int stride = Math.max(1, n / 128);
            for (int i = 0; i < n; i += stride) {
                long packed = col.surfaces.get(i);
                int y = BlockPos.getY(packed);
                if (y > bestY) {
                    bestY = y;
                    best = BlockPos.of(packed);
                }
            }
        }
        return best;
    }

    /** Inserts a rooftop fast-rope Blackwatch assault team onto a real walkable upper terrace/roof to clear high-rises top-down. */
    public int insertRooftopAssaultTeam(ServerLevel level, BlockPos colonyOrigin, int maxSoldiers) {
        if (level == null || colonyOrigin == null || maxSoldiers <= 0) return 0;
        if (level.getDifficulty() == Difficulty.PEACEFUL || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) {
            return 0;
        }
        if (!level.hasChunkAt(colonyOrigin) || !level.isPositionEntityTicking(colonyOrigin)) return 0;
        // Enforce bounded global soldier population cap so repeated rooftop drops never bloat entities over 1-3h!
        int garrisonLimit = Math.max(12, CityConfig.MILITARY_GARRISON_LIMIT.get());
        int localSoldiers = level.getEntitiesOfClass(MilitarySoldier.class,
                new AABB(colonyOrigin).inflate(96.0, 80.0, 96.0),
                e -> e.isAlive() && !e.isRemoved() && !e.isTrafficCrew()).size();
        if (localSoldiers >= garrisonLimit) return 0;
        BlockPos pad = findSafeRooftopPad(level, colonyOrigin);
        if (pad == null) return 0;

        long now = level.getGameTime();
        int spawned = 0;
        int want = Math.min(3, maxSoldiers);
        for (int i = 0; i < want; i++) {
            BlockPos slot = i == 0 ? pad : findNearbyPadOffset(level, pad, i);
            if (slot == null) continue;
            MilitarySoldier breacher = ModEntities.BLACKWATCH_SOLDIER.get().create(level);
            if (breacher == null) continue;
            breacher.moveTo(slot.getX() + 0.5, slot.getY(), slot.getZ() + 0.5, level.random.nextFloat() * 360.0F, 0.0F);
            if (!level.noCollision(breacher)) continue;
            // Consume BattlefieldBudget slot ONLY after placement & collision are validated!
            if (level.getServer() != null && !BattlefieldBudget.take(level.getServer(), 1)) break;
            breacher.initializeWeapon();
            breacher.getPersistentData().putBoolean("BlacklightAssimilationSettled", true);
            tagVerticalAssault(breacher, colonyOrigin, colonyOrigin, now + 900L);
            if (level.addFreshEntity(breacher)) {
                breacher.marchForDistrict(colonyOrigin, 3, 180);
                spawned++;
            }
        }
        if (spawned > 0) {
            totalRooftopInsertions += spawned;
            level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, pad.getX() + 0.5, pad.getY() + 1.0, pad.getZ() + 0.5,
                    18, 1.4, 0.9, 1.4, 0.03);
            level.sendParticles(ParticleTypes.FIREWORK, pad.getX() + 0.5, pad.getY() + 3.0, pad.getZ() + 0.5,
                    10, 0.8, 1.2, 0.8, 0.05);
            level.playSound(null, pad, SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.NEUTRAL, 2.0F, 0.72F);
            for (ServerPlayer sp : level.players()) {
                if (sp.blockPosition().distSqr(pad) <= 140.0 * 140.0) {
                    sp.displayClientMessage(Component.translatable("message.blacklight.logistics.rooftop_breach",
                            pad.getX(), pad.getY(), pad.getZ()), true);
                }
            }
            setDirty();
        }
        return spawned;
    }

    /** Finds a genuine walkable rooftop / upper terrace near an infected high-rise colony. */
    public static BlockPos findSafeRooftopPad(ServerLevel level, BlockPos origin) {
        int maxY = Math.min(level.getMaxBuildHeight() - 3, origin.getY() + 28);
        int minY = Math.max(level.getMinBuildHeight() + 2, origin.getY() - 2);
        for (int r = 0; r <= 10; r += 2) {
            for (int dx = -r; dx <= r; dx += (r == 0 ? 1 : 2)) {
                for (int dz = -r; dz <= r; dz += (r == 0 ? 1 : 2)) {
                    if (r > 0 && Math.abs(dx) < r && Math.abs(dz) < r) continue;
                    int wx = origin.getX() + dx;
                    int wz = origin.getZ() + dz;
                    BlockPos check = new BlockPos(wx, origin.getY(), wz);
                    if (!level.hasChunkAt(check) || !level.getWorldBorder().isWithinBounds(check)) continue;
                    for (int y = maxY; y >= minY; y--) {
                        BlockPos stand = new BlockPos(wx, y, wz);
                        if (isWalkableBreachLanding(level, stand)) return stand;
                    }
                }
            }
        }
        return null;
    }

    private static BlockPos findNearbyPadOffset(ServerLevel level, BlockPos pad, int idx) {
        int[][] offs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {-1, -1}};
        for (int i = 0; i < offs.length; i++) {
            int[] o = offs[(idx + i) % offs.length];
            BlockPos cand = pad.offset(o[0], 0, o[1]);
            if (!level.hasChunkAt(cand) || !level.getWorldBorder().isWithinBounds(cand)) continue;
            if (isWalkableBreachLanding(level, cand)) return cand;
        }
        return null;
    }

    private static boolean isWalkableBreachLanding(ServerLevel level, BlockPos stand) {
        if (stand.getY() <= level.getMinBuildHeight() + 1 || stand.getY() >= level.getMaxBuildHeight() - 2) return false;
        BlockPos below = stand.below();
        BlockState floor = level.getBlockState(below);
        if (!floor.isFaceSturdy(level, below, Direction.UP) || !floor.getFluidState().isEmpty()
                || floor.is(Blocks.MAGMA_BLOCK) || floor.is(Blocks.CAMPFIRE) || floor.is(Blocks.SOUL_CAMPFIRE)) {
            return false;
        }
        BlockState feet = level.getBlockState(stand);
        BlockState head = level.getBlockState(stand.above());
        if (!feet.getFluidState().isEmpty() || !head.getFluidState().isEmpty()) return false;
        if (feet.is(Blocks.FIRE) || feet.is(Blocks.SOUL_FIRE) || feet.is(Blocks.CAMPFIRE) || feet.is(Blocks.SOUL_CAMPFIRE)
                || head.is(Blocks.FIRE) || head.is(Blocks.SOUL_FIRE)) {
            return false;
        }
        return feet.getCollisionShape(level, stand).isEmpty() && head.getCollisionShape(level, stand.above()).isEmpty();
    }

    private static void tagVerticalAssault(MilitarySoldier s, BlockPos gateAnchor, BlockPos target, long untilTick) {
        var pd = s.getPersistentData();
        pd.putInt(TAG_VERT_TARGET_X, target.getX());
        pd.putInt(TAG_VERT_TARGET_Y, target.getY());
        pd.putInt(TAG_VERT_TARGET_Z, target.getZ());
        pd.putInt(TAG_VERT_GATE_X, gateAnchor.getX());
        pd.putInt(TAG_VERT_GATE_Z, gateAnchor.getZ());
        pd.putLong(TAG_VERT_UNTIL, untilTick);
        if (!pd.contains(TAG_VERT_LAST_Y)) {
            pd.putInt(TAG_VERT_LAST_Y, s.getBlockY());
            pd.putInt(TAG_VERT_STALL, 0);
        }
    }

    /** Assists active 3D vertical squads with door/glass breaching, anti-stall floor grapple steps, and subterranean flares. */
    private int tickActiveVerticalBreachers(ServerLevel level, long now) {
        int actions = 0;
        Set<UUID> visited = new HashSet<>();
        for (ServerPlayer player : level.players()) {
            if (!player.isAlive() || player.isSpectator()) continue;
            AABB scan = player.getBoundingBox().inflate(76.0, 48.0, 76.0);
            for (MilitarySoldier s : level.getEntitiesOfClass(MilitarySoldier.class, scan,
                    e -> e.isAlive() && !e.isRemoved() && !e.isPassenger() && !e.isNoAi()
                            && !CasualtyRescueSystem.isDowned(e) && !BlacklightInfectionSystem.isInfected(e)
                            && e.getPersistentData().getLong(TAG_VERT_UNTIL) >= now)) {
                if (!visited.add(s.getUUID())) continue;
                var pd = s.getPersistentData();
                BlockPos target = new BlockPos(pd.getInt(TAG_VERT_TARGET_X), pd.getInt(TAG_VERT_TARGET_Y), pd.getInt(TAG_VERT_TARGET_Z));
                actions += assistVerticalBreacher(level, s, target);
            }
        }
        return actions;
    }

    /**
     * Executes one 3D vertical tactical breach pulse for a soldier:
     * 1) Breaches blocking unlocked doors & interior glass panes (never structural concrete/iron/bedrock);
     * 2) If vertically stalled for >=2 pulses with |targetY - y| >= 4, grapples/steps to the next real walkable floor landing;
     * 3) Emits glowing subterranean crimson/amber tactical flares when operating below Y < 56.
     */
    public int assistVerticalBreacher(ServerLevel level, MilitarySoldier soldier, BlockPos target) {
        if (level == null || soldier == null || !soldier.isAlive() || soldier.isRemoved() || target == null) return 0;
        int stateMutations = 0;
        BlockPos cur = soldier.blockPosition();
        boolean canGriefGlass = level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING);

        // 1) Breach blocking hand-openable doors (validating paired DoubleBlockHalf!) & interior glass panes
        int breached = 0;
        for (int dy = 0; dy <= 1 && breached < 2; dy++) {
            for (int dx = -1; dx <= 1 && breached < 2; dx++) {
                for (int dz = -1; dz <= 1 && breached < 2; dz++) {
                    if (dx == 0 && dz == 0 && dy == 0) continue;
                    BlockPos p = cur.offset(dx, dy, dz);
                    if (!level.hasChunkAt(p) || !level.getWorldBorder().isWithinBounds(p)) continue;
                    BlockState st = level.getBlockState(p);
                    if (st.getBlock() instanceof DoorBlock door && door.type().canOpenByHand()
                            && st.hasProperty(DoorBlock.OPEN) && !st.getValue(DoorBlock.OPEN)
                            && st.hasProperty(DoorBlock.HALF)) {
                        BlockPos otherHalf = st.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER ? p.above() : p.below();
                        if (level.getBlockState(otherHalf).getBlock() instanceof DoorBlock) {
                            door.setOpen(soldier, level, st, p, true);
                            level.playSound(null, p, SoundEvents.ZOMBIE_BREAK_WOODEN_DOOR, SoundSource.BLOCKS, 0.9F, 1.1F);
                            level.sendParticles(ParticleTypes.CRIT, p.getX() + 0.5, p.getY() + 0.7, p.getZ() + 0.5, 6, 0.25, 0.35, 0.25, 0.06);
                            breached++;
                            stateMutations++;
                            totalVerticalBreaches++;
                        }
                    } else if (canGriefGlass && (st.is(Blocks.GLASS_PANE) || st.getBlock() instanceof StainedGlassPaneBlock)) {
                        level.destroyBlock(p, false);
                        breached++;
                        stateMutations++;
                        totalVerticalBreaches++;
                    }
                }
            }
        }

        // 2) Anti-stall vertical stairwell grapple / floor-climb assist ONLY when horizontally near vertical shaft/target!
        var pd = soldier.getPersistentData();
        int dyGap = target.getY() - cur.getY();
        int gateX = pd.contains(TAG_VERT_GATE_X) ? pd.getInt(TAG_VERT_GATE_X) : target.getX();
        int gateZ = pd.contains(TAG_VERT_GATE_Z) ? pd.getInt(TAG_VERT_GATE_Z) : target.getZ();
        double targetHorizSq = (double) (target.getX() - cur.getX()) * (target.getX() - cur.getX())
                + (double) (target.getZ() - cur.getZ()) * (target.getZ() - cur.getZ());
        double gateHorizSq = (double) (gateX - cur.getX()) * (gateX - cur.getX())
                + (double) (gateZ - cur.getZ()) * (gateZ - cur.getZ());
        boolean inVerticalZone = target.getY() < 48
                ? (cur.getY() <= 56 || gateHorizSq <= 14.0 * 14.0)
                : (targetHorizSq <= 16.0 * 16.0);

        if (inVerticalZone && Math.abs(dyGap) >= 4) {
            int lastY = pd.contains(TAG_VERT_LAST_Y) ? pd.getInt(TAG_VERT_LAST_Y) : cur.getY();
            int stall = Math.abs(cur.getY() - lastY) <= 1 ? pd.getInt(TAG_VERT_STALL) + 1 : 0;
            pd.putInt(TAG_VERT_LAST_Y, cur.getY());
            pd.putInt(TAG_VERT_STALL, stall);
            if (stall >= 2) {
                int dirY = dyGap > 0 ? 1 : -1;
                BlockPos landing = findVerticalStepLanding(level, cur, target, dirY);
                if (landing != null) {
                    Vec3 from = soldier.position().add(0.0, 1.0, 0.0);
                    Vec3 to = Vec3.atBottomCenterOf(landing).add(0.0, 1.0, 0.0);
                    for (int s = 0; s <= 5; s++) {
                        double t = s / 5.0;
                        level.sendParticles(ParticleTypes.CLOUD,
                                Mth.lerp(t, from.x, to.x), Mth.lerp(t, from.y, to.y), Mth.lerp(t, from.z, to.z),
                                2, 0.12, 0.12, 0.12, 0.01);
                    }
                    level.playSound(null, cur, SoundEvents.CHAIN_PLACE, SoundSource.NEUTRAL, 1.0F, 1.25F);
                    soldier.teleportTo(landing.getX() + 0.5, landing.getY(), landing.getZ() + 0.5);
                    soldier.marchForDistrict(target, 3, 140);
                    pd.putInt(TAG_VERT_LAST_Y, landing.getY());
                    pd.putInt(TAG_VERT_STALL, 0);
                    stateMutations++;
                    totalVerticalBreaches++;
                }
            }
        } else {
            pd.putInt(TAG_VERT_LAST_Y, cur.getY());
            pd.putInt(TAG_VERT_STALL, 0);
        }

        // 3) Subterranean tactical flares when breaching below ground (Y < 56, e.g. GreeneHiveCave) — squad-deduped hiss audio!
        if (soldier.getBlockY() < 56) {
            level.sendParticles(SUB_FLARE_AMBER, soldier.getX(), soldier.getY() + 1.6, soldier.getZ(), 6, 0.5, 0.4, 0.5, 0.02);
            level.sendParticles(ParticleTypes.FLAME, soldier.getX(), soldier.getY() + 1.3, soldier.getZ(), 3, 0.3, 0.2, 0.3, 0.01);
            long now = level.getGameTime();
            if (lastSubFlareSoundTick == Long.MIN_VALUE || now - lastSubFlareSoundTick >= 80L) {
                lastSubFlareSoundTick = now;
                level.playSound(null, soldier.blockPosition(), SoundEvents.FIRE_EXTINGUISH, SoundSource.NEUTRAL, 0.40F, 1.5F);
            }
        }
        return stateMutations;
    }

    /** Pure vertical step bounds helper (also unit-testable headless). */
    public static int computeNextVerticalStepY(int currentY, int targetY) {
        int gap = targetY - currentY;
        if (Math.abs(gap) < 4) return currentY;
        int dir = gap > 0 ? 1 : -1;
        int step = Math.min(5, Math.max(3, Math.abs(gap)));
        return currentY + dir * step;
    }

    private static BlockPos findVerticalStepLanding(ServerLevel level, BlockPos from, BlockPos target, int dirY) {
        int biasX = Integer.compare(target.getX(), from.getX());
        int biasZ = Integer.compare(target.getZ(), from.getZ());
        for (int stepY = 3; stepY <= 6; stepY++) {
            int candY = from.getY() + dirY * stepY;
            if ((dirY > 0 && candY > target.getY() + 2) || (dirY < 0 && candY < target.getY() - 2)) continue;
            for (int r = 0; r <= 4; r++) {
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        if (r > 0 && Math.abs(dx) < r && Math.abs(dz) < r) continue;
                        BlockPos cand = new BlockPos(from.getX() + dx + biasX, candY, from.getZ() + dz + biasZ);
                        if (!level.hasChunkAt(cand) || !level.getWorldBorder().isWithinBounds(cand)) continue;
                        if (isWalkableBreachLanding(level, cand)) return cand;
                    }
                }
            }
        }
        return null;
    }

    private static int dispatchVerticalFireteam(ServerLevel level, BlockPos scanAnchor, BlockPos finalTarget3D,
                                                int maxSoldiers, Set<UUID> dispatched) {
        if (maxSoldiers <= 0) return 0;
        AABB scan = new AABB(scanAnchor).inflate(56.0, 36.0, 56.0);
        int sent = 0;
        long now = level.getGameTime();
        for (MilitarySoldier s : level.getEntitiesOfClass(MilitarySoldier.class, scan,
                e -> e.isAlive() && !e.isRemoved() && !e.isTrafficCrew() && !e.isPassenger() && !e.isNoAi()
                        && e.tacticsAvailable() && e.getTarget() == null && !e.hasActiveRtsOrder()
                        && !MilitaryHomeSystem.ordered(e) && !MilitaryCampaignSystem.active(e)
                        && !CasualtyRescueSystem.isDowned(e) && !BlacklightInfectionSystem.isInfected(e)
                        && !e.getPersistentData().hasUUID(MilitaryConstructionSystem.ENGINEER_TAG))) {
            if (sent >= maxSoldiers) break;
            if (!dispatched.add(s.getUUID())) continue;
            // For subterranean caves, stage surface troops via tunnel entrance first before descending into cave floor!
            BlockPos dest = (finalTarget3D.getY() < 48 && s.getBlockY() > 48 && s.blockPosition().distSqr(scanAnchor) > 16.0)
                    ? scanAnchor
                    : finalTarget3D;
            if (s.blockPosition().distSqr(dest) <= 9.0) continue;
            // Issue sustained 120-tick district march lease + vertical breacher tracking so PatrolGoal honors 3D clearing!
            tagVerticalAssault(s, scanAnchor, finalTarget3D, now + 480L);
            s.marchForDistrict(dest, 3, 120);
            sent++;
        }
        return sent;
    }

    public static int reportOutbreakToPlayer(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        boolean futian = level.dimension().equals(CityTravel.CITY) && CitySystem.futian(level);
        UrbanOutbreakDeepeningSystem sys = futian ? get(level) : getIfPresent(level);
        var horde = futian ? HordeHydrationBridge.get(level) : HordeHydrationBridge.getIfPresent(level);
        if (sys == null && horde == null) {
            player.sendSystemMessage(Component.translatable("message.blacklight.logistics.no_ledger"));
            return 0;
        }
        int hospCount = sys == null ? 0 : sys.hospitals.size();
        int collapsed = sys == null ? 0 : sys.collapsedHospitalCount();
        int macroPools = horde == null ? 0 : horde.poolCount();
        int macroReserve = horde == null ? 0 : horde.totalMacroReserve();
        int macroHydrated = horde == null ? 0 : horde.totalHydratedCount();
        ShelterPressure pressure = sys == null ? ShelterPressure.STABLE : sys.stadiumPressure;
        Component pressureLabel = Component.translatable("message.blacklight.logistics.pressure_"
                + pressure.name().toLowerCase(java.util.Locale.ROOT));
        player.sendSystemMessage(Component.translatable("message.blacklight.logistics.outbreak_header",
                sys == null ? 0 : sys.activeLatentObserved,
                hospCount, collapsed,
                pressureLabel,
                sys == null ? 0 : sys.activeVerticalClearOrders,
                macroPools, macroReserve, macroHydrated));
        return 1;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putString("StadiumPressure", stadiumPressure.name());
        tag.putInt("Eruptions", totalLatentEruptions);
        tag.putInt("Collapses", totalHospitalCollapses);
        tag.putInt("RooftopInsertions", totalRooftopInsertions);
        tag.putInt("VerticalBreaches", totalVerticalBreaches);
        if (!rooftopInsertCooldown.isEmpty()) {
            int n = Math.min(64, rooftopInsertCooldown.size());
            long[] keys = new long[n];
            long[] vals = new long[n];
            int idx = 0;
            for (var e : rooftopInsertCooldown.entrySet()) {
                if (idx >= n) break;
                keys[idx] = e.getKey();
                vals[idx] = e.getValue();
                idx++;
            }
            tag.putLongArray("RooftopCdKeys", keys);
            tag.putLongArray("RooftopCdVals", vals);
        }
        ListTag hList = new ListTag();
        for (HospitalRecord r : hospitals.values()) {
            CompoundTag ht = new CompoundTag();
            ht.putLong("Pos", r.pos.asLong());
            ht.putInt("Cap", r.bedCapacity);
            ht.putInt("Patients", r.currentPatients);
            ht.putInt("Latent", r.latentInside);
            ht.putBoolean("Collapsed", r.collapsed);
            ht.putInt("Screened", r.totalScreened);
            ht.putInt("Breaches", r.totalBreaches);
            hList.add(ht);
        }
        tag.put("Hospitals", hList);
        return tag;
    }

    public static UrbanOutbreakDeepeningSystem load(CompoundTag tag, HolderLookup.Provider registries) {
        UrbanOutbreakDeepeningSystem sys = new UrbanOutbreakDeepeningSystem();
        try {
            String raw = tag.getString("StadiumPressure");
            if (!raw.isBlank()) sys.stadiumPressure = ShelterPressure.valueOf(raw);
        } catch (IllegalArgumentException ignored) {}
        sys.totalLatentEruptions = Math.max(0, tag.getInt("Eruptions"));
        sys.totalHospitalCollapses = Math.max(0, tag.getInt("Collapses"));
        sys.totalRooftopInsertions = Math.max(0, tag.getInt("RooftopInsertions"));
        sys.totalVerticalBreaches = Math.max(0, tag.getInt("VerticalBreaches"));
        long[] cdKeys = tag.getLongArray("RooftopCdKeys");
        long[] cdVals = tag.getLongArray("RooftopCdVals");
        for (int i = 0; i < Math.min(64, Math.min(cdKeys.length, cdVals.length)); i++) {
            if (cdVals[i] > 0L) sys.rooftopInsertCooldown.put(cdKeys[i], cdVals[i]);
        }
        ListTag hList = tag.getList("Hospitals", Tag.TAG_COMPOUND);
        for (int i = 0; i < Math.min(MAX_HOSPITALS, hList.size()); i++) {
            CompoundTag ht = hList.getCompound(i);
            BlockPos p = BlockPos.of(ht.getLong("Pos"));
            HospitalRecord r = new HospitalRecord(p, Mth.clamp(ht.getInt("Cap"), 4, 64));
            r.currentPatients = Math.max(0, ht.getInt("Patients"));
            r.latentInside = Math.max(0, ht.getInt("Latent"));
            r.collapsed = ht.getBoolean("Collapsed");
            r.totalScreened = Math.max(0, ht.getInt("Screened"));
            r.totalBreaches = Math.max(0, ht.getInt("Breaches"));
            sys.hospitals.put(p.asLong(), r);
        }
        return sys;
    }
}
