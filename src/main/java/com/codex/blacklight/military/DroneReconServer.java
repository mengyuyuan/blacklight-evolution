package com.codex.blacklight.military;

import com.codex.blacklight.entity.MilitaryAttackUav;
import com.codex.blacklight.entity.MilitaryUav;
import com.codex.blacklight.network.DroneReconPayload;
import com.codex.blacklight.network.DroneStatePayload;
import com.codex.blacklight.registry.EncounterEntities;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Vector3f;

/**
 * Server-authoritative Military Drone Optical Pod (RQ-7 / MQ-9 Reaper) controller.
 * Enforces active airborne drone binding, range bounds from BOTH pod and player, unified strike cooldowns,
 * temporary pod cleanup (no persistent MQ-9 farming), and PvP/disguise-safe Laser Designator strikes.
 */
@EventBusSubscriber(modid = "blacklight")
public final class DroneReconServer {
    public static final double MAX_LASER_RANGE = 180.0;
    public static final String POD_OWNER_TAG = "BlacklightDronePodOwner";
    private static final int SURVIVAL_LAUNCH_COOLDOWN = 300;
    private static final DustParticleOptions GREEN_LASER = new DustParticleOptions(new Vector3f(0.18F, 0.96F, 0.42F), 1.15F);

    private record PodSession(UUID droneId, ResourceKey<Level> dimension, boolean temporarySummon) {}

    private static final Map<UUID, PodSession> ACTIVE_POD = new HashMap<>();
    private static final Map<UUID, Long> LAUNCH_COOLDOWNS = new HashMap<>();
    private static final Map<UUID, Long> LAST_LAUNCH_TICK = new HashMap<>();
    private static final Map<UUID, Long> LAST_LASER_TICK = new HashMap<>();

    private DroneReconServer() {}

    public static void handle(ServerPlayer player, DroneReconPayload payload) {
        if (player == null || !MilitaryRtsServer.canCommandMilitaryRts(player)) {
            stop(player);
            if (player != null) {
                player.displayClientMessage(Component.translatable("message.blacklight.rts.military_auth_required"), true);
            }
            return;
        }
        switch (payload.action()) {
            case "launch_pod" -> launchPod(player);
            case "laser_designate" -> laserDesignate(player, payload);
            case "stop" -> stop(player);
            default -> {}
        }
    }

    private static void launchPod(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        long nowTick = level.getGameTime();
        Long lastLaunch = LAST_LAUNCH_TICK.get(player.getUUID());
        if (lastLaunch != null && nowTick >= lastLaunch && nowTick - lastLaunch < 10L) {
            PacketDistributor.sendToPlayer(player, new DroneStatePayload(false, -1, 0, false));
            return;
        }
        LAST_LAUNCH_TICK.put(player.getUUID(), nowTick);
        if (ACTIVE_POD.containsKey(player.getUUID())) {
            releasePodEntity(player, ACTIVE_POD.remove(player.getUUID()));
        }
        Entity existing = findNearbyFriendlyDrone(player, level);
        boolean tempSummon = false;
        Entity drone = existing;
        if (drone == null) {
            long now = level.getGameTime();
            long readyAt = LAUNCH_COOLDOWNS.getOrDefault(player.getUUID(), 0L);
            boolean creativeOp = player.isCreative() && player.hasPermissions(2);
            if (!creativeOp && now < readyAt) {
                int rem = Math.max(1, (int) Math.ceil((readyAt - now) / 20.0));
                player.displayClientMessage(Component.translatable("message.blacklight.rts.support_cooldown", rem), true);
                PacketDistributor.sendToPlayer(player, new DroneStatePayload(false, -1, 0, false));
                return;
            }
            drone = spawnTemporaryPodDrone(player, level);
            if (drone == null) {
                player.displayClientMessage(Component.translatable("message.blacklight.rts.drone_unavailable"), true);
                PacketDistributor.sendToPlayer(player, new DroneStatePayload(false, -1, 0, false));
                return;
            }
            tempSummon = true;
            if (!creativeOp) LAUNCH_COOLDOWNS.put(player.getUUID(), now + SURVIVAL_LAUNCH_COOLDOWN);
        }
        ACTIVE_POD.put(player.getUUID(), new PodSession(drone.getUUID(), level.dimension(), tempSummon));
        int ammo = drone instanceof MilitaryAttackUav ucav ? ucav.ammo() : 0;
        boolean armed = drone instanceof MilitaryAttackUav;
        PacketDistributor.sendToPlayer(player, new DroneStatePayload(true, drone.getId(), ammo, armed));
    }

