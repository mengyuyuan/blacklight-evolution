package com.codex.blacklight.swarm;

import com.codex.blacklight.entity.EncounterKind;
import com.codex.blacklight.entity.EncounterMob;
import com.codex.blacklight.mode.PrototypeModeSystem;
import com.codex.blacklight.network.FlyerProjectionPayload;
import com.codex.blacklight.network.FlyerProjectionStatePayload;
import com.codex.blacklight.registry.EncounterEntities;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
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
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Vector3f;

/**
 * Server-authoritative Prototype Consciousness Projection into a controlled Flying Infected (Flyer).
 * Lets the Prototype soar high above Futian in the Flyer's body, view the entire battlefield,
 * and paint crimson swarm focus-attack & attack-move commands directly from the sky.
 */
@EventBusSubscriber(modid = "blacklight")
public final class FlyerProjectionServer {
    public static final double MAX_PROJECTION_RANGE = 160.0;
    public static final double MAX_FLIGHT_SPEED = 0.88;
    private static final DustParticleOptions CRIMSON_BEAM = new DustParticleOptions(new Vector3f(0.95F, 0.14F, 0.18F), 1.4F);

    private static final class Session {
        final UUID flyerId;
        float yaw;
        float pitch;
        float forward;
        float strafe;
        float vertical;
        long lastInputTick;
        long lastOrderTick;

        Session(UUID flyerId, float yaw, float pitch, long now) {
            this.flyerId = flyerId;
            this.yaw = yaw;
            this.pitch = pitch;
            this.lastInputTick = now;
        }
    }

    private static final Map<UUID, Session> SESSIONS = new HashMap<>();

    private FlyerProjectionServer() {}

    public static boolean isProjecting(UUID playerId) {
        return playerId != null && SESSIONS.containsKey(playerId);
    }

    /** Pure headless-testable flight velocity solver (clamped speed, finite inputs). */
    public static Vec3 computeFlightVelocity(float yawDeg, float pitchDeg, float forward, float strafe, float vertical) {
        if (!Float.isFinite(yawDeg) || !Float.isFinite(pitchDeg)) return Vec3.ZERO;
        float f = Mth.clamp(Float.isFinite(forward) ? forward : 0F, -1F, 1F);
        float s = Mth.clamp(Float.isFinite(strafe) ? strafe : 0F, -1F, 1F);
        float v = Mth.clamp(Float.isFinite(vertical) ? vertical : 0F, -1F, 1F);
        double rad = Math.toRadians(yawDeg);
        double fx = -Math.sin(rad);
        double fz = Math.cos(rad);
        double rx = -Math.cos(rad);
        double rz = -Math.sin(rad);
        double vx = (fx * f + rx * s) * MAX_FLIGHT_SPEED;
        double vz = (fz * f + rz * s) * MAX_FLIGHT_SPEED;
        double vy = (v * 0.58) - (Math.sin(Math.toRadians(Mth.clamp(pitchDeg, -60F, 60F))) * f * 0.42);
        Vec3 raw = new Vec3(vx, Mth.clamp(vy, -0.65, 0.65), vz);
        double len = raw.length();
        return len > MAX_FLIGHT_SPEED ? raw.scale(MAX_FLIGHT_SPEED / len) : raw;
    }

    public static void handle(ServerPlayer player, FlyerProjectionPayload payload) {
        if (player == null || !player.isAlive() || player.isSpectator()) {
            stop(player);
            return;
        }
        switch (payload.action()) {
            case "start" -> start(player);
            case "stop" -> stop(player);
            case "steer" -> steer(player, payload);
            case "mark_attack" -> aerialOrder(player, "focus", payload.targetEntityId(), payload.groundPos());
            case "mark_move" -> aerialOrder(player, "attack_move", -1, payload.groundPos());
            case "recall_swarm" -> aerialOrder(player, "follow", -1, null);
            default -> {}
        }
    }

