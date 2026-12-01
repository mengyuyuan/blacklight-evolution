package com.codex.blacklight.city;

import com.codex.blacklight.combat.ConsumeControl;
import com.codex.blacklight.combat.ImpactControl;
import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.entity.BlacklightHunter;
import com.codex.blacklight.entity.CivilianVehicle;
import com.codex.blacklight.entity.CivilianVehicle.Variant;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.swarm.SwarmController;
import java.util.ArrayList;
import java.util.Collections;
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
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * Living Urban Traffic, Municipal Emergency Fleet & WWZ Philadelphia Traffic Catastrophe System:
 * - Spawns real CityResident-driven Sedans, Taxis, Evacuation Buses, Police Cruisers, Ambulances,
 *   and Fire Trucks along Futian's baked ReliefRoads network.
 * - Adapts seamlessly by crisis/ecology stage: calm ordered lanes -> flashing police/EMS response ->
 *   full WWZ outbreak traffic disaster (panic fleeing, frantic horns, arterial pile-ups, tilted wrecks).
 * - Orchestrates WWZ infected "Car Rip-Open (开盒车子搞人)" when zombies/Hunters surround stopped or
 *   jammed vehicles, smashing windows and dragging trapped drivers/passengers out onto the asphalt.
 */
@EventBusSubscriber(modid = "blacklight")
public final class UrbanTrafficDisasterSystem {
    public static final int MAX_CARS_PER_PLAYER = 10;
    public static final int MAX_CARS_PER_DIM = 22;
    public static final String TAG_TRAFFIC_CREW = "BlacklightTrafficResident";
    public static final String TAG_STADIUM_EVACUEE = "BlacklightStadiumEvacuee";
    public static final String TAG_STADIUM_SHELTERED = "BlacklightStadiumSheltered";
    public static final BlockPos STADIUM_DROPOFF = new BlockPos(CivicStadiumLayout.CX, 64, CivicStadiumLayout.SOUTH + 12);

    private static final class RouteState {
        float targetYaw;
        int stuckTicks;
        long nextHornAt;
        long nextReplanAt;
        long nextBoardCheckAt;
        long nextStadiumRouteAt;
        BlockPos cachedStadiumWaypoint;
        boolean evacuatingToStadium;

        RouteState(float targetYaw) {
            this.targetYaw = targetYaw;
        }
    }

    private static final Map<ServerLevel, Map<UUID, RouteState>> ROUTES = new WeakHashMap<>();

