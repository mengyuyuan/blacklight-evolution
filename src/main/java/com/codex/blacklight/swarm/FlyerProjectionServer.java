package com.codex.blacklight.swarm;

import com.codex.blacklight.entity.EncounterKind;
import com.codex.blacklight.entity.EncounterMob;
import com.codex.blacklight.military.MilitaryRtsServer;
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
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Vector3f;

/**
 * Server-authoritative Prototype Consciousness Projection into a controlled Flying Infected (Flyer).
 * Strictly enforces owner checks (no cross-player hijack), summon cooldown, temporary-summon disposal
 * (no persistent Flyer farming/DoS), cross-dimension cleanup, and Prototype-mode validity.
 */
@EventBusSubscriber(modid = "blacklight")
public final class FlyerProjectionServer {
    public static final double MAX_PROJECTION_RANGE = 160.0;
    public static final double MAX_FLIGHT_SPEED = 0.88;
    public static final String TEMP_SUMMON_TAG = "BlacklightProjectionSummon";
    private static final int SURVIVAL_SUMMON_COOLDOWN = 300;
    private static final DustParticleOptions CRIMSON_BEAM = new DustParticleOptions(new Vector3f(0.95F, 0.14F, 0.18F), 1.4F);

    private static final class Session {
        final UUID flyerId;
        final ResourceKey<Level> dimension;
        final boolean temporarySummon;
        float yaw;
        float pitch;
        float forward;
        float strafe;
        float vertical;
        long lastOrderTick = Long.MIN_VALUE;

        Session(UUID flyerId, ResourceKey<Level> dimension, boolean temporarySummon, float yaw, float pitch) {
            this.flyerId = flyerId;
            this.dimension = dimension;
            this.temporarySummon = temporarySummon;
            this.yaw = yaw;
            this.pitch = pitch;
        }
    }

    private static final Map<UUID, Session> SESSIONS = new HashMap<>();
    private static final Map<UUID, Long> SUMMON_COOLDOWNS = new HashMap<>();
    private static final Map<UUID, Long> LAST_START_TICK = new HashMap<>();

    private FlyerProjectionServer() {}

    public static boolean isProjecting(UUID playerId) {
        return playerId != null && SESSIONS.containsKey(playerId);
    }

    /** True while a player's consciousness is actively piloting this Flyer (suppresses autonomous FlyerFlight hijacking). */
    public static boolean isProjectedHost(UUID entityId) {
        if (entityId == null || SESSIONS.isEmpty()) return false;
        for (var s : SESSIONS.values()) {
            if (entityId.equals(s.flyerId)) return true;
        }
        return false;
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
        // Minecraft strafe convention: +1 = Left (A), -1 = Right (D). At yaw 0 (+Z), left is +X (cos 0 = +1, sin 0 = 0).
        double lx = Math.cos(rad);
        double lz = Math.sin(rad);
        double vx = (fx * f + lx * s) * MAX_FLIGHT_SPEED;
        double vz = (fz * f + lz * s) * MAX_FLIGHT_SPEED;
        double vy = (v * 0.58) - (Math.sin(Math.toRadians(Mth.clamp(pitchDeg, -60F, 60F))) * f * 0.42);
        Vec3 raw = new Vec3(vx, Mth.clamp(vy, -0.65, 0.65), vz);
        double len = raw.length();
        return len > MAX_FLIGHT_SPEED ? raw.scale(MAX_FLIGHT_SPEED / len) : raw;
    }

    private static boolean canProject(ServerPlayer player) {
        return MilitaryRtsServer.canAct(player) && (PrototypeModeSystem.isActive(player) || player.isCreative());
    }