    private static Entity findNearbyFriendlyDrone(ServerPlayer player, ServerLevel level) {
        var attackUavs = level.getEntitiesOfClass(MilitaryAttackUav.class, player.getBoundingBox().inflate(MAX_LASER_RANGE),
                u -> u.isAlive() && !u.isRemoved() && !u.isLoiterMunition());
        if (!attackUavs.isEmpty()) {
            attackUavs.sort(Comparator.comparingDouble(player::distanceToSqr));
            return attackUavs.getFirst();
        }
        var reconUavs = level.getEntitiesOfClass(MilitaryUav.class, player.getBoundingBox().inflate(MAX_LASER_RANGE),
                u -> u.isAlive() && !u.isRemoved() && !u.getPersistentData().hasUUID(POD_OWNER_TAG));
        if (!reconUavs.isEmpty()) {
            reconUavs.sort(Comparator.comparingDouble(player::distanceToSqr));
            return reconUavs.getFirst();
        }
        return null;
    }

    private static Entity spawnTemporaryPodDrone(ServerPlayer player, ServerLevel level) {
        MilitaryUav created = EncounterEntities.UAV.get().create(level);
        if (created == null) return null;
        double[] candidateYs = {
                player.getY() + 34.0,
                MilitaryRtsServer.resolveGroundY(level, player.blockPosition()) + 28.0
        };
        Vec3 chosenPos = null;
        for (double cy : candidateYs) {
            Vec3 pos = new Vec3(player.getX(), cy, player.getZ());
            BlockPos bp = BlockPos.containing(pos);
            if (level.isOutsideBuildHeight(bp) || !level.getWorldBorder().isWithinBounds(bp) || !level.hasChunkAt(bp)) continue;
            created.setPos(pos);
            if (level.noCollision(created)) {
                chosenPos = pos;
                break;
            }
        }
        if (chosenPos == null) return null;
        created.setPos(chosenPos);
        created.getPersistentData().putUUID(POD_OWNER_TAG, player.getUUID());
        created.getPersistentData().putBoolean("BlacklightAssimilationSettled", true);
        if (!level.addFreshEntity(created)) return null;
        return created;
    }