    private UrbanTrafficDisasterSystem() {}

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        ROUTES.clear();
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
        return level != null && (level.dimension() == CityTravel.CITY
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
            if (car.driver() instanceof Player) continue;
            if (!(car.driver() instanceof CityResident driver) || !driver.isAlive()) {
                continue;
            }

            var st = routes.computeIfAbsent(car.getUUID(), id -> new RouteState(car.getYRot()));
            int tier = localDisasterTier(level, car.blockPosition());
            boolean hasStadium = MilitaryConstructionSystem.isFutianTheater(level);
            boolean evacShuttle = hasStadium && shouldBusEvacuateToStadium(car.variant() == Variant.EVAC_BUS, tier);

            // Evacuation Bus -> Civic Stadium Refugee Camp pickup & drop-off loop (strictly traffic-evacuee isolated!)
            if (hasStadium && car.variant() == Variant.EVAC_BUS) {
                int evacueesAboard = 0;
                for (Entity passenger : car.getPassengers()) {
                    if (passenger instanceof CityResident r && r != driver
                            && r.getPersistentData().getBoolean(TAG_STADIUM_EVACUEE)) {
                        evacueesAboard++;
                    }
                }
                // Always finish unloading boarded evacuees even when the Stadium drop-off zone is GREEN / tier < 2!
                if (isAtStadiumDropoff(car.blockPosition()) && evacueesAboard > 0) {
                    car.applyAiDrive(0.0F, car.getYRot(), false);
                    double sideRad = Math.toRadians(car.getYRot() + 90.0F);
                    Vec3 sideDir = new Vec3(-Math.sin(sideRad), 0.0, Math.cos(sideRad));
                    int unloaded = 0;
                    for (Entity passenger : List.copyOf(car.getPassengers())) {
                        if (passenger instanceof CityResident refugee && refugee != driver
                                && refugee.getPersistentData().getBoolean(TAG_STADIUM_EVACUEE)) {
                            refugee.stopRiding();
                            refugee.getPersistentData().remove(TAG_STADIUM_EVACUEE);
                            refugee.getPersistentData().putBoolean(TAG_STADIUM_SHELTERED, true);
                            Vec3 drop = car.findSafeExitPos(level, sideDir, 2.3);
                            refugee.setPos(drop.x, drop.y, drop.z);
                            refugee.getNavigation().moveTo(CivicStadiumLayout.CX + 0.5, 64.0, CivicStadiumLayout.CZ + 0.5, 1.05);
                            unloaded++;
                        }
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
                    // Only rescue stranded dismounted traffic civilians (never abduct persistent Ward/Household/Camp residents!)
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
            boolean panic = nearestThreat != null || car.hazardState() >= CivilianVehicle.HAZARD_PANIC || tier >= 4;

            if (panic && car.variant().emergency && !car.sirenOn()) {
                car.setSirenOn(true);
            }

            double yawRad = Math.toRadians(car.getYRot());
            double fx = -Math.sin(yawRad), fz = Math.cos(yawRad);
            Vec3 probe = car.position().add(fx * 6.5, 0.5, fz * 6.5);
            AABB frontBox = new AABB(probe, probe).inflate(2.2, 1.3, 2.2);
            boolean vehicleAhead = !level.getEntitiesOfClass(CivilianVehicle.class, frontBox, c -> c != car && c.isAlive()).isEmpty()
                    || !level.getEntitiesOfClass(MilitaryVehicle.class, frontBox, v -> v.isAlive()).isEmpty();
            boolean pedestrianAhead = !panic && !level.getEntitiesOfClass(CityResident.class, frontBox,
                    r -> r.isAlive() && !car.hasPassenger(r)).isEmpty();

            BlockPos aheadRoad = BlockPos.containing(car.getX() + fx * 8.0, car.getY(), car.getZ() + fz * 8.0);
            boolean offRoadAhead = !FutianMap.inside(aheadRoad.getX(), aheadRoad.getZ()) || !isRoadBlock(aheadRoad);

            if (vehicleAhead || pedestrianAhead || offRoadAhead || car.horizontalCollision) {
                st.stuckTicks += 5;
                if (panic && now >= st.nextHornAt && level.random.nextFloat() < 0.55F) {
                    car.soundHorn();
                    st.nextHornAt = now + 28L + level.random.nextInt(32);
                }
                if (offRoadAhead || st.stuckTicks >= 20) {
                    st.targetYaw = st.evacuatingToStadium
                            ? pickStadiumBusHeading(car.blockPosition(), car.getYRot(), st, now)
                            : pickRoadHeading(car.blockPosition(), car.getYRot(), nearestThreat, panic);
                    st.stuckTicks = Math.min(st.stuckTicks, 30);
                }
                if (vehicleAhead) {
                    // Never clobber active HAZARD_BREACHING while zombies are pounding the doors!
                    if (car.breachProgress() <= 0) {
                        car.setHazardState(panic ? CivilianVehicle.HAZARD_JAMMED : CivilianVehicle.HAZARD_NORMAL);
                    }
                    car.applyAiDrive(panic ? 0.12F : -0.08F, st.targetYaw + (panic ? 28.0F : 0.0F), panic);
                } else {
                    car.applyAiDrive(0.18F, st.targetYaw, panic);
                }
            } else {
                st.stuckTicks = Math.max(0, st.stuckTicks - 3);
                if (now >= st.nextReplanAt) {
                    st.targetYaw = st.evacuatingToStadium
                            ? pickStadiumBusHeading(car.blockPosition(), car.getYRot(), st, now)
                            : pickRoadHeading(car.blockPosition(), car.getYRot(), nearestThreat, panic);
                    st.nextReplanAt = now + (panic ? 30L : 70L);
                }
                float throttle = panic ? 0.92F : ((car.variant().emergency && car.sirenOn()) || st.evacuatingToStadium ? 0.72F : 0.44F);
                car.applyAiDrive(throttle, st.targetYaw, panic);
                if (panic && now >= st.nextHornAt && bestDistSq < 14.0 * 14.0) {
                    car.soundHorn();
                    st.nextHornAt = now + 36L + level.random.nextInt(28);
                }
            }

            if (car.health() / Math.max(1.0F, car.maxHealth()) < 0.30F
                    && Math.abs(car.forwardSpeed()) < 0.10F && bestDistSq < 7.0 * 7.0) {
                for (Entity passenger : List.copyOf(car.getPassengers())) {
                    if (passenger instanceof CityResident res && res != driver) {
                        res.stopRiding();
                        Vec3 flee = nearestThreat != null
                                ? res.position().subtract(nearestThreat.position()).multiply(1, 0, 1).normalize()
                                : new Vec3(1, 0, 0);
                        res.setDeltaMovement(flee.x * 0.35, 0.2, flee.z * 0.35);
                        res.hurtMarked = true;
                    }
                }
            }
        }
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
                // Respect SwarmController allegiance across ALL seated player passengers (not just seat 0!)
                if (SwarmController.bound(mob)) {
                    boolean blockedByOwner = false;
                    for (Entity rider : car.getPassengers()) {
                        if (rider instanceof ServerPlayer sp && !SwarmController.permits(mob, sp)) {
                            blockedByOwner = true;
                            break;
                        }
                    }
                    if (blockedByOwner) continue;
                }
                double distSq = mob.distanceToSqr(car);
                if (distSq <= 3.4 * 3.4) {
                    car.applyZombieBreach(mob);
                    if (++swarming >= 4) break;
                } else if (swarming < 5) {
                    mob.getNavigation().moveTo(car.getX(), car.getY(), car.getZ(), 1.25);
                    swarming++;
                }
            }
        }
    }

