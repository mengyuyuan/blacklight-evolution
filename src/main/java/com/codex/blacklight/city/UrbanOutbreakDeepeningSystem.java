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
import com.codex.blacklight.world.GreeneHiveCave;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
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
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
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
    public static final int DEFAULT_HOSPITAL_BEDS = 12;
    private static final int MAX_HOSPITALS = 32;

    private static final DustParticleOptions BIO_ALARM_CRIMSON =
            new DustParticleOptions(new Vector3f(0.95F, 0.12F, 0.16F), 1.55F);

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
    private ShelterPressure stadiumPressure = ShelterPressure.STABLE;
    private int activeLatentObserved;
    private int activeVerticalClearOrders;
    private int totalLatentEruptions;
    private int totalHospitalCollapses;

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
                e -> e.isAlive() && !e.isRemoved() && !e.isTrafficCrew()
                        && !BlacklightInfectionSystem.isInfected(e))) {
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
                e -> e.isAlive() && !e.isRemoved() && !e.isTrafficCrew() && !BlacklightInfectionSystem.isInfected(e));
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
            var ws = wardSim.peek(CrisisDistrict.sector(hq));
            if (ws != null) {
                inf = ws.infection();
                sheltered = ws.sheltered();
                gar = ws.garrison();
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

    /** Issues sustained 3D vertical high-rise & subterranean cave clearing orders to idle tactical military squads! */
    public int tickVerticalClearingSquads(ServerLevel level) {
        int ordered = 0;
        Set<UUID> dispatched = new HashSet<>();
        var bData = BuildingInfectionData.getIfPresent(level);
        // 1) High-rise interior colonies (Y >= 70)
        if (bData != null) {
            for (var col : bData.colonies) {
                if (col.dead || col.origin.getY() < 70 || ordered >= 6) continue;
                if (!level.isPositionEntityTicking(col.origin)) continue;
                ordered += dispatchVerticalFireteam(level, col.origin, col.origin, 6 - ordered, dispatched);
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
        activeVerticalClearOrders = ordered;
        return ordered;
    }

    private static int dispatchVerticalFireteam(ServerLevel level, BlockPos scanAnchor, BlockPos finalTarget3D,
                                                int maxSoldiers, Set<UUID> dispatched) {
        if (maxSoldiers <= 0) return 0;
        AABB scan = new AABB(scanAnchor).inflate(56.0, 36.0, 56.0);
        int sent = 0;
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
            // Issue sustained 120-tick district march lease so PatrolGoal honors the 3D clearing order!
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
        int collapsed = 0;
        if (sys != null) {
            for (HospitalRecord r : sys.hospitals.values()) if (r.collapsed) collapsed++;
        }
        int macroPools = horde == null ? 0 : horde.poolCount();
        int macroReserve = horde == null ? 0 : horde.totalMacroReserve();
        int macroHydrated = horde == null ? 0 : horde.totalHydratedCount();
        player.sendSystemMessage(Component.translatable("message.blacklight.logistics.outbreak_header",
                sys == null ? 0 : sys.activeLatentObserved,
                hospCount, collapsed,
                sys == null ? "STABLE" : sys.stadiumPressure.name(),
                sys == null ? 0 : sys.activeVerticalClearOrders,
                macroPools, macroReserve, macroHydrated));
        return 1;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putString("StadiumPressure", stadiumPressure.name());
        tag.putInt("Eruptions", totalLatentEruptions);
        tag.putInt("Collapses", totalHospitalCollapses);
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