    private static void start(ServerPlayer player) {
        if (!PrototypeModeSystem.isActive(player) && !player.isCreative()) {
            player.displayClientMessage(Component.translatable("message.blacklight.rts.flyer_proto_required"), true);
            return;
        }
        ServerLevel level = player.serverLevel();
        EncounterMob flyer = findOrSummonOwnedFlyer(player, level);
        if (flyer == null) {
            player.displayClientMessage(Component.translatable("message.blacklight.rts.flyer_unavailable"), true);
            return;
        }
        flyer.setPersistenceRequired();
        flyer.getPersistentData().putUUID("BlacklightFlyerProjectionOwner", player.getUUID());
        SESSIONS.put(player.getUUID(), new Session(flyer.getUUID(), player.getYRot(), 18.0F, level.getGameTime()));
        level.playSound(null, flyer.blockPosition(), SoundEvents.ENDER_DRAGON_FLAP, SoundSource.PLAYERS, 0.9F, 1.35F);
        level.sendParticles(CRIMSON_BEAM, flyer.getX(), flyer.getY() + 0.6, flyer.getZ(), 18, 0.8, 0.5, 0.8, 0.04);
        PacketDistributor.sendToPlayer(player,
                new FlyerProjectionStatePayload(true, flyer.getId(), flyer.getHealth(), flyer.getMaxHealth()));
    }

    private static EncounterMob findOrSummonOwnedFlyer(ServerPlayer player, ServerLevel level) {
        var flyers = level.getEntitiesOfClass(EncounterMob.class, player.getBoundingBox().inflate(96.0),
                m -> m.isAlive() && m.kind() == EncounterKind.FLYER
                        && (SwarmController.bound(m) || (m.getPersistentData().hasUUID("BlacklightFlyerProjectionOwner")
                                && player.getUUID().equals(m.getPersistentData().getUUID("BlacklightFlyerProjectionOwner")))));
        if (!flyers.isEmpty()) {
            flyers.sort(Comparator.comparingDouble(player::distanceToSqr));
            return flyers.getFirst();
        }
        var type = EncounterEntities.CREATURES.get(EncounterKind.FLYER);
        if (type == null) return null;
        EncounterMob created = type.get().create(level);
        if (created == null) return null;
        Vec3 spawnPos = player.position().add(0.0, 11.0, 0.0);
        BlockPos bp = BlockPos.containing(spawnPos);
        if (!level.getWorldBorder().isWithinBounds(bp) || !level.hasChunkAt(bp)) return null;
        created.moveTo(spawnPos.x, spawnPos.y, spawnPos.z, player.getYRot(), 0.0F);
        created.setCustomName(Component.translatable("entity.blacklight.flyer"));
        created.setPersistenceRequired();
        if (!level.addFreshEntity(created)) return null;
        return created;
    }

    private static void steer(ServerPlayer player, FlyerProjectionPayload p) {
        Session session = SESSIONS.get(player.getUUID());
        if (session == null) return;
        session.yaw = Float.isFinite(p.yaw()) ? Mth.wrapDegrees(p.yaw()) : session.yaw;
        session.pitch = Float.isFinite(p.pitch()) ? Mth.clamp(p.pitch(), -55F, 75F) : session.pitch;
        session.forward = Mth.clamp(Float.isFinite(p.forward()) ? p.forward() : 0F, -1F, 1F);
        session.strafe = Mth.clamp(Float.isFinite(p.strafe()) ? p.strafe() : 0F, -1F, 1F);
        session.vertical = Mth.clamp(Float.isFinite(p.vertical()) ? p.vertical() : 0F, -1F, 1F);
        session.lastInputTick = player.serverLevel().getGameTime();
    }

