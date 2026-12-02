package com.codex.blacklight.military;

import com.codex.blacklight.city.CityConfig;
import com.codex.blacklight.city.EngineerBlueprintCatalog.BlueprintKind;
import com.codex.blacklight.city.MilitaryConstructionSystem;
import com.codex.blacklight.city.MilitaryConstructionSystem.ConstructionSite;
import com.codex.blacklight.entity.BlacklightHive;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.military.vehicle.FieldEquipment;
import com.codex.blacklight.military.vehicle.VehicleDefinition;
import com.codex.blacklight.registry.ModEntities;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.joml.Vector3f;

/**
 * Smart Tactical Field Hospital Triage & Ambulance CASEVAC Shuttle System (inspired by Cepheus Protocol & Ebbtide).
 *
 * Core combat discipline:
 * 1. NEVER abandon the frontline on a scratch: soldiers in active combat with >25% HP ALWAYS hold the line and rely on squad medics.
 * 2. Tactical critical rotation: only critically wounded soldiers (<=25% HP) with >=2 healthy allies holding the line and an operational
 *    Field Hospital within 52m may tactically rotate rear.
 * 3. Unified Post-Battle Triage: once combat clears (6s quiet, no threats within 28m), wounded soldiers (<85% HP) save their original post,
 *    either march cleanly to a nearby operational Field Hospital (<=42m) or pop an emerald-white CASEVAC signal for an Ambulance Shuttle (42..160m).
 * 4. Real Ambulance CASEVAC Shuttle: idle FieldEquipment.MEDICAL trucks drive to the casualty collection point, load up to 3 wounded soldiers
 *    aboard, stabilize them en route, drive back to the Field Hospital apron, unload, heal to >=98%, and return recovered troops to their posts!
 */
@EventBusSubscriber(modid = "blacklight")
public final class FieldMedicalEvacSystem {
    public static final double WALK_MAX_DIST = 42.0;
    public static final double CASEVAC_MAX_DIST = 160.0;
    public static final double ROTATE_MAX_DIST = 52.0;
    public static final double HOSPITAL_HEAL_RADIUS = 18.0;
    public static final long POST_BATTLE_QUIET_TICKS = 120L; // 6 seconds clear of threats
    public static final float CRITICAL_ROTATE_HP = 0.25F;
    public static final float POST_BATTLE_TRIAGE_HP = 0.85F;
    public static final float FULL_RECOVERY_HP = 0.98F;
    public static final String TAG_CASEVAC_PASSENGER = "BlacklightCasevacPassenger";
    public static final int MAX_CASUALTIES_PER_TRIP = 3;
    public static final int MAX_HOSPITAL_AMBULANCES_PER_DIM = 2;

    public static final String TAG_LAST_COMBAT = "BlacklightMedLastCombat";
    public static final String TAG_ORIG_POST = "BlacklightMedOrigPost";
    public static final String TAG_AWAITING_CASEVAC_SINCE = "BlacklightMedCasevacSince";
    public static final String TAG_RETURNING_TO_POST = "BlacklightMedReturning";
    public static final String TAG_HOSPITAL_AMBULANCE = "BlacklightHospitalAmbulance";

    private static final DustParticleOptions MED_GREEN_FLARE = new DustParticleOptions(new Vector3f(0.24F, 0.96F, 0.56F), 1.35F);
    private static final DustParticleOptions MED_WHITE_FLARE = new DustParticleOptions(new Vector3f(0.95F, 0.98F, 0.96F), 1.15F);

    public enum TriageDecision {
        HOLD_LINE,
        TACTICAL_ROTATE,
        POST_BATTLE_WALK,
        CASEVAC_AWAIT_AMBULANCE,
        HEALING_AT_HOSPITAL,
        RETURN_TO_POST
    }

    public enum ShuttlePhase { DISPATCH_TO_CCP, BOARDING, RETURN_TO_HOSPITAL, UNLOADING }

    private static final class ShuttleMission {
        final UUID vehicleId;
        final BlockPos hospitalApron;
        BlockPos pickupPoint;
        ShuttlePhase phase;
        long startedAt;
        long phaseSince;
        int stuckTicks;
        int boardedCount;

