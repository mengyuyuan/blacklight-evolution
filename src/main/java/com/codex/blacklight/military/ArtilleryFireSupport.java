package com.codex.blacklight.military;

import com.codex.blacklight.disguise.DisguiseSystem;
import com.codex.blacklight.entity.BlacklightHive;
import com.codex.blacklight.entity.BlackwatchHelicopter;
import com.codex.blacklight.entity.EncounterKind;
import com.codex.blacklight.entity.EncounterMob;
import com.codex.blacklight.entity.MilitaryAttackUav;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.military.aircraft.WingAircraft;
import com.codex.blacklight.registry.ModAttachments;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * Real server-authoritative indirect curved-arc artillery (24-145m), A-10C GAU-8 30mm strafing runs,
 * F-35A/C precision JDAM strikes, and DDG-79 naval gunfire salvos.
 * Strictly friendly-safe, PvP-aware, chunk-load safe, and CME-safe.
 */
@EventBusSubscriber(modid = "blacklight")
public final class ArtilleryFireSupport {
    public static final double HOWITZER_MIN_RANGE = 24.0;
    public static final double HOWITZER_MAX_RANGE = 145.0;
    public static final float HOWITZER_DAMAGE = 44.0F;
    public static final double HOWITZER_RADIUS = 6.5;

    private static final int MAX_PENDING_PER_LEVEL = 64;
    private static final Map<ServerLevel, List<StrikeOrder>> PENDING = new WeakHashMap<>();
    private static final ThreadLocal<Boolean> MILITARY_ORDNANCE_CONTEXT = ThreadLocal.withInitial(() -> Boolean.FALSE);

    private enum StrikeKind { HOWITZER_ARC, A10_STRAFE_SHOT, F35_JDAM, NAVAL_SHELL }

    private static final class StrikeOrder {
        final StrikeKind kind;
        final Vec3 origin;
        final Vec3 target;
        final double apexY;
        final int delayTicks;
        final int totalFlightTicks;
        final float damage;
        final double radius;
        final UUID callerId;
        final boolean playerCaller;
        final boolean blackwatch;
        int age;
        boolean whistled;

        StrikeOrder(StrikeKind kind, Vec3 origin, Vec3 target, double apexY,
                    int delayTicks, int totalFlightTicks, float damage, double radius,
                    UUID callerId, boolean playerCaller, boolean blackwatch) {
            this.kind = kind;
            this.origin = origin;
            this.target = target;
            this.apexY = apexY;
            this.delayTicks = Math.max(0, delayTicks);
            this.totalFlightTicks = Math.max(1, totalFlightTicks);
            this.damage = damage;
            this.radius = radius;
            this.callerId = callerId;
            this.playerCaller = playerCaller;
            this.blackwatch = blackwatch;
        }
    }

    private ArtilleryFireSupport() {}

    /** Pure ballistic flight duration in ticks for curved-arc artillery. */
    public static int flightTicks(double horizontalDistance) {
        return Mth.clamp((int) Math.round(20.0 + Math.max(0.0, horizontalDistance) * 0.18), 22, 46);
    }

    /** Pure parabolic curve point at normalized progress t in [0, 1]. */
    public static Vec3 parabolicPoint(Vec3 start, Vec3 end, double apexY, double t) {
        double u = Mth.clamp(t, 0.0, 1.0);
        double x = Mth.lerp(u, start.x, end.x);
        double z = Mth.lerp(u, start.z, end.z);
        double linearY = Mth.lerp(u, start.y, end.y);
        double arch = 4.0 * u * (1.0 - u) * Math.max(0.0, apexY - (start.y + end.y) * 0.5);
        return new Vec3(x, linearY + arch, z);
    }

