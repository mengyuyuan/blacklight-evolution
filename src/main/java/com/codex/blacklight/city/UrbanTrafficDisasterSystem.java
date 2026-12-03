package com.codex.blacklight.city;

import com.codex.blacklight.city.EngineerBlueprintCatalog.BlueprintKind;
import com.codex.blacklight.city.UrbanDrivingLogic.CheckpointDecision;
import com.codex.blacklight.city.UrbanDrivingLogic.TrafficRegime;
import com.codex.blacklight.combat.ConsumeControl;
import com.codex.blacklight.combat.ImpactControl;
import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.entity.BlacklightHunter;
import com.codex.blacklight.entity.CivilianVehicle;
import com.codex.blacklight.entity.CivilianVehicle.Variant;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.military.vehicle.VehicleSounds;
import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.swarm.SwarmController;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * Living Urban Traffic, Military/Police Checkpoints, Municipal Emergency Fleet & WWZ Traffic Catastrophe System:
 * - Pre-outbreak calm: right-hand lane keeping, coordinated intersection traffic lights, pedestrian crosswalk
 *   yielding, morning/evening rush-hour density, wet-road caution, and emergency siren yielding.
 * - Safe-zone & military checkpoints: orderly checkpoint screening queues at MilitaryConstructionSystem
 *   CHECKPOINT_LINE/BLACKWATCH_OUTPOST and CrisisDistrict cordons (inspect & wave-through, emergency/evac-bus
 *   priority pass, Stage 3+/curfew turn-back U-turn, and breach alarms for contaminated or fleeing vehicles).
 * - Active emergency dispatch: Police Cruisers roll to witness-reported outbreaks, Ambulances stabilize wounded
 *   uninfected citizens/soldiers, and Fire Engines spray water cannons to extinguish burning wrecks.
 * - Outbreak eruption: traffic rules collapse into panic fleeing, frantic horns, arterial pile-ups, bailouts,
 *   Evacuation Bus refugee shuttles to Civic Stadium, and WWZ infected car-ripping breaches.
 */
@EventBusSubscriber(modid = "blacklight")
public final class UrbanTrafficDisasterSystem {
    public static final int MAX_CARS_PER_PLAYER = 10;
    public static final int MAX_CARS_PER_DIM = 22;
    public static final int MAX_WRECKS_PER_DIM = PersistentDisasterSiteLedger.MAX_HYDRATED_WRECKS;
    public static final String TAG_TRAFFIC_CREW = "BlacklightTrafficResident";

    public static boolean isTrafficSoldier(Entity entity) {
        return entity instanceof MilitarySoldier s && s.isTrafficCrew();
    }
    public static final String TAG_STADIUM_EVACUEE = "BlacklightStadiumEvacuee";
    public static final String TAG_STADIUM_SHELTERED = "BlacklightStadiumSheltered";
    public static final BlockPos STADIUM_DROPOFF = new BlockPos(CivicStadiumLayout.CX, 64, CivicStadiumLayout.SOUTH + 12);

    private record CivicIncident(BlockPos pos, long expiresAt) {}

    private record CheckpointContact(BlockPos center, List<MilitarySoldier> guards, double distSq) {}

    private static final class RouteState {
        float targetYaw;
        int stuckTicks;
        int pedWaitTicks;
        int calmTicks;
        int reverseTicks;
        float reverseSteerSign = 1.0F;
        long nextHornAt;
        long nextReplanAt;
        long nextBoardCheckAt;
        long nextStadiumRouteAt;
        long nextEmergencyActionAt;
        long checkpointQueueStart = -1L;
        long checkpointClearedUntil;
        long checkpointTurnBackUntil;
        long lastCheckpointMsgAt;
        BlockPos cachedStadiumWaypoint;
        boolean evacuatingToStadium;

        RouteState(float targetYaw) {
            this.targetYaw = targetYaw;
        }
    }

    private static final Map<ServerLevel, Map<UUID, RouteState>> ROUTES = new WeakHashMap<>();
    private static final Map<ServerLevel, Deque<CivicIncident>> INCIDENTS = new WeakHashMap<>();
    private static final Map<ServerLevel, Deque<CivicIncident>> NOISES = new WeakHashMap<>();

