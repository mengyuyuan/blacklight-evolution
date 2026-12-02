package com.codex.blacklight.military;

import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.military.vehicle.FieldEquipment;
import com.codex.blacklight.military.vehicle.VehicleDefinition;
import com.codex.blacklight.registry.ModEntities;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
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
 * Dynamic Armored Convoy Escort Breakout Event (Lead APC + Center VIP Supply Truck + Rear MBT):
 * Drives an organized 3-vehicle armored column from launch staging to an extraction destination,
 * triggers bounded infected ambush waves at 35% & 70% progress, defends itself with live vehicle turrets,
 * and delivers extraction heal/rearm support on arrival.
 * Strictly capped at 1 active convoy per dimension, zero Survival item/XP/Biomass farming, chunk-safe.
 */
@EventBusSubscriber(modid = "blacklight")
public final class ArmoredConvoySystem {
    public static final String TAG_CONVOY_ASSET = "BlacklightConvoyAsset";
    public static final String TAG_CONVOY_AMBUSH = "BlacklightConvoyAmbush";
    public static final int MAX_CONVOY_DURATION_TICKS = 1800; // 90 seconds hard timeout
    public static final double MIN_ROUTE_DISTANCE = 28.0;
    public static final double MAX_ROUTE_DISTANCE = 156.0;

    private static final DustParticleOptions VIP_GOLD_BEACON =
            new DustParticleOptions(new Vector3f(1.00F, 0.82F, 0.24F), 1.65F);

    public enum ConvoyState {
        ROLLING,
        AMBUSH_ENGAGED,
        EXTRACTED,
        DESTROYED,
        TIMEOUT
    }

    private static final class ConvoyMission {
        final UUID commanderId;
        final UUID leadApcId;
        final UUID vipTruckId;
        final UUID rearTankId;
        final Vec3 start;
        final Vec3 destination;
        final boolean blackwatch;
        final long startedAt;
        int ambushesTriggered;
        int stuckTicks;
        ConvoyState state = ConvoyState.ROLLING;

        ConvoyMission(UUID commanderId, UUID leadApcId, UUID vipTruckId, UUID rearTankId,
                      Vec3 start, Vec3 destination, boolean blackwatch, long startedAt) {
            this.commanderId = commanderId;
            this.leadApcId = leadApcId;
            this.vipTruckId = vipTruckId;
            this.rearTankId = rearTankId;
            this.start = start;
            this.destination = destination;
            this.blackwatch = blackwatch;
            this.startedAt = startedAt;
        }
    }

    private static final Map<ServerLevel, ConvoyMission> ACTIVE_CONVOYS = new WeakHashMap<>();

    private ArmoredConvoySystem() {}

    /** Pure headless-testable normalized route progress in [0.0, 1.0]. */
    public static double computeConvoyProgress(Vec3 start, Vec3 destination, Vec3 current) {
        if (start == null || destination == null || current == null) return 0.0;
        double dx = destination.x - start.x;
        double dz = destination.z - start.z;
        double lenSq = dx * dx + dz * dz;
        if (lenSq < 1e-4) return 1.0;
        double proj = ((current.x - start.x) * dx + (current.z - start.z) * dz) / lenSq;
        return Mth.clamp(proj, 0.0, 1.0);
    }

    /** Pure headless-testable ambush trigger check at 35% and 70% route milestones. */
    public static boolean shouldTriggerAmbush(double progress, int ambushesAlreadyTriggered) {
        if (ambushesAlreadyTriggered == 0) return progress >= 0.35;
        if (ambushesAlreadyTriggered == 1) return progress >= 0.70;
        return false;
    }

    /** Pure headless-testable formation target point along route for Lead (+9m), VIP (0m), Rear (-9m). */
    public static Vec3 computeSlotTarget(Vec3 anchor, Vec3 destination, double alongOffset) {
        double dx = destination.x - anchor.x;
        double dz = destination.z - anchor.z;
        double dist = Math.hypot(dx, dz);
        if (dist < 1e-3) return destination;
        double ux = dx / dist;
        double uz = dz / dist;
        double clampedAlong = Math.min(dist, Math.max(-14.0, alongOffset));
        return new Vec3(anchor.x + ux * clampedAlong, destination.y, anchor.z + uz * clampedAlong);
    }