        ShuttleMission(UUID vehicleId, BlockPos hospitalApron, BlockPos pickupPoint, long now) {
            this.vehicleId = vehicleId;
            this.hospitalApron = hospitalApron.immutable();
            this.pickupPoint = pickupPoint.immutable();
            this.phase = ShuttlePhase.DISPATCH_TO_CCP;
            this.startedAt = now;
            this.phaseSince = now;
        }
    }

    private static final Map<ServerLevel, Map<UUID, ShuttleMission>> ACTIVE_SHUTTLES = new WeakHashMap<>();

    private FieldMedicalEvacSystem() {}

    /**
     * Pure headless-testable tactical medical triage policy.
     * Guarantees soldiers NEVER flee active firefights on light/moderate wounds, only rotate critically when squadmates
     * hold the line, and run clean post-battle walking / CASEVAC ambulance evacuation / return-to-post loops.
     */
    public static TriageDecision evaluateSoldierTriage(
            float hpRatio,
            boolean inCombat,
            long quietTicks,
            int healthyAlliesNearby,
            double distToHospital,
            boolean hasOperationalHospital,
            boolean hasSavedPost,
            boolean ambulanceAvailable,
            long awaitingCasevacTicks) {
        if (!Float.isFinite(hpRatio) || hpRatio <= 0.0F) return TriageDecision.HOLD_LINE;
        // Recovered at hospital -> return cleanly to saved frontline post
        if (hpRatio >= FULL_RECOVERY_HP) {
            return hasSavedPost ? TriageDecision.RETURN_TO_POST : TriageDecision.HOLD_LINE;
        }
        if (!hasOperationalHospital || distToHospital < 0.0 || distToHospital > CASEVAC_MAX_DIST) {
            return TriageDecision.HOLD_LINE;
        }
        // Already inside hospital healing perimeter -> stay for treatment unless directly engaged
        if (distToHospital <= HOSPITAL_HEAL_RADIUS && !inCombat) {
            return TriageDecision.HEALING_AT_HOSPITAL;
        }
        // In active combat: NEVER abandon frontline on a scratch!
        if (inCombat) {
            if (hpRatio <= CRITICAL_ROTATE_HP && healthyAlliesNearby >= 2 && distToHospital <= ROTATE_MAX_DIST) {
                return TriageDecision.TACTICAL_ROTATE;
            }
            return TriageDecision.HOLD_LINE;
        }
        // Post-battle triage: wait until battle genuinely clears for >= 6 seconds (120 ticks)
        if (quietTicks < POST_BATTLE_QUIET_TICKS || hpRatio >= POST_BATTLE_TRIAGE_HP) {
            return TriageDecision.HOLD_LINE;
        }
        if (distToHospital <= WALK_MAX_DIST) {
            return TriageDecision.POST_BATTLE_WALK;
        }
        // Farther out (42..160m): wait for Ambulance CASEVAC shuttle; if none arrives after 14s and soldier can walk (>=45% HP), march in column
        if (ambulanceAvailable || awaitingCasevacTicks < 280L) {
            return TriageDecision.CASEVAC_AWAIT_AMBULANCE;
        }
        return hpRatio >= 0.45F ? TriageDecision.POST_BATTLE_WALK : TriageDecision.CASEVAC_AWAIT_AMBULANCE;
    }

    /** True if {@code vehicleId} is currently running an active CASEVAC medical shuttle mission. */
    public static boolean isAmbulanceOnSortie(ServerLevel level, UUID vehicleId) {
        if (level == null || vehicleId == null) return false;
        var map = ACTIVE_SHUTTLES.get(level);
        return map != null && map.containsKey(vehicleId);
    }

