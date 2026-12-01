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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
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

    private static final class RouteState {
        float targetYaw;
        int stuckTicks;
        long nextHornAt;
        long nextReplanAt;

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
        if (abs < 0.22F) return 0.0F;
        float base = (abs - 0.18F) * (heavyChassis ? 46.0F : 34.0F);
        return Mth.clamp(base, 4.0F, heavyChassis ? 22.0F : 16.0F);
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
            if (r < 32) return "sedan";
            if (r < 50) return "taxi";
            if (r < 72) return "police";
            if (r < 84) return "ambulance";
            if (r < 93) return "fire_truck";
            return "evac_bus";
        }
        if (r < 28) return "sedan";
        if (r < 44) return "taxi";
        if (r < 62) return "police";
        if (r < 76) return "ambulance";
        if (r < 88) return "fire_truck";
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
                    && level.getNearestPlayer(car, 118.0) == null) {
                for (Entity p : List.copyOf(car.getPassengers())) {
                    if (p.getPersistentData().getBoolean(TAG_TRAFFIC_CREW)) p.discard();
                }
                routes.remove(car.getUUID());
                car.discard();
                continue;
            }
            if (car.driver() instanceof Player) continue;
            if (!(car.driver() instanceof CityResident driver) || !driver.isAlive()) {
                continue;
            }

            var st = routes.computeIfAbsent(car.getUUID(), id -> new RouteState(car.getYRot()));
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
            boolean panic = nearestThreat != null || car.hazardState() >= CivilianVehicle.HAZARD_PANIC
                    || localDisasterTier(level, car.blockPosition()) >= 4;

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
                    st.targetYaw = pickRoadHeading(car.blockPosition(), car.getYRot(), nearestThreat, panic);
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
                    st.targetYaw = pickRoadHeading(car.blockPosition(), car.getYRot(), nearestThreat, panic);
                    st.nextReplanAt = now + (panic ? 30L : 70L);
                }
                float throttle = panic ? 0.92F : (car.variant().emergency && car.sirenOn() ? 0.72F : 0.44F);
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

            long nearCount = active.stream().filter(c -> c.distanceToSqr(player) <= 85.0 * 85.0).count();
            int tier = localDisasterTier(level, pPos);
            int targetCount = tier >= 3 ? MAX_CARS_PER_PLAYER : Math.max(4, MAX_CARS_PER_PLAYER - 3);
            if (nearCount >= targetCount) continue;

            int toSpawn = Math.min(2, targetCount - (int) nearCount);
            for (int attempt = 0; attempt < 10 && toSpawn > 0 && active.size() < MAX_CARS_PER_DIM; attempt++) {
                double angle = level.random.nextDouble() * Math.PI * 2.0;
                double dist = 28.0 + level.random.nextDouble() * 42.0;
                int rx = pPos.getX() + Mth.floor(Math.cos(angle) * dist);
                int rz = pPos.getZ() + Mth.floor(Math.sin(angle) * dist);
                BlockPos roadPos = new BlockPos(rx, 64, rz);
                if (!FutianMap.inside(rx, rz) || !level.hasChunkAt(roadPos) || !level.isPositionEntityTicking(roadPos)) {
                    continue;
                }
                if (!isRoadBlock(roadPos) || !CivilianVehicle.canSpawnAt(level, roadPos)) continue;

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

    /**
     * Creative+OP instant WWZ Philadelphia Traffic Catastrophe director command (`/blacklightcity disaster`):
     * strictly validates Futian road tiles, world bounds, clearance, and MAX_CARS_PER_DIM cap.
     */
    public static int stageInstantDisaster(ServerLevel level, ServerPlayer player) {
        BlockPos origin = player.blockPosition();
        if (!FutianMap.inside(origin.getX(), origin.getZ())) {
            return 0;
        }
        BlockPos roadAnchor = findNearestRoad(level, origin, 36);
        if (roadAnchor == null) {
            return 0;
        }
        int existing = CivilianVehicle.activeIn(level).size();
        int room = Math.max(0, MAX_CARS_PER_DIM - existing);
        if (room <= 0) return 0;

        Direction.Axis axis = ReliefRoads.roadAxis(roadAnchor);
        float baseYaw = axis == Direction.Axis.X ? -90.0F : 0.0F;
        int dx = axis == Direction.Axis.X ? 1 : 0;
        int dz = axis == Direction.Axis.X ? 0 : 1;
        int sx = axis == Direction.Axis.X ? 0 : 1;
        int sz = axis == Direction.Axis.X ? 1 : 0;

        Variant[] lineup = {
                Variant.POLICE, Variant.SEDAN, Variant.TAXI,
                Variant.AMBULANCE, Variant.EVAC_BUS, Variant.FIRE_TRUCK, Variant.SEDAN
        };
        int spawned = 0;
        for (int i = 0; i < lineup.length && spawned < room; i++) {
            int along = 10 + i * 7;
            int lane = (i % 2 == 0) ? -2 : 2;
            BlockPos at = roadAnchor.offset(dx * along + sx * lane, 0, dz * along + sz * lane);
            if (!FutianMap.inside(at.getX(), at.getZ()) || !isRoadBlock(at) || !level.hasChunkAt(at)) continue;
            BlockPos spawnPos = new BlockPos(at.getX(), 64, at.getZ());
            if (!CivilianVehicle.canSpawnAt(level, spawnPos)) continue;
            float jitterYaw = baseYaw + ((i == 1 || i == 6) ? 24.0F : (i == 2 ? -18.0F : 0.0F));
            boolean wreck = (i == 6);
            var car = spawnVehicleWithCrew(level, spawnPos, lineup[i], jitterYaw, 5, wreck, true);
            if (car != null) {
                if (!wreck) car.setHazardState(CivilianVehicle.HAZARD_JAMMED);
                spawned++;
            }
        }
        if (spawned == 0) return 0;

        for (int j = 0; j < 14; j++) {
            int along = 4 + (j % 7) * 5;
            int side = (j % 2 == 0 ? -4 : 4) + level.random.nextInt(3) - 1;
            BlockPos mobAt = roadAnchor.offset(dx * along + sx * side, 0, dz * along + sz * side);
            if (!FutianMap.inside(mobAt.getX(), mobAt.getZ()) || !isRoadBlock(mobAt)
                    || !level.hasChunkAt(mobAt) || !level.getWorldBorder().isWithinBounds(mobAt)) {
                continue;
            }
            BlockPos groundPos = new BlockPos(mobAt.getX(), 64, mobAt.getZ());
            if (level.isOutsideBuildHeight(groundPos)) continue;
            Mob m = (j < 2 ? ModEntities.BLACKLIGHT_HUNTER.get() : ModEntities.COMMON_INFECTED.get()).create(level);
            if (m != null) {
                m.moveTo(groundPos.getX() + 0.5, groundPos.getY(), groundPos.getZ() + 0.5, baseYaw, 0.0F);
                if (level.noCollision(m)) level.addFreshEntity(m);
            }
        }
        return spawned;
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
        for (int i = 0; i < crewCount; i++) {
            CityResident resident = ModEntities.CITY_RESIDENT.get().create(level);
            if (resident == null) break;
            resident.moveTo(car.getX(), car.getY(), car.getZ(), yaw, 0.0F);
            resident.getPersistentData().putBoolean(TAG_TRAFFIC_CREW, true);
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