    private static void laserDesignate(ServerPlayer player, DroneReconPayload payload) {
        ServerLevel level = player.serverLevel();
        long now = level.getGameTime();
        Long last = LAST_LASER_TICK.get(player.getUUID());
        if (last != null && now >= last && now - last < 4L) return;
        LAST_LASER_TICK.put(player.getUUID(), now);

        PodSession session = ACTIVE_POD.get(player.getUUID());
        if (session == null || !level.dimension().equals(session.dimension())) {
            stop(player);
            return;
        }
        Entity drone = level.getEntity(session.droneId());
        if (drone == null || !drone.isAlive() || drone.isRemoved()
                || drone.distanceToSqr(player) > MAX_LASER_RANGE * MAX_LASER_RANGE) {
            stop(player);
            return;
        }

        String cdKey = switch (payload.strikeMode()) {
            case DroneReconPayload.STRIKE_A10 -> "a10";
            case DroneReconPayload.STRIKE_F35 -> "f35";
            case DroneReconPayload.STRIKE_NAVAL -> "naval";
            case DroneReconPayload.STRIKE_AIRDROP -> "airdrop";
            case DroneReconPayload.STRIKE_THERMOBARIC -> "moab";
            default -> "artillery";
        };
        int survivalCd = switch (payload.strikeMode()) {
            case DroneReconPayload.STRIKE_A10 -> 180;
            case DroneReconPayload.STRIKE_F35 -> 220;
            case DroneReconPayload.STRIKE_NAVAL -> 200;
            case DroneReconPayload.STRIKE_AIRDROP -> 240;
            case DroneReconPayload.STRIKE_THERMOBARIC -> 600;
            default -> 140;
        };
        int rem = MilitaryRtsServer.remainingSupportCooldownSec(player, cdKey, now);
        if (rem > 0) {
            player.displayClientMessage(Component.translatable("message.blacklight.rts.support_cooldown", rem), true);
            return;
        }

        Vec3 podOrigin = drone.position().add(0.0, -0.4, 0.0);
        LivingEntity lockedLiving = null;
        Vec3 impact = null;
        if (payload.targetEntityId() >= 0) {
            Entity aimedEntity = level.getEntity(payload.targetEntityId());
            if (aimedEntity instanceof LivingEntity living && MilitaryRtsServer.validHostileTarget(player, level, living)) {
                lockedLiving = living;
                impact = living.position();
            }
        }
        if (impact == null && payload.targetPos() != null && !payload.targetPos().equals(BlockPos.ZERO)) {
            BlockPos bp = payload.targetPos();
            if (!level.hasChunkAt(bp) || !level.getWorldBorder().isWithinBounds(bp)) return;
            int y = MilitaryRtsServer.resolveGroundY(level, bp);
            impact = new Vec3(bp.getX() + 0.5, y + 0.1, bp.getZ() + 0.5);
        }
        if (impact == null) return;
        // Target MUST be within range of BOTH the airborne pod AND the player (no cross-map remote strikes!)
        if (impact.distanceToSqr(podOrigin) > MAX_LASER_RANGE * MAX_LASER_RANGE
                || impact.distanceToSqr(player.position()) > MAX_LASER_RANGE * MAX_LASER_RANGE) {
            player.displayClientMessage(Component.translatable("message.blacklight.rts.support_denied_range"), true);
            level.playSound(null, player.blockPosition(), SoundEvents.DISPENSER_FAIL, SoundSource.PLAYERS, 0.7F, 0.75F);
            return;
        }

        boolean watch = MilitaryRtsServer.isBlackwatchCommander(player);
        boolean ok = switch (payload.strikeMode()) {
            case DroneReconPayload.STRIKE_A10 -> ArtilleryFireSupport.scheduleTheaterA10Strafe(level, impact, player.getLookAngle(), watch, player) > 0;
            case DroneReconPayload.STRIKE_F35 -> ArtilleryFireSupport.scheduleTheaterF35Jdam(level, impact, watch, player);
            case DroneReconPayload.STRIKE_NAVAL -> ArtilleryFireSupport.scheduleNavalSalvo(level, impact, watch, player) > 0;
            case DroneReconPayload.STRIKE_AIRDROP -> ArtilleryFireSupport.scheduleTacticalAirdrop(level, impact, watch, player);
            case DroneReconPayload.STRIKE_THERMOBARIC -> ArtilleryFireSupport.scheduleThermobaricMoab(level, impact, watch, player);
            default -> ArtilleryFireSupport.scheduleArtilleryBarrage(level, impact, watch, player, 3) > 0;
        };
        if (!ok) {
            if (payload.strikeMode() == DroneReconPayload.STRIKE_AIRDROP
                    || payload.strikeMode() == DroneReconPayload.STRIKE_THERMOBARIC) {
                player.displayClientMessage(Component.translatable("message.blacklight.rts.support_denied_busy"), true);
                level.playSound(null, player.blockPosition(), SoundEvents.DISPENSER_FAIL, SoundSource.PLAYERS, 0.7F, 0.75F);
            }
            return;
        }

        MilitaryRtsServer.markSupportCooldown(player, cdKey, now, survivalCd);
        if (lockedLiving != null) {
            ReconFireNet.publish(level, lockedLiving, watch, player.getUUID(), 100);
        } else {
            for (LivingEntity hostile : level.getEntitiesOfClass(LivingEntity.class,
                    new AABB(impact, impact).inflate(10.0),
                    e -> MilitaryRtsServer.validHostileTarget(player, level, e))) {
                ReconFireNet.publish(level, hostile, watch, player.getUUID(), 100);
            }
        }
        for (int i = 1; i <= 18; i++) {
            Vec3 pt = podOrigin.lerp(impact.add(0.0, 0.5, 0.0), i / 18.0);
            level.sendParticles(GREEN_LASER, pt.x, pt.y, pt.z, 2, 0.06, 0.06, 0.06, 0.0);
        }
        level.sendParticles(ParticleTypes.HAPPY_VILLAGER, impact.x, impact.y + 0.6, impact.z, 12, 0.7, 0.4, 0.7, 0.03);
        level.playSound(null, BlockPos.containing(impact), SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.PLAYERS, 1.2F, 1.65F);
        int ammo = drone instanceof MilitaryAttackUav ucav ? ucav.ammo() : 0;
        boolean armed = drone instanceof MilitaryAttackUav;
        if (player.connection != null) {
            PacketDistributor.sendToPlayer(player, new DroneStatePayload(true, drone.getId(), ammo, armed,
                    DroneReconPayload.strikeEtaTicks(payload.strikeMode()), payload.strikeMode()));
        }
        player.displayClientMessage(Component.translatable("message.blacklight.rts.laser_fired"), true);
    }