    /** Called every 40 ticks from MilitaryConstructionSystem.tick when operational Field Hospitals exist. */
    public static void tickTriageCoordinator(ServerLevel level, MilitaryConstructionSystem sys, long now) {
        if (level == null || sys == null || level.players().isEmpty()) return;
        List<ConstructionSite> hospitals = new ArrayList<>();
        for (var site : sys.allSites()) {
            if (site.kind == BlueprintKind.FIELD_HOSPITAL && sys.isSiteOperational(level, site)) {
                hospitals.add(site);
            }
        }
        if (hospitals.isEmpty()) return;

        // Stage at most ONE bounded Field Ambulance per operational hospital (strictly capped <= 2 per dimension + finite site budget!)
        if (now % 200L == 0L) {
            ensureHospitalAmbulancePool(level, sys, hospitals, now);
        }

        // Collect all idle, non-player, non-RTS-ordered medical trucks available for CASEVAC
        List<MilitaryVehicle> idleAmbulances = findIdleAmbulances(level, hospitals);
        List<MilitarySoldier> casevacQueue = new ArrayList<>();

        // Deduplicate soldiers & hostiles across overlapping hospitals so EVERY soldier is evaluated ONCE against their NEAREST hospital!
        Map<UUID, MilitarySoldier> uniqueSoldiers = new LinkedHashMap<>();
        Map<UUID, LivingEntity> uniqueThreats = new LinkedHashMap<>();
        for (var hospital : hospitals) {
            BlockPos hospCenter = hospital.center();
            AABB scanBox = new AABB(hospCenter).inflate(CASEVAC_MAX_DIST, 32.0, CASEVAC_MAX_DIST);
            for (MilitarySoldier s : level.getEntitiesOfClass(MilitarySoldier.class, scanBox,
                    s -> s.isAlive() && !s.isRemoved() && !s.isTrafficCrew() && !BlacklightInfectionSystem.isInfected(s)
                            && !s.isPassenger() && s.tacticsAvailable()
                            && !s.getPersistentData().hasUUID(MilitaryConstructionSystem.ENGINEER_TAG))) {
                if (s.getPersistentData().getBoolean(TAG_CASEVAC_PASSENGER)) {
                    s.getPersistentData().remove(TAG_CASEVAC_PASSENGER);
                }
                uniqueSoldiers.putIfAbsent(s.getUUID(), s);
            }
            for (LivingEntity th : level.getEntitiesOfClass(LivingEntity.class, scanBox.inflate(24.0),
                    e -> e.isAlive() && !e.isRemoved()
                            && (BlacklightInfectionSystem.isInfected(e) || e instanceof BlacklightHive)
                            && !(e instanceof Player p && (p.isCreative() || p.isSpectator())))) {
                uniqueThreats.putIfAbsent(th.getUUID(), th);
            }
        }
        if (uniqueSoldiers.isEmpty()) return;

        List<MilitarySoldier> allSoldiers = new ArrayList<>(uniqueSoldiers.values());
        Collection<LivingEntity> threats = uniqueThreats.values();

        for (MilitarySoldier soldier : allSoldiers) {
            ConstructionSite nearestHosp = null;
            double bestDistSq = Double.MAX_VALUE;
            for (var h : hospitals) {
                double d2 = soldier.distanceToSqr(h.center().getCenter());
                if (d2 < bestDistSq) {
                    bestDistSq = d2;
                    nearestHosp = h;
                }
            }
            if (nearestHosp == null) continue;
            BlockPos hospCenter = nearestHosp.center();
            double distToHosp = Math.sqrt(bestDistSq);

            var tag = soldier.getPersistentData();
            boolean hasHostileNear = soldier.getTarget() != null && soldier.getTarget().isAlive();
            if (!hasHostileNear) {
                for (var th : threats) {
                    if (soldier.distanceToSqr(th) <= 28.0 * 28.0) {
                        hasHostileNear = true;
                        break;
                    }
                }
            }
            if (hasHostileNear || soldier.hurtTime > 0 || (soldier.getLastHurtByMobTimestamp() > 0
                    && soldier.tickCount - soldier.getLastHurtByMobTimestamp() < 100)) {
                tag.putLong(TAG_LAST_COMBAT, now);
            }
            long lastCombat = tag.getLong(TAG_LAST_COMBAT);
            long quietTicks = lastCombat <= 0L ? POST_BATTLE_QUIET_TICKS : Math.max(0L, now - lastCombat);
            boolean inCombat = hasHostileNear || quietTicks < 40L;

            float maxHp = Math.max(1.0F, soldier.getMaxHealth());
            float hpRatio = soldier.getHealth() / maxHp;
            boolean hasSavedPost = tag.contains(TAG_ORIG_POST, 4);

            // Count healthy squadmates within 18m only when critically injured in combat
            int healthyAllies = 0;
            if (inCombat && hpRatio <= CRITICAL_ROTATE_HP) {
                for (var ally : allSoldiers) {
                    if (ally != soldier && ally.getHealth() >= ally.getMaxHealth() * 0.55F
                            && ally.distanceToSqr(soldier) <= 18.0 * 18.0) {
                        if (++healthyAllies >= 2) break;
                    }
                }
            }

            long awaitingSince = tag.getLong(TAG_AWAITING_CASEVAC_SINCE);
            long awaitingTicks = awaitingSince > 0L ? Math.max(0L, now - awaitingSince) : 0L;

            TriageDecision decision = evaluateSoldierTriage(
                    hpRatio,
                    inCombat,
                    quietTicks,
                    healthyAllies,
                    distToHosp,
                    true,
                    hasSavedPost,
                    !idleAmbulances.isEmpty() || hasActiveShuttleNear(level, soldier.position()),
                    awaitingTicks);

            switch (decision) {
                case TACTICAL_ROTATE, POST_BATTLE_WALK -> {
                    if (!hasSavedPost) {
                        tag.putLong(TAG_ORIG_POST, soldier.blockPosition().asLong());
                    }
                    tag.remove(TAG_AWAITING_CASEVAC_SINCE);
                    tag.remove(TAG_RETURNING_TO_POST);
                    // Do not hijack a player-issued active Military RTS march unless soldier is critically rotating
                    if (!soldier.hasActiveRtsOrder() || decision == TriageDecision.TACTICAL_ROTATE) {
                        soldier.orderRtsSlot(hospCenter, 3, false, 260);
                        if (now % 80L == 0L) {
                            level.sendParticles(MED_GREEN_FLARE, soldier.getX(), soldier.getY() + 2.1, soldier.getZ(), 2, 0.15, 0.1, 0.15, 0.0);
                        }
                    }
                }
                case CASEVAC_AWAIT_AMBULANCE -> {
                    if (!hasSavedPost) {
                        tag.putLong(TAG_ORIG_POST, soldier.blockPosition().asLong());
                    }
                    if (awaitingSince <= 0L) {
                        tag.putLong(TAG_AWAITING_CASEVAC_SINCE, now);
                    }
                    casevacQueue.add(soldier);
                    // Crisp emerald-white CASEVAC signal smoke for ambulance & player visibility
                    if (now % 80L == 0L) {
                        level.sendParticles(MED_GREEN_FLARE, soldier.getX(), soldier.getY() + 2.2, soldier.getZ(), 4, 0.25, 0.35, 0.25, 0.01);
                        level.sendParticles(MED_WHITE_FLARE, soldier.getX(), soldier.getY() + 2.5, soldier.getZ(), 2, 0.18, 0.25, 0.18, 0.01);
                    }
                }
                case HEALING_AT_HOSPITAL -> {
                    tag.remove(TAG_AWAITING_CASEVAC_SINCE);
                    if (!soldier.hasActiveRtsOrder()) {
                        soldier.orderRtsSlot(hospCenter, 4, true, 160);
                    }
                }
                case RETURN_TO_POST -> {
                    tag.remove(TAG_AWAITING_CASEVAC_SINCE);
                    BlockPos orig = BlockPos.of(tag.getLong(TAG_ORIG_POST));
                    if (soldier.blockPosition().distSqr(orig) <= 25.0 || !level.hasChunkAt(orig)) {
                        tag.remove(TAG_ORIG_POST);
                        tag.remove(TAG_RETURNING_TO_POST);
                    } else if (!tag.getBoolean(TAG_RETURNING_TO_POST) || !soldier.hasActiveRtsOrder()) {
                        tag.putBoolean(TAG_RETURNING_TO_POST, true);
                        soldier.orderRtsSlot(orig, 2, true, 420);
                    }
                }
                case HOLD_LINE -> {
                    tag.remove(TAG_AWAITING_CASEVAC_SINCE);
                }
            }
        }

        // Dispatch idle Field Ambulances to waiting CASEVAC casualty collection points!
        if (!casevacQueue.isEmpty() && !idleAmbulances.isEmpty()) {
            dispatchCasevacShuttles(level, hospitals, idleAmbulances, casevacQueue, now);
        }
    }

