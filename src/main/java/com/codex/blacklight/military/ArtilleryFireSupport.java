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

    private enum StrikeKind { HOWITZER_ARC, A10_STRAFE_SHOT, A10_AGM_MISSILE, A10_ROCKET_SALVO, F35_JDAM, NAVAL_SHELL, TACTICAL_AIRDROP, MOAB_THERMOBARIC, MOAB_AFTERMATH }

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
        int droppedSlotMask;
        Vec3 flyoverStart;
        Vec3 flyoverEnd;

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
        if (target instanceof net.minecraft.world.entity.Mob mob && com.codex.blacklight.swarm.SwarmController.bound(mob)) {
            var order = com.codex.blacklight.swarm.SwarmController.order(mob);
            if (order.hasUUID("Owner") && attacker instanceof ServerPlayer sp) {
                UUID ownerId = order.getUUID("Owner");
                if (ownerId.equals(sp.getUUID())) return true;
                var owner = level.getServer().getPlayerList().getPlayer(ownerId);
                if (!level.getServer().isPvpAllowed() || (owner != null && !sp.canHarmPlayer(owner))) return true;
            }
        }
        if (target instanceof Player p) {
            if (p.isCreative() || p.isSpectator() || !BlacklightInfectionSystem.isInfected(p)) return true;
            if (DisguiseSystem.active(p) && p.getData(ModAttachments.PLAYER_STATE).getAlert() == 0) return true;
            if (attacker instanceof ServerPlayer sp && p instanceof ServerPlayer tp) {
                if (!level.getServer().isPvpAllowed() || !sp.canHarmPlayer(tp)) return true;
            }
        }
        return !BlacklightInfectionSystem.isInfected(target) && !(target instanceof BlacklightHive);
    }

    private static boolean isProtectedOfflinePlayerCaller(ServerLevel level, StrikeOrder order,
                                                          LivingEntity attacker, LivingEntity target) {
        if (!order.playerCaller || attacker != null) return false;
        if (target instanceof Player) return true;
        return target instanceof net.minecraft.world.entity.Mob mob
                && com.codex.blacklight.swarm.SwarmController.bound(mob);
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

    private static boolean finiteVec(Vec3 v) {
        return v != null && Double.isFinite(v.x) && Double.isFinite(v.y) && Double.isFinite(v.z);
    }

    private static com.codex.blacklight.military.logistics.TheaterOrdnanceLedger resolveLedger(ServerLevel level) {
        boolean futian = level.dimension().equals(com.codex.blacklight.city.CityTravel.CITY)
                && com.codex.blacklight.city.CitySystem.futian(level);
        return futian
                ? com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.get(level)
                : com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.getIfPresent(level);
    }

    /**
     * Schedule a real battery-linked curved artillery barrage onto a target area (chunk-load safe).
     * Pre-validates loaded impact points BEFORE debiting real ammunition from crewed Howitzer vehicles
     * or TheaterOrdnanceLedger ARTILLERY_HE depots — zero breech cooldown pollution, zero wasted shells!
     */
    public static int scheduleArtilleryBarrage(ServerLevel level, Vec3 targetCenter, boolean blackwatch,
                                               LivingEntity caller, int shells) {
        if (level == null || !finiteVec(targetCenter)) return 0;
        int count = Mth.clamp(shells, 1, 5);
        var list = PENDING.computeIfAbsent(level, k -> new ArrayList<>());
        if (list.size() + count > MAX_PENDING_PER_LEVEL) return 0;

        // 1) Pre-compute valid loaded in-bounds impact points BEFORE debiting a single shell!
        List<Vec3> validImpacts = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            double angle = i * 2.15;
            double spread = i == 0 ? 0.0 : 3.2 + i * 1.1;
            double tx = targetCenter.x + Math.cos(angle) * spread;
            double tz = targetCenter.z + Math.sin(angle) * spread;
            int bx = Mth.floor(tx), bz = Mth.floor(tz);
            if (!loadedInBounds(level, bx, Mth.floor(targetCenter.y), bz)) continue;
            int ty = MilitaryRtsServer.resolveGroundY(level, new BlockPos(bx, Mth.floor(targetCenter.y), bz));
            validImpacts.add(new Vec3(tx, ty + 0.1, tz));
        }
        if (validImpacts.isEmpty()) return 0;
        int needed = validImpacts.size();

        Vec3 origin = null;
        int authorizedShells = 0;
        var vehicles = level.getEntitiesOfClass(MilitaryVehicle.class,
                new AABB(targetCenter, targetCenter).inflate(HOWITZER_MAX_RANGE),
                v -> v.health() > 0 && !v.isRemoved() && !v.controlLocked()
                        && v.weaponOperator() != null && MilitaryVehicle.crewOperational(v.weaponOperator())
                        && (v.playerOwner() == null || (caller != null && caller.getUUID().equals(v.playerOwner())))
                        && v.fieldEquipment() == com.codex.blacklight.military.vehicle.FieldEquipment.HOWITZER
                        && v.inventory().ammunition("tank_he_shell") > 0);
        if (!vehicles.isEmpty()) {
            MilitaryVehicle gun = vehicles.getFirst();
            origin = gun.position().add(0.0, 2.8, 0.0);
            int spend = gun.inventory().consumeAmmunition("tank_he_shell", needed);
            if (spend > 0) {
                authorizedShells += spend;
                gun.syncVehicleState();
            }
        }
        if (authorizedShells < needed) {
            var ledger = resolveLedger(level);
            if (ledger != null && ledger.hasNodes()) {
                ledger.syncStrategicStates(level);
                BlockPos[] firedFrom = new BlockPos[1];
                int drawn = ledger.drawNearestWithOrigin(BlockPos.containing(targetCenter),
                        blackwatch ? MilitaryFaction.BLACKWATCH : MilitaryFaction.MILITARY,
                        com.codex.blacklight.military.logistics.OrdnanceType.ARTILLERY_HE,
                        needed - authorizedShells, firedFrom);
                authorizedShells += drawn;
                if (origin == null && firedFrom[0] != null) {
                    origin = Vec3.atBottomCenterOf(firedFrom[0]).add(0.0, 4.0, 0.0);
                }
            }
        }
        if (authorizedShells <= 0) {
            if (caller instanceof ServerPlayer sp) {
                sp.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.blacklight.logistics.no_artillery_ammo"), true);
                level.playSound(null, sp.blockPosition(), SoundEvents.DISPENSER_FAIL, SoundSource.PLAYERS, 0.7F, 0.75F);
            }
            return 0;
        }
        if (origin == null) {
            origin = targetCenter.add(-78.0, 34.0, -54.0);
        }
        int scheduled = 0;
        for (int i = 0; i < Math.min(authorizedShells, validImpacts.size()); i++) {
            Vec3 impact = validImpacts.get(i);
            double horiz = Math.hypot(impact.x - origin.x, impact.z - origin.z);
            int flight = flightTicks(horiz);
            double apexY = Math.max(origin.y, impact.y) + Mth.clamp(horiz * 0.35, 22.0, 56.0);
            list.add(new StrikeOrder(StrikeKind.HOWITZER_ARC, origin, impact, apexY,
                    i * 9, flight, HOWITZER_DAMAGE, HOWITZER_RADIUS,
                    caller != null ? caller.getUUID() : null, caller instanceof Player, blackwatch));
            scheduled++;
        }
        if (scheduled > 0 && scheduled < validImpacts.size() && caller instanceof ServerPlayer sp) {
            sp.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                    "message.blacklight.logistics.partial_salvo", scheduled, validImpacts.size()), true);
        }
        if (scheduled > 0 && loadedInBounds(level, Mth.floor(targetCenter.x), Mth.floor(targetCenter.y), Mth.floor(targetCenter.z))) {
            level.playSound(null, BlockPos.containing(targetCenter), SoundEvents.EXPERIENCE_ORB_PICKUP,
                    SoundSource.PLAYERS, 0.9F, 1.35F);
        }
        return scheduled;
    }

    /** Theater-billed A-10C strafe request (RTS / Drone): requires an operational airbase/carrier with GAU-8 30mm belts. */
    public static int scheduleTheaterA10Strafe(ServerLevel level, Vec3 targetCenter, Vec3 runDir,
                                               boolean blackwatch, LivingEntity caller) {
        if (level == null || !finiteVec(targetCenter)) return 0;
        BlockPos bp = BlockPos.containing(targetCenter);
        if (!loadedInBounds(level, bp.getX(), bp.getY(), bp.getZ())) return 0;
        var ledger = resolveLedger(level);
        if (ledger != null && ledger.hasNodes()) {
            ledger.syncStrategicStates(level);
            var base = ledger.drawAirSupportOrdnance(bp, com.codex.blacklight.military.logistics.OrdnanceType.GAU8_30MM, 1);
            if (base == null) {
                if (caller instanceof ServerPlayer sp) {
                    sp.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.blacklight.logistics.no_air_ordnance"), true);
                    level.playSound(null, sp.blockPosition(), SoundEvents.DISPENSER_FAIL, SoundSource.PLAYERS, 0.7F, 0.75F);
                }
                return 0;
            }
            int sent = scheduleA10Strafe(level, targetCenter, runDir, blackwatch, caller);
            if (sent <= 0) {
                ledger.refundToNode(base.id, com.codex.blacklight.military.logistics.OrdnanceType.GAU8_30MM, 1);
            }
            return sent;
        }
        return scheduleA10Strafe(level, targetCenter, runDir, blackwatch, caller);
    }

    /** Theater-billed F-35 JDAM request (RTS / Drone): requires an operational airbase/carrier with JDAM bombs. */
    public static boolean scheduleTheaterF35Jdam(ServerLevel level, Vec3 targetCenter,
                                                 boolean blackwatch, LivingEntity caller) {
        if (level == null || !finiteVec(targetCenter)) return false;
        BlockPos bp = BlockPos.containing(targetCenter);
        if (!loadedInBounds(level, bp.getX(), bp.getY(), bp.getZ())) return false;
        var ledger = resolveLedger(level);
        if (ledger != null && ledger.hasNodes()) {
            ledger.syncStrategicStates(level);
            var base = ledger.drawAirSupportOrdnance(bp, com.codex.blacklight.military.logistics.OrdnanceType.JDAM_BOMB, 1);
            if (base == null) {
                if (caller instanceof ServerPlayer sp) {
                    sp.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.blacklight.logistics.no_air_ordnance"), true);
                    level.playSound(null, sp.blockPosition(), SoundEvents.DISPENSER_FAIL, SoundSource.PLAYERS, 0.7F, 0.75F);
                }
                return false;
            }
            boolean ok = scheduleF35Jdam(level, targetCenter, blackwatch, caller);
            if (!ok) {
                ledger.refundToNode(base.id, com.codex.blacklight.military.logistics.OrdnanceType.JDAM_BOMB, 1);
            }
            return ok;
        }
        return scheduleF35Jdam(level, targetCenter, blackwatch, caller);
    }

    /** Schedule an A-10C Warthog GAU-8 30mm explosive strafing corridor across targetCenter (chunk-load safe). */
    public static int scheduleA10Strafe(ServerLevel level, Vec3 targetCenter, Vec3 runDir,
                                        boolean blackwatch, LivingEntity caller) {
        if (level == null || !finiteVec(targetCenter)) return 0;
        var list = PENDING.computeIfAbsent(level, k -> new ArrayList<>());
        int bursts = 9;
        if (list.size() + bursts > MAX_PENDING_PER_LEVEL) return 0;
        Vec3 dir = (!finiteVec(runDir) || runDir.horizontalDistanceSqr() < 1e-4)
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
            int ty = MilitaryRtsServer.resolveGroundY(level, new BlockPos(bx, Mth.floor(targetCenter.y), bz));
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

    /** Schedule an F-35A/C precision JDAM strike (64 dmg, 8m blast). Anti-air sweeps use dedicated AAM pylons! */
    public static boolean scheduleF35Jdam(ServerLevel level, Vec3 targetCenter,
                                          boolean blackwatch, LivingEntity caller) {
        if (level == null || !finiteVec(targetCenter)) return false;
        BlockPos bp = BlockPos.containing(targetCenter);
        if (!level.hasChunkAt(bp) || !level.getWorldBorder().isWithinBounds(bp)) return false;
        var list = PENDING.computeIfAbsent(level, k -> new ArrayList<>());
        if (list.size() >= MAX_PENDING_PER_LEVEL) return false;
        Vec3 dropOrigin = targetCenter.add(-26.0, 54.0, -18.0);
        list.add(new StrikeOrder(StrikeKind.F35_JDAM, dropOrigin, targetCenter, dropOrigin.y,
                0, 20, 64.0F, 8.0,
                caller != null ? caller.getUUID() : null, caller instanceof Player, blackwatch));
        level.playSound(null, bp, SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.HOSTILE, 2.4F, 0.55F);
        return true;
    }

    /** Schedule a precision AGM-65 Maverick air-to-ground missile from an A-10C pylon (56 dmg, 6.2m armor-piercing blast). */
    public static boolean scheduleA10AgmStrike(ServerLevel level, Vec3 launchPos, Vec3 targetCenter,
                                               boolean blackwatch, LivingEntity caller) {
        if (level == null || !finiteVec(targetCenter)) return false;
        BlockPos bp = BlockPos.containing(targetCenter);
        if (!level.hasChunkAt(bp) || !level.getWorldBorder().isWithinBounds(bp)) return false;
        var list = PENDING.computeIfAbsent(level, k -> new ArrayList<>());
        if (list.size() >= MAX_PENDING_PER_LEVEL) return false;
        Vec3 origin = finiteVec(launchPos) ? launchPos : targetCenter.add(-24.0, 38.0, -16.0);
        list.add(new StrikeOrder(StrikeKind.A10_AGM_MISSILE, origin, targetCenter, origin.y,
                0, 14, 56.0F, 6.2,
                caller != null ? caller.getUUID() : null, caller instanceof Player, blackwatch));
        level.playSound(null, bp, SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.HOSTILE, 2.2F, 0.72F);
        return true;
    }

    /** Schedule a 70mm Hydra aerial rocket salvo from an A-10C pod onto targetCenter. */
    public static int scheduleA10RocketBarrage(ServerLevel level, Vec3 launchPos, Vec3 targetCenter,
                                               int rockets, boolean blackwatch, LivingEntity caller) {
        if (level == null || !finiteVec(targetCenter) || rockets <= 0) return 0;
        int count = Mth.clamp(rockets, 1, 7);
        var list = PENDING.computeIfAbsent(level, k -> new ArrayList<>());
        if (list.size() + count > MAX_PENDING_PER_LEVEL) return 0;
        Vec3 origin = finiteVec(launchPos) ? launchPos : targetCenter.add(-28.0, 34.0, -14.0);
        int scheduled = 0;
        for (int i = 0; i < count; i++) {
            double ang = i * 1.9;
            double spread = 1.6 + (i % 3) * 1.8;
            double tx = targetCenter.x + Math.cos(ang) * spread;
            double tz = targetCenter.z + Math.sin(ang) * spread;
            int bx = Mth.floor(tx), bz = Mth.floor(tz);
            if (!loadedInBounds(level, bx, Mth.floor(targetCenter.y), bz)) continue;
            int ty = MilitaryRtsServer.resolveGroundY(level, new BlockPos(bx, Mth.floor(targetCenter.y), bz));
            Vec3 hit = new Vec3(tx, ty + 0.1, tz);
            list.add(new StrikeOrder(StrikeKind.A10_ROCKET_SALVO, origin, hit, origin.y,
                    i * 2, 10, 26.0F, 4.4,
                    caller != null ? caller.getUUID() : null, caller instanceof Player, blackwatch));
            scheduled++;
        }
        if (scheduled > 0 && loadedInBounds(level, Mth.floor(targetCenter.x), Mth.floor(targetCenter.y), Mth.floor(targetCenter.z))) {
            level.playSound(null, BlockPos.containing(targetCenter), SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.HOSTILE, 2.0F, 1.08F);
        }
        return scheduled;
    }

    /** Dedicated F-35 AIM-120 anti-air intercept consuming real AAM pylons against hostile Flyers. */
    public static int scheduleF35AirIntercept(ServerLevel level, Vec3 fighterPos, Vec3 targetCenter,
                                              int maxMissiles, LivingEntity caller) {
        if (level == null || !finiteVec(targetCenter) || maxMissiles <= 0) return 0;
        var flyers = level.getEntitiesOfClass(EncounterMob.class,
                new AABB(targetCenter, targetCenter).inflate(56.0),
                m -> m.isAlive() && m.kind() == EncounterKind.FLYER && !isProtectedFromStrike(level, caller, m));
        int fired = 0;
        for (var flyer : flyers) {
            if (fired >= maxMissiles) break;
            fired++;
            Vec3 start = finiteVec(fighterPos) ? fighterPos : flyer.position().add(-18.0, 14.0, -18.0);
            Vec3 end = flyer.getBoundingBox().getCenter();
            int steps = Mth.clamp((int) Math.ceil(start.distanceTo(end) * 0.9), 6, 36);
            for (int i = 0; i <= steps; i++) {
                double t = (double) i / steps;
                level.sendParticles(i % 2 == 0 ? ParticleTypes.CLOUD : ParticleTypes.FLAME,
                        Mth.lerp(t, start.x, end.x), Mth.lerp(t, start.y, end.y), Mth.lerp(t, start.z, end.z),
                        1, 0.04, 0.04, 0.04, 0.0);
            }
            flyer.invulnerableTime = 0;
            flyer.hurt(level.damageSources().explosion(null, caller), 78.0F);
            level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, flyer.getX(), flyer.getY() + 0.6, flyer.getZ(), 1, 0.3, 0.3, 0.3, 0.0);
            level.sendParticles(ParticleTypes.FLAME, flyer.getX(), flyer.getY() + 0.6, flyer.getZ(), 18, 0.8, 0.8, 0.8, 0.12);
            level.playSound(null, flyer.blockPosition(), SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.HOSTILE, 2.0F, 1.25F);
        }
        return fired;
    }

    /** Schedule a 3-round DDG-79 127mm naval gunfire salvo onto targetCenter, strictly gated on DDG-79 hull & magazine stock. */
    public static int scheduleNavalSalvo(ServerLevel level, Vec3 targetCenter, boolean blackwatch, LivingEntity caller) {
        if (level == null || !finiteVec(targetCenter)) return 0;
        var list = PENDING.computeIfAbsent(level, k -> new ArrayList<>());
        if (list.size() + 3 > MAX_PENDING_PER_LEVEL) return 0;

        // 1) Pre-compute valid loaded impact points BEFORE debiting naval magazine!
        List<Vec3> validImpacts = new ArrayList<>(3);
        for (int i = 0; i < 3; i++) {
            double tx = targetCenter.x + (i - 1) * 4.5;
            double tz = targetCenter.z + ((i % 2 == 0) ? -2.5 : 3.0);
            int bx = Mth.floor(tx), bz = Mth.floor(tz);
            if (!loadedInBounds(level, bx, Mth.floor(targetCenter.y), bz)) continue;
            int ty = MilitaryRtsServer.resolveGroundY(level, new BlockPos(bx, Mth.floor(targetCenter.y), bz));
            validImpacts.add(new Vec3(tx, ty + 0.1, tz));
        }
        if (validImpacts.isEmpty()) return 0;

        var ledger = resolveLedger(level);
        var ddg = ledger == null ? null : ledger.node(com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.NODE_DDG79_DESTROYER);
        if (ddg == null) {
            if (caller instanceof ServerPlayer sp) {
                sp.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.blacklight.logistics.ddg_lost"), true);
                level.playSound(null, sp.blockPosition(), SoundEvents.DISPENSER_FAIL, SoundSource.PLAYERS, 0.7F, 0.75F);
            }
            return 0;
        }
        int requested = ddg.isConservingAmmo() ? Math.min(2, validImpacts.size()) : validImpacts.size();
        int rounds = ledger.drawNavalGunfire(level, requested);
        if (rounds <= 0) {
            if (caller instanceof ServerPlayer sp) {
                sp.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                        ddg.destroyed || !ddg.operational
                                ? "message.blacklight.logistics.ddg_lost"
                                : "message.blacklight.logistics.no_naval_ammo"), true);
                level.playSound(null, sp.blockPosition(), SoundEvents.DISPENSER_FAIL, SoundSource.PLAYERS, 0.7F, 0.75F);
            }
            return 0;
        }
        Vec3 shipOrigin = Vec3.atBottomCenterOf(ddg.pos).add(0.0, 14.0, 0.0);
        int scheduled = 0;
        for (int i = 0; i < Math.min(rounds, validImpacts.size()); i++) {
            Vec3 hit = validImpacts.get(i);
            list.add(new StrikeOrder(StrikeKind.NAVAL_SHELL, shipOrigin, hit, shipOrigin.y + 30.0,
                    i * 12, 28, 54.0F, 7.2,
                    caller != null ? caller.getUUID() : null, caller instanceof Player, blackwatch));
            scheduled++;
        }
        if (scheduled > 0) {
            if (loadedInBounds(level, Mth.floor(targetCenter.x), Mth.floor(targetCenter.y), Mth.floor(targetCenter.z))) {
                level.playSound(null, BlockPos.containing(targetCenter), SoundEvents.GENERIC_EXPLODE.value(),
                        SoundSource.PLAYERS, 1.25F, 0.52F);
                level.playSound(null, BlockPos.containing(targetCenter), SoundEvents.EXPERIENCE_ORB_PICKUP,
                        SoundSource.PLAYERS, 0.85F, 1.15F);
            }
            if (scheduled < validImpacts.size() && caller instanceof ServerPlayer sp) {
                sp.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                        "message.blacklight.logistics.partial_salvo", scheduled, validImpacts.size()), true);
            }
        }
        return scheduled;
    }

    /**
     * Ebbtide-inspired Tactical Parachute Airdrop Support with Low-Altitude 3D C-130 Hercules Flyover:
     * Pops an emerald signal flare on the LZ, sends a 3D C-130 transport roaring overhead across the LZ
     * with 4 turboprop trails & wingtip contrails, jumps 3 QRF paratroopers (Heavy, Rifleman, Field Medic)
     * in sequence out the rear ramp under real 16-ribbed 3D PilotCanopy chutes (tracked by 3-bit slot mask),
     * drops a supply pod that rearms & heals friendly soldiers within 16m, and ground-falls-back ONLY blocked slots.
     */
    public static boolean scheduleTacticalAirdrop(ServerLevel level, Vec3 targetCenter, boolean blackwatch, LivingEntity caller) {
        if (level == null || targetCenter == null) return false;
        BlockPos bp = BlockPos.containing(targetCenter);
        if (!level.hasChunkAt(bp) || !level.getWorldBorder().isWithinBounds(bp) || level.dimensionType().hasCeiling()) {
            return false;
        }
        var list = PENDING.computeIfAbsent(level, k -> new ArrayList<>());
        if (list.size() >= MAX_PENDING_PER_LEVEL) return false;
        int gy = MilitaryRtsServer.resolveGroundY(level, bp);
        Vec3 lz = new Vec3(targetCenter.x, gy + 0.1, targetCenter.z);
        double flyY = Math.min(level.getMaxBuildHeight() - 10, gy + 32.0);
        Vec3 c130Start = new Vec3(lz.x - 88.0, flyY, lz.z - 22.0);
        Vec3 c130End = new Vec3(lz.x + 88.0, flyY, lz.z + 22.0);
        Vec3 dropOrigin = lz.add(0.0, 32.0, 0.0);
        StrikeOrder order = new StrikeOrder(StrikeKind.TACTICAL_AIRDROP, dropOrigin, lz, flyY,
                0, 70, 0.0F, 16.0,
                caller != null ? caller.getUUID() : null, caller instanceof Player, blackwatch);
        order.flyoverStart = c130Start;
        order.flyoverEnd = c130End;
        if (level.getDifficulty() == net.minecraft.world.Difficulty.PEACEFUL
                || !level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING)) {
            order.droppedSlotMask = 0b111;
        }
        list.add(order);

        // Broadcast 3D C-130 Hercules low-altitude flyover pass to all nearby players in this dimension
        var flyPayload = new com.codex.blacklight.network.C130FlyoverPayload(
                c130Start.x, c130Start.y, c130Start.z, c130End.x, c130End.y, c130End.z, 70, blackwatch);
        for (var sp : level.players()) {
            if (sp.connection != null && sp.position().distanceToSqr(lz) <= 280.0 * 280.0) {
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(sp, flyPayload);
            }
        }
        var greenSmoke = new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(0.18F, 0.96F, 0.45F), 1.6F);
        level.sendParticles(greenSmoke, lz.x, lz.y + 0.6, lz.z, 24, 0.8, 1.4, 0.8, 0.04);
        level.sendParticles(ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, lz.x, lz.y + 0.5, lz.z, 12, 0.4, 0.8, 0.4, 0.05);
        level.playSound(null, bp, SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.PLAYERS, 1.4F, 1.15F);
        level.playSound(null, bp, SoundEvents.PHANTOM_SWOOP, SoundSource.PLAYERS, 2.6F, 0.45F);
        return true;
    }

    /**
     * MOAB Thermobaric Airburst & Napalm Firestorm Finale (zero city terrain griefing — pure overpressure + thermal damage!):
     * 50-tick inbound drop -> 110F / 22m shockwave + expanding ground Mach ring + towering incandescent mushroom cloud
     * + 3.6s residual napalm fire corridor burning hostile infected (strictly friendly-safe & PvP-aware).
     */
    public static boolean scheduleThermobaricMoab(ServerLevel level, Vec3 targetCenter, boolean blackwatch, LivingEntity caller) {
        if (level == null || targetCenter == null) return false;
        BlockPos bp = BlockPos.containing(targetCenter);
        if (!level.hasChunkAt(bp) || !level.getWorldBorder().isWithinBounds(bp) || level.dimensionType().hasCeiling()) {
            return false;
        }
        var list = PENDING.computeIfAbsent(level, k -> new ArrayList<>());
        if (list.size() + 2 > MAX_PENDING_PER_LEVEL) return false;
        int gy = MilitaryRtsServer.resolveGroundY(level, bp);
        Vec3 gz = new Vec3(targetCenter.x, gy + 0.2, targetCenter.z);
        Vec3 dropOrigin = gz.add(-16.0, 58.0, -10.0);
        list.add(new StrikeOrder(StrikeKind.MOAB_THERMOBARIC, dropOrigin, gz, dropOrigin.y,
                0, 50, 110.0F, 22.0,
                caller != null ? caller.getUUID() : null, caller instanceof Player, blackwatch));
        var warnFlare = new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(1.0F, 0.32F, 0.12F), 2.0F);
        level.sendParticles(warnFlare, gz.x, gz.y + 0.8, gz.z, 26, 1.2, 1.6, 1.2, 0.04);
        level.playSound(null, bp, SoundEvents.RAID_HORN.value(), SoundSource.HOSTILE, 2.2F, 0.62F);
        return true;
    }

    /** Pure headless-testable 3-bit paratrooper slot mask helper (bit 0=Heavy, 1=Rifleman, 2=Field Medic). */
    public static boolean isParatrooperSlotDropped(int mask, int slotIndex) {
        return slotIndex >= 0 && slotIndex < 3 && (mask & (1 << slotIndex)) != 0;
    }

    /** Jumps a single role-indexed paratrooper out the C-130 rear ramp under full 3D PilotCanopy. */
    private static boolean dropSingleAirborneParatrooper(ServerLevel level, StrikeOrder order, int slotIndex, Vec3 planePos) {
        if (isParatrooperSlotDropped(order.droppedSlotMask, slotIndex)) return false;
        if (level.getDifficulty() == net.minecraft.world.Difficulty.PEACEFUL
                || !level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING)) {
            order.droppedSlotMask |= (1 << slotIndex);
            return false;
        }
        int cap = Math.min(32, com.codex.blacklight.city.CityConfig.MILITARY_GARRISON_LIMIT.get());
        int nearby = level.getEntitiesOfClass(MilitarySoldier.class, new AABB(order.target, order.target).inflate(72.0),
                s -> s.isAlive() && !s.isTrafficCrew() && !BlacklightInfectionSystem.isInfected(s)).size();
        if (nearby >= cap) {
            order.droppedSlotMask |= (1 << slotIndex);
            return false;
        }
        int[][] offsets = {{0, 0}, {3, 2}, {-3, -2}};
        BlockPos lzBlock = BlockPos.containing(order.target);
        BlockPos groundCol = lzBlock.offset(offsets[slotIndex][0], 0, offsets[slotIndex][1]);
        if (!level.hasChunkAt(groundCol) || !level.getWorldBorder().isWithinBounds(groundCol)) return false;
        int sy = MilitaryRtsServer.resolveGroundY(level, groundCol);
        int airY = Math.min(level.getMaxBuildHeight() - 4, Math.max(sy + 18 + slotIndex * 2, (int) Math.round(planePos.y - 4.0)));
        BlockPos airPos = new BlockPos(groundCol.getX(), airY, groundCol.getZ());
        if (level.isOutsideBuildHeight(airPos)) return false;
        var type = order.blackwatch
                ? (slotIndex == 0 ? com.codex.blacklight.registry.ModEntities.BLACKWATCH_HEAVY.get() : com.codex.blacklight.registry.ModEntities.BLACKWATCH_SOLDIER.get())
                : (slotIndex == 0 ? com.codex.blacklight.registry.ModEntities.MILITARY_HEAVY.get() : com.codex.blacklight.registry.ModEntities.MILITARY_SOLDIER.get());
        MilitarySoldier trooper = type.create(level);
        if (trooper == null) return false;
        trooper.moveTo(airPos.getX() + 0.5, airY, airPos.getZ() + 0.5, (slotIndex * 120.0F) % 360.0F, 0.0F);
        if (!level.noCollision(trooper)) return false;
        trooper.initializeWeapon();
        if (slotIndex == 2) trooper.setFieldMedic(true);
        trooper.getPersistentData().putBoolean("BlacklightAssimilationSettled", true);
        trooper.getPersistentData().putBoolean("BlacklightAirdropQrf", true);
        trooper.openCanopy();
        trooper.orderRtsSlot(new BlockPos(groundCol.getX(), sy, groundCol.getZ()), 4, true, 600);
        if (level.addFreshEntity(trooper)) {
            order.droppedSlotMask |= (1 << slotIndex);
            level.sendParticles(ParticleTypes.CLOUD, airPos.getX() + 0.5, airY + 2.8, airPos.getZ() + 0.5, 10, 0.9, 0.3, 0.9, 0.02);
            level.playSound(null, airPos, SoundEvents.ARMOR_EQUIP_ELYTRA.value(), SoundSource.PLAYERS, 1.3F, 0.9F);
            return true;
        }
        return false;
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
            if (order.kind == StrikeKind.MOAB_AFTERMATH) {
                tickMoabAftermath(level, order, flightAge);
                if (flightAge >= order.totalFlightTicks) it.remove();
                continue;
            }
            Vec3 pos = order.kind == StrikeKind.A10_STRAFE_SHOT || order.kind == StrikeKind.A10_AGM_MISSILE
                    || order.kind == StrikeKind.A10_ROCKET_SALVO || order.kind == StrikeKind.F35_JDAM
                    || order.kind == StrikeKind.TACTICAL_AIRDROP || order.kind == StrikeKind.MOAB_THERMOBARIC
                    ? order.origin.lerp(order.target, Mth.clamp(t, 0.0, 1.0))
                    : parabolicPoint(order.origin, order.target, order.apexY, t);

            if (order.kind == StrikeKind.TACTICAL_AIRDROP) {
                // Animate overhead C-130 Hercules 4-engine turboprop trails & drop 3 paratroopers right out its rear ramp over LZ!
                if (order.flyoverStart != null && order.flyoverEnd != null) {
                    Vec3 plane = order.flyoverStart.lerp(order.flyoverEnd, Mth.clamp(t, 0.0, 1.0));
                    if (level.hasChunkAt(BlockPos.containing(plane))) {
                        Vec3 hDir = order.flyoverEnd.subtract(order.flyoverStart);
                        double hLen = Math.max(1.0, Math.hypot(hDir.x, hDir.z));
                        double rx = -hDir.z / hLen, rz = hDir.x / hLen;
                        // Twin wingtip condensation trails + 4 turboprop exhaust puffs
                        level.sendParticles(ParticleTypes.CLOUD, plane.x + rx * 11.0, plane.y, plane.z + rz * 11.0, 1, 0.15, 0.1, 0.15, 0.01);
                        level.sendParticles(ParticleTypes.CLOUD, plane.x - rx * 11.0, plane.y, plane.z - rz * 11.0, 1, 0.15, 0.1, 0.15, 0.01);
                        if (flightAge % 2 == 0) {
                            for (double offset : new double[]{-7.5, -4.0, 4.0, 7.5}) {
                                level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE,
                                        plane.x + rx * offset, plane.y - 0.5, plane.z + rz * offset, 1, 0.1, 0.1, 0.1, 0.005);
                            }
                        }
                    }
                    if (flightAge == 24) dropSingleAirborneParatrooper(level, order, 0, plane);
                    else if (flightAge == 28) dropSingleAirborneParatrooper(level, order, 1, plane);
                    else if (flightAge == 32) dropSingleAirborneParatrooper(level, order, 2, plane);
                    if (flightAge == 35 && level.hasChunkAt(BlockPos.containing(order.target))) {
                        level.playSound(null, BlockPos.containing(order.target), SoundEvents.ENDER_DRAGON_FLAP,
                                SoundSource.PLAYERS, 2.2F, 0.48F);
                    }
                }
                if (flightAge >= 26) {
                    double podT = Mth.clamp((flightAge - 26.0) / 44.0, 0.0, 1.0);
                    Vec3 podPos = order.origin.lerp(order.target, podT);
                    if (level.hasChunkAt(BlockPos.containing(podPos))) {
                        level.sendParticles(ParticleTypes.CLOUD, podPos.x, podPos.y + 2.6, podPos.z, 5, 1.1, 0.25, 1.1, 0.01);
                        level.sendParticles(ParticleTypes.END_ROD, podPos.x, podPos.y, podPos.z, 2, 0.18, 0.18, 0.18, 0.01);
                    }
                }
                if (flightAge % 4 == 0 && level.hasChunkAt(BlockPos.containing(order.target))) {
                    var greenSmoke = new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(0.18F, 0.96F, 0.45F), 1.4F);
                    level.sendParticles(greenSmoke, order.target.x, order.target.y + 0.6, order.target.z, 6, 0.5, 0.9, 0.5, 0.03);
                }
            } else if (level.hasChunkAt(BlockPos.containing(pos))) {
                if (order.kind == StrikeKind.MOAB_THERMOBARIC) {
                    level.sendParticles(ParticleTypes.FLAME, pos.x, pos.y, pos.z, 5, 0.25, 0.25, 0.25, 0.04);
                    level.sendParticles(ParticleTypes.LARGE_SMOKE, pos.x, pos.y, pos.z, 4, 0.2, 0.2, 0.2, 0.02);
                    if (flightAge % 4 == 0 && level.hasChunkAt(BlockPos.containing(order.target))) {
                        var warn = new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(1.0F, 0.28F, 0.12F), 1.6F);
                        level.sendParticles(warn, order.target.x, order.target.y + 0.8, order.target.z, 6, 0.8, 0.8, 0.8, 0.02);
                    }
                } else if (order.kind == StrikeKind.A10_STRAFE_SHOT) {
                    level.sendParticles(ParticleTypes.FLAME, pos.x, pos.y, pos.z, 3, 0.12, 0.12, 0.12, 0.02);
                    level.sendParticles(ParticleTypes.SMOKE, pos.x, pos.y, pos.z, 2, 0.1, 0.1, 0.1, 0.01);
                } else {
                    level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, pos.x, pos.y, pos.z, 2, 0.15, 0.15, 0.15, 0.01);
                    level.sendParticles(ParticleTypes.FLAME, pos.x, pos.y, pos.z, 2, 0.08, 0.08, 0.08, 0.01);
                }
            }
            if (!order.whistled && order.totalFlightTicks - flightAge <= 8
                    && order.kind != StrikeKind.A10_STRAFE_SHOT && order.kind != StrikeKind.TACTICAL_AIRDROP) {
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

        if (order.kind == StrikeKind.TACTICAL_AIRDROP) {
            completeTacticalAirdrop(level, order, impactBlock);
            return;
        }
        if (order.kind == StrikeKind.MOAB_THERMOBARIC) {
            detonateThermobaricMoab(level, order, impactBlock);
            return;
        }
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
                if (isProtectedOfflinePlayerCaller(level, order, attacker, target)) continue;
                if (order.playerCaller && target instanceof Player && !level.getServer().isPvpAllowed()) {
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
            // NavalSupplyBarge extends Entity (not LivingEntity): apply full splash damage from artillery/A-10/F-35/DDG-79 strikes!
            for (com.codex.blacklight.entity.NavalSupplyBarge barge : level.getEntitiesOfClass(
                    com.codex.blacklight.entity.NavalSupplyBarge.class, blastBox.inflate(2.5),
                    b -> !b.isRemoved() && !b.isSinking())) {
                double dist = Math.max(0.0, barge.getBoundingBox().getCenter().distanceTo(order.target) - 2.2);
                float dmg = splashDamage(order.damage, dist, order.radius + 2.5);
                if (dmg > 0.0F) {
                    barge.hurtAt(dmgSource, dmg, order.target);
                }
            }
        } finally {
            MILITARY_ORDNANCE_CONTEXT.set(Boolean.FALSE);
        }
    }

    private static void completeTacticalAirdrop(ServerLevel level, StrikeOrder order, BlockPos impactBlock) {
        level.playSound(null, impactBlock, SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 1.1F, 0.85F);
        level.sendParticles(ParticleTypes.CLOUD, order.target.x, order.target.y + 0.5, order.target.z, 24, 1.8, 0.4, 1.8, 0.06);
        level.sendParticles(ParticleTypes.HAPPY_VILLAGER, order.target.x, order.target.y + 1.0, order.target.z, 18, 2.2, 0.8, 2.2, 0.03);
        MilitaryRtsServer.emitGroundRipple(level, impactBlock, 0x5CE89A);

        AABB supplyBox = new AABB(order.target, order.target).inflate(16.0);
        for (var s : level.getEntitiesOfClass(MilitarySoldier.class, supplyBox,
                e -> e.isAlive() && !e.isTrafficCrew() && !BlacklightInfectionSystem.isInfected(e)
                        && !CasualtyRescueSystem.isDowned(e))) {
            s.heal(8.0F);
            if (s.ammoDeficit() > 0) s.receiveAmmo(Math.min(45, s.ammoDeficit()));
            level.sendParticles(ParticleTypes.HEART, s.getX(), s.getY() + 1.8, s.getZ(), 2, 0.2, 0.2, 0.2, 0.01);
        }

        if ((order.droppedSlotMask & 0b111) == 0b111) return;
        if (level.getDifficulty() == net.minecraft.world.Difficulty.PEACEFUL
                || !level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING)) {
            return;
        }
        int cap = Math.min(32, com.codex.blacklight.city.CityConfig.MILITARY_GARRISON_LIMIT.get());
        int nearby = level.getEntitiesOfClass(MilitarySoldier.class, new AABB(order.target, order.target).inflate(72.0),
                s -> s.isAlive() && !s.isTrafficCrew() && !BlacklightInfectionSystem.isInfected(s)).size();
        int[][] offsets = {{0, 0}, {2, 1}, {-2, -1}};
        for (int i = 0; i < offsets.length && nearby < cap; i++) {
            if (isParatrooperSlotDropped(order.droppedSlotMask, i)) continue;
            BlockPos sp = impactBlock.offset(offsets[i][0], 0, offsets[i][1]);
            if (!level.hasChunkAt(sp) || !level.getWorldBorder().isWithinBounds(sp)) continue;
            int sy = MilitaryRtsServer.resolveGroundY(level, sp);
            var type = order.blackwatch
                    ? (i == 0 ? com.codex.blacklight.registry.ModEntities.BLACKWATCH_HEAVY.get() : com.codex.blacklight.registry.ModEntities.BLACKWATCH_SOLDIER.get())
                    : (i == 0 ? com.codex.blacklight.registry.ModEntities.MILITARY_HEAVY.get() : com.codex.blacklight.registry.ModEntities.MILITARY_SOLDIER.get());
            MilitarySoldier trooper = type.create(level);
            if (trooper == null) continue;
            trooper.moveTo(sp.getX() + 0.5, sy, sp.getZ() + 0.5, 0.0F, 0.0F);
            if (!level.noCollision(trooper)) continue;
            trooper.initializeWeapon();
            if (i == 2) trooper.setFieldMedic(true);
            trooper.getPersistentData().putBoolean("BlacklightAssimilationSettled", true);
            trooper.getPersistentData().putBoolean("BlacklightAirdropQrf", true);
            trooper.orderRtsSlot(new BlockPos(sp.getX(), sy, sp.getZ()), 4, true, 400);
            if (level.addFreshEntity(trooper)) {
                order.droppedSlotMask |= (1 << i);
                nearby++;
            }
        }
    }

    private static void detonateThermobaricMoab(ServerLevel level, StrikeOrder order, BlockPos impactBlock) {
        Entity callerEntity = order.callerId != null ? level.getEntity(order.callerId) : null;
        if (callerEntity == null && order.playerCaller && order.callerId != null) {
            callerEntity = level.getServer().getPlayerList().getPlayer(order.callerId);
        }
        LivingEntity attacker = callerEntity instanceof LivingEntity living ? living : null;
        var dmgSource = level.damageSources().explosion(null, attacker);

        // Deep layered thunderclap + initial incandescent fireball (ZERO city block destruction!)
        level.playSound(null, impactBlock, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 4.0F, 0.42F);
        level.playSound(null, impactBlock, SoundEvents.WITHER_SPAWN, SoundSource.HOSTILE, 2.2F, 0.55F);
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, order.target.x, order.target.y + 1.5, order.target.z, 6, 3.0, 2.0, 3.0, 0.0);
        level.sendParticles(ParticleTypes.FLASH, order.target.x, order.target.y + 2.5, order.target.z, 2, 0.4, 0.4, 0.4, 0.0);
        level.sendParticles(ParticleTypes.FLAME, order.target.x, order.target.y + 1.5, order.target.z, 64, 4.5, 2.5, 4.5, 0.22);
        level.sendParticles(ParticleTypes.LAVA, order.target.x, order.target.y + 1.2, order.target.z, 28, 3.5, 1.5, 3.5, 0.15);
        MilitaryRtsServer.emitGroundRipple(level, impactBlock, 0xFFFF6828);

        AABB blastBox = new AABB(order.target, order.target).inflate(order.radius);
        MILITARY_ORDNANCE_CONTEXT.set(Boolean.TRUE);
        try {
            for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, blastBox, LivingEntity::isAlive)) {
                if (isProtectedOfflinePlayerCaller(level, order, attacker, target)) continue;
                if (order.playerCaller && target instanceof Player && !level.getServer().isPvpAllowed()) {
                    continue;
                }
                if (isProtectedFromStrike(level, attacker, target)) continue;
                double dist = target.getBoundingBox().getCenter().distanceTo(order.target);
                float dmg = splashDamage(order.damage, dist, order.radius);
                if (dmg <= 0.0F) continue;
                if (!(target instanceof Player)) {
                    target.invulnerableTime = Math.min(target.invulnerableTime, 1);
                }
                if (target.hurt(dmgSource, dmg)) {
                    target.igniteForSeconds(12);
                    if (!(target instanceof BlacklightHive)) {
                        Vec3 push = target.position().subtract(order.target);
                        double hLen = Math.max(0.1, push.horizontalDistance());
                        double kb = (1.0 - Mth.clamp(target.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE), 0.0, 0.85));
                        target.push((push.x / hLen) * 1.35 * kb, 0.58 * kb, (push.z / hLen) * 1.35 * kb);
                        target.hurtMarked = true;
                    }
                }
            }
            for (com.codex.blacklight.entity.NavalSupplyBarge barge : level.getEntitiesOfClass(
                    com.codex.blacklight.entity.NavalSupplyBarge.class, blastBox.inflate(3.0),
                    b -> !b.isRemoved() && !b.isSinking())) {
                double dist = Math.max(0.0, barge.getBoundingBox().getCenter().distanceTo(order.target) - 2.5);
                float dmg = splashDamage(order.damage, dist, order.radius + 3.0);
                if (dmg > 0.0F) {
                    barge.hurtAt(dmgSource, dmg, order.target);
                }
            }
        } finally {
            MILITARY_ORDNANCE_CONTEXT.set(Boolean.FALSE);
        }

        // Schedule 72-tick (3.6s) shockwave ring + towering mushroom cloud + napalm firestorm aftermath
        var list = PENDING.computeIfAbsent(level, k -> new ArrayList<>());
        if (list.size() < MAX_PENDING_PER_LEVEL) {
            list.add(new StrikeOrder(StrikeKind.MOAB_AFTERMATH, order.target, order.target, order.target.y + 34.0,
                    0, 72, 6.0F, 14.0, order.callerId, order.playerCaller, order.blackwatch));
        }
    }

    private static void tickMoabAftermath(ServerLevel level, StrikeOrder order, int age) {
        BlockPos bp = BlockPos.containing(order.target);
        if (!level.hasChunkAt(bp)) return;
        double cx = order.target.x, cy = order.target.y, cz = order.target.z;

        // Stage 1 (0..24t): Expanding Mach condensation shockwave ring at ground level (2m -> 22m, throttled packet density!)
        if (age <= 24 && age % 2 == 0) {
            double ringR = 2.0 + (age / 24.0) * 20.0;
            for (int i = 0; i < 12; i++) {
                double a = (Math.PI * 2.0 * i) / 12.0;
                double px = cx + Math.cos(a) * ringR;
                double pz = cz + Math.sin(a) * ringR;
                level.sendParticles(ParticleTypes.CLOUD, px, cy + 0.9, pz, 2, 0.45, 0.25, 0.45, 0.03);
                if (i % 2 == 0 && age <= 16) {
                    level.sendParticles(ParticleTypes.FLAME, px, cy + 0.6, pz, 1, 0.25, 0.15, 0.25, 0.04);
                }
            }
        }

        // Stage 2 (0..64t): Towering rising thermobaric mushroom stem + incandescent rolling cap (y+2 -> y+34)
        if (age <= 64 && age % 2 == 0) {
            double frac = age / 64.0;
            double stemTop = cy + 3.0 + frac * 28.0;
            double capY = Math.min(level.getMaxBuildHeight() - 3, stemTop);
            var amberGlow = new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(1.0F, 0.48F, 0.12F), 2.4F);
            // Rising stem column
            for (int s = 0; s < 3; s++) {
                double sy = cy + 1.5 + (stemTop - cy - 1.5) * (s / 3.0);
                level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, cx, sy, cz, 4, 1.6, 1.2, 1.6, 0.03);
                if (age <= 40) {
                    level.sendParticles(ParticleTypes.FLAME, cx, sy, cz, 3, 1.2, 0.9, 1.2, 0.05);
                }
            }
            // Rolling incandescent mushroom cap ring with Prototype Red-Zone dark-ash soot rim
            var sootRim = new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(0.16F, 0.05F, 0.04F), 2.6F);
            double capR = 3.5 + frac * 10.5;
            for (int k = 0; k < 6; k++) {
                double a = (Math.PI * 2.0 * k) / 6.0 + age * 0.11;
                double px = cx + Math.cos(a) * capR;
                double pz = cz + Math.sin(a) * capR;
                level.sendParticles(ParticleTypes.LARGE_SMOKE, px, capY, pz, 3, 1.6, 0.9, 1.6, 0.02);
                if (age <= 48) {
                    level.sendParticles(amberGlow, px, capY - 1.0, pz, 2, 1.4, 0.7, 1.4, 0.01);
                } else {
                    level.sendParticles(sootRim, px, capY + 0.6, pz, 2, 1.6, 0.8, 1.6, 0.01);
                }
            }
            if (age >= 16) {
                level.sendParticles(ParticleTypes.ASH, cx, cy + 4.0, cz, 12, 9.0, 3.0, 9.0, 0.02);
            }
        }

        // Stage 3 (12..72t every 12t): Residual napalm thermal burn corridor (hostile infected only, zero block fire griefing!)
        if (age >= 12 && age % 12 == 0) {
            level.sendParticles(ParticleTypes.FLAME, cx, cy + 0.5, cz, 24, 6.5, 0.6, 6.5, 0.03);
            level.sendParticles(ParticleTypes.LAVA, cx, cy + 0.4, cz, 10, 5.5, 0.4, 5.5, 0.02);
            Entity callerEntity = order.callerId != null ? level.getEntity(order.callerId) : null;
            if (callerEntity == null && order.playerCaller && order.callerId != null) {
                callerEntity = level.getServer().getPlayerList().getPlayer(order.callerId);
            }
            LivingEntity attacker = callerEntity instanceof LivingEntity living ? living : null;
            var fireBox = new AABB(order.target, order.target).inflate(order.radius);
            for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, fireBox, LivingEntity::isAlive)) {
                if (target instanceof Player || isProtectedOfflinePlayerCaller(level, order, attacker, target)
                        || isProtectedFromStrike(level, attacker, target)) continue;
                if (!BlacklightInfectionSystem.isInfected(target) && !(target instanceof BlacklightHive)) continue;
                target.igniteForSeconds(6);
                target.hurt(level.damageSources().onFire(), order.damage);
            }
        }
    }
}