    private static void maintainUrbanTraffic(ServerLevel level, long now) {
        // Prune stale route UUIDs for removed/unloaded/destroyed vehicles so ROUTES never leaks!
        var routes = ROUTES.get(level);
        if (routes != null && !routes.isEmpty()) {
            routes.keySet().removeIf(id -> !(level.getEntity(id) instanceof CivilianVehicle cv) || cv.isRemoved() || cv.isWrecked());
        }

        var active = CivilianVehicle.activeIn(level);
        if (active.size() >= MAX_CARS_PER_DIM) return;

        for (ServerPlayer player : level.players()) {
            if (!player.isAlive() || player.isSpectator()) continue;
            BlockPos pPos = player.blockPosition();
            if (!FutianMap.inside(pPos.getX(), pPos.getZ())) continue;

            long nearCount = active.stream().filter(c -> c.distanceToSqr(player) <= 104.0 * 104.0).count();
            int tier = localDisasterTier(level, pPos);
            int targetCount = tier >= 3 ? MAX_CARS_PER_PLAYER : Math.max(4, MAX_CARS_PER_PLAYER - 3);
            if (nearCount >= targetCount) continue;

            int toSpawn = Math.min(3, targetCount - (int) nearCount);
            List<BlockPos> roadCandidates = collectNearbyRoadCandidates(level, pPos, 20, 92);
            if (roadCandidates.isEmpty()) continue;
            // Deterministic Fisher-Yates shuffle using level.random so plazas (e.g. Civic Centre 670,820) immediately hit real arteries!
            for (int i = roadCandidates.size() - 1; i > 0; i--) {
                int j = level.random.nextInt(i + 1);
                Collections.swap(roadCandidates, i, j);
            }
            for (BlockPos roadPos : roadCandidates) {
                if (toSpawn <= 0 || active.size() >= MAX_CARS_PER_DIM) break;
                if (!CivilianVehicle.canSpawnAt(level, roadPos)) continue;

                Variant variant = pickTrafficVariant(tier, level.random.nextInt(100));
                boolean spawnWreck = tier >= 4 && level.random.nextFloat() < 0.18F && !variant.emergency;
                float yaw = defaultRoadYaw(roadPos, level.random.nextBoolean());
                var car = spawnVehicleWithCrew(level, roadPos, variant, yaw, tier, spawnWreck, true);
                if (car != null) {
                    active = new ArrayList<>(active);
                    active.add(car);
                    toSpawn--;
                }
            }
        }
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
     * widens arterial lookup to 96m and walks connected ReliefRoads tiles around bends/intersections, strictly
     * respecting Futian road tiles, world bounds, clearance, and MAX_CARS_PER_DIM cap.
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
        int existing = CivilianVehicle.activeIn(level).size();
        int room = Math.max(0, MAX_CARS_PER_DIM - existing);
        if (room <= 0) return 0;

        Variant[] lineup = {
                Variant.POLICE, Variant.SEDAN, Variant.TAXI,
                Variant.AMBULANCE, Variant.EVAC_BUS, Variant.FIRE_TRUCK, Variant.SEDAN
        };
        List<BlockPos> roadSlots = walkRoadChain(level, roadAnchor, Math.min(lineup.length, room), 7.5);
        List<CivilianVehicle> spawnedCars = new ArrayList<>();
        for (int i = 0; i < roadSlots.size() && i < lineup.length; i++) {
            BlockPos spawnPos = roadSlots.get(i);
            float baseYaw = defaultRoadYaw(spawnPos, false);
            float jitterYaw = baseYaw + ((i == 1 || i == 6) ? 22.0F : (i == 2 ? -18.0F : 0.0F));
            boolean wreck = (i == 6);
            var car = spawnVehicleWithCrew(level, spawnPos, lineup[i], jitterYaw, 5, wreck, true);
            if (car != null) {
                if (!wreck) car.setHazardState(CivilianVehicle.HAZARD_JAMMED);
                spawnedCars.add(car);
            }
        }
        if (spawnedCars.isEmpty()) return 0;

        // Spawn 14 pursuing infected + 2 Hunters right alongside the jammed vehicles so WWZ car-ripping triggers organically!
        int hordeGoal = 14;
        for (int j = 0; j < hordeGoal; j++) {
            CivilianVehicle anchorCar = spawnedCars.get(j % spawnedCars.size());
            double ang = (Math.PI * 2.0 * (j / (double) spawnedCars.size())) + (j % 2 == 0 ? 0.85 : -0.85);
            double dist = 2.6 + (j % 3) * 0.9;
            int mx = Mth.floor(anchorCar.getX() + Math.cos(ang) * dist);
            int mz = Mth.floor(anchorCar.getZ() + Math.sin(ang) * dist);
            BlockPos groundPos = new BlockPos(mx, 64, mz);
            if (!FutianMap.inside(mx, mz) || !level.hasChunkAt(groundPos)
                    || !level.getWorldBorder().isWithinBounds(groundPos) || level.isOutsideBuildHeight(groundPos)
                    || level.getBlockState(groundPos.below()).getCollisionShape(level, groundPos.below()).isEmpty()) {
                continue;
            }
            Mob m = (j < 2 ? ModEntities.BLACKLIGHT_HUNTER.get() : ModEntities.COMMON_INFECTED.get()).create(level);
            if (m != null) {
                m.moveTo(groundPos.getX() + 0.5, groundPos.getY(), groundPos.getZ() + 0.5, anchorCar.getYRot(), 0.0F);
                if (level.noCollision(m)) level.addFreshEntity(m);
            }
        }
        return spawnedCars.size();
    }