    private static void ensureHospitalAmbulancePool(
            ServerLevel level,
            MilitaryConstructionSystem sys,
            List<ConstructionSite> hospitals,
            long now) {
        if (level.getDifficulty() == Difficulty.PEACEFUL
                || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) {
            return;
        }
        int maxLocal = Math.min(32, CityConfig.MILITARY_GARRISON_LIMIT.get());
        // Global dimension-wide deduplicated count (cannot be bypassed by driving trucks >192m away!)
        int existingHospitalAmbs = 0;
        for (Entity e : level.getAllEntities()) {
            if (e instanceof MilitaryVehicle v && v.health() > 0 && !v.isRemoved()
                    && v.getPersistentData().getBoolean(TAG_HOSPITAL_AMBULANCE)) {
                existingHospitalAmbs++;
            }
        }
        if (existingHospitalAmbs >= MAX_HOSPITAL_AMBULANCES_PER_DIM) return;

        for (var hosp : hospitals) {
            if (existingHospitalAmbs >= MAX_HOSPITAL_AMBULANCES_PER_DIM) break;
            if (hosp.remainingAmbulanceSpawns <= 0 || now < hosp.nextAmbulanceSpawnTick) continue;
            BlockPos apron = hospitalApron(level, hosp);
            if (apron == null) continue;
            // Skip if ANY medical truck already exists within 128m of this hospital
            boolean hasMedicalNear = !level.getEntitiesOfClass(MilitaryVehicle.class, new AABB(apron).inflate(128.0),
                    v -> v.health() > 0 && !v.isRemoved() && v.fieldEquipment() == FieldEquipment.MEDICAL).isEmpty();
            if (hasMedicalNear) continue;
            int nearbyTroops = level.getEntitiesOfClass(MilitarySoldier.class, new AABB(apron).inflate(64.0),
                    s -> s.isAlive() && !s.isTrafficCrew() && !BlacklightInfectionSystem.isInfected(s)).size();
            if (nearbyTroops >= maxLocal) continue;

            MilitaryVehicle truck = ModEntities.MILITARY_TRUCK.get().create(level);
            if (truck == null) continue;
            truck.moveTo(apron.getX() + 0.5, apron.getY(), apron.getZ() + 0.5, 0.0F, 0.0F);
            if (!level.noCollision(truck)) continue;
            truck.fitEquipment(FieldEquipment.MEDICAL);
            truck.loadServiceStock(FieldEquipment.CAPACITY);
            truck.getPersistentData().putBoolean(TAG_HOSPITAL_AMBULANCE, true);
            truck.getPersistentData().putBoolean("BlacklightAssimilationSettled", true);
            if (!level.addFreshEntity(truck)) continue;

            MilitarySoldier driver = ModEntities.MILITARY_SOLDIER.get().create(level);
            if (driver != null) {
                driver.moveTo(apron.getX() + 0.5, apron.getY(), apron.getZ() + 0.5, 0.0F, 0.0F);
                driver.setPersistenceRequired();
                driver.setFieldMedic(true);
                driver.setCivicUniform(2);
                driver.initializeWeapon();
                driver.getPersistentData().putBoolean(TAG_HOSPITAL_AMBULANCE, true);
                driver.getPersistentData().putBoolean("BlacklightAssimilationSettled", true);
                if (level.addFreshEntity(driver)) {
                    driver.startRiding(truck, true);
                }
            }
            hosp.remainingAmbulanceSpawns = Math.max(0, hosp.remainingAmbulanceSpawns - 1);
            hosp.nextAmbulanceSpawnTick = now + 1200L;
            sys.setDirty();
            existingHospitalAmbs++;
        }
    }