    public static boolean hasActiveConvoy(ServerLevel level) {
        return level != null && ACTIVE_CONVOYS.containsKey(level);
    }

    public static boolean isConvoyVehicle(ServerLevel level, UUID vehicleId) {
        if (level == null || vehicleId == null) return false;
        ConvoyMission m = ACTIVE_CONVOYS.get(level);
        if (m == null) return false;
        return vehicleId.equals(m.leadApcId) || vehicleId.equals(m.vipTruckId) || vehicleId.equals(m.rearTankId);
    }

    public static boolean stopConvoy(ServerLevel level) {
        if (level == null) return false;
        ConvoyMission removed = ACTIVE_CONVOYS.remove(level);
        if (removed == null) return false;
        cleanupConvoyAssets(level, removed, true);
        return true;
    }

    /**
     * Launches a bounded 3-vehicle Armored Convoy Escort Breakout from near the commander toward destinationPos.
     * Enforces single-convoy-per-dimension, worldborder, chunk-loaded, peaceful/doMobSpawning, and anti-farming rules.
     */
    public static boolean launchConvoy(ServerPlayer commander, ServerLevel level, BlockPos destinationPos, boolean blackwatch) {
        if (commander == null || level == null || destinationPos == null) return false;
        if (ACTIVE_CONVOYS.containsKey(level)) {
            commander.displayClientMessage(Component.translatable("message.blacklight.convoy.already_active"), true);
            return false;
        }
        if (level.getDifficulty() == Difficulty.PEACEFUL
                || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) {
            return false;
        }
        if (!level.hasChunkAt(destinationPos) || !level.getWorldBorder().isWithinBounds(destinationPos)) {
            return false;
        }

        Vec3 playerPos = commander.position();
        Vec3 destRaw = Vec3.atBottomCenterOf(destinationPos);
        double dx = destRaw.x - playerPos.x;
        double dz = destRaw.z - playerPos.z;
        double dist = Math.hypot(dx, dz);
        if (dist < MIN_ROUTE_DISTANCE || dist > MAX_ROUTE_DISTANCE) {
            commander.displayClientMessage(Component.translatable("message.blacklight.convoy.bad_range"), true);
            return false;
        }
        double ux = dx / dist;
        double uz = dz / dist;
        float headingYaw = Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(ux, uz)));

        // Stage convoy 10..26m ahead of commander along the heading toward extraction
        Vec3 vipOrigin = playerPos.add(ux * 16.0, 0.0, uz * 16.0);
        Vec3 leadOrigin = playerPos.add(ux * 25.0, 0.0, uz * 25.0);
        Vec3 rearOrigin = playerPos.add(ux * 7.0, 0.0, uz * 7.0);

        int destY = MilitaryRtsServer.resolvePlayerConvoyGroundY(level, destinationPos, playerPos.y);
        if (destY == Integer.MIN_VALUE
                || !level.getFluidState(new BlockPos(destinationPos.getX(), destY - 1, destinationPos.getZ())).isEmpty()
                || !level.getFluidState(new BlockPos(destinationPos.getX(), destY, destinationPos.getZ())).isEmpty()) {
            commander.displayClientMessage(Component.translatable("message.blacklight.convoy.blocked"), true);
            return false;
        }
        Vec3 dest = new Vec3(destinationPos.getX() + 0.5, destY + 0.1, destinationPos.getZ() + 0.5);

        var truckType = blackwatch ? ModEntities.BLACKWATCH_TRUCK.get() : ModEntities.MILITARY_TRUCK.get();
        MilitaryVehicle vipTruck = spawnConvoyVehicle(level, truckType, vipOrigin, playerPos.y, headingYaw,
                FieldEquipment.WORKSHOP, blackwatch, true);
        if (vipTruck == null) {
            commander.displayClientMessage(Component.translatable("message.blacklight.convoy.blocked"), true);
            return false;
        }
        // Enforce strict anti-accumulation cap only after the new VIP vehicle spawn succeeds
        discardPriorUnclaimedConvoyAssets(level, vipTruck.getUUID());
        var apcType = blackwatch ? ModEntities.BLACKWATCH_APC.get() : ModEntities.MILITARY_APC.get();
        var tankType = blackwatch ? ModEntities.BLACKWATCH_TANK.get() : ModEntities.MILITARY_TANK.get();
        MilitaryVehicle leadApc = spawnConvoyVehicle(level, apcType, leadOrigin, playerPos.y, headingYaw, null, blackwatch, false);
        MilitaryVehicle rearTank = spawnConvoyVehicle(level, tankType, rearOrigin, playerPos.y, headingYaw, null, blackwatch, false);

        ConvoyMission mission = new ConvoyMission(
                commander.getUUID(),
                leadApc != null ? leadApc.getUUID() : null,
                vipTruck.getUUID(),
                rearTank != null ? rearTank.getUUID() : null,
                vipTruck.position(),
                dest,
                blackwatch,
                level.getGameTime());
        ACTIVE_CONVOYS.put(level, mission);

        MilitaryRtsServer.emitGroundRipple(level, destinationPos, 0xFFE8B040);
        level.playSound(null, vipTruck.blockPosition(), SoundEvents.RAID_HORN.value(), SoundSource.PLAYERS, 1.5F, 1.05F);
        commander.displayClientMessage(Component.translatable("message.blacklight.convoy.launched",
                destinationPos.getX(), destinationPos.getZ()), false);
        return true;
    }

    private static MilitaryVehicle spawnConvoyVehicle(
            ServerLevel level,
            net.minecraft.world.entity.EntityType<MilitaryVehicle> type,
            Vec3 approxPos,
            double commanderY,
            float yaw,
            FieldEquipment equip,
            boolean blackwatch,
            boolean vipCore) {
        BlockPos bp = BlockPos.containing(approxPos);
        if (!level.hasChunkAt(bp) || !level.isPositionEntityTicking(bp)
                || !level.getWorldBorder().isWithinBounds(bp)) {
            return null;
        }
        int gy = MilitaryRtsServer.resolvePlayerConvoyGroundY(level, bp, commanderY);
        if (gy == Integer.MIN_VALUE) {
            return null;
        }
        BlockPos below = new BlockPos(bp.getX(), gy - 1, bp.getZ());
        BlockPos cell = new BlockPos(bp.getX(), gy, bp.getZ());
        if (!level.getFluidState(below).isEmpty() || !level.getFluidState(cell).isEmpty()) {
            return null;
        }
        MilitaryVehicle v = type.create(level);
        if (v == null) return null;
        v.moveTo(approxPos.x, gy, approxPos.z, yaw, 0.0F);
        if (!level.noCollision(v)) return null;
        if (equip != null) {
            v.fitEquipment(equip);
            v.loadServiceStock(FieldEquipment.CAPACITY);
        }
        v.inventory().issueInitialLoadout();
        v.getPersistentData().putBoolean(TAG_CONVOY_ASSET, true);
        v.getPersistentData().putBoolean("BlacklightAssimilationSettled", true);
        if (vipCore) {
            v.getPersistentData().putBoolean("BlacklightConvoyCore", true);
        }
        if (!level.addFreshEntity(v)) return null;
        v.syncVehicleState();

        var crewType = blackwatch ? ModEntities.BLACKWATCH_SOLDIER.get() : ModEntities.MILITARY_SOLDIER.get();
        int crewNeed = "truck".equals(v.chassisId()) ? 1 : 2;
        for (int i = 0; i < crewNeed; i++) {
            MilitarySoldier crew = crewType.create(level);
            if (crew == null) continue;
            crew.moveTo(approxPos.x, gy, approxPos.z, yaw, 0.0F);
            crew.initializeWeapon();
            crew.getPersistentData().putBoolean(TAG_CONVOY_ASSET, true);
            crew.getPersistentData().putBoolean("BlacklightAssimilationSettled", true);
            if (level.addFreshEntity(crew)) {
                crew.startRiding(v, true);
            }
        }
        return v;
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        ConvoyMission mission = ACTIVE_CONVOYS.get(level);
        if (mission == null) return;

        long now = level.getGameTime();
        if (now - mission.startedAt >= MAX_CONVOY_DURATION_TICKS) {
            mission.state = ConvoyState.TIMEOUT;
            notifyCommander(level, mission.commanderId, "message.blacklight.convoy.timeout");
            ACTIVE_CONVOYS.remove(level);
            cleanupConvoyAssets(level, mission, false);
            return;
        }

        Entity rawVip = level.getEntity(mission.vipTruckId);
        if (!(rawVip instanceof MilitaryVehicle vip) || vip.isRemoved() || vip.health() <= 0 || !vip.engineRunning()) {
            mission.state = ConvoyState.DESTROYED;
            notifyCommander(level, mission.commanderId, "message.blacklight.convoy.lost");
            ACTIVE_CONVOYS.remove(level);
            cleanupConvoyAssets(level, mission, false);
            return;
        }
        // Release mission cleanly if a player manually takes over or RTS-overrides the VIP truck
        if (vip.playerOwner() != null || vip.getPassengers().stream().anyMatch(Player.class::isInstance)
                || MilitaryRtsServer.hasActiveRtsVehicleOrder(level, vip.getUUID())) {
            ACTIVE_CONVOYS.remove(level);
            return;
        }

        // Visual golden VIP escort beacon + destination LZ pillar
        if (now % 8L == 0L) {
            level.sendParticles(VIP_GOLD_BEACON, vip.getX(), vip.getY() + 2.8, vip.getZ(), 3, 0.25, 0.25, 0.25, 0.01);
            BlockPos destBp = BlockPos.containing(mission.destination);
            if (level.hasChunkAt(destBp)) {
                level.sendParticles(ParticleTypes.HAPPY_VILLAGER, mission.destination.x, mission.destination.y + 1.5, mission.destination.z,
                        4, 0.6, 1.2, 0.6, 0.02);
            }
        }

        // Check arrival at Extraction Point!
        double remHorizSq = (mission.destination.x - vip.getX()) * (mission.destination.x - vip.getX())
                + (mission.destination.z - vip.getZ()) * (mission.destination.z - vip.getZ());
        if (remHorizSq <= 10.0 * 10.0) {
            mission.state = ConvoyState.EXTRACTED;
            completeExtraction(level, mission, vip);
            ACTIVE_CONVOYS.remove(level);
            return;
        }

        // Organic ambush radar checkpoints at 35% & 70% progress: rallies REAL existing nearby infected (zero scripted spawns!)
        double progress = computeConvoyProgress(mission.start, mission.destination, vip.position());
        if (shouldTriggerAmbush(progress, mission.ambushesTriggered)) {
            mission.ambushesTriggered++;
            com.codex.blacklight.city.UrbanTrafficDisasterSystem.reportNoiseAttraction(level, vip.blockPosition(), 48.0);
            int rallied = com.codex.blacklight.military.logistics.LogisticsInterdictionAI
                    .alertOrganicAmbush(level, vip.position(), mission.destination, 76.0);
            if (rallied > 0) {
                mission.state = ConvoyState.AMBUSH_ENGAGED;
                notifyCommander(level, mission.commanderId, "message.blacklight.convoy.ambush");
                var net = com.codex.blacklight.military.logistics.TheaterLogisticsNetwork.getIfPresent(level);
                if (net != null) net.recordAmbushDanger(null, vip.blockPosition(), 16);
            }
        }

        // Drive the 3-vehicle armored column in tight staggered echelon!
        boolean vipMoved = driveConvoyUnit(vip, mission.destination, 0.72);
        if (!vipMoved) {
            if (++mission.stuckTicks >= 160) {
                mission.state = ConvoyState.TIMEOUT;
                notifyCommander(level, mission.commanderId, "message.blacklight.convoy.timeout");
                ACTIVE_CONVOYS.remove(level);
                cleanupConvoyAssets(level, mission, false);
                return;
            }
        } else {
            mission.stuckTicks = 0;
        }

        Vec3 leadTarget = computeSlotTarget(vip.position(), mission.destination, 11.0);
        Vec3 rearTarget = computeSlotTarget(vip.position(), mission.destination, -10.0);
        driveEscortIfReady(level, mission.leadApcId, leadTarget, 0.84);
        driveEscortIfReady(level, mission.rearTankId, rearTarget, 0.80);
    }

    private static void driveEscortIfReady(ServerLevel level, UUID vehicleId, Vec3 target, double speedFactor) {
        if (vehicleId == null) return;
        if (!(level.getEntity(vehicleId) instanceof MilitaryVehicle v) || v.isRemoved() || v.health() <= 0
                || !v.engineRunning() || v.controlLocked() || v.playerOwner() != null
                || v.getPassengers().stream().anyMatch(Player.class::isInstance)
                || MilitaryRtsServer.hasActiveRtsVehicleOrder(level, vehicleId)) {
            return;
        }
        driveConvoyUnit(v, target, speedFactor);
    }

    private static boolean driveConvoyUnit(MilitaryVehicle v, Vec3 target, double speedFactor) {
        Vec3 delta = target.subtract(v.position());
        double horizSq = delta.x * delta.x + delta.z * delta.z;
        if (horizSq <= 3.5 * 3.5) return true;
        float desiredYaw = Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(delta.x, delta.z)));
        float yawDiff = Mth.wrapDegrees(desiredYaw - v.getYRot());
        float yawStep = Mth.clamp(yawDiff, -5.0F, 5.0F);
        double speed = Math.abs(yawDiff) > 50.0F ? 0.04 : v.definition().maxSpeed() * speedFactor;
        Vec3 before = v.position();
        float beforeYaw = v.getYRot();
        v.moveVehicle(speed, yawStep);
        if (Math.abs(yawDiff) > 50.0F) {
            return Math.abs(Mth.wrapDegrees(v.getYRot() - beforeYaw)) >= 0.5F
                    || v.position().distanceToSqr(before) >= 1e-4;
        }
        return v.position().distanceToSqr(before) >= 1e-4;
    }

    private static void completeExtraction(ServerLevel level, ConvoyMission mission, MilitaryVehicle vip) {
        BlockPos destBp = BlockPos.containing(mission.destination);
        if (level.hasChunkAt(destBp)) {
            MilitaryRtsServer.emitGroundRipple(level, destBp, 0xFF5CE89A);
            level.sendParticles(ParticleTypes.HAPPY_VILLAGER, mission.destination.x, mission.destination.y + 1.5, mission.destination.z,
                    28, 2.5, 1.2, 2.5, 0.05);
            level.sendParticles(VIP_GOLD_BEACON, mission.destination.x, mission.destination.y + 2.5, mission.destination.z,
                    22, 1.8, 1.5, 1.8, 0.04);
            level.playSound(null, destBp, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 1.4F, 1.0F);
        }
        // Deposit real ground ordnance delivery into the nearest operational ground depot within 220m
        var ledger = com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.getIfPresent(level);
        if (ledger != null && ledger.hasNodes()) {
            var nearest = ledger.allNodes().values().stream()
                    .filter(n -> n.operational && !n.destroyed
                            && n.kind != com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.NodeKind.CARRIER_DECK
                            && n.kind != com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.NodeKind.NAVAL_ESCORT
                            && n.pos.distSqr(destBp) <= 220.0 * 220.0)
                    .min(java.util.Comparator.comparingDouble(n -> n.pos.distSqr(destBp))).orElse(null);
            if (nearest != null) {
                ledger.resupplyNode(nearest.id, com.codex.blacklight.military.logistics.OrdnanceType.INFANTRY_AMMO, 240);
                ledger.resupplyNode(nearest.id, com.codex.blacklight.military.logistics.OrdnanceType.AUTOCANNON_ROUND, 120);
                ledger.resupplyNode(nearest.id, com.codex.blacklight.military.logistics.OrdnanceType.TANK_HE, 12);
                ledger.resupplyNode(nearest.id, com.codex.blacklight.military.logistics.OrdnanceType.ARTILLERY_HE, 12);
            }
        }
        AABB rewardBox = new AABB(mission.destination, mission.destination).inflate(24.0);
        for (MilitarySoldier s : level.getEntitiesOfClass(MilitarySoldier.class, rewardBox,
                e -> e.isAlive() && !e.isTrafficCrew() && !BlacklightInfectionSystem.isInfected(e)
                        && !CasualtyRescueSystem.isDowned(e))) {
            s.heal(10.0F);
            if (s.ammoDeficit() > 0) s.receiveAmmo(Math.min(60, s.ammoDeficit()));
        }
        // Keep surviving vehicles on station cleanly with reloaded supply stock (on-foot troops already healed above)
        if (vip.serviceStock() < FieldEquipment.CAPACITY) {
            vip.loadServiceStock(FieldEquipment.CAPACITY - vip.serviceStock());
        }
        notifyCommander(level, mission.commanderId, "message.blacklight.convoy.extracted");
    }

    private static void discardPriorUnclaimedConvoyAssets(ServerLevel level, UUID excludeVehicleId) {
        List<Entity> toDiscard = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (e instanceof MilitaryVehicle v && !v.isRemoved()
                    && !v.getUUID().equals(excludeVehicleId)
                    && v.playerOwner() == null
                    && v.getPersistentData().getBoolean(TAG_CONVOY_ASSET)
                    && v.getPassengers().stream().noneMatch(Player.class::isInstance)) {
                for (Entity p : List.copyOf(v.getPassengers())) {
                    if (p instanceof MilitarySoldier && p.getPersistentData().getBoolean(TAG_CONVOY_ASSET)) {
                        toDiscard.add(p);
                    }
                }
                toDiscard.add(v);
            } else if (e instanceof MilitarySoldier s && !s.isRemoved() && !s.isPassenger()
                    && s.getPersistentData().getBoolean(TAG_CONVOY_ASSET)) {
                toDiscard.add(s);
            }
        }
        for (Entity e : toDiscard) e.discard();
    }

    private static void cleanupConvoyAssets(ServerLevel level, ConvoyMission mission, boolean discardAll) {
        List<UUID> ids = new ArrayList<>(3);
        if (mission.leadApcId != null) ids.add(mission.leadApcId);
        if (mission.vipTruckId != null) ids.add(mission.vipTruckId);
        if (mission.rearTankId != null) ids.add(mission.rearTankId);
        for (UUID id : ids) {
            if (!(level.getEntity(id) instanceof MilitaryVehicle v) || v.isRemoved()) continue;
            if (discardAll && v.playerOwner() == null && v.getPassengers().stream().noneMatch(Player.class::isInstance)) {
                for (Entity p : List.copyOf(v.getPassengers())) {
                    if (p instanceof MilitarySoldier && p.getPersistentData().getBoolean(TAG_CONVOY_ASSET)) {
                        p.discard();
                    }
                }
                v.discard();
            } else if (!v.engineRunning() || v.health() <= 0) {
                Entity driver = v.occupant(VehicleDefinition.Job.DRIVER);
                for (Entity p : List.copyOf(v.getPassengers())) {
                    if (p != driver && !(p instanceof Player)) p.stopRiding();
                }
            }
        }
    }

    private static void notifyCommander(ServerLevel level, UUID commanderId, String key) {
        if (commanderId == null || level.getServer() == null) return;
        ServerPlayer p = level.getServer().getPlayerList().getPlayer(commanderId);
        if (p != null && p.connection != null) {
            p.displayClientMessage(Component.translatable(key), false);
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        ACTIVE_CONVOYS.clear();
    }
}