    /** Pure radial blast falloff (minimum 35% at perimeter edge). */
    public static float splashDamage(float baseDamage, double distance, double radius) {
        if (!Float.isFinite(baseDamage) || radius <= 0.0 || distance < 0.0 || distance > radius) return 0.0F;
        double falloff = Mth.clamp(1.0 - (distance / radius) * 0.65, 0.35, 1.0);
        return (float) (baseDamage * falloff);
    }

    /**
     * Heavy military ordnance (tanks, curved artillery, rockets, A-10/F-35/MQ-9 strikes) penetrates Hive shell.
     * Rejects NaN/Inf and keeps vanilla TNT/End Crystal/Nether Bed explosions under HiveDefense.chipDamage.
     */
    public static boolean isHeavyMilitaryOrdnance(DamageSource source, float amount) {
        if (source == null || !Float.isFinite(amount) || amount < 14.0F) return false;
        if (Boolean.TRUE.equals(MILITARY_ORDNANCE_CONTEXT.get())) return true;
        Entity direct = source.getDirectEntity();
        Entity attacker = source.getEntity();
        return direct instanceof com.codex.blacklight.firearms.VehicleOrdnanceProjectile
                || direct instanceof com.codex.blacklight.firearms.OrdnanceProjectile
                || direct instanceof MilitaryAttackUav
                || direct instanceof WingAircraft
                || direct instanceof BlackwatchHelicopter
                || attacker instanceof MilitaryVehicle
                || attacker instanceof MilitaryAttackUav
                || attacker instanceof WingAircraft
                || attacker instanceof BlackwatchHelicopter
                || (attacker instanceof MilitarySoldier && source.is(net.minecraft.tags.DamageTypeTags.IS_EXPLOSION));
    }

    /** Heavy ordnance penetration damage applied to a Hive (finite-safe). */
    public static float heavyOrdnanceDamage(float rawAmount) {
        if (!Float.isFinite(rawAmount) || rawAmount <= 0.0F) return 0.0F;
        return Math.max(8.0F, Math.min(80.0F, rawAmount * 0.5F));
    }

    /** Shared PvP / self / ally / undercover disguise protection check for all military strikes. */
    public static boolean isProtectedFromStrike(ServerLevel level, LivingEntity attacker, LivingEntity target) {
        if (target == null || !target.isAlive() || target.isRemoved()) return true;
        if (target == attacker) return true;
        if (attacker != null && (attacker.isAlliedTo(target) || target.isAlliedTo(attacker))) return true;
        if (target instanceof MilitarySoldier && !BlacklightInfectionSystem.isInfected(target)) return true;
        if (target instanceof com.codex.blacklight.city.CityResident && !BlacklightInfectionSystem.isInfected(target)) return true;
        if (target instanceof Player p) {
            if (p.isCreative() || p.isSpectator() || !BlacklightInfectionSystem.isInfected(p)) return true;
            if (DisguiseSystem.active(p) && p.getData(ModAttachments.PLAYER_STATE).getAlert() == 0) return true;
            if (attacker instanceof ServerPlayer sp && p instanceof ServerPlayer tp) {
                if (!level.getServer().isPvpAllowed() || !sp.canHarmPlayer(tp)) return true;
            }
        }
        return !BlacklightInfectionSystem.isInfected(target) && !(target instanceof BlacklightHive);
    }

    private static boolean loadedInBounds(ServerLevel level, int x, int y, int z) {
        BlockPos bp = new BlockPos(x, y, z);
        return level.hasChunkAt(bp) && level.getWorldBorder().isWithinBounds(bp);
    }

