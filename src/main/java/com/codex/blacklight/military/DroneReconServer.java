package com.codex.blacklight.military;

import com.codex.blacklight.entity.BlacklightHive;
import com.codex.blacklight.entity.MilitaryAttackUav;
import com.codex.blacklight.entity.MilitaryUav;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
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
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Vector3f;

/**
 * Server-authoritative Military Drone Optical Pod (RQ-7 / MQ-9 Reaper) controller.
 * Handles launching/binding to a live airborne UAV and executing Laser Designator fire missions
 * (writing high-priority marks into ReconFireNet and firing 145m Curved-Arc Artillery, A-10C, F-35A, or Naval salvos).
 */
@EventBusSubscriber(modid = "blacklight")
public final class DroneReconServer {
    public static final double MAX_LASER_RANGE = 180.0;
    private static final DustParticleOptions GREEN_LASER = new DustParticleOptions(new Vector3f(0.18F, 0.96F, 0.42F), 1.15F);

    private static final Map<UUID, UUID> ACTIVE_POD = new HashMap<>();
    private static final Map<UUID, Long> LASER_COOLDOWN = new HashMap<>();

    private DroneReconServer() {}

    public static void handle(ServerPlayer player, DroneReconPayload payload) {
        if (player == null || !player.isAlive() || player.isSpectator()) {
            stop(player);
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
        if (!MilitaryRtsServer.canCommandMilitaryRts(player)) {
            player.displayClientMessage(Component.translatable("message.blacklight.rts.military_auth_required"), true);
            return;
        }
        ServerLevel level = player.serverLevel();
        Entity drone = findOrSpawnDrone(player, level);
        if (drone == null) {
            player.displayClientMessage(Component.translatable("message.blacklight.rts.drone_unavailable"), true);
            return;
        }
        ACTIVE_POD.put(player.getUUID(), drone.getUUID());
        int ammo = drone instanceof MilitaryAttackUav ucav ? ucav.ammo() : 0;
        boolean armed = drone instanceof MilitaryAttackUav;
        PacketDistributor.sendToPlayer(player, new DroneStatePayload(true, drone.getId(), ammo, armed));
    }

    private static Entity findOrSpawnDrone(ServerPlayer player, ServerLevel level) {
        var attackUavs = level.getEntitiesOfClass(MilitaryAttackUav.class, player.getBoundingBox().inflate(160.0),
                u -> u.isAlive() && !u.isLoiterMunition());
        if (!attackUavs.isEmpty()) {
            attackUavs.sort(Comparator.comparingDouble(player::distanceToSqr));
            return attackUavs.getFirst();
        }
        var reconUavs = level.getEntitiesOfClass(MilitaryUav.class, player.getBoundingBox().inflate(160.0), LivingEntity::isAlive);
        if (!reconUavs.isEmpty()) {
            reconUavs.sort(Comparator.comparingDouble(player::distanceToSqr));
            return reconUavs.getFirst();
        }
        MilitaryAttackUav created = EncounterEntities.STRIKE_UAV.get().create(level);
        if (created == null) return null;
        Vec3 pos = player.position().add(0.0, 34.0, 0.0);
        BlockPos bp = BlockPos.containing(pos);
        if (!level.getWorldBorder().isWithinBounds(bp) || !level.hasChunkAt(bp)) return null;
        created.setPos(pos);
        created.assignHome(pos, player.getUUID());
        created.setPersistenceRequired();
        if (!level.addFreshEntity(created)) return null;
        return created;
    }

    private static void laserDesignate(ServerPlayer player, DroneReconPayload payload) {
        if (!MilitaryRtsServer.canCommandMilitaryRts(player)) return;
        ServerLevel level = player.serverLevel();
        long now = level.getGameTime();
        int cd = player.isCreative() ? 35 : 110;
        long ready = LASER_COOLDOWN.getOrDefault(player.getUUID(), 0L);
        if (now < ready) {
            int rem = Math.max(1, (int) Math.ceil((ready - now) / 20.0));
            player.displayClientMessage(Component.translatable("message.blacklight.rts.support_cooldown", rem), true);
            return;
        }
        UUID droneId = ACTIVE_POD.get(player.getUUID());
        Entity drone = droneId != null ? level.getEntity(droneId) : null;
        Vec3 podOrigin = (drone != null && drone.isAlive())
                ? drone.position().add(0.0, -0.4, 0.0)
                : player.position().add(0.0, 32.0, 0.0);

        LivingEntity lockedLiving = null;
        Vec3 impact = null;
        if (payload.targetEntityId() >= 0 && level.getEntity(payload.targetEntityId()) instanceof LivingEntity living && living.isAlive()) {
            if (BlacklightInfectionSystem.isInfected(living) || living instanceof BlacklightHive) {
                lockedLiving = living;
                impact = living.position();
            }
        }
        if (impact == null && payload.targetPos() != null && !payload.targetPos().equals(BlockPos.ZERO)) {
            BlockPos bp = payload.targetPos();
            if (!level.hasChunkAt(bp) || !level.getWorldBorder().isWithinBounds(bp)) return;
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bp.getX(), bp.getZ());
            impact = new Vec3(bp.getX() + 0.5, Math.max(y, bp.getY()), bp.getZ() + 0.5);
        }
        if (impact == null) return;
        if (impact.distanceToSqr(podOrigin) > MAX_LASER_RANGE * MAX_LASER_RANGE
                && impact.distanceToSqr(player.position()) > MAX_LASER_RANGE * MAX_LASER_RANGE) return;

        // Publish high-priority ReconFireNet target lock so ALL nearby SPGs, tanks, helicopters, and MQ-9s converge!
        if (lockedLiving != null) {
            ReconFireNet.publish(level, lockedLiving, false, player.getUUID(), 100);
            ReconFireNet.publish(level, lockedLiving, true, player.getUUID(), 100);
        } else {
            for (LivingEntity hostile : level.getEntitiesOfClass(LivingEntity.class,
                    new net.minecraft.world.phys.AABB(impact, impact).inflate(10.0),
                    e -> e.isAlive() && (BlacklightInfectionSystem.isInfected(e) || e instanceof BlacklightHive))) {
                ReconFireNet.publish(level, hostile, false, player.getUUID(), 100);
                ReconFireNet.publish(level, hostile, true, player.getUUID(), 100);
            }
        }

        // Draw crisp volumetric green laser designator beam from drone pod to target
        for (int i = 1; i <= 18; i++) {
            Vec3 pt = podOrigin.lerp(impact.add(0.0, 0.5, 0.0), i / 18.0);
            level.sendParticles(GREEN_LASER, pt.x, pt.y, pt.z, 2, 0.06, 0.06, 0.06, 0.0);
        }
        level.sendParticles(ParticleTypes.HAPPY_VILLAGER, impact.x, impact.y + 0.6, impact.z, 12, 0.7, 0.4, 0.7, 0.03);
        level.playSound(null, BlockPos.containing(impact), SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.PLAYERS, 1.2F, 1.65F);

        boolean ok = switch (payload.strikeMode()) {
            case DroneReconPayload.STRIKE_A10 -> ArtilleryFireSupport.scheduleA10Strafe(level, impact, player.getLookAngle(), false, player) > 0;
            case DroneReconPayload.STRIKE_F35 -> ArtilleryFireSupport.scheduleF35Jdam(level, impact, false, player);
            case DroneReconPayload.STRIKE_NAVAL -> ArtilleryFireSupport.scheduleNavalSalvo(level, impact, false, player) > 0;
            default -> ArtilleryFireSupport.scheduleArtilleryBarrage(level, impact, false, player, 3) > 0;
        };
        if (ok) {
            LASER_COOLDOWN.put(player.getUUID(), now + cd);
            player.displayClientMessage(Component.translatable("message.blacklight.rts.laser_fired"), true);
        }
    }

    public static void stop(ServerPlayer player) {
        if (player == null) return;
        ACTIVE_POD.remove(player.getUUID());
        PacketDistributor.sendToPlayer(player, new DroneStatePayload(false, -1, 0, false));
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) ACTIVE_POD.remove(p.getUUID());
    }

    @SubscribeEvent
    public static void onDimChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) stop(p);
    }
}