    public static void handle(ServerPlayer player, FlyerProjectionPayload payload) {
        if (player == null || !canProject(player)) {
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
        ServerLevel level = player.serverLevel();
        long nowTick = level.getGameTime();
        Long lastStart = LAST_START_TICK.get(player.getUUID());
        if (lastStart != null && nowTick >= lastStart && nowTick - lastStart < 10L) {
            PacketDistributor.sendToPlayer(player, new FlyerProjectionStatePayload(false, -1, 0F, 0F));
            return;
        }
        LAST_START_TICK.put(player.getUUID(), nowTick);
        // Clean up any existing projection session before binding a new host (prevents abandoned NoGravity Flyers!)
        if (SESSIONS.containsKey(player.getUUID())) {
            releaseSessionEntity(player, SESSIONS.remove(player.getUUID()));
        }
        EncounterMob owned = findOwnedFlyer(player, level);
        boolean tempSummon = false;
        EncounterMob flyer = owned;
        if (flyer == null) {
            long now = level.getGameTime();
            long readyAt = SUMMON_COOLDOWNS.getOrDefault(player.getUUID(), 0L);
            if (!player.isCreative() && now < readyAt) {
                int rem = Math.max(1, (int) Math.ceil((readyAt - now) / 20.0));
                player.displayClientMessage(Component.translatable("message.blacklight.rts.support_cooldown", rem), true);
                PacketDistributor.sendToPlayer(player, new FlyerProjectionStatePayload(false, -1, 0F, 0F));
                return;
            }
            flyer = summonTemporaryFlyer(player, level);
            if (flyer == null) {
                player.displayClientMessage(Component.translatable("message.blacklight.rts.flyer_unavailable"), true);
                PacketDistributor.sendToPlayer(player, new FlyerProjectionStatePayload(false, -1, 0F, 0F));
                return;
            }
            tempSummon = true;
            if (!player.isCreative()) SUMMON_COOLDOWNS.put(player.getUUID(), now + SURVIVAL_SUMMON_COOLDOWN);
        }
        SESSIONS.put(player.getUUID(), new Session(flyer.getUUID(), level.dimension(), tempSummon, player.getYRot(), 18.0F));
        level.playSound(null, flyer.blockPosition(), SoundEvents.ENDER_DRAGON_FLAP, SoundSource.PLAYERS, 0.9F, 1.35F);
        level.sendParticles(CRIMSON_BEAM, flyer.getX(), flyer.getY() + 0.6, flyer.getZ(), 18, 0.8, 0.5, 0.8, 0.04);
        PacketDistributor.sendToPlayer(player,
                new FlyerProjectionStatePayload(true, flyer.getId(), flyer.getHealth(), flyer.getMaxHealth()));
    }

    private static EncounterMob findOwnedFlyer(ServerPlayer player, ServerLevel level) {
        UUID pid = player.getUUID();
        var flyers = level.getEntitiesOfClass(EncounterMob.class, player.getBoundingBox().inflate(MAX_PROJECTION_RANGE),
                m -> m.isAlive() && !m.isRemoved() && m.kind() == EncounterKind.FLYER
                        && !m.getPersistentData().getBoolean(TEMP_SUMMON_TAG)
                        && SwarmController.bound(m) && pid.equals(SwarmController.order(m).getUUID("Owner")));
        if (flyers.isEmpty()) return null;
        flyers.sort(Comparator.comparingDouble(player::distanceToSqr));
        return flyers.getFirst();
    }

    private static EncounterMob summonTemporaryFlyer(ServerPlayer player, ServerLevel level) {
        var type = EncounterEntities.CREATURES.get(EncounterKind.FLYER);
        if (type == null) return null;
        EncounterMob created = type.get().create(level);
        if (created == null) return null;
        Vec3 spawnPos = player.position().add(0.0, 11.0, 0.0);
        BlockPos bp = BlockPos.containing(spawnPos);
        if (level.isOutsideBuildHeight(bp) || !level.getWorldBorder().isWithinBounds(bp) || !level.hasChunkAt(bp)) return null;
        created.moveTo(spawnPos.x, spawnPos.y, spawnPos.z, player.getYRot(), 0.0F);
        if (!level.noCollision(created)) return null;
        created.setCustomName(Component.translatable("entity.blacklight.flyer"));
        created.getPersistentData().putBoolean(TEMP_SUMMON_TAG, true);
        created.getPersistentData().putBoolean("BlacklightAssimilationSettled", true);
        created.getPersistentData().putUUID("BlacklightFlyerProjectionOwner", player.getUUID());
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
    }

    private static void aerialOrder(ServerPlayer player, String swarmAction, int targetEntityId, BlockPos groundPos) {
        Session session = SESSIONS.get(player.getUUID());
        if (session == null) return;
        ServerLevel level = player.serverLevel();
        if (!level.dimension().equals(session.dimension)) { stop(player); return; }
        long now = level.getGameTime();
        if (session.lastOrderTick != Long.MIN_VALUE && now >= session.lastOrderTick && now - session.lastOrderTick < 6L) return;
        session.lastOrderTick = now;

        Entity flyer = level.getEntity(session.flyerId);
        if (!(flyer instanceof EncounterMob host) || !host.isAlive()) {
            stop(player);
            return;
        }
        int accepted = SwarmController.handleAerialOrder(player, host, swarmAction, targetEntityId,
                groundPos == null ? BlockPos.ZERO : groundPos);
        if (accepted <= 0) return;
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

    private static void releaseSessionEntity(net.minecraft.server.MinecraftServer server, Session session) {
        if (server == null || session == null) return;
        ServerLevel origLevel = server.getLevel(session.dimension);
        if (origLevel == null) return;
        Entity e = origLevel.getEntity(session.flyerId);
        if (e instanceof EncounterMob host) {
            // Preserve native flying capability (EncounterKind.FLYER has flying == true); never ground owned Swarm Flyers!
            host.setNoGravity(host.kind().flying);
            host.setDeltaMovement(Vec3.ZERO);
            if (session.temporarySummon || host.getPersistentData().getBoolean(TEMP_SUMMON_TAG)) {
                origLevel.sendParticles(CRIMSON_BEAM, host.getX(), host.getY() + 0.5, host.getZ(), 14, 0.6, 0.4, 0.6, 0.04);
                host.discard();
            }
        }
    }

    private static void releaseSessionEntity(ServerPlayer player, Session session) {
        if (player == null) return;
        releaseSessionEntity(player.getServer(), session);
    }

    public static void stop(ServerPlayer player) {
        if (player == null) return;
        Session removed = SESSIONS.remove(player.getUUID());
        if (removed != null) releaseSessionEntity(player, removed);
        if (player.connection != null) {
            PacketDistributor.sendToPlayer(player, new FlyerProjectionStatePayload(false, -1, 0F, 0F));
        }
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Session session = SESSIONS.get(player.getUUID());
        if (session == null) return;
        if (!canProject(player) || !player.serverLevel().dimension().equals(session.dimension)) {
            stop(player);
            return;
        }
        ServerLevel level = player.serverLevel();
        Entity entity = level.getEntity(session.flyerId);
        if (!(entity instanceof EncounterMob flyer) || !flyer.isAlive() || flyer.isRemoved()) {
            player.displayClientMessage(Component.translatable("message.blacklight.rts.flyer_lost"), true);
            stop(player);
            return;
        }
        flyer.setNoGravity(true);
        flyer.fallDistance = 0.0F;
        flyer.setTarget(null);
        flyer.getNavigation().stop();

        Vec3 vel = computeFlightVelocity(session.yaw, session.pitch, session.forward, session.strafe, session.vertical);
        double curDistSq = flyer.position().distanceToSqr(player.position());
        if (curDistSq > (MAX_PROJECTION_RANGE + 32.0) * (MAX_PROJECTION_RANGE + 32.0)) {
            stop(player);
            return;
        }
        Vec3 next = flyer.position().add(vel);
        BlockPos nextBp = BlockPos.containing(next);
        double nextDistSq = next.distanceToSqr(player.position());
        double minY = level.getMinBuildHeight() + 8.0;
        double maxY = level.getMaxBuildHeight() - 12.0;
        boolean distOk = nextDistSq <= MAX_PROJECTION_RANGE * MAX_PROJECTION_RANGE || nextDistSq < curDistSq;
        boolean yOk = (next.y >= minY && next.y <= maxY)
                || (flyer.getY() < minY && next.y > flyer.getY())
                || (flyer.getY() > maxY && next.y < flyer.getY());
        if (!level.isOutsideBuildHeight(nextBp) && level.getWorldBorder().isWithinBounds(nextBp) && level.hasChunkAt(nextBp)
                && distOk && yOk) {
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
    public static void onServerStopping(ServerStoppingEvent event) {
        // Release/discard all active projection hosts BEFORE server saves chunks or fires logout!
        var server = event.getServer();
        for (Session s : List.copyOf(SESSIONS.values())) {
            releaseSessionEntity(server, s);
        }
        SESSIONS.clear();
        SUMMON_COOLDOWNS.clear();
        LAST_START_TICK.clear();
        SwarmController.clearSkillCooldowns();
    }

    @SubscribeEvent
    public static void onPlayerDeath(net.neoforged.neoforge.event.entity.living.LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && SESSIONS.containsKey(p.getUUID())) stop(p);
    }

    @SubscribeEvent
    public static void onPlayerClone(PlayerEvent.Clone event) {
        if (event.getEntity() instanceof ServerPlayer p && SESSIONS.containsKey(p.getUUID())) stop(p);
    }

    @SubscribeEvent
    public static void onTempSummonDrops(net.neoforged.neoforge.event.entity.living.LivingDropsEvent event) {
        var victim = event.getEntity();
        if (victim != null && isNoFarmSummon(victim)) {
            event.setCanceled(true);
        }
    }

    private static boolean isNoFarmSummon(Entity e) {
        var tag = e.getPersistentData();
        return tag.getBoolean(TEMP_SUMMON_TAG)
                || tag.hasUUID(com.codex.blacklight.military.DroneReconServer.POD_OWNER_TAG)
                || tag.hasUUID("BlacklightStrikeUavOwner")
                || tag.getBoolean("BlacklightAirdropQrf")
                || tag.getBoolean(com.codex.blacklight.military.FieldMedicalEvacSystem.TAG_HOSPITAL_AMBULANCE)
                || tag.getBoolean(com.codex.blacklight.military.ArmoredConvoySystem.TAG_CONVOY_ASSET)
                || tag.getBoolean(com.codex.blacklight.military.ArmoredConvoySystem.TAG_CONVOY_AMBUSH)
                || tag.hasUUID(com.codex.blacklight.military.logistics.TheaterLogisticsNetwork.TAG_LOGISTICS_SHIPMENT);
    }

    @SubscribeEvent
    public static void onEntityJoinDiskCleanup(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !event.loadedFromDisk()) return;
        Entity e = event.getEntity();
        if (e != null && (e.getPersistentData().getBoolean(TEMP_SUMMON_TAG)
                || e.getPersistentData().hasUUID(com.codex.blacklight.military.DroneReconServer.POD_OWNER_TAG))) {
            e.discard();
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onTempSummonXpDrop(net.neoforged.neoforge.event.entity.living.LivingExperienceDropEvent event) {
        var victim = event.getEntity();
        if (victim != null && isNoFarmSummon(victim)) {
            event.setDroppedExperience(0);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            Session removed = SESSIONS.remove(p.getUUID());
            if (removed != null) releaseSessionEntity(p, removed);
            // Prune only expired cooldowns so players cannot bypass cooldowns via instant relog
            long now = p.serverLevel().getGameTime();
            SUMMON_COOLDOWNS.entrySet().removeIf(entry -> entry.getValue() <= now);
            LAST_START_TICK.remove(p.getUUID());
        }
    }

    @SubscribeEvent
    public static void onDimChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) stop(p);
    }
}