    private static void releasePodEntity(net.minecraft.server.MinecraftServer server, PodSession session) {
        if (server == null || session == null || !session.temporarySummon()) return;
        ServerLevel origLevel = server.getLevel(session.dimension());
        if (origLevel == null) return;
        Entity e = origLevel.getEntity(session.droneId());
        if (e != null && e.getPersistentData().hasUUID(POD_OWNER_TAG)) {
            e.discard();
        }
    }

    private static void releasePodEntity(ServerPlayer player, PodSession session) {
        if (player == null) return;
        releasePodEntity(player.getServer(), session);
    }

    public static void stop(ServerPlayer player) {
        if (player == null) return;
        PodSession removed = ACTIVE_POD.remove(player.getUUID());
        if (removed != null) releasePodEntity(player, removed);
        if (player.connection != null) {
            PacketDistributor.sendToPlayer(player, new DroneStatePayload(false, -1, 0, false));
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        var server = event.getServer();
        for (PodSession s : java.util.List.copyOf(ACTIVE_POD.values())) {
            releasePodEntity(server, s);
        }
        ACTIVE_POD.clear();
        LAUNCH_COOLDOWNS.clear();
        LAST_LAUNCH_TICK.clear();
        LAST_LASER_TICK.clear();
    }

    @SubscribeEvent
    public static void onPlayerDeath(net.neoforged.neoforge.event.entity.living.LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && ACTIVE_POD.containsKey(p.getUUID())) stop(p);
    }

    @SubscribeEvent
    public static void onPlayerClone(PlayerEvent.Clone event) {
        if (event.getEntity() instanceof ServerPlayer p && ACTIVE_POD.containsKey(p.getUUID())) stop(p);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            PodSession removed = ACTIVE_POD.remove(p.getUUID());
            if (removed != null) releasePodEntity(p, removed);
            long now = p.serverLevel().getGameTime();
            LAUNCH_COOLDOWNS.entrySet().removeIf(entry -> entry.getValue() <= now);
            LAST_LAUNCH_TICK.remove(p.getUUID());
            LAST_LASER_TICK.remove(p.getUUID());
        }
    }

    @SubscribeEvent
    public static void onPlayerTick(net.neoforged.neoforge.event.tick.PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (player.tickCount % 10 != 0) return;
        PodSession session = ACTIVE_POD.get(player.getUUID());
        if (session == null) return;
        ServerLevel level = player.serverLevel();
        if (!player.isAlive() || player.isSpectator() || player.isPassenger()
                || !MilitaryRtsServer.canCommandMilitaryRts(player)
                || !level.dimension().equals(session.dimension())) {
            stop(player);
            return;
        }
        Entity drone = level.getEntity(session.droneId());
        if (drone == null || !drone.isAlive() || drone.isRemoved()
                || drone.distanceToSqr(player) > MAX_LASER_RANGE * MAX_LASER_RANGE) {
            stop(player);
            return;
        }
        int ammo = drone instanceof MilitaryAttackUav ucav ? ucav.ammo() : 0;
        boolean armed = drone instanceof MilitaryAttackUav;
        PacketDistributor.sendToPlayer(player, new DroneStatePayload(true, drone.getId(), ammo, armed));
    }

    @SubscribeEvent
    public static void onDimChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) stop(p);
    }
}