    /** Fire a real curved-arc shell from a Howitzer/Field Gun toward a distant target point (24-145m). */
    public static boolean launchHowitzerShell(ServerLevel level, MilitaryVehicle vehicle,
                                              LivingEntity gunner, Vec3 targetPos) {
        if (level == null || vehicle == null || targetPos == null) return false;
        Vec3 start = vehicle.position().add(0.0, vehicle.definition().height() + 0.85, 0.0);
        double horiz = Math.hypot(targetPos.x - start.x, targetPos.z - start.z);
        if (horiz < HOWITZER_MIN_RANGE || horiz > HOWITZER_MAX_RANGE) return false;
        BlockPos targetBp = BlockPos.containing(targetPos);
        if (!level.hasChunkAt(targetBp) || !level.getWorldBorder().isWithinBounds(targetBp)) return false;

        int flight = flightTicks(horiz);
        double apexY = Math.max(start.y, targetPos.y) + Mth.clamp(horiz * 0.36, 18.0, 58.0);
        var list = PENDING.computeIfAbsent(level, k -> new ArrayList<>());
        if (list.size() >= MAX_PENDING_PER_LEVEL) return false;

        level.playSound(null, vehicle.blockPosition(), SoundEvents.GENERIC_EXPLODE.value(),
                SoundSource.HOSTILE, 2.2F, 0.62F);
        level.sendParticles(ParticleTypes.EXPLOSION, start.x, start.y, start.z, 2, 0.4, 0.4, 0.4, 0.02);
        level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, start.x, start.y + 0.4, start.z, 14, 0.7, 0.5, 0.7, 0.06);
        level.sendParticles(ParticleTypes.FLAME, start.x, start.y + 0.2, start.z, 8, 0.3, 0.3, 0.3, 0.08);