    private static void aerialOrder(ServerPlayer player, String swarmAction, int targetEntityId, BlockPos groundPos) {
        Session session = SESSIONS.get(player.getUUID());
        if (session == null) return;
        ServerLevel level = player.serverLevel();
        long now = level.getGameTime();
        if (now - session.lastOrderTick < 4L) return;
        session.lastOrderTick = now;

        Entity flyer = level.getEntity(session.flyerId);
        if (!(flyer instanceof EncounterMob host) || !host.isAlive()) {
            stop(player);
            return;
        }
        // Dispatch to ALL 4 squads when projecting consciousness from above for decisive battlefield impact!
        for (int g = 1; g <= 4; g++) {
            SwarmController.handle(player, swarmAction, g, targetEntityId,
                    groundPos == null ? BlockPos.ZERO : groundPos, List.of());
        }
        Vec3 targetVec = null;
        if (targetEntityId >= 0 && level.getEntity(targetEntityId) != null) {
            targetVec = level.getEntity(targetEntityId).getBoundingBox().getCenter();
        } else if (groundPos != null && !groundPos.equals(BlockPos.ZERO)) {
            targetVec = groundPos.getCenter();
        }
        if (targetVec != null && host.position().distanceToSqr(targetVec) <= MAX_PROJECTION_RANGE * MAX_PROJECTION_RANGE) {
            Vec3 from = host.position().add(0.0, 0.6, 0.0);
            for (int i = 1; i <= 14; i++) {
                Vec3 pt = from.lerp(targetVec, i / 14.0);
                level.sendParticles(CRIMSON_BEAM, pt.x, pt.y, pt.z, 2, 0.12, 0.12, 0.12, 0.01);
            }
            level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, targetVec.x, targetVec.y + 0.5, targetVec.z, 12, 0.5, 0.4, 0.5, 0.03);
        }
        level.playSound(null, host.blockPosition(), SoundEvents.WARDEN_SONIC_CHARGE, SoundSource.PLAYERS, 0.7F, 1.5F);
    }

    public static void stop(ServerPlayer player) {
        if (player == null) return;
        Session removed = SESSIONS.remove(player.getUUID());
        if (removed != null && player.level() instanceof ServerLevel level) {
            Entity e = level.getEntity(removed.flyerId);
            if (e instanceof EncounterMob host) {
                host.setNoGravity(false);
            }
        }
        PacketDistributor.sendToPlayer(player, new FlyerProjectionStatePayload(false, -1, 0F, 0F));
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Session session = SESSIONS.get(player.getUUID());
        if (session == null) return;
        ServerLevel level = player.serverLevel();
        if (!player.isAlive() || player.isSpectator()) {
            stop(player);
            return;
        }
        Entity entity = level.getEntity(session.flyerId);
        if (!(entity instanceof EncounterMob flyer) || !flyer.isAlive() || flyer.isRemoved()) {
            player.displayClientMessage(Component.translatable("message.blacklight.rts.flyer_lost"), true);
            stop(player);
            return;
        }
        // Apply server-validated aerial flight kinematics to the real 3D Flyer
        flyer.setNoGravity(true);
        flyer.fallDistance = 0.0F;
        flyer.setTarget(null);
        flyer.getNavigation().stop();

        Vec3 vel = computeFlightVelocity(session.yaw, session.pitch, session.forward, session.strafe, session.vertical);
        Vec3 next = flyer.position().add(vel);
        BlockPos nextBp = BlockPos.containing(next);
        if (level.getWorldBorder().isWithinBounds(nextBp) && level.hasChunkAt(nextBp)
                && next.distanceToSqr(player.position()) <= MAX_PROJECTION_RANGE * MAX_PROJECTION_RANGE
                && next.y >= level.getMinBuildHeight() + 8 && next.y <= level.getMaxBuildHeight() - 12) {
            flyer.setDeltaMovement(vel);
            flyer.move(MoverType.SELF, vel);
        } else {
            flyer.setDeltaMovement(Vec3.ZERO);
        }
        flyer.setYRot(session.yaw);
        flyer.setYBodyRot(session.yaw);
        flyer.setYHeadRot(session.yaw);
        flyer.setXRot(Mth.clamp(session.pitch * 0.4F, -30F, 35F));

        if (level.getGameTime() % 10L == 0L) {
            PacketDistributor.sendToPlayer(player,
                    new FlyerProjectionStatePayload(true, flyer.getId(), flyer.getHealth(), flyer.getMaxHealth()));
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) SESSIONS.remove(p.getUUID());
    }

    @SubscribeEvent
    public static void onDimChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) stop(p);
    }
}