    private static BlockPos hospitalApron(ServerLevel level, ConstructionSite hosp) {
        BlockPos raw = hosp.origin.offset(hosp.kind.widthX / 2, 0, hosp.kind.depthZ + 4);
        if (!level.hasChunkAt(raw) || !level.isPositionEntityTicking(raw)
                || !level.getWorldBorder().isWithinBounds(raw)) {
            return null;
        }
        int gy = MilitaryRtsServer.resolveStreetVehicleGroundY(level, raw);
        if (gy == Integer.MIN_VALUE) return null;
        BlockPos below = new BlockPos(raw.getX(), gy - 1, raw.getZ());
        BlockPos cell = new BlockPos(raw.getX(), gy, raw.getZ());
        if (!level.getFluidState(below).isEmpty() || !level.getFluidState(cell).isEmpty()) return null;
        return cell;
    }

    private static List<MilitaryVehicle> findIdleAmbulances(ServerLevel level, List<ConstructionSite> hospitals) {
        var map = ACTIVE_SHUTTLES.get(level);
        var seen = new java.util.HashSet<UUID>();
        List<MilitaryVehicle> out = new ArrayList<>();
        for (var hosp : hospitals) {
            for (var v : level.getEntitiesOfClass(MilitaryVehicle.class, new AABB(hosp.center()).inflate(CASEVAC_MAX_DIST),
                    veh -> veh.health() > 0 && !veh.isRemoved()
                            && "truck".equals(veh.chassisId())
                            && veh.fieldEquipment() == FieldEquipment.MEDICAL
                            && veh.playerOwner() == null
                            && !veh.controlLocked()
                            && !veh.emplacement()
                            && veh.getPassengers().stream().noneMatch(Player.class::isInstance)
                            && !MilitaryRtsServer.hasActiveRtsVehicleOrder(level, veh.getUUID())
                            && !ArmoredConvoySystem.isConvoyVehicle(level, veh.getUUID())
                            && (map == null || !map.containsKey(veh.getUUID())))) {
                if (seen.add(v.getUUID())) {
                    // World-reload recovery: unload stranded non-driver wounded passengers from hospital or CASEVAC medical trucks
                    boolean hasCasevacPassenger = v.getPassengers().stream()
                            .anyMatch(p -> !(p instanceof Player) && p.getPersistentData().getBoolean(TAG_CASEVAC_PASSENGER));
                    if ((v.getPersistentData().getBoolean(TAG_HOSPITAL_AMBULANCE) && v.getPassengers().size() > 1)
                            || hasCasevacPassenger) {
                        dismountWoundedPassengers(v);
                    }
                    if (v.engineRunning()) {
                        out.add(v);
                    }
                }
            }
        }
        return out;
    }