        boolean watch = vehicle.faction() == MilitaryFaction.BLACKWATCH;
        list.add(new StrikeOrder(StrikeKind.HOWITZER_ARC, start, targetPos, apexY,
                0, flight, HOWITZER_DAMAGE, HOWITZER_RADIUS,
                gunner != null ? gunner.getUUID() : null, gunner instanceof Player, watch));
        return true;
    }

    /** Schedule an off-map or battery-linked 3-shell curved artillery barrage onto a target area (chunk-load safe). */
    public static int scheduleArtilleryBarrage(ServerLevel level, Vec3 targetCenter, boolean blackwatch,
                                               LivingEntity caller, int shells) {
        if (level == null || targetCenter == null) return 0;
        int count = Mth.clamp(shells, 1, 5);
        var list = PENDING.computeIfAbsent(level, k -> new ArrayList<>());
        if (list.size() + count > MAX_PENDING_PER_LEVEL) return 0;
        Vec3 origin = null;
        var vehicles = level.getEntitiesOfClass(MilitaryVehicle.class,
                new AABB(targetCenter, targetCenter).inflate(HOWITZER_MAX_RANGE),
                v -> v.health() > 0 && !v.isRemoved()
                        && v.fieldEquipment() == com.codex.blacklight.military.vehicle.FieldEquipment.HOWITZER);
        if (!vehicles.isEmpty()) {
            origin = vehicles.getFirst().position().add(0.0, 2.8, 0.0);
        }
        if (origin == null) {
            origin = targetCenter.add(-78.0, 34.0, -54.0);
        }
        int scheduled = 0;
        for (int i = 0; i < count; i++) {
            double angle = i * 2.15;
            double spread = i == 0 ? 0.0 : 3.2 + i * 1.1;
            double tx = targetCenter.x + Math.cos(angle) * spread;
            double tz = targetCenter.z + Math.sin(angle) * spread;
            int bx = Mth.floor(tx), bz = Mth.floor(tz);
            if (!loadedInBounds(level, bx, Mth.floor(targetCenter.y), bz)) continue;
            int ty = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
            Vec3 impact = new Vec3(tx, ty + 0.1, tz);
            double horiz = Math.hypot(impact.x - origin.x, impact.z - origin.z);
            int flight = flightTicks(horiz);
            double apexY = Math.max(origin.y, impact.y) + Mth.clamp(horiz * 0.35, 22.0, 56.0);
            list.add(new StrikeOrder(StrikeKind.HOWITZER_ARC, origin, impact, apexY,
                    i * 9, flight, HOWITZER_DAMAGE, HOWITZER_RADIUS,
                    caller != null ? caller.getUUID() : null, caller instanceof Player, blackwatch));
            scheduled++;
        }
        if (scheduled > 0 && loadedInBounds(level, Mth.floor(targetCenter.x), Mth.floor(targetCenter.y), Mth.floor(targetCenter.z))) {
            level.playSound(null, BlockPos.containing(targetCenter), SoundEvents.EXPERIENCE_ORB_PICKUP,
                    SoundSource.PLAYERS, 0.9F, 1.35F);
        }
        return scheduled;
    }

    /** Schedule an A-10C Warthog GAU-8 30mm explosive strafing corridor across targetCenter (chunk-load safe). */
    public static int scheduleA10Strafe(ServerLevel level, Vec3 targetCenter, Vec3 runDir,
                                        boolean blackwatch, LivingEntity caller) {
        if (level == null || targetCenter == null) return 0;
        var list = PENDING.computeIfAbsent(level, k -> new ArrayList<>());
        int bursts = 9;
        if (list.size() + bursts > MAX_PENDING_PER_LEVEL) return 0;
        Vec3 dir = (runDir == null || runDir.horizontalDistanceSqr() < 1e-4)
                ? new Vec3(1.0, 0.0, 0.35).normalize()
                : new Vec3(runDir.x, 0.0, runDir.z).normalize();
        Vec3 gunOrigin = targetCenter.subtract(dir.scale(34.0)).add(0.0, 38.0, 0.0);
        int scheduled = 0;
        for (int i = 0; i < bursts; i++) {
            double offset = -12.0 + i * 3.0;
            double tx = targetCenter.x + dir.x * offset;
            double tz = targetCenter.z + dir.z * offset;
            int bx = Mth.floor(tx), bz = Mth.floor(tz);
            if (!loadedInBounds(level, bx, Mth.floor(targetCenter.y), bz)) continue;
            int ty = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
            Vec3 hit = new Vec3(tx, ty + 0.1, tz);
            list.add(new StrikeOrder(StrikeKind.A10_STRAFE_SHOT, gunOrigin, hit, gunOrigin.y,
                    8 + i * 2, 4, 24.0F, 3.8,
                    caller != null ? caller.getUUID() : null, caller instanceof Player, blackwatch));
            scheduled++;
        }
        if (scheduled > 0 && loadedInBounds(level, Mth.floor(targetCenter.x), Mth.floor(targetCenter.y), Mth.floor(targetCenter.z))) {
            level.playSound(null, BlockPos.containing(targetCenter), SoundEvents.PHANTOM_SWOOP,
                    SoundSource.HOSTILE, 2.2F, 0.55F);
        }
        return scheduled;
    }

    /** Schedule an F-35A/C precision JDAM strike (64 dmg, 8m blast) + auto anti-air sweep vs Flyers. */
    public static boolean scheduleF35Jdam(ServerLevel level, Vec3 targetCenter,
                                          boolean blackwatch, LivingEntity caller) {
        if (level == null || targetCenter == null) return false;
        BlockPos bp = BlockPos.containing(targetCenter);
        if (!level.hasChunkAt(bp) || !level.getWorldBorder().isWithinBounds(bp)) return false;
        var list = PENDING.computeIfAbsent(level, k -> new ArrayList<>());
        if (list.size() >= MAX_PENDING_PER_LEVEL) return false;
        Vec3 dropOrigin = targetCenter.add(-26.0, 54.0, -18.0);
        list.add(new StrikeOrder(StrikeKind.F35_JDAM, dropOrigin, targetCenter, dropOrigin.y,
                0, 20, 64.0F, 8.0,
                caller != null ? caller.getUUID() : null, caller instanceof Player, blackwatch));
        level.playSound(null, bp, SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.HOSTILE, 2.4F, 0.55F);

        var flyers = level.getEntitiesOfClass(EncounterMob.class,
                new AABB(targetCenter, targetCenter).inflate(48.0),
                m -> m.isAlive() && m.kind() == EncounterKind.FLYER && !isProtectedFromStrike(level, caller, m));
        int intercepts = 0;
        for (var flyer : flyers) {
            if (++intercepts > 2) break;
            flyer.invulnerableTime = 0;
            flyer.hurt(level.damageSources().explosion(null, caller), 72.0F);
            level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, flyer.getX(), flyer.getY() + 0.6, flyer.getZ(), 1, 0.3, 0.3, 0.3, 0.0);
            level.sendParticles(ParticleTypes.FLAME, flyer.getX(), flyer.getY() + 0.6, flyer.getZ(), 18, 0.8, 0.8, 0.8, 0.12);
        }
        return true;
    }

    /** Schedule a 3-round DDG-79 127mm naval gunfire salvo onto targetCenter (chunk-load safe). */
    public static int scheduleNavalSalvo(ServerLevel level, Vec3 targetCenter, boolean blackwatch, LivingEntity caller) {
        if (level == null || targetCenter == null) return 0;
        var list = PENDING.computeIfAbsent(level, k -> new ArrayList<>());
        if (list.size() + 3 > MAX_PENDING_PER_LEVEL) return 0;
        Vec3 shipOrigin = targetCenter.add(0.0, 48.0, 120.0);
        int scheduled = 0;
        for (int i = 0; i < 3; i++) {
            double tx = targetCenter.x + (i - 1) * 4.5;
            double tz = targetCenter.z + ((i % 2 == 0) ? -2.5 : 3.0);
            int bx = Mth.floor(tx), bz = Mth.floor(tz);
            if (!loadedInBounds(level, bx, Mth.floor(targetCenter.y), bz)) continue;
            int ty = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
            Vec3 hit = new Vec3(tx, ty + 0.1, tz);
            list.add(new StrikeOrder(StrikeKind.NAVAL_SHELL, shipOrigin, hit, shipOrigin.y + 30.0,
                    i * 12, 28, 54.0F, 7.2,
                    caller != null ? caller.getUUID() : null, caller instanceof Player, blackwatch));
            scheduled++;
        }
        return scheduled;
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        PENDING.clear();
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var list = PENDING.get(level);
        if (list == null || list.isEmpty()) return;

        List<StrikeOrder> matured = null;
        Iterator<StrikeOrder> it = list.iterator();
        while (it.hasNext()) {
            StrikeOrder order = it.next();
            order.age++;
            if (order.age <= order.delayTicks) continue;
            int flightAge = order.age - order.delayTicks;
            double t = (double) flightAge / (double) order.totalFlightTicks;
            Vec3 pos = order.kind == StrikeKind.A10_STRAFE_SHOT || order.kind == StrikeKind.F35_JDAM
                    ? order.origin.lerp(order.target, Mth.clamp(t, 0.0, 1.0))
                    : parabolicPoint(order.origin, order.target, order.apexY, t);

            if (level.hasChunkAt(BlockPos.containing(pos))) {
                if (order.kind == StrikeKind.A10_STRAFE_SHOT) {
                    level.sendParticles(ParticleTypes.FLAME, pos.x, pos.y, pos.z, 3, 0.12, 0.12, 0.12, 0.02);
                    level.sendParticles(ParticleTypes.SMOKE, pos.x, pos.y, pos.z, 2, 0.1, 0.1, 0.1, 0.01);
                } else {
                    level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, pos.x, pos.y, pos.z, 2, 0.15, 0.15, 0.15, 0.01);
                    level.sendParticles(ParticleTypes.FLAME, pos.x, pos.y, pos.z, 2, 0.08, 0.08, 0.08, 0.01);
                }
            }
            if (!order.whistled && order.totalFlightTicks - flightAge <= 8 && order.kind != StrikeKind.A10_STRAFE_SHOT) {
                order.whistled = true;
                if (level.hasChunkAt(BlockPos.containing(order.target))) {
                    level.playSound(null, BlockPos.containing(order.target), SoundEvents.FIREWORK_ROCKET_TWINKLE,
                            SoundSource.HOSTILE, 1.4F, 0.45F);
                }
            }

            if (flightAge >= order.totalFlightTicks) {
                it.remove();
                if (matured == null) matured = new ArrayList<>(4);
                matured.add(order);
            }
        }
        if (matured != null) {
            for (StrikeOrder order : matured) {
                detonate(level, order);
            }
        }
    }

    private static void detonate(ServerLevel level, StrikeOrder order) {
        BlockPos impactBlock = BlockPos.containing(order.target);
        if (!level.hasChunkAt(impactBlock)) return;

        Entity callerEntity = order.callerId != null ? level.getEntity(order.callerId) : null;
        if (callerEntity == null && order.playerCaller && order.callerId != null) {
            callerEntity = level.getServer().getPlayerList().getPlayer(order.callerId);
        }
        LivingEntity attacker = callerEntity instanceof LivingEntity living ? living : null;
        var dmgSource = level.damageSources().explosion(null, attacker);

        if (order.kind == StrikeKind.A10_STRAFE_SHOT) {
            level.playSound(null, impactBlock, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 1.35F, 1.45F);
            level.sendParticles(ParticleTypes.EXPLOSION, order.target.x, order.target.y + 0.5, order.target.z, 2, 0.5, 0.4, 0.5, 0.04);
            level.sendParticles(ParticleTypes.FLAME, order.target.x, order.target.y + 0.5, order.target.z, 10, 0.9, 0.7, 0.9, 0.09);
            level.sendParticles(ParticleTypes.LARGE_SMOKE, order.target.x, order.target.y + 0.8, order.target.z, 6, 0.8, 0.6, 0.8, 0.04);
        } else {
            level.playSound(null, impactBlock, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 2.8F, 0.68F);
            level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, order.target.x, order.target.y + 0.8, order.target.z, 2, 0.6, 0.5, 0.6, 0.0);
            level.sendParticles(ParticleTypes.FLAME, order.target.x, order.target.y + 0.8, order.target.z, 28, 1.8, 1.4, 1.8, 0.14);
            level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, order.target.x, order.target.y + 1.2, order.target.z, 24, 1.9, 1.6, 1.9, 0.07);
            level.sendParticles(ParticleTypes.CLOUD, order.target.x, order.target.y + 0.4, order.target.z, 16, 2.4, 0.4, 2.4, 0.09);
        }

        AABB blastBox = new AABB(order.target, order.target).inflate(order.radius);
        MILITARY_ORDNANCE_CONTEXT.set(Boolean.TRUE);
        try {
            for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, blastBox, LivingEntity::isAlive)) {
                if (order.playerCaller && target instanceof Player
                        && (attacker == null || !level.getServer().isPvpAllowed())) {
                    continue;
                }
                if (isProtectedFromStrike(level, attacker, target)) continue;
                double dist = target.getBoundingBox().getCenter().distanceTo(order.target);
                float dmg = splashDamage(order.damage, dist, order.radius);
                if (dmg <= 0.0F) continue;
                if (!(target instanceof Player)) {
                    target.invulnerableTime = Math.min(target.invulnerableTime, 1);
                }
                if (target.hurt(dmgSource, dmg) && !(target instanceof BlacklightHive)) {
                    Vec3 push = target.position().subtract(order.target);
                    double hLen = Math.max(0.1, push.horizontalDistance());
                    double kb = (1.0 - Mth.clamp(target.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE), 0.0, 0.9));
                    target.push((push.x / hLen) * 0.65 * kb, 0.34 * kb, (push.z / hLen) * 0.65 * kb);
                    target.hurtMarked = true;
                }
            }
        } finally {
            MILITARY_ORDNANCE_CONTEXT.set(Boolean.FALSE);
        }
    }
}