    /** Walks connected ReliefRoads tiles starting from {@code anchor}, returning well-spaced valid vehicle spawn slots. */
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
        while (head < queue.size() && slots.size() < maxSlots && visited.size() < 240) {
            int cur = queue.get(head++);
            int rx = cur % ReliefRoads.W;
            int rz = cur / ReliefRoads.W;
            BlockPos candidate = new BlockPos(rx * 4 + 2, 64, rz * 4 + 2);
            if (FutianMap.inside(candidate.getX(), candidate.getZ()) && level.hasChunkAt(candidate)
                    && level.isPositionEntityTicking(candidate)) {
                boolean farEnough = true;
                for (BlockPos chosen : slots) {
                    if (chosen.distSqr(candidate) < minSq) {
                        farEnough = false;
                        break;
                    }
                }
                if (farEnough && CivilianVehicle.canSpawnAt(level, candidate)) {
                    slots.add(candidate);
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
        }
        return slots;
    }

    public static CivilianVehicle spawnVehicleWithCrew(ServerLevel level, BlockPos pos, Variant variant,
                                                       float yaw, int tier, boolean asWreck, boolean managed) {
        var car = ModEntities.CIVILIAN_VEHICLE.get().create(level);
        if (car == null) return null;
        car.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, yaw, 0.0F);
        car.configure(variant, level.random.nextInt(5), variant.emergency && tier >= 1);
        car.setTrafficManaged(managed);
        if (!level.addFreshEntity(car)) return null;

        if (asWreck) {
            car.hurt(car.damageSources().genericKill(), car.maxHealth() + 10.0F);
            return car;
        }
        if (tier >= 3) {
            car.setHazardState(CivilianVehicle.HAZARD_PANIC);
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
            int nx = pos.getX() + Mth.floor(-Math.sin(rad) * 10.0);
            int nz = pos.getZ() + Mth.floor(Math.cos(rad) * 10.0);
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

    private static float pickRoadHeading(BlockPos pos, float currentYaw, Mob threat, boolean panic) {
        float[] cardinals = {0.0F, 90.0F, 180.0F, -90.0F};
        float bestYaw = currentYaw;
        double bestScore = -1e9;
        for (float yaw : cardinals) {
            double rad = Math.toRadians(yaw);
            int nx = pos.getX() + Mth.floor(-Math.sin(rad) * 10.0);
            int nz = pos.getZ() + Mth.floor(Math.cos(rad) * 10.0);
            BlockPos probe = new BlockPos(nx, pos.getY(), nz);
            if (!FutianMap.inside(nx, nz) || !isRoadBlock(probe)) continue;
            double score = 10.0 - Math.abs(Mth.wrapDegrees(yaw - currentYaw)) * 0.08;
            if (panic && threat != null) {
                double distNow = pos.distToCenterSqr(threat.getX(), pos.getY(), threat.getZ());
                double distNext = probe.distToCenterSqr(threat.getX(), pos.getY(), threat.getZ());
                score += (distNext - distNow) * 0.04;
            }
            if (score > bestScore) {
                bestScore = score;
                bestYaw = yaw;
            }
        }
        return bestYaw;
    }

    private static BlockPos findNearestRoad(ServerLevel level, BlockPos origin, int radius) {
        BlockPos best = null;
        double bestSq = Double.MAX_VALUE;
        for (int dx = -radius; dx <= radius; dx += 4) {
            for (int dz = -radius; dz <= radius; dz += 4) {
                int x = origin.getX() + dx;
                int z = origin.getZ() + dz;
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