    private UrbanTrafficDisasterSystem() {}

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        ROUTES.clear();
        INCIDENTS.clear();
        NOISES.clear();
    }

    /** Records a loud urban noise (horn, siren, alarm, gunfire) that draws nearby infected to investigate. */
    public static void reportNoiseAttraction(ServerLevel level, BlockPos pos, double radius) {
        if (level == null || pos == null || !supportsTraffic(level)) return;
        long now = level.getGameTime();
        var deque = NOISES.computeIfAbsent(level, k -> new ArrayDeque<>(12));
        deque.removeIf(n -> now >= n.expiresAt() || n.pos().distSqr(pos) <= 10 * 10);
        while (deque.size() >= 12) deque.pollFirst();
        deque.addLast(new CivicIncident(pos.immutable(), now + 180L));
        // Immediately nudge up to 6 idle nearby infected toward the noise source (zero lag cap!)
        double r = Mth.clamp(radius, 12.0, 38.0);
        AABB box = new AABB(pos).inflate(r, 8.0, r);
        int drawn = 0;
        for (Mob m : level.getEntitiesOfClass(Mob.class, box,
                e -> (e instanceof BlacklightCommonInfected || e instanceof BlacklightHunter)
                        && e.isAlive() && !e.isNoAi() && e.getTarget() == null && !e.isPassenger()
                        && !SwarmController.bound(e) && !BodyPileClimbSystem.isClingingAny(e))) {
            m.getNavigation().moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 1.18);
            if (++drawn >= 6) break;
        }
    }

    /** Records a local civic sighting/alarm so patrolling Police Cruisers actively dispatch to the scene. */
    public static void reportCivicIncident(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null || !supportsTraffic(level)) return;
        long now = level.getGameTime();
        var deque = INCIDENTS.computeIfAbsent(level, k -> new ArrayDeque<>(16));
        deque.removeIf(inc -> now >= inc.expiresAt() || inc.pos().distSqr(pos) <= 18 * 18);
        while (deque.size() >= 16) {
            deque.pollFirst();
        }
        deque.addLast(new CivicIncident(pos.immutable(), now + 420L));
    }

    private static BlockPos findNearestIncident(ServerLevel level, BlockPos from, double maxRange, long now) {
        var deque = INCIDENTS.get(level);
        if (deque == null || deque.isEmpty()) return null;
        deque.removeIf(inc -> now >= inc.expiresAt());
        BlockPos best = null;
        double bestSq = maxRange * maxRange;
        for (var inc : deque) {
            double d2 = inc.pos().distSqr(from);
            if (d2 < bestSq) {
                bestSq = d2;
                best = inc.pos();
            }
        }
        return best;
    }

    /** Pure headless-testable speed-based ramming damage formula (zero Entity bootstrap dependency!). */
    public static float computeRamDamage(float speed, boolean heavyChassis) {
        float abs = Math.abs(speed);
        if (abs < 0.16F) return 0.0F;
        float base = (abs - 0.12F) * (heavyChassis ? 46.0F : 34.0F);
        return Mth.clamp(base, 4.0F, heavyChassis ? 22.0F : 16.0F);
    }

    /** Pure headless-testable Evacuation Bus refugee shuttle trigger (Stage 3+ / Yellow-Red zones). */
    public static boolean shouldBusEvacuateToStadium(boolean isEvacBus, int disasterTier) {
        return isEvacBus && disasterTier >= 2;
    }

    /** Pure headless-testable arrival check at the Civic Stadium South Gate refugee camp drop-off apron. */
    public static boolean isAtStadiumDropoff(BlockPos pos) {
        return pos != null && pos.distSqr(STADIUM_DROPOFF) <= 26 * 26;
    }

    /** Pure headless-testable car breach progress step (Hunters rip doors 3x faster than common infected). */
    public static int computeBreachStep(boolean isHunter, boolean heavyEmergencyVehicle) {
        int raw = isHunter ? 20 : 7;
        return heavyEmergencyVehicle ? Math.max(4, (raw * 2) / 3) : raw;
    }

    /** Pure headless-testable wreck detonation transition guard (avoids dead-code bug when HP just reached 0!). */
    public static boolean shouldCommitWreckDetonation(float nextHealth, boolean alreadyCommitted, boolean alreadyWreckedState) {
        return nextHealth <= 0.0F && !alreadyCommitted && !alreadyWreckedState;
    }

    /** Pure headless-testable stage-driven civilian/emergency vehicle key selector (bootstrap-free). */
    public static String pickTrafficVariantId(int crisisTier, int roll0to99) {
        int r = Math.floorMod(roll0to99, 100);
        if (crisisTier <= 0) {
            if (r < 54) return "sedan";
            if (r < 84) return "taxi";
            return "evac_bus";
        }
        if (crisisTier <= 2) {
            if (r < 30) return "sedan";
            if (r < 46) return "taxi";
            if (r < 68) return "police";
            if (r < 79) return "ambulance";
            if (r < 87) return "fire_truck";
            return "evac_bus";
        }
        if (r < 25) return "sedan";
        if (r < 40) return "taxi";
        if (r < 58) return "police";
        if (r < 72) return "ambulance";
        if (r < 84) return "fire_truck";
        return "evac_bus";
    }

    public static Variant pickTrafficVariant(int crisisTier, int roll0to99) {
        return switch (pickTrafficVariantId(crisisTier, roll0to99)) {
            case "taxi" -> Variant.TAXI;
            case "police" -> Variant.POLICE;
            case "ambulance" -> Variant.AMBULANCE;
            case "fire_truck" -> Variant.FIRE_TRUCK;
            case "evac_bus" -> Variant.EVAC_BUS;
            default -> Variant.SEDAN;
        };
    }

    /** Pure headless-testable outbreak intensity resolver (0=calm, 1..2=police/EMS, 3..5=WWZ disaster). */
    public static int resolveDisasterTier(int crisisStage, int ecologyStage, boolean redZone, boolean yellowZone) {
        if (crisisStage >= 0) return Mth.clamp(crisisStage, 0, 5);
        if (redZone) return Math.max(4, Math.min(5, ecologyStage + 2));
        if (yellowZone) return Math.max(2, Math.min(4, ecologyStage + 1));
        return Mth.clamp(ecologyStage, 0, 2);
    }

    /** True in Futian-mapped city dimensions where baked ReliefRoads exist. */
    public static boolean supportsTraffic(ServerLevel level) {
        return level != null && ((level.dimension() == CityTravel.CITY && CitySystem.futian(level))
                || CrisisDistrict.lab(level.dimension())
                || level.dimension() == CityTravel.WORLD);
    }

    private static int localDisasterTier(ServerLevel level, BlockPos pos) {
        if (CrisisDistrict.lab(level.dimension())) {
            var w = CrisisDistrict.get(level).known(pos);
            int st = w != null ? w.stage : CrisisDistrict.get(level).highestActiveStage();
            return resolveDisasterTier(st, 0, false, false);
        }
        var z = CityEcology.zone(level, pos);
        int eco = CityEcology.stage(level, pos);
        return resolveDisasterTier(-1, eco, z == DistrictThreat.Zone.RED, z == DistrictThreat.Zone.YELLOW);
    }

    private static boolean isSafeZone(ServerLevel level, BlockPos pos, int tier) {
        if (MilitaryConstructionSystem.isFutianTheater(level)
                && pos.distSqr(CivicStadiumLayout.HUB_CENTER) <= 112 * 112) {
            return true;
        }
        if (!CrisisDistrict.lab(level.dimension())) {
            return CityEcology.zone(level, pos) == DistrictThreat.Zone.GREEN && tier <= 2;
        }
        return tier <= 1;
    }

    private static boolean isCurfewNight(ServerLevel level) {
        return Math.floorMod(level.getDayTime(), 24000L) >= 12500L;
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!supportsTraffic(level) || level.players().isEmpty()) return;
        long now = level.getGameTime();

        if (now % 5L == 1L) {
            tickTrafficAi(level, now);
        }
        if (now % 10L == 4L) {
            tickZombieCarBreaches(level, now);
        }
        if (now % 80L == 17L) {
            maintainUrbanTraffic(level, now);
        }
    }

    private static void tickTrafficAi(ServerLevel level, long now) {
        var cars = CivilianVehicle.activeIn(level);
        if (cars.isEmpty()) return;
        var routes = ROUTES.computeIfAbsent(level, k -> new HashMap<>());
        boolean raining = level.isRaining();
        boolean curfew = isCurfewNight(level);

        for (var car : cars) {
            if (car.isRemoved() || car.isWrecked()) {
                routes.remove(car.getUUID());
                continue;
            }
            if (car.isTrafficManaged() && !(car.driver() instanceof Player)
                    && level.getNearestPlayer(car, 132.0) == null) {
                boolean hasNonCrewRider = car.getPassengers().stream()
                        .anyMatch(p -> !p.getPersistentData().getBoolean(TAG_TRAFFIC_CREW));
                if (!hasNonCrewRider) {
                    for (Entity p : List.copyOf(car.getPassengers())) {
                        if (p.getPersistentData().getBoolean(TAG_TRAFFIC_CREW)) p.discard();
                    }
                    routes.remove(car.getUUID());
                    car.discard();
                    continue;
                }
            }

            var st = routes.computeIfAbsent(car.getUUID(), id -> new RouteState(car.getYRot()));
            int tier = localDisasterTier(level, car.blockPosition());

            // Player-driven civilian vehicles still interact organically with manned Military / Police checkpoints!
            if (car.driver() instanceof ServerPlayer sp) {
                tickPlayerCheckpointScreening(level, car, sp, st, tier, curfew, now);
                continue;
            }
            if (car.driver() instanceof Player) continue;
            Entity rawDriver = car.driver();
            if (!((rawDriver instanceof CityResident || rawDriver instanceof MilitarySoldier) && rawDriver.isAlive())) {
                continue;
            }

            boolean hasStadium = MilitaryConstructionSystem.isFutianTheater(level);
            boolean evacShuttle = hasStadium && shouldBusEvacuateToStadium(car.variant() == Variant.EVAC_BUS, tier);

            // 1. Evacuation Bus -> Civic Stadium Refugee Camp pickup & drop-off loop (strictly traffic-evacuee isolated!)
            if (hasStadium && car.variant() == Variant.EVAC_BUS) {
                int evacueesAboard = 0;
                for (Entity passenger : car.getPassengers()) {
                    if (passenger instanceof CityResident r && r != rawDriver
                            && r.getPersistentData().getBoolean(TAG_STADIUM_EVACUEE)) {
                        evacueesAboard++;
                    }
                }
                if (isAtStadiumDropoff(car.blockPosition()) && evacueesAboard > 0) {
                    car.applyAiDrive(0.0F, car.getYRot(), false, true);
                    double sideRad = Math.toRadians(car.getYRot() + 90.0F);
                    Vec3 sideDir = new Vec3(-Math.sin(sideRad), 0.0, Math.cos(sideRad));
                    int existingSheltered = level.getEntitiesOfClass(CityResident.class,
                            new AABB(CivicStadiumLayout.HUB_CENTER).inflate(86.0, 16.0, 110.0),
                            r -> r.isAlive() && r.getPersistentData().getBoolean(TAG_STADIUM_SHELTERED)).size();
                    int unloaded = 0;
                    int keptSheltered = 0;
                    for (Entity passenger : List.copyOf(car.getPassengers())) {
                        if (passenger instanceof CityResident refugee && refugee != rawDriver
                                && refugee.getPersistentData().getBoolean(TAG_STADIUM_EVACUEE)) {
                            refugee.stopRiding();
                            refugee.getPersistentData().remove(TAG_STADIUM_EVACUEE);
                            if (existingSheltered + keptSheltered < 24) {
                                refugee.getPersistentData().putBoolean(TAG_STADIUM_SHELTERED, true);
                                Vec3 drop = car.findSafeExitPos(level, sideDir, 2.3);
                                refugee.setPos(drop.x, drop.y, drop.z);
                                refugee.getNavigation().moveTo(CivicStadiumLayout.CX + 0.5, 64.0, CivicStadiumLayout.CZ + 0.5, 1.05);
                                keptSheltered++;
                            } else {
                                refugee.discard();
                            }
                            unloaded++;
                        }
                    }
                    if (keptSheltered > 0) {
                        WardSimLedger.get(level).recordShelteredArrival(CivicStadiumLayout.HUB_CENTER, keptSheltered, now);
                    }
                    if (unloaded > 0) {
                        level.sendParticles(ParticleTypes.HAPPY_VILLAGER, car.getX(), car.getY() + 2.4, car.getZ(),
                                8, 0.9, 0.4, 0.9, 0.02);
                        level.playSound(null, car.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP,
                                SoundSource.NEUTRAL, 0.85F, 1.15F);
                    }
                    st.evacuatingToStadium = false;
                    st.cachedStadiumWaypoint = null;
                    st.nextBoardCheckAt = now + 120L;
                    continue;
                }
                if (evacShuttle && !isAtStadiumDropoff(car.blockPosition())
                        && car.getPassengers().size() < car.variant().seats
                        && now >= st.nextBoardCheckAt) {
                    st.nextBoardCheckAt = now + 40L;
                    AABB pickupBox = car.getBoundingBox().inflate(11.0, 3.0, 11.0);
                    var waiting = level.getEntitiesOfClass(CityResident.class, pickupBox,
                            r -> r.isAlive() && !r.isPassenger() && !r.isLeashed()
                                    && r.isTrafficCrew()
                                    && !r.getPersistentData().getBoolean(TAG_STADIUM_SHELTERED)
                                    && !BlacklightInfectionSystem.isInfected(r)
                                    && !CivicStadiumLayout.bounds(r.getBlockX(), r.getBlockZ())
                                    && !CivicStadiumLayout.inSouthTacticalApron(r.getBlockX(), r.getBlockZ()));
                    if (!waiting.isEmpty()) {
                        CityResident refugee = waiting.getFirst();
                        if (refugee.startRiding(car)) {
                            refugee.getPersistentData().putBoolean(TAG_STADIUM_EVACUEE, true);
                            car.soundHorn();
                            evacueesAboard++;
                        }
                    }
                }
                st.evacuatingToStadium = evacueesAboard > 0;
            } else {
                st.evacuatingToStadium = false;
            }

            // 2. Local threat & Safe-Zone regime resolution
            AABB threatBox = car.getBoundingBox().inflate(24.0, 6.0, 24.0);
            Mob nearestThreat = null;
            double bestDistSq = Double.MAX_VALUE;
            for (Mob m : level.getEntitiesOfClass(Mob.class, threatBox,
                    e -> e.isAlive() && (e instanceof BlacklightCommonInfected || e instanceof BlacklightHunter
                            || BlacklightInfectionSystem.isInfected(e)))) {
                double d2 = m.distanceToSqr(car);
                if (d2 < bestDistSq) {
                    bestDistSq = d2;
                    nearestThreat = m;
                }
            }
            boolean inSafeZone = isSafeZone(level, car.blockPosition(), tier);
            // Cars calm down once clear of threats (immediately in safe zones, or after 120 calm ticks outside)
            if (nearestThreat == null && car.breachProgress() <= 0) {
                st.calmTicks += 5;
                if (car.hazardState() == CivilianVehicle.HAZARD_PANIC && (inSafeZone || st.calmTicks >= 120)) {
                    car.setHazardState(CivilianVehicle.HAZARD_NORMAL);
                    st.calmTicks = 0;
                }
            } else {
                st.calmTicks = 0;
            }
            boolean localPanic = nearestThreat != null || car.hazardState() >= CivilianVehicle.HAZARD_PANIC;
            TrafficRegime regime = UrbanDrivingLogic.resolveTrafficRegime(tier, inSafeZone, localPanic);
            boolean panic = regime == TrafficRegime.OUTBREAK_PANIC;

            if (panic && car.variant().emergency && !car.sirenOn()) {
                car.setSirenOn(true);
            }

            // 3. Purposeful Municipal Emergency Fleet Dispatch (Fire Engine water-cannon, Ambulance EMS, Police response)
            BlockPos emergencyTarget = null;
            if (tickEmergencyFleetMission(level, car, st, cars, nearestThreat, tier, now)) {
                continue;
            }
            if (car.variant() == Variant.FIRE_TRUCK) {
                var wreck = findNearestBurningWreck(cars, car, 56.0);
                if (wreck != null) {
                    emergencyTarget = wreck.blockPosition();
                    if (!car.sirenOn()) car.setSirenOn(true);
                }
            } else if (car.variant() == Variant.AMBULANCE) {
                var patient = findNearestInjuredHuman(level, car, 52.0);
                if (patient != null) {
                    emergencyTarget = patient.blockPosition();
                    if (!car.sirenOn()) car.setSirenOn(true);
                }
            } else if (car.variant() == Variant.POLICE && !panic) {
                BlockPos incident = findNearestIncident(level, car.blockPosition(), 68.0, now);
                if (incident != null) {
                    emergencyTarget = incident;
                    if (!car.sirenOn()) car.setSirenOn(true);
                }
            }

            double yawRad = Math.toRadians(car.getYRot());
            double fx = -Math.sin(yawRad), fz = Math.cos(yawRad);

            // 4. Military & Police Checkpoint Queueing & Screening (when not mid-panic or already cleared)
            if (!panic && now >= st.checkpointClearedUntil && now >= st.checkpointTurnBackUntil) {
                CheckpointContact cp = findMannedCheckpointAhead(level, car.position(), fx, fz, 18.0);
                if (cp != null) {
                    if (st.checkpointQueueStart < 0L) {
                        st.checkpointQueueStart = now;
                    }
                    long waited = now - st.checkpointQueueStart;
                    boolean priority = car.variant().emergency || car.variant() == Variant.EVAC_BUS;
                    CheckpointDecision decision = UrbanDrivingLogic.evaluateCheckpoint(
                            priority, hasInfectedPassenger(car), car.breachProgress() > 0, tier, curfew, false);
                    for (MilitarySoldier guard : cp.guards()) {
                        if (guard.getTarget() == null) {
                            guard.getLookControl().setLookAt(car.getX(), car.getY() + 1.1, car.getZ());
                        }
                    }
                    if (decision == CheckpointDecision.BREACH_ALARM) {
                        car.applyAiDrive(0.0F, car.getYRot(), true, true);
                        LivingEntity threatToEngage = null;
                        for (Entity rider : List.copyOf(car.getPassengers())) {
                            if (rider instanceof LivingEntity living && BlacklightInfectionSystem.isInfected(living)) {
                                rider.stopRiding();
                                threatToEngage = living;
                            } else if (rider instanceof CityResident civ) {
                                civ.stopRiding();
                                Vec3 safe = car.findSafeExitPos(level, new Vec3(-fz, 0, fx), 2.1);
                                civ.setPos(safe.x, safe.y, safe.z);
                            }
                        }
                        if (threatToEngage == null) threatToEngage = nearestThreat;
                        if (threatToEngage != null) {
                            int alerted = 0;
                            for (MilitarySoldier guard : cp.guards()) {
                                if (guard.getTarget() == null) {
                                    guard.setTarget(threatToEngage);
                                    if (++alerted >= 3) break;
                                }
                            }
                        }
                        if (now >= st.nextHornAt) {
                            level.playSound(null, cp.center(), VehicleSounds.event("checkpoint_alarm"), SoundSource.HOSTILE, 1.05F, 1.0F);
                            WardSimLedger.get(level).addHeat(cp.center(), 8, now);
                            st.nextHornAt = now + 40L;
                        }
                        continue;
                    }
                    if (decision == CheckpointDecision.PRIORITY_PASS && waited >= 15L) {
                        st.checkpointQueueStart = -1L;
                        st.checkpointClearedUntil = now + 260L;
                        level.sendParticles(ParticleTypes.HAPPY_VILLAGER, cp.center().getX() + 0.5, cp.center().getY() + 2.2,
                                cp.center().getZ() + 0.5, 5, 0.6, 0.3, 0.6, 0.02);
                        level.playSound(null, cp.center(), VehicleSounds.event("checkpoint_clear"), SoundSource.NEUTRAL, 0.65F, 1.12F);
                    } else if (decision == CheckpointDecision.INSPECT_AND_PASS && waited >= 50L) {
                        st.checkpointQueueStart = -1L;
                        st.checkpointClearedUntil = now + 260L;
                        level.sendParticles(ParticleTypes.HAPPY_VILLAGER, cp.center().getX() + 0.5, cp.center().getY() + 2.2,
                                cp.center().getZ() + 0.5, 4, 0.5, 0.3, 0.5, 0.02);
                        level.playSound(null, cp.center(), VehicleSounds.event("checkpoint_clear"), SoundSource.NEUTRAL, 0.65F, 1.0F);
                    } else if (decision == CheckpointDecision.TURN_BACK && waited >= 30L) {
                        st.checkpointQueueStart = -1L;
                        st.checkpointTurnBackUntil = now + 200L;
                        st.targetYaw = Mth.wrapDegrees(car.getYRot() + 180.0F);
                        st.reverseTicks = 12;
                        st.reverseSteerSign = level.random.nextBoolean() ? 1.0F : -1.0F;
                        car.soundHorn();
                        level.sendParticles(ParticleTypes.SMOKE, cp.center().getX() + 0.5, cp.center().getY() + 2.1,
                                cp.center().getZ() + 0.5, 6, 0.5, 0.25, 0.5, 0.02);
                    } else {
                        // Hold neatly at the checkpoint stop line with glowing brake lights!
                        car.applyAiDrive(0.0F, car.getYRot(), false, true);
                        continue;
                    }
                } else {
                    st.checkpointQueueStart = -1L;
                }
            } else {
                st.checkpointQueueStart = -1L;
            }

            // 5. Smart 3-point reverse recovery (prevents permanent nose-to-nose deadlocks!)
            if (st.reverseTicks > 0) {
                st.reverseTicks = Math.max(0, st.reverseTicks - 5);
                float revYaw = Mth.wrapDegrees(car.getYRot() + st.reverseSteerSign * 42.0F);
                car.applyAiDrive(-0.36F, revYaw, panic, false);
                if (st.reverseTicks == 0) {
                    st.targetYaw = pickRoadHeading(car.blockPosition(), st.targetYaw, nearestThreat, panic, emergencyTarget);
                    st.stuckTicks = 0;
                }
                continue;
            }

            // 6. Coordinated Intersection Traffic Lights (Pre-Outbreak Calm & Safe-Zone Regulated only)
            BlockPos herePos = car.blockPosition();
            BlockPos aheadInterPos = BlockPos.containing(car.getX() + fx * 6.5, car.getY(), car.getZ() + fz * 6.5);
            boolean insideIntersection = isRoadIntersection(herePos);
            boolean approachingIntersection = !insideIntersection && isRoadIntersection(aheadInterPos);
            Direction.Axis travelAxis = Math.abs(fx) >= Math.abs(fz) ? Direction.Axis.X : Direction.Axis.Z;
            boolean greenLight = UrbanDrivingLogic.isGreenLight(aheadInterPos, travelAxis, now);
            if (UrbanDrivingLogic.shouldStopForRedLight(
                    regime, car.variant().emergency && car.sirenOn(),
                    approachingIntersection, insideIntersection, greenLight)) {
                car.applyAiDrive(0.0F, st.targetYaw, false, true);
                continue;
            }

            // 7. Emergency Siren Yielding (civilian cars slow & edge right to clear a corridor!)
            if (shouldYieldToNearbySiren(cars, car, regime, fx, fz)) {
                float yieldYaw = insideIntersection ? st.targetYaw : computeRightCurbBiasedYaw(car.position(), st.targetYaw, 1.5);
                car.applyAiDrive(0.05F, yieldYaw, false, true);
                continue;
            }

            // 8. Speed-scaled following gap, lane-corridor crosswalk yielding, and road-edge sensing
            double lookAhead = 5.4 + Math.abs(car.forwardSpeed()) * 8.5;
            Vec3 probe = car.position().add(fx * lookAhead, 0.5, fz * lookAhead);
            AABB frontBox = new AABB(probe, probe).inflate(2.15, 1.3, 2.15);
            boolean vehicleAhead = !level.getEntitiesOfClass(CivilianVehicle.class, frontBox, c -> c != car && c.isAlive()).isEmpty()
                    || !level.getEntitiesOfClass(MilitaryVehicle.class, frontBox, v -> v.isAlive()).isEmpty();
            // Strictly yield ONLY to pedestrians standing inside our active road lane corridor (never sidewalk strollers!)
            double rxVec = -Math.cos(yawRad), rzVec = -Math.sin(yawRad);
            Vec3 pedProbe = car.position().add(fx * 5.2, 0.5, fz * 5.2);
            AABB pedBox = new AABB(pedProbe, pedProbe).inflate(2.8, 1.4, 2.8);
            boolean pedestrianAhead = !panic && !level.getEntitiesOfClass(CityResident.class, pedBox, r -> {
                if (!r.isAlive() || car.hasPassenger(r) || BlacklightInfectionSystem.isInfected(r)) return false;
                if (!isRoadBlock(r.blockPosition())) return false;
                double relX = r.getX() - car.getX();
                double relZ = r.getZ() - car.getZ();
                double fwdProj = relX * fx + relZ * fz;
                double latProj = Math.abs(relX * rxVec + relZ * rzVec);
                return fwdProj > 1.0 && fwdProj < 7.5 && latProj < 1.55;
            }).isEmpty();

            BlockPos aheadRoad = BlockPos.containing(car.getX() + fx * 8.5, car.getY(), car.getZ() + fz * 8.5);
            boolean offRoadAhead = !FutianMap.inside(aheadRoad.getX(), aheadRoad.getZ()) || !isRoadBlock(aheadRoad);

            if (pedestrianAhead && !vehicleAhead) {
                // Polite calm crosswalk stop with glowing brake lights; gentle horn only if blocked > 55 ticks
                st.pedWaitTicks += 5;
                if (st.pedWaitTicks >= 55 && now >= st.nextHornAt) {
                    car.soundHorn();
                    st.nextHornAt = now + 60L;
                }
                car.applyAiDrive(0.0F, st.targetYaw, false, true);
                continue;
            }
            st.pedWaitTicks = 0;

            if (vehicleAhead || offRoadAhead || car.horizontalCollision) {
                st.stuckTicks += 5;
                if (panic && now >= st.nextHornAt && level.random.nextFloat() < 0.55F) {
                    car.soundHorn();
                    st.nextHornAt = now + 26L + level.random.nextInt(28);
                }
                if (offRoadAhead || st.stuckTicks >= 15) {
                    st.targetYaw = st.evacuatingToStadium
                            ? pickStadiumBusHeading(car.blockPosition(), car.getYRot(), st, now)
                            : pickRoadHeading(car.blockPosition(), car.getYRot(), nearestThreat, panic, emergencyTarget);
                }
                // Reverse-recover cleanly when off-road, colliding, or jammed (including during panic so buses/cars unstick!)
                int reverseThreshold = (offRoadAhead || car.horizontalCollision) ? 20 : (panic ? 65 : 160);
                if (st.stuckTicks >= reverseThreshold) {
                    st.reverseTicks = (car.variant().bodyLength >= 6.0F) ? 32 : 22;
                    st.reverseSteerSign = level.random.nextBoolean() ? 1.0F : -1.0F;
                    st.stuckTicks = 0;
                    car.applyAiDrive(-0.38F, st.targetYaw, panic, false);
                } else if (vehicleAhead) {
                    if (car.breachProgress() <= 0) {
                        car.setHazardState(panic ? CivilianVehicle.HAZARD_JAMMED : CivilianVehicle.HAZARD_NORMAL);
                    }
                    if (panic) {
                        car.applyAiDrive(0.14F, st.targetYaw + 26.0F, true, false);
                    } else {
                        // Queue neatly behind stopped vehicle ahead with brake lights on
                        car.applyAiDrive(0.0F, st.targetYaw, false, true);
                    }
                } else {
                    car.applyAiDrive(0.20F, st.targetYaw, panic, false);
                }
            } else {
                st.stuckTicks = Math.max(0, st.stuckTicks - 4);
                if (now >= st.nextReplanAt) {
                    st.targetYaw = st.evacuatingToStadium
                            ? pickStadiumBusHeading(car.blockPosition(), car.getYRot(), st, now)
                            : pickRoadHeading(car.blockPosition(), car.getYRot(), nearestThreat, panic, emergencyTarget);
                    st.nextReplanAt = now + (panic ? 25L : 65L);
                }
                float steeredYaw = (panic || insideIntersection || approachingIntersection)
                        ? st.targetYaw
                        : computeLaneCorrectedYaw(car.position(), st.targetYaw);
                float throttle = UrbanDrivingLogic.computeAiCruiseThrottle(
                        regime, car.variant().emergency && car.sirenOn(), st.evacuatingToStadium, raining);
                car.applyAiDrive(throttle, steeredYaw, panic, false);
                if (panic && now >= st.nextHornAt && bestDistSq < 15.0 * 15.0) {
                    car.soundHorn();
                    st.nextHornAt = now + 34L + level.random.nextInt(26);
                }
            }

            // 9. Outbreak Panic Bailout when vehicle is heavily crippled & cornered by infected
            if (panic && car.health() / Math.max(1.0F, car.maxHealth()) < 0.34F
                    && Math.abs(car.forwardSpeed()) < 0.10F && bestDistSq < 9.0 * 9.0) {
                boolean bailDriver = car.health() / Math.max(1.0F, car.maxHealth()) < 0.18F && car.breachProgress() < 40;
                for (Entity passenger : List.copyOf(car.getPassengers())) {
                    if (passenger instanceof CityResident res && (bailDriver || res != rawDriver)) {
                        res.stopRiding();
                        Vec3 flee = nearestThreat != null
                                ? res.position().subtract(nearestThreat.position()).multiply(1, 0, 1)
                                : new Vec3(1, 0, 0);
                        if (flee.lengthSqr() < 0.01) flee = new Vec3(1, 0, 0);
                        flee = flee.normalize();
                        Vec3 safe = car.findSafeExitPos(level, flee, 2.0);
                        res.setPos(safe.x, safe.y, safe.z);
                        res.setDeltaMovement(flee.x * 0.35, 0.2, flee.z * 0.35);
                        res.hurtMarked = true;
                        res.getNavigation().moveTo(res.getX() + flee.x * 16.0, res.getY(), res.getZ() + flee.z * 16.0, 1.28);
                    }
                }
            }
        }
    }

    /** Handles active on-scene Fire Engine water suppression, Ambulance EMS triage, and Police tactical standoff. */
    private static boolean tickEmergencyFleetMission(
            ServerLevel level, CivilianVehicle car, RouteState st,
            List<CivilianVehicle> allCars, Mob nearestThreat, int tier, long now) {
        if (car.variant() == Variant.FIRE_TRUCK) {
            CivilianVehicle wreck = findNearestBurningWreck(allCars, car, 13.0);
            if (wreck != null) {
                car.setSirenOn(true);
                car.applyAiDrive(0.0F, car.getYRot(), false, true);
                // Spray visible water-cannon jet from roof monitor onto burning wreck (throttled packet density!)
                Vec3 turret = car.position().add(0.0, 2.45, 0.0);
                Vec3 target = wreck.position().add(0.0, 1.05, 0.0);
                if ((now + car.getId()) % 10L < 5L) {
                    for (int i = 1; i <= 4; i++) {
                        double t = i / 4.0;
                        double arcY = Math.sin(t * Math.PI) * 0.85;
                        Vec3 p = turret.lerp(target, t).add(0.0, arcY, 0.0);
                        level.sendParticles(ParticleTypes.SPLASH, p.x, p.y, p.z, 3, 0.20, 0.14, 0.20, 0.04);
                    }
                    level.sendParticles(ParticleTypes.CLOUD, target.x, target.y + 0.35, target.z, 3, 0.45, 0.25, 0.45, 0.02);
                }
                if (now >= st.nextEmergencyActionAt) {
                    level.playSound(null, car.blockPosition(), VehicleSounds.event("civ_water_cannon"), SoundSource.NEUTRAL, 0.85F, 1.0F);
                    st.nextEmergencyActionAt = now + 18L;
                }
                wreck.coolWreckFire(45);
                if (!wreck.isBurningWreck()) {
                    level.sendParticles(ParticleTypes.HAPPY_VILLAGER, target.x, target.y + 0.8, target.z, 8, 0.6, 0.4, 0.6, 0.02);
                    car.setSirenOn(false);
                }
                return true;
            }
        } else if (car.variant() == Variant.AMBULANCE) {
            LivingEntity patient = findNearestInjuredHuman(level, car, 9.5);
            if (patient != null) {
                car.setSirenOn(true);
                car.applyAiDrive(0.0F, car.getYRot(), false, true);
                if (now >= st.nextEmergencyActionAt) {
                    int healed = 0;
                    AABB emsBox = car.getBoundingBox().inflate(9.5, 3.0, 9.5);
                    for (LivingEntity wounded : level.getEntitiesOfClass(LivingEntity.class, emsBox,
                            e -> (e instanceof CityResident || e instanceof MilitarySoldier)
                                    && e.isAlive() && !BlacklightInfectionSystem.isInfected(e)
                                    && !(e instanceof MilitarySoldier ms && com.codex.blacklight.military.CasualtyRescueSystem.isDowned(ms))
                                    && e.getHealth() < e.getMaxHealth())) {
                        wounded.heal(2.0F);
                        level.sendParticles(ParticleTypes.HEART, wounded.getX(), wounded.getY() + 1.8, wounded.getZ(),
                                2, 0.25, 0.2, 0.25, 0.02);
                        if (++healed >= 3) break;
                    }
                    if (healed == 0 && tier == 0) {
                        car.setSirenOn(false);
                    }
                    st.nextEmergencyActionAt = now + 25L;
                }
                return true;
            } else if (car.sirenOn() && tier == 0 && findNearestInjuredHuman(level, car, 52.0) == null) {
                car.setSirenOn(false);
            }
        } else if (car.variant() == Variant.POLICE) {
            BlockPos incident = nearestThreat != null ? nearestThreat.blockPosition()
                    : findNearestIncident(level, car.blockPosition(), 20.0, now);
            if (incident != null && car.blockPosition().distSqr(incident) <= 22 * 22
                    && car.blockPosition().distSqr(incident) >= 6 * 6) {
                car.setSirenOn(true);
                car.setHazardState(CivilianVehicle.HAZARD_PANIC);
                car.applyAiDrive(0.0F, car.getYRot(), false, true);
                if (nearestThreat != null && car.driver() instanceof MilitarySoldier officer
                        && Math.abs(car.forwardSpeed()) < 0.08F) {
                    officer.stopRiding();
                    double sideRad = Math.toRadians(car.getYRot() + 90.0F);
                    Vec3 exit = car.findSafeExitPos(level, new Vec3(-Math.sin(sideRad), 0.0, Math.cos(sideRad)), 2.2);
                    officer.setPos(exit.x, exit.y, exit.z);
                    officer.setTarget(nearestThreat);
                }
                return true;
            }
        }
        return false;
    }

    /** Lets player-driven civilian vehicles experience authentic Military / Police checkpoint screening & breach alerts. */
    private static void tickPlayerCheckpointScreening(
            ServerLevel level, CivilianVehicle car, ServerPlayer sp, RouteState st,
            int tier, boolean curfew, long now) {
        if (now < st.checkpointClearedUntil) return;
        double rad = Math.toRadians(car.getYRot());
        double fx = -Math.sin(rad), fz = Math.cos(rad);
        CheckpointContact cp = findMannedCheckpointAhead(level, car.position(), fx, fz, 17.0);
        if (cp == null) {
            st.checkpointQueueStart = -1L;
            return;
        }
        boolean priority = car.variant().emergency || car.variant() == Variant.EVAC_BUS;
        boolean officer = CommandAccess.wearingOfficer(sp);
        CheckpointDecision decision = UrbanDrivingLogic.evaluateCheckpoint(
                priority, hasInfectedPassenger(car), car.breachProgress() > 0, tier, curfew, officer);

        for (MilitarySoldier guard : cp.guards()) {
            if (guard.getTarget() == null) {
                guard.getLookControl().setLookAt(car.getX(), car.getY() + 1.1, car.getZ());
            }
        }

        if (decision == CheckpointDecision.PRIORITY_PASS) {
            st.checkpointClearedUntil = now + 240L;
            st.checkpointQueueStart = -1L;
            if (now >= st.lastCheckpointMsgAt + 60L) {
                sp.displayClientMessage(Component.translatable("message.blacklight.checkpoint.priority"), true);
                level.sendParticles(ParticleTypes.HAPPY_VILLAGER, cp.center().getX() + 0.5, cp.center().getY() + 2.2,
                        cp.center().getZ() + 0.5, 5, 0.6, 0.3, 0.6, 0.02);
                st.lastCheckpointMsgAt = now;
            }
            return;
        }

        float absSpd = Math.abs(car.forwardSpeed());
        if (absSpd >= 0.14F) {
            // Reset queued inspection whenever moving above stop threshold; flag unauthorized pass right at the gate
            st.checkpointQueueStart = -1L;
            if (cp.distSq() <= 8.5 * 8.5) {
                st.checkpointClearedUntil = now + 120L;
                if (now >= st.lastCheckpointMsgAt + 40L) {
                    sp.displayClientMessage(Component.translatable("message.blacklight.checkpoint.run_warning"), true);
                    level.playSound(null, cp.center(), VehicleSounds.event("checkpoint_alarm"), SoundSource.HOSTILE, 1.15F, 1.0F);
                    WardSimLedger.get(level).addHeat(cp.center(), 16, now);
                    reportCivicIncident(level, cp.center());
                    if (!sp.isCreative() && !sp.isSpectator() && hasInfectedPassenger(car)) {
                        com.codex.blacklight.disguise.DisguiseSystem.detectedByScanner(sp);
                        int alerted = 0;
                        for (MilitarySoldier guard : cp.guards()) {
                            if (guard.getTarget() == null) {
                                guard.setTarget(sp);
                                if (++alerted >= 3) break;
                            }
                        }
                    }
                    st.lastCheckpointMsgAt = now;
                }
            }
            return;
        }

        if (st.checkpointQueueStart < 0L) {
            st.checkpointQueueStart = now;
            if (now >= st.lastCheckpointMsgAt + 40L) {
                sp.displayClientMessage(Component.translatable("message.blacklight.checkpoint.inspecting"), true);
                st.lastCheckpointMsgAt = now;
            }
        }
        long waited = now - st.checkpointQueueStart;
        if (waited >= 35L) {
            st.checkpointQueueStart = -1L;
            if (decision == CheckpointDecision.TURN_BACK) {
                st.checkpointClearedUntil = now + 80L;
                sp.displayClientMessage(Component.translatable("message.blacklight.checkpoint.turn_back"), true);
                level.playSound(null, cp.center(), VehicleSounds.event("civ_horn_car"), SoundSource.NEUTRAL, 0.9F, 0.85F);
            } else if (decision == CheckpointDecision.BREACH_ALARM) {
                st.checkpointClearedUntil = now + 80L;
                sp.displayClientMessage(Component.translatable("message.blacklight.checkpoint.bio_detected"), true);
                level.playSound(null, cp.center(), VehicleSounds.event("checkpoint_alarm"), SoundSource.HOSTILE, 1.15F, 1.05F);
                WardSimLedger.get(level).addHeat(cp.center(), 16, now);
                reportCivicIncident(level, cp.center());
                if (!sp.isCreative() && !sp.isSpectator()) {
                    com.codex.blacklight.disguise.DisguiseSystem.detectedByScanner(sp);
                    int alerted = 0;
                    for (MilitarySoldier guard : cp.guards()) {
                        if (guard.getTarget() == null) {
                            guard.setTarget(sp);
                            if (++alerted >= 3) break;
                        }
                    }
                }
            } else {
                st.checkpointClearedUntil = now + 260L;
                sp.displayClientMessage(Component.translatable("message.blacklight.checkpoint.cleared"), true);
                level.sendParticles(ParticleTypes.HAPPY_VILLAGER, cp.center().getX() + 0.5, cp.center().getY() + 2.2,
                        cp.center().getZ() + 0.5, 6, 0.6, 0.3, 0.6, 0.02);
                level.playSound(null, cp.center(), VehicleSounds.event("checkpoint_clear"), SoundSource.NEUTRAL, 0.85F, 1.0F);
            }
            st.lastCheckpointMsgAt = now;
        }
    }

    /** Finds a manned MilitaryConstructionSystem checkpoint or CrisisDistrict cordon directly ahead in our road corridor. */
    private static CheckpointContact findMannedCheckpointAhead(
            ServerLevel level, Vec3 pos, double fx, double fz, double maxRange) {
        double maxSq = maxRange * maxRange;
        double rx = -fz, rz = fx;
        BlockPos bestCenter = null;
        double bestSq = maxSq;

        var mcs = MilitaryConstructionSystem.getIfPresent(level);
        if (mcs != null) {
            for (var site : mcs.allSites()) {
                if ((site.kind != BlueprintKind.CHECKPOINT_LINE && site.kind != BlueprintKind.BLACKWATCH_OUTPOST)
                        || site.percentComplete() < 65) {
                    continue;
                }
                BlockPos c = site.center();
                double dx = (c.getX() + 0.5) - pos.x;
                double dz = (c.getZ() + 0.5) - pos.z;
                double d2 = dx * dx + dz * dz;
                if (d2 >= bestSq || d2 < 2.5 * 2.5) continue;
                double forwardProj = dx * fx + dz * fz;
                double lateralProj = Math.abs(dx * rx + dz * rz);
                if (forwardProj < 2.0 || lateralProj > 6.5) continue;
                bestSq = d2;
                bestCenter = c;
            }
        }
        if (bestCenter == null && CrisisDistrict.lab(level.dimension())) {
            var ward = CrisisDistrict.get(level).known(BlockPos.containing(pos));
            if (ward != null && ward.stage >= 2 && ward.cordon != null && ward.street.inspector(level, ward)) {
                BlockPos c = ward.cordon;
                double dx = (c.getX() + 0.5) - pos.x;
                double dz = (c.getZ() + 0.5) - pos.z;
                double d2 = dx * dx + dz * dz;
                double forwardProj = dx * fx + dz * fz;
                double lateralProj = Math.abs(dx * rx + dz * rz);
                if (d2 < bestSq && d2 >= 2.5 * 2.5 && forwardProj >= 2.0 && lateralProj <= 6.5) {
                    bestSq = d2;
                    bestCenter = c;
                }
            }
        }
        if (bestCenter == null) return null;

        AABB guardBox = new AABB(bestCenter).inflate(15.0, 5.0, 15.0);
        var guards = level.getEntitiesOfClass(MilitarySoldier.class, guardBox,
                s -> s.isAlive() && s.tacticsAvailable() && !s.isTrafficCrew() && !BlacklightInfectionSystem.isInfected(s));
        if (guards.isEmpty()) return null;
        return new CheckpointContact(bestCenter, guards, bestSq);
    }

    private static boolean hasInfectedPassenger(CivilianVehicle car) {
        for (Entity p : car.getPassengers()) {
            if (p instanceof ServerPlayer sp) {
                // Only accepted human/military/blackwatch disguises pass visual military checkpoint inspection!
                if (BlacklightInfectionSystem.isInfected(sp)) {
                    boolean humanAccepted = com.codex.blacklight.disguise.DisguiseSystem.acceptedIdentity(sp);
                    if (humanAccepted) {
                        String fam = sp.getData(com.codex.blacklight.registry.ModAttachments.DISGUISE_IDENTITY).family();
                        humanAccepted = fam.equals("blackwatch") || fam.equals("military") || fam.equals("civilian");
                    }
                    if (!humanAccepted) return true;
                }
            } else if (p instanceof LivingEntity living && BlacklightInfectionSystem.isInfected(living)) {
                return true;
            }
        }
        return false;
    }

    private static CivilianVehicle findNearestBurningWreck(List<CivilianVehicle> cars, CivilianVehicle self, double maxRange) {
        CivilianVehicle best = null;
        double bestSq = maxRange * maxRange;
        for (var other : cars) {
            if (other == self || other.isRemoved() || !other.isBurningWreck()) continue;
            double d2 = other.distanceToSqr(self);
            if (d2 < bestSq) {
                bestSq = d2;
                best = other;
            }
        }
        return best;
    }

    private static LivingEntity findNearestInjuredHuman(ServerLevel level, CivilianVehicle self, double maxRange) {
        AABB box = self.getBoundingBox().inflate(maxRange, 3.0, maxRange);
        LivingEntity best = null;
        double bestSq = maxRange * maxRange;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, box,
                m -> (m instanceof CityResident || m instanceof MilitarySoldier)
                        && m.isAlive() && !m.isPassenger() && !BlacklightInfectionSystem.isInfected(m)
                        && !(m instanceof MilitarySoldier ms && com.codex.blacklight.military.CasualtyRescueSystem.isDowned(ms))
                        && m.getHealth() < m.getMaxHealth() - 0.5F)) {
            double d2 = e.distanceToSqr(self);
            if (d2 < bestSq) {
                bestSq = d2;
                best = e;
            }
        }
        return best;
    }

    private static boolean shouldYieldToNearbySiren(
            List<CivilianVehicle> cars, CivilianVehicle self, TrafficRegime regime, double fx, double fz) {
        boolean selfSiren = self.variant().emergency && self.sirenOn();
        if (selfSiren || regime == TrafficRegime.OUTBREAK_PANIC) return false;
        for (var other : cars) {
            if (other == self || other.isRemoved() || other.isWrecked()
                    || !other.variant().emergency || !other.sirenOn()) {
                continue;
            }
            double d2 = other.distanceToSqr(self);
            if (d2 > 20.0 * 20.0) continue;
            double oRad = Math.toRadians(other.getYRot());
            double ofx = -Math.sin(oRad), ofz = Math.cos(oRad);
            double headingDot = fx * ofx + fz * ofz;
            // Yield when siren is approaching from behind or matching our corridor
            double relX = self.getX() - other.getX();
            double relZ = self.getZ() - other.getZ();
            boolean sirenBehind = (relX * ofx + relZ * ofz) > -2.0;
            if (sirenBehind && UrbanDrivingLogic.shouldYieldToSiren(false, regime, d2, headingDot)) {
                return true;
            }
        }
        return false;
    }

    /**
     * True only at genuine 4-way street intersections flanked by urban blocks (never mid-block on divided boulevards):
     * requires unbroken road continuity across [-5..+5] tiles along BOTH X and Z AND at least 2 non-road block corners.
     */
    private static boolean isRoadIntersection(BlockPos pos) {
        int rx = Math.floorDiv(pos.getX(), 4);
        int rz = Math.floorDiv(pos.getZ(), 4);
        if (rx < 5 || rz < 5 || rx >= ReliefRoads.W - 5 || rz >= ReliefRoads.H - 5) return false;
        byte[] roads = ReliefRoads.rawRoads();
        for (int d = -5; d <= 5; d++) {
            if (roads[rz * ReliefRoads.W + (rx + d)] == 0) return false;
            if (roads[(rz + d) * ReliefRoads.W + rx] == 0) return false;
        }
        int cornerBlocks = 0;
        if (roads[(rz - 4) * ReliefRoads.W + (rx - 4)] == 0) cornerBlocks++;
        if (roads[(rz - 4) * ReliefRoads.W + (rx + 4)] == 0) cornerBlocks++;
        if (roads[(rz + 4) * ReliefRoads.W + (rx - 4)] == 0) cornerBlocks++;
        if (roads[(rz + 4) * ReliefRoads.W + (rx + 4)] == 0) cornerBlocks++;
        return cornerBlocks >= 2;
    }

    /** Smoothly steers an AI car onto the right-hand lane centerline of the current Futian avenue without cross-street crosstalk. */
    private static float computeLaneCorrectedYaw(Vec3 pos, float baseCardinalYaw) {
        double rad = Math.toRadians(baseCardinalYaw);
        double fxVec = -Math.sin(rad);
        double fzVec = Math.cos(rad);
        // Right vector for MC yaw (yaw=0 -> +Z forward, -X right)
        double rxVec = -Math.cos(rad);
        double rzVec = -Math.sin(rad);
        int tileX = Math.floorDiv(Mth.floor(pos.x), 4);
        int tileZ = Math.floorDiv(Mth.floor(pos.z), 4);
        int stepFx = (int) Math.round(fxVec);
        int stepFz = (int) Math.round(fzVec);
        int stepRx = (int) Math.round(rxVec);
        int stepRz = (int) Math.round(rzVec);
        // Only count lateral tiles that ALSO continue parallel along our avenue (ignores perpendicular T-junctions!)
        int leftTiles = countParallelRoadTiles(tileX, tileZ, -stepRx, -stepRz, stepFx, stepFz, 3);
        int rightTiles = countParallelRoadTiles(tileX, tileZ, stepRx, stepRz, stepFx, stepFz, 3);
        double desiredRightOffset = UrbanDrivingLogic.computeRightLaneOffset(leftTiles, rightTiles);

        double tileCenterX = tileX * 4.0 + 2.0;
        double tileCenterZ = tileZ * 4.0 + 2.0;
        // Verify the desired lane point is strictly on a road tile so cars NEVER steer onto sidewalks/buildings
        double targetX = tileCenterX + rxVec * desiredRightOffset;
        double targetZ = tileCenterZ + rzVec * desiredRightOffset;
        if (!isRoadBlock(BlockPos.containing(targetX, pos.y, targetZ))) {
            return baseCardinalYaw;
        }
        double currentRightPos = (pos.x - tileCenterX) * rxVec + (pos.z - tileCenterZ) * rzVec;
        double lateralErr = desiredRightOffset - currentRightPos;
        float yawAdjust = Mth.clamp((float) (lateralErr * 6.0), -20.0F, 20.0F);
        return Mth.wrapDegrees(baseCardinalYaw + yawAdjust);
    }

    private static float computeRightCurbBiasedYaw(Vec3 pos, float baseYaw, double extraRightBlocks) {
        return Mth.wrapDegrees(computeLaneCorrectedYaw(pos, baseYaw) + (float) Mth.clamp(extraRightBlocks * 8.0, 0.0, 16.0));
    }

    private static int countParallelRoadTiles(int tx, int tz, int latDx, int latDz, int fwdDx, int fwdDz, int maxSteps) {
        if (latDx == 0 && latDz == 0) return 0;
        byte[] roads = ReliefRoads.rawRoads();
        int count = 0;
        for (int s = 1; s <= maxSteps; s++) {
            int nx = tx + latDx * s;
            int nz = tz + latDz * s;
            if (nx < 1 || nz < 1 || nx >= ReliefRoads.W - 1 || nz >= ReliefRoads.H - 1) break;
            if (roads[nz * ReliefRoads.W + nx] == 0) break;
            // Must continue both ahead and behind along our travel axis to qualify as a parallel avenue lane
            int ax = nx + fwdDx, az = nz + fwdDz;
            int bx = nx - fwdDx, bz = nz - fwdDz;
            if (roads[az * ReliefRoads.W + ax] == 0 || roads[bz * ReliefRoads.W + bx] == 0) break;
            count++;
        }
        return count;
    }

    private static void tickZombieCarBreaches(ServerLevel level, long now) {
        var cars = CivilianVehicle.activeIn(level);
        if (cars.isEmpty()) return;

        for (var car : cars) {
            if (car.isRemoved() || car.isWrecked() || car.getPassengers().isEmpty()) continue;
            if (Math.abs(car.forwardSpeed()) >= 0.24F) continue;
            if (car.getPassengers().stream().allMatch(e -> e instanceof Player p && (p.isCreative() || p.isSpectator()))) {
                continue;
            }

            AABB swarmArea = car.getBoundingBox().inflate(13.0, 4.0, 13.0);
            var attackers = level.getEntitiesOfClass(Mob.class, swarmArea,
                    m -> (m instanceof BlacklightCommonInfected || m instanceof BlacklightHunter)
                            && m.isAlive() && !m.isRemoved() && !m.isNoAi() && !m.isPassenger()
                            && !BodyPileClimbSystem.isClingingAny(m)
                            && !ConsumeControl.ownsMotion(m) && !ImpactControl.stunned(m));
            if (attackers.isEmpty()) continue;

            int swarming = 0;
            for (var mob : attackers) {
                if (car.isWrecked() || car.getPassengers().isEmpty()) break;
                if (SwarmController.bound(mob)) {
                    boolean permittedPassenger = false;
                    boolean protectedPlayer = false;
                    for (Entity rider : car.getPassengers()) {
                        if (rider instanceof ServerPlayer sp && !SwarmController.permits(mob, sp)) {
                            protectedPlayer = true;
                            break;
                        }
                        if (rider instanceof LivingEntity living && SwarmController.permits(mob, living)) {
                            permittedPassenger = true;
                        }
                    }
                    if (protectedPlayer || !permittedPassenger) continue;
                }
                double reach = Math.max(3.4, car.variant().bodyLength * car.displayScale() * 0.56);
                double distSq = mob.distanceToSqr(car);
                if (distSq <= reach * reach) {
                    car.applyZombieBreach(mob);
                    reportCivicIncident(level, car.blockPosition());
                    if (++swarming >= 4) break;
                } else if (swarming < 5) {
                    mob.getNavigation().moveTo(car.getX(), car.getY(), car.getZ(), 1.25);
                    swarming++;
                }
            }
        }
    }

    private static void maintainUrbanTraffic(ServerLevel level, long now) {
        var routes = ROUTES.get(level);
        if (routes != null && !routes.isEmpty()) {
            routes.keySet().removeIf(id -> !(level.getEntity(id) instanceof CivilianVehicle cv) || cv.isRemoved() || cv.isWrecked());
        }

        var active = CivilianVehicle.activeIn(level);
        int liveDimCount = (int) active.stream().filter(c -> !c.isWrecked()).count();
        int wreckCount = active.size() - liveDimCount;
        // Retire orphaned dismounted traffic-crew police officers far from players (defer discard past iteration!)
        int activeTrafficCops = 0;
        List<net.minecraft.world.entity.Entity> orphanedCops = null;
        for (var e : level.getAllEntities()) {
            if (isTrafficSoldier(e) && e.isAlive()) {
                if (!e.isPassenger() && level.getNearestPlayer(e, 64.0) == null) {
                    if (orphanedCops == null) orphanedCops = new ArrayList<>();
                    orphanedCops.add(e);
                } else {
                    activeTrafficCops++;
                }
            }
        }
        if (orphanedCops != null) {
            orphanedCops.forEach(net.minecraft.world.entity.Entity::discard);
        }
        // R14 M4: Archive & dehydrate excess hydrated wrecks via PersistentDisasterSiteLedger — NEVER delete disaster records!
        if (wreckCount > MAX_WRECKS_PER_DIM) {
            PersistentDisasterSiteLedger.get(level).dehydrateExcessWrecks(level);
            active = CivilianVehicle.activeIn(level);
            liveDimCount = (int) active.stream().filter(c -> !c.isWrecked()).count();
            wreckCount = active.size() - liveDimCount;
        }
        if (liveDimCount >= MAX_CARS_PER_DIM) return;
        boolean raining = level.isRaining();

        for (ServerPlayer player : level.players()) {
            if (!player.isAlive() || player.isSpectator()) continue;
            BlockPos pPos = player.blockPosition();
            if (!FutianMap.inside(pPos.getX(), pPos.getZ())) continue;

            long nearCount = active.stream().filter(c -> !c.isWrecked() && c.distanceToSqr(player) <= 104.0 * 104.0).count();
            int tier = localDisasterTier(level, pPos);
            int baseTarget = UrbanDrivingLogic.targetTrafficCount(level.getDayTime(), raining, tier, MAX_CARS_PER_PLAYER);
            int targetCount = Mth.clamp((int) Math.round(baseTarget * CityConfig.trafficDensityScale()), 2, MAX_CARS_PER_DIM);
            if (nearCount >= targetCount) continue;

            int toSpawn = Math.min(3, targetCount - (int) nearCount);
            List<BlockPos> roadCandidates = collectNearbyRoadCandidates(level, pPos, 20, 92);
            if (roadCandidates.isEmpty()) continue;
            for (int i = roadCandidates.size() - 1; i > 0; i--) {
                int j = level.random.nextInt(i + 1);
                Collections.swap(roadCandidates, i, j);
            }
            for (BlockPos roadPos : roadCandidates) {
                if (toSpawn <= 0 || liveDimCount >= MAX_CARS_PER_DIM) break;
                Variant variant = pickTrafficVariant(tier, level.random.nextInt(100));
                if (variant == Variant.POLICE && activeTrafficCops >= 4) {
                    variant = Variant.SEDAN;
                }
                float yaw = defaultRoadYaw(roadPos, level.random.nextBoolean());
                BlockPos lanePos = shiftSpawnToRightLane(roadPos, yaw);
                BlockPos spawnSurface = CivilianVehicle.findSpawnSurface(level, lanePos.getX(), lanePos.getZ(), lanePos.getY(), variant);
                if (spawnSurface == null) {
                    spawnSurface = CivilianVehicle.findSpawnSurface(level, roadPos.getX(), roadPos.getZ(), roadPos.getY(), variant);
                    if (spawnSurface == null) continue;
                }

                var wreckLedger = PersistentDisasterSiteLedger.getIfPresent(level);
                boolean roomForAmbientWreck = wreckLedger == null
                        || (wreckLedger.totalSites() < 360 && wreckLedger.countSitesNear(spawnSurface.getX(), spawnSurface.getZ(), 48.0) < 2);
                boolean spawnWreck = roomForAmbientWreck && wreckCount < MAX_WRECKS_PER_DIM && tier >= 4 && level.random.nextFloat() < 0.18F && !variant.emergency;
                var car = spawnVehicleWithCrew(level, spawnSurface, variant, yaw, tier, spawnWreck, true);
                if (car != null) {
                    active = new ArrayList<>(active);
                    active.add(car);
                    if (spawnWreck) wreckCount++;
                    else {
                        liveDimCount++;
                        if (variant == Variant.POLICE) activeTrafficCops++;
                    }
                    toSpawn--;
                }
            }
        }
    }

    /** Places newly spawned AI vehicles directly into their right-hand lane so opposing flows never clash. */
    private static BlockPos shiftSpawnToRightLane(BlockPos roadPos, float yaw) {
        double rad = Math.toRadians(yaw);
        double fxVec = -Math.sin(rad);
        double fzVec = Math.cos(rad);
        double rxVec = -Math.cos(rad);
        double rzVec = -Math.sin(rad);
        int tileX = Math.floorDiv(roadPos.getX(), 4);
        int tileZ = Math.floorDiv(roadPos.getZ(), 4);
        int stepFx = (int) Math.round(fxVec);
        int stepFz = (int) Math.round(fzVec);
        int stepRx = (int) Math.round(rxVec);
        int stepRz = (int) Math.round(rzVec);
        int leftTiles = countParallelRoadTiles(tileX, tileZ, -stepRx, -stepRz, stepFx, stepFz, 3);
        int rightTiles = countParallelRoadTiles(tileX, tileZ, stepRx, stepRz, stepFx, stepFz, 3);
        double offset = UrbanDrivingLogic.computeRightLaneOffset(leftTiles, rightTiles);
        int sx = Mth.floor(tileX * 4.0 + 2.0 + rxVec * offset);
        int sz = Mth.floor(tileZ * 4.0 + 2.0 + rzVec * offset);
        BlockPos shifted = new BlockPos(sx, roadPos.getY(), sz);
        return FutianMap.inside(sx, sz) && isRoadBlock(shifted) ? shifted : roadPos;
    }

    /** Directly scans all 4 quadrants of baked ReliefRoads tiles in [minDist..maxDist] (stride 4) with zero directional bias. */
    private static List<BlockPos> collectNearbyRoadCandidates(ServerLevel level, BlockPos center, int minDist, int maxDist) {
        List<BlockPos> out = new ArrayList<>(64);
        int minSq = minDist * minDist;
        int maxSq = maxDist * maxDist;
        int baseX = Math.floorDiv(center.getX(), 4) * 4 + 2;
        int baseZ = Math.floorDiv(center.getZ(), 4) * 4 + 2;
        for (int dx = -maxDist; dx <= maxDist; dx += 4) {
            for (int dz = -maxDist; dz <= maxDist; dz += 4) {
                int d2 = dx * dx + dz * dz;
                if (d2 < minSq || d2 > maxSq) continue;
                int rx = baseX + dx;
                int rz = baseZ + dz;
                if (!FutianMap.inside(rx, rz)) continue;
                BlockPos p = new BlockPos(rx, 64, rz);
                if (!isRoadBlock(p) || !level.hasChunkAt(p) || !level.isPositionEntityTicking(p)) continue;
                out.add(p);
            }
        }
        return out;
    }

    /**
     * Creative+OP instant WWZ Philadelphia Traffic Catastrophe director command (`/blacklightcity disaster`):
     * widens arterial lookup to 96m and walks connected ReliefRoads tiles around bends/intersections.
     */
    public static int stageInstantDisaster(ServerLevel level, ServerPlayer player) {
        BlockPos origin = player.blockPosition();
        if (!FutianMap.inside(origin.getX(), origin.getZ())) {
            return 0;
        }
        BlockPos roadAnchor = findNearestRoad(level, origin, 96);
        if (roadAnchor == null) {
            return 0;
        }
        int existing = (int) CivilianVehicle.activeIn(level).stream().filter(c -> !c.isWrecked()).count();
        int room = Math.max(0, MAX_CARS_PER_DIM - existing);
        if (room <= 0) return 0;

        Variant[] prioritized = {
                Variant.EVAC_BUS, Variant.FIRE_TRUCK, Variant.AMBULANCE,
                Variant.POLICE, Variant.TAXI, Variant.SEDAN, Variant.SEDAN
        };
        int want = Math.min(prioritized.length, room);
        List<BlockPos> roadSlots = walkRoadChain(level, roadAnchor, want, 7.2);
        if (roadSlots.size() < want) {
            List<BlockPos> tighter = walkRoadChain(level, roadAnchor, want, 5.6);
            if (tighter.size() > roadSlots.size()) {
                roadSlots = tighter;
            }
        }
        // Fallback for cul-de-sacs / plaza turnarounds disconnected from main avenue in 4-neighbor ReliefRoads BFS:
        if (roadSlots.size() < want) {
            List<BlockPos> nearby = collectNearbyRoadCandidates(level, origin, 4, 68);
            nearby.sort(java.util.Comparator.comparingDouble(p -> p.distSqr(origin)));
            double minSq = 5.6 * 5.6;
            for (BlockPos cand : nearby) {
                if (roadSlots.size() >= want) break;
                BlockPos surface = CivilianVehicle.findSpawnSurface(level, cand.getX(), cand.getZ(), 64);
                if (surface == null) continue;
                boolean farEnough = true;
                for (BlockPos chosen : roadSlots) {
                    if (chosen.distSqr(surface) < minSq) {
                        farEnough = false;
                        break;
                    }
                }
                if (farEnough) {
                    roadSlots.add(surface);
                }
            }
        }
        List<CivilianVehicle> spawnedCars = new ArrayList<>();
        // Prefer open-sky road slots for tall municipal vehicles (Evac Bus / Fire Truck / Ambulance)
        // so they never clip underneath low stone-brick overpasses!
        List<BlockPos> orderedSlots = new ArrayList<>(roadSlots);
        orderedSlots.sort((a, b) -> Boolean.compare(level.canSeeSky(b.above(2)), level.canSeeSky(a.above(2))));
        for (int i = 0; i < orderedSlots.size() && i < prioritized.length; i++) {
            BlockPos spawnPos = orderedSlots.get(i);
            Variant chosen = prioritized[i];
            if (!CivilianVehicle.canSpawnAt(level, spawnPos, chosen)) {
                chosen = (i % 2 == 0) ? Variant.SEDAN : Variant.TAXI;
                if (!CivilianVehicle.canSpawnAt(level, spawnPos, chosen)) {
                    continue;
                }
            }
            float baseYaw = defaultRoadYaw(spawnPos, false);
            float jitterYaw = baseYaw + ((i == 1 || i == 6) ? 22.0F : (i == 2 ? -18.0F : 0.0F));
            boolean wreck = (i == orderedSlots.size() - 1 || i == 6);
            var car = spawnVehicleWithCrew(level, spawnPos, chosen, jitterYaw, 5, wreck, true);
            if (car != null) {
                if (!wreck) car.setHazardState(CivilianVehicle.HAZARD_JAMMED);
                spawnedCars.add(car);
            }
        }
        if (spawnedCars.isEmpty()) return 0;

        int hordeGoal = 14;
        for (int j = 0; j < hordeGoal; j++) {
            CivilianVehicle anchorCar = spawnedCars.get(j % spawnedCars.size());
            double ang = (Math.PI * 2.0 * (j / (double) spawnedCars.size())) + (j % 2 == 0 ? 0.85 : -0.85);
            double dist = 2.6 + (j % 3) * 0.9;
            int mx = Mth.floor(anchorCar.getX() + Math.cos(ang) * dist);
            int mz = Mth.floor(anchorCar.getZ() + Math.sin(ang) * dist);
            BlockPos groundPos = null;
            int refY = anchorCar.getBlockY();
            for (int dy : new int[]{0, 1, -1}) {
                BlockPos cand = new BlockPos(mx, refY + dy, mz);
                if (FutianMap.inside(mx, mz) && level.hasChunkAt(cand)
                        && level.getWorldBorder().isWithinBounds(cand) && !level.isOutsideBuildHeight(cand)
                        && !level.getBlockState(cand.below()).getCollisionShape(level, cand.below()).isEmpty()
                        && level.getBlockState(cand).getCollisionShape(level, cand).isEmpty()) {
                    groundPos = cand;
                    break;
                }
            }
            if (groundPos == null) continue;
            Mob m = (j < 2 ? ModEntities.BLACKLIGHT_HUNTER.get() : ModEntities.COMMON_INFECTED.get()).create(level);
            if (m != null) {
                m.moveTo(groundPos.getX() + 0.5, groundPos.getY(), groundPos.getZ() + 0.5, anchorCar.getYRot(), 0.0F);
                if (level.noCollision(m)) level.addFreshEntity(m);
            }
        }
        return spawnedCars.size();
    }

    /** Walks connected ReliefRoads tiles starting from {@code anchor}, probing surface Y=63..67 and curb nudges. */
    private static List<BlockPos> walkRoadChain(ServerLevel level, BlockPos anchor, int maxSlots, double minSpacing) {
        List<BlockPos> slots = new ArrayList<>();
        if (maxSlots <= 0) return slots;
        int startRx = Math.floorDiv(anchor.getX(), 4);
        int startRz = Math.floorDiv(anchor.getZ(), 4);
        List<Integer> queue = new ArrayList<>();
        Set<Integer> visited = new HashSet<>();
        int startIdx = startRz * ReliefRoads.W + startRx;
        queue.add(startIdx);
        visited.add(startIdx);
        int head = 0;
        double minSq = minSpacing * minSpacing;
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        int[][] nudges = {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        while (head < queue.size() && slots.size() < maxSlots && visited.size() < 480) {
            int cur = queue.get(head++);
            int rx = cur % ReliefRoads.W;
            int rz = cur / ReliefRoads.W;
            int cx = rx * 4 + 2;
            int cz = rz * 4 + 2;
            BlockPos probeBase = new BlockPos(cx, 64, cz);
            if (!FutianMap.inside(cx, cz) || !level.hasChunkAt(probeBase)) continue;
            if (level.isPositionEntityTicking(probeBase)) {
                for (int[] nudge : nudges) {
                    BlockPos surface = CivilianVehicle.findSpawnSurface(level, cx + nudge[0], cz + nudge[1], 64);
                    if (surface == null) continue;
                    boolean farEnough = true;
                    for (BlockPos chosen : slots) {
                        if (chosen.distSqr(surface) < minSq) {
                            farEnough = false;
                            break;
                        }
                    }
                    if (farEnough) {
                        slots.add(surface);
                        break;
                    }
                }
            }
            for (int[] d : dirs) {
                int nx = rx + d[0];
                int nz = rz + d[1];
                if (nx < 0 || nz < 0 || nx >= ReliefRoads.W || nz >= ReliefRoads.H) continue;
                int nIdx = nz * ReliefRoads.W + nx;
                if (visited.contains(nIdx) || ReliefRoads.rawRoads()[nIdx] == 0) continue;
                visited.add(nIdx);
                queue.add(nIdx);
            }
        }
        return slots;
    }

    public static CivilianVehicle spawnVehicleWithCrew(ServerLevel level, BlockPos pos, Variant variant,
                                                       float yaw, int tier, boolean asWreck, boolean managed) {
        if (!level.hasChunkAt(pos) || !level.getWorldBorder().isWithinBounds(pos)) return null;
        var car = ModEntities.CIVILIAN_VEHICLE.get().create(level);
        if (car == null) return null;
        car.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, yaw, 0.0F);
        car.configure(variant, level.random.nextInt(5), variant.emergency && tier >= 1);
        car.setTrafficManaged(managed);
        if (!level.addFreshEntity(car)) return null;

        if (asWreck) {
            car.initializeAsWreck(level.random);
            return car;
        }
        if (tier >= 3 && !isSafeZone(level, pos, tier)) {
            car.setHazardState(CivilianVehicle.HAZARD_PANIC);
        }

        if (variant == Variant.POLICE) {
            MilitarySoldier officer = ModEntities.MILITARY_SOLDIER.get().create(level);
            if (officer != null) {
                officer.moveTo(car.getX(), car.getY(), car.getZ(), yaw, 0.0F);
                officer.setCivicUniform(1);
                officer.setAutomaticUnitJoin(false);
                officer.setTrafficCrew(true);
                if (level.addFreshEntity(officer)) {
                    officer.startRiding(car, true);
                    return car;
                }
            }
        }
        int crewCount = variant == Variant.EVAC_BUS ? 4 : (variant == Variant.TAXI ? 2 : 1);
        boolean markStadiumEvacuees = MilitaryConstructionSystem.isFutianTheater(level)
                && shouldBusEvacuateToStadium(variant == Variant.EVAC_BUS, tier);
        for (int i = 0; i < crewCount; i++) {
            CityResident resident = ModEntities.CITY_RESIDENT.get().create(level);
            if (resident == null) break;
            resident.moveTo(car.getX(), car.getY(), car.getZ(), yaw, 0.0F);
            resident.getPersistentData().putBoolean(TAG_TRAFFIC_CREW, true);
            if (markStadiumEvacuees && i > 0) {
                resident.getPersistentData().putBoolean(TAG_STADIUM_EVACUEE, true);
            }
            if (level.addFreshEntity(resident)) {
                resident.startRiding(car, true);
            }
        }
        return car;
    }

    private static boolean isRoadBlock(BlockPos pos) {
        int rx = Math.floorDiv(pos.getX(), 4);
        int rz = Math.floorDiv(pos.getZ(), 4);
        if (rx < 0 || rz < 0 || rx >= ReliefRoads.W || rz >= ReliefRoads.H) return false;
        return ReliefRoads.rawRoads()[rz * ReliefRoads.W + rx] != 0;
    }

    private static float defaultRoadYaw(BlockPos pos, boolean reverse) {
        Direction.Axis axis = ReliefRoads.roadAxis(pos);
        if (axis == Direction.Axis.X) return reverse ? 90.0F : -90.0F;
        return reverse ? 180.0F : 0.0F;
    }

    private static float pickStadiumBusHeading(BlockPos pos, float currentYaw, RouteState st, long now) {
        if (st.cachedStadiumWaypoint == null || now >= st.nextStadiumRouteAt
                || pos.distSqr(st.cachedStadiumWaypoint) <= 10 * 10) {
            BlockPos step = ReliefRoads.nextStep(pos, STADIUM_DROPOFF, 28);
            st.cachedStadiumWaypoint = step != null ? step : STADIUM_DROPOFF;
            st.nextStadiumRouteAt = now + 100L;
        }
        BlockPos target = st.cachedStadiumWaypoint;
        double dx = target.getX() - pos.getX();
        double dz = target.getZ() - pos.getZ();
        if (dx * dx + dz * dz < 4.0) return currentYaw;
        float desiredYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float[] cardinals = {0.0F, 90.0F, 180.0F, -90.0F};
        float bestYaw = desiredYaw;
        double bestScore = -1e9;
        for (float yaw : cardinals) {
            double rad = Math.toRadians(yaw);
            int nx = pos.getX() + (int) Math.round(-Math.sin(rad) * 10.0);
            int nz = pos.getZ() + (int) Math.round(Math.cos(rad) * 10.0);
            BlockPos probe = new BlockPos(nx, pos.getY(), nz);
            if (!FutianMap.inside(nx, nz) || !isRoadBlock(probe)) continue;
            double align = 180.0 - Math.abs(Mth.wrapDegrees(yaw - desiredYaw));
            double turnPenalty = Math.abs(Mth.wrapDegrees(yaw - currentYaw)) * 0.15;
            double score = align - turnPenalty;
            if (score > bestScore) {
                bestScore = score;
                bestYaw = yaw;
            }
        }
        return bestYaw;
    }

    private static float pickRoadHeading(BlockPos pos, float currentYaw, Mob threat, boolean panic, BlockPos emergencyGoal) {
        float[] cardinals = {0.0F, 90.0F, 180.0F, -90.0F};
        float bestYaw = currentYaw;
        double bestScore = -1e9;
        for (float yaw : cardinals) {
            double rad = Math.toRadians(yaw);
            int nx = pos.getX() + (int) Math.round(-Math.sin(rad) * 10.0);
            int nz = pos.getZ() + (int) Math.round(Math.cos(rad) * 10.0);
            BlockPos probe = new BlockPos(nx, pos.getY(), nz);
            if (!FutianMap.inside(nx, nz) || !isRoadBlock(probe)) continue;
            double turnAbs = Math.abs(Mth.wrapDegrees(yaw - currentYaw));
            double score = 12.0 - turnAbs * 0.08;
            if (turnAbs > 150.0) score -= 8.0; // Discourage spontaneous U-turns on straight avenues
            if (panic && threat != null) {
                double distNow = pos.distToCenterSqr(threat.getX(), pos.getY(), threat.getZ());
                double distNext = probe.distToCenterSqr(threat.getX(), pos.getY(), threat.getZ());
                score += (distNext - distNow) * 0.04;
            } else if (emergencyGoal != null) {
                double distNow = pos.distSqr(emergencyGoal);
                double distNext = probe.distSqr(emergencyGoal);
                score += (distNow - distNext) * 0.035;
            }
            if (score > bestScore) {
                bestScore = score;
                bestYaw = yaw;
            }
        }
        return bestYaw;
    }

    public static BlockPos findNearestRoad(ServerLevel level, BlockPos origin, int radius) {
        BlockPos best = null;
        double bestSq = Double.MAX_VALUE;
        int baseX = Math.floorDiv(origin.getX(), 4) * 4 + 2;
        int baseZ = Math.floorDiv(origin.getZ(), 4) * 4 + 2;
        for (int dx = -radius; dx <= radius; dx += 4) {
            for (int dz = -radius; dz <= radius; dz += 4) {
                int x = baseX + dx;
                int z = baseZ + dz;
                if (!FutianMap.inside(x, z)) continue;
                BlockPos p = new BlockPos(x, 64, z);
                if (!isRoadBlock(p) || !level.hasChunkAt(p)) continue;
                double d2 = p.distSqr(origin);
                if (d2 < bestSq) {
                    bestSq = d2;
                    best = p;
                }
            }
        }
        return best;
    }
}