    private static boolean hasActiveShuttleNear(ServerLevel level, Vec3 pos) {
        var map = ACTIVE_SHUTTLES.get(level);
        if (map == null || map.isEmpty()) return false;
        for (var m : map.values()) {
            if (m.pickupPoint.distToCenterSqr(pos) <= 28.0 * 28.0) return true;
        }
        return false;
    }

    private static void dispatchCasevacShuttles(
            ServerLevel level,
            List<ConstructionSite> hospitals,
            List<MilitaryVehicle> idleAmbulances,
            List<MilitarySoldier> waitingWounded,
            long now) {
        var map = ACTIVE_SHUTTLES.computeIfAbsent(level, k -> new HashMap<>());
        // Prioritize most critically wounded soldiers first
        waitingWounded.sort(Comparator.comparingDouble(s -> s.getHealth() / Math.max(1.0F, s.getMaxHealth())));
        for (var wounded : waitingWounded) {
            if (idleAmbulances.isEmpty()) break;
            if (hasActiveShuttleNear(level, wounded.position())) continue;
            // Find nearest operational hospital & nearest idle ambulance
            ConstructionSite nearestHosp = hospitals.stream()
                    .min(Comparator.comparingDouble(h -> h.center().distToCenterSqr(wounded.position())))
                    .orElse(null);
            if (nearestHosp == null) continue;
            MilitaryVehicle chosen = idleAmbulances.stream()
                    .min(Comparator.comparingDouble(v -> v.distanceToSqr(wounded)))
                    .orElse(null);
            if (chosen == null) break;
            BlockPos apron = hospitalApron(level, nearestHosp);
            if (apron == null) continue;
            idleAmbulances.remove(chosen);
            map.put(chosen.getUUID(), new ShuttleMission(chosen.getUUID(), apron, wounded.blockPosition(), now));
            level.playSound(null, chosen.blockPosition(), SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.NEUTRAL, 0.7F, 1.45F);
            level.sendParticles(MED_GREEN_FLARE, chosen.getX(), chosen.getY() + 2.4, chosen.getZ(), 6, 0.4, 0.3, 0.4, 0.02);
        }
    }

    /** 20Hz smooth vehicle driving for active CASEVAC ambulance missions (zero overhead when idle!). */
    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var map = ACTIVE_SHUTTLES.get(level);
        if (map == null || map.isEmpty()) return;
        long now = level.getGameTime();
        Iterator<Map.Entry<UUID, ShuttleMission>> it = map.entrySet().iterator();
        while (it.hasNext()) {
            var mission = it.next().getValue();
            if (now - mission.startedAt > 1200L) {
                abortAndUnload(level, mission);
                it.remove();
                continue;
            }
            Entity raw = level.getEntity(mission.vehicleId);
            if (!(raw instanceof MilitaryVehicle amb) || amb.isRemoved()) {
                it.remove();
                continue;
            }
            if (amb.health() <= 0 || !amb.engineRunning() || amb.controlLocked()) {
                abortAndUnload(level, mission);
                it.remove();
                continue;
            }
            if (amb.playerOwner() != null
                    || amb.getPassengers().stream().anyMatch(Player.class::isInstance)
                    || MilitaryRtsServer.hasActiveRtsVehicleOrder(level, amb.getUUID())) {
                // Dismount non-driver, non-player wounded soldiers so they never remain frozen inside a commandeered truck
                dismountWoundedPassengers(amb);
                it.remove();
                continue;
            }

            if (now % 12L == 0L) {
                level.sendParticles(MED_GREEN_FLARE, amb.getX(), amb.getY() + 2.35, amb.getZ(), 2, 0.25, 0.1, 0.25, 0.0);
            }

            switch (mission.phase) {
                case DISPATCH_TO_CCP -> {
                    if (driveToward(amb, mission.pickupPoint.getBottomCenter(), 6.5, mission)) {
                        mission.phase = ShuttlePhase.BOARDING;
                        mission.phaseSince = now;
                        mission.stuckTicks = 0;
                    } else if (mission.stuckTicks >= 45) {
                        it.remove();
                    }
                }
                case BOARDING -> {
                    if (now % 10L == 0L) {
                        int maxSeats = amb.definition().seats().size();
                        var nearbyWounded = level.getEntitiesOfClass(MilitarySoldier.class, amb.getBoundingBox().inflate(14.0),
                                s -> s.isAlive() && !s.isTrafficCrew() && !s.isPassenger() && !BlacklightInfectionSystem.isInfected(s)
                                        && s.faction() == amb.faction()
                                        && s.tacticsAvailable()
                                        && s.getTarget() == null
                                        && !s.hasActiveRtsOrder()
                                        && s.getPersistentData().getLong(TAG_AWAITING_CASEVAC_SINCE) > 0L
                                        && s.getHealth() < s.getMaxHealth() * POST_BATTLE_TRIAGE_HP
                                        && !s.getPersistentData().hasUUID(MilitaryConstructionSystem.ENGINEER_TAG));
                        nearbyWounded.sort(Comparator.comparingDouble(amb::distanceToSqr));
                        for (var w : nearbyWounded) {
                            if (mission.boardedCount >= MAX_CASUALTIES_PER_TRIP || amb.getPassengers().size() >= maxSeats) break;
                            if (w.distanceToSqr(amb) <= 4.5 * 4.5) {
                                if (w.startRiding(amb, false)) {
                                    w.getPersistentData().putBoolean(TAG_CASEVAC_PASSENGER, true);
                                    mission.boardedCount++;
                                    w.heal(2.0F); // Immediate en-route trauma stabilization
                                    level.sendParticles(ParticleTypes.HEART, w.getX(), w.getY() + 1.5, w.getZ(), 2, 0.2, 0.2, 0.2, 0.01);
                                }
                            } else {
                                w.marchForCasevac(amb.blockPosition(), 2);
                            }
                        }
                    }
                    if (mission.boardedCount >= MAX_CASUALTIES_PER_TRIP || now - mission.phaseSince >= 80L) {
                        if (mission.boardedCount > 0) {
                            mission.phase = ShuttlePhase.RETURN_TO_HOSPITAL;
                            mission.phaseSince = now;
                            mission.stuckTicks = 0;
                        } else {
                            it.remove();
                        }
                    }
                }
                case RETURN_TO_HOSPITAL -> {
                    // En-route passive medical stabilization every 2s
                    if (now % 40L == 0L) {
                        Entity driver = amb.occupant(VehicleDefinition.Job.DRIVER);
                        for (var p : amb.getPassengers()) {
                            if (p != driver && p instanceof MilitarySoldier s && s.isAlive() && s.getHealth() < s.getMaxHealth()) {
                                s.heal(1.5F);
                            }
                        }
                    }
                    if (driveToward(amb, mission.hospitalApron.getBottomCenter(), 6.0, mission) || mission.stuckTicks >= 55) {
                        mission.phase = ShuttlePhase.UNLOADING;
                        mission.phaseSince = now;
                    }
                }
                case UNLOADING -> {
                    Entity driver = amb.occupant(VehicleDefinition.Job.DRIVER);
                    for (Entity p : List.copyOf(amb.getPassengers())) {
                        if (p == driver) continue;
                        p.stopRiding();
                        if (p instanceof MilitarySoldier s && s.isAlive()) {
                            s.getPersistentData().remove(TAG_AWAITING_CASEVAC_SINCE);
                            s.getPersistentData().remove(TAG_CASEVAC_PASSENGER);
                            s.orderRtsSlot(mission.hospitalApron, 4, true, 220);
                            level.sendParticles(ParticleTypes.HEART, s.getX(), s.getY() + 1.8, s.getZ(), 3, 0.25, 0.25, 0.25, 0.02);
                        }
                    }
                    // Reload ambulance medical stock at operational Field Hospital!
                    if (amb.serviceStock() < FieldEquipment.CAPACITY) {
                        amb.loadServiceStock(FieldEquipment.CAPACITY - amb.serviceStock());
                    }
                    it.remove();
                }
            }
        }
    }

    private static boolean driveToward(MilitaryVehicle amb, Vec3 dest, double arrivalDist, ShuttleMission mission) {
        Vec3 delta = dest.subtract(amb.position());
        double horizSq = delta.x * delta.x + delta.z * delta.z;
        if (horizSq <= arrivalDist * arrivalDist) return true;
        float desiredYaw = Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(delta.x, delta.z)));
        float yawDiff = Mth.wrapDegrees(desiredYaw - amb.getYRot());
        float yawStep = Mth.clamp(yawDiff, -4.5F, 4.5F);
        double speed = Math.abs(yawDiff) > 45.0F ? 0.04 : amb.definition().maxSpeed() * 0.80;
        Vec3 before = amb.position();
        float beforeYaw = amb.getYRot();
        amb.moveVehicle(speed, yawStep);
        boolean madeProgress = Math.abs(yawDiff) > 45.0F
                ? (Math.abs(Mth.wrapDegrees(amb.getYRot() - beforeYaw)) >= 0.5F || amb.position().distanceToSqr(before) >= 1e-4)
                : amb.position().distanceToSqr(before) >= 1e-4;
        if (!madeProgress) {
            mission.stuckTicks++;
        } else {
            mission.stuckTicks = 0;
        }
        return false;
    }

    private static void dismountWoundedPassengers(MilitaryVehicle amb) {
        Entity driver = amb.occupant(VehicleDefinition.Job.DRIVER);
        for (Entity p : List.copyOf(amb.getPassengers())) {
            if (p instanceof Player) continue;
            boolean tagged = p.getPersistentData().getBoolean(TAG_CASEVAC_PASSENGER);
            if (p != driver || tagged) {
                p.getPersistentData().remove(TAG_CASEVAC_PASSENGER);
                p.stopRiding();
            }
        }
    }

    private static void abortAndUnload(ServerLevel level, ShuttleMission mission) {
        Entity raw = level.getEntity(mission.vehicleId);
        if (raw instanceof MilitaryVehicle amb && !amb.isRemoved()) {
            dismountWoundedPassengers(amb);
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        ACTIVE_SHUTTLES.clear();
    }
}
