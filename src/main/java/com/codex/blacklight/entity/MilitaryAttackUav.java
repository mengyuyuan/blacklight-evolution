package com.codex.blacklight.entity;

import com.codex.blacklight.city.CityTravel;
import com.codex.blacklight.city.UrbanSurvey;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.military.MilitaryFaction;
import com.codex.blacklight.military.ReconFireNet;
import com.codex.blacklight.military.vehicle.VehicleDestruction;
import com.codex.blacklight.military.vehicle.VehicleDestructionEffects;
import com.codex.blacklight.military.vehicle.VehicleSounds;
import java.util.Comparator;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Armed military unmanned aerial systems closing the Recon-Fire loop:
 * - {@code strike_uav} (Regular Army MQ-9 Reaper UCAV): high-altitude orbit consuming ReconFireNet marks
 *   and firing up to 4 precision friendly-safe micro-missiles before returning to recon mode.
 * - {@code loiter_uav} (Blackwatch Switchblade Loitering Munition): high-speed stealth dart that locks
 *   high-value infected/Prototype targets and dives into a shaped-charge terminal detonation.
 */
public final class MilitaryAttackUav extends Monster {
    public enum Mode { STRIKE_UCAV, LOITER_MUNITION }

    public static final int PHASE_ORBIT = 0;
    public static final int PHASE_ENGAGE = 1;
    public static final int PHASE_DIVING = 2;
    public static final int PHASE_RTB_REARM = 3;

    public static final int STRIKE_MAX_AMMO = 4;
    public static final int STRIKE_FIRE_COOLDOWN = 50;
    public static final double RECON_NET_RADIUS = 120.0;
    public static final double AUTONOMOUS_SCAN_RADIUS = 52.0;

    private static final EntityDataAccessor<Integer> AMMO =
            SynchedEntityData.defineId(MilitaryAttackUav.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> PHASE =
            SynchedEntityData.defineId(MilitaryAttackUav.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> LOITER =
            SynchedEntityData.defineId(MilitaryAttackUav.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> TARGET_ID =
            SynchedEntityData.defineId(MilitaryAttackUav.class, EntityDataSerializers.INT);

    private final Mode mode;
    private Vec3 home;
    private UUID owner;
    private UUID lockedTarget;
    private int battery;
    private int fireCooldown;
    private int ammo;
    private int phase = PHASE_ORBIT;
    private int rearmTicks;
    private String homeBaseId = "";
    private long lastSurveyTick = Long.MIN_VALUE;
    private boolean deathBurst;

    public MilitaryAttackUav(EntityType<? extends MilitaryAttackUav> type, Level level, Mode mode) {
        super(type, level);
        this.mode = mode;
        this.battery = mode == Mode.STRIKE_UCAV ? 7200 : 4800;
        this.ammo = mode == Mode.STRIKE_UCAV ? STRIKE_MAX_AMMO : 1;
        setNoGravity(true);
        xpReward = mode == Mode.STRIKE_UCAV ? 12 : 10;
        if (!level.isClientSide) {
            entityData.set(LOITER, mode == Mode.LOITER_MUNITION);
            entityData.set(AMMO, this.ammo);
            entityData.set(PHASE, PHASE_ORBIT);
        }
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        return getBoundingBox().inflate(4.5);
    }

    public static AttributeSupplier.Builder attributes(Mode mode) {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, mode == Mode.STRIKE_UCAV ? 45.0 : 24.0)
                .add(Attributes.MOVEMENT_SPEED, mode == Mode.STRIKE_UCAV ? 0.36 : 0.48)
                .add(Attributes.FOLLOW_RANGE, 64.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.35);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(AMMO, STRIKE_MAX_AMMO);
        builder.define(PHASE, PHASE_ORBIT);
        builder.define(LOITER, false);
        builder.define(TARGET_ID, -1);
    }

    @Override
    protected void registerGoals() {}

    public Mode mode() {
        if (level().isClientSide) {
            return entityData.get(LOITER) ? Mode.LOITER_MUNITION : Mode.STRIKE_UCAV;
        }
        return mode;
    }

    public boolean isLoiterMunition() { return mode() == Mode.LOITER_MUNITION; }
    public MilitaryFaction faction() { return isLoiterMunition() ? MilitaryFaction.BLACKWATCH : MilitaryFaction.MILITARY; }
    public int ammo() { return level().isClientSide ? entityData.get(AMMO) : ammo; }
    public int phase() { return level().isClientSide ? entityData.get(PHASE) : phase; }
    public int targetEntityId() { return entityData.get(TARGET_ID); }
    public void assignHome(Vec3 anchor, UUID ownerId) { this.home = anchor; this.owner = ownerId; }

    /** Pure headless-testable ballistics & dive kinematics (zero Minecraft bootstrap dependency). */
    public static final class Ballistics {
        private Ballistics() {}

        public static float computeDirectDamage(Mode mode) {
            return mode == Mode.LOITER_MUNITION ? 28.0F : 16.0F;
        }

        public static float computeSplashDamage(Mode mode, double dist, double radius) {
            if (dist < 0.0 || dist > radius || radius <= 0.0) return 0.0F;
            float base = mode == Mode.LOITER_MUNITION ? 18.0F : 11.0F;
            float falloff = (float) Math.clamp(1.0 - (dist / radius) * 0.72, 0.25, 1.0);
            return base * falloff;
        }

        public static Vec3 computeDiveStep(Vec3 from, Vec3 to, Mode mode) {
            Vec3 delta = to.subtract(from);
            double len = delta.length();
            double speed = mode == Mode.LOITER_MUNITION ? 0.86 : 0.34;
            if (len < 1e-4) return Vec3.ZERO;
            return delta.scale(Math.min(speed, len) / len);
        }
    }

    public static float computeDirectDamage(Mode mode) { return Ballistics.computeDirectDamage(mode); }
    public static float computeSplashDamage(Mode mode, double dist, double radius) { return Ballistics.computeSplashDamage(mode, dist, radius); }
    public static Vec3 computeDiveStep(Vec3 from, Vec3 to, Mode mode) { return Ballistics.computeDiveStep(from, to, mode); }

    /** Pure priority scorer so high-value mutations and hives attract loitering munitions first. */
    public static int targetPriority(LivingEntity target) {
        if (target == null) return 0;
        if (target instanceof BlacklightHive) return 100;
        if (target instanceof BlacklightSupremeHunter || target instanceof BlacklightHydra) return 98;
        if (target instanceof BlacklightHunter || target instanceof BlacklightMutant) return 90;
        if (target instanceof Player) return 86;
        return 70;
    }

    @Override
    public boolean isAlliedTo(Entity other) {
        return other instanceof MilitarySoldier
                || other instanceof MilitaryUav
                || other instanceof MilitaryAttackUav
                || other instanceof BlackwatchHelicopter
                || other instanceof MilitaryVehicle
                || (other instanceof EncounterMob m && m.kind().military)
                || super.isAlliedTo(other);
    }

    @Override
    public boolean canBeAffected(net.minecraft.world.effect.MobEffectInstance effect) {
        if (effect != null && effect.getEffect().value() == com.codex.blacklight.registry.ModEffects.BLACKLIGHT_INFECTION.value()) {
            return false;
        }
        return super.canBeAffected(effect);
    }

    private boolean validHostile(LivingEntity target) {
        if (target == null || target == this || !target.isAlive() || target.isRemoved() || target.level() != level()) {
            return false;
        }
        if (isAlliedTo(target)) return false;
        UUID oid = owner != null ? owner
                : (getPersistentData().hasUUID("BlacklightStrikeUavOwner")
                        ? getPersistentData().getUUID("BlacklightStrikeUavOwner")
                        : (getPersistentData().hasUUID(com.codex.blacklight.military.DroneReconServer.POD_OWNER_TAG)
                                ? getPersistentData().getUUID(com.codex.blacklight.military.DroneReconServer.POD_OWNER_TAG) : null));
        if (target instanceof Player p) {
            if (p.isCreative() || p.isSpectator()
                    || com.codex.blacklight.disguise.DisguiseSystem.fooled(this, p)) {
                return false;
            }
            if (oid != null) {
                if (p.getUUID().equals(oid)) return false;
                if (level() instanceof ServerLevel sl) {
                    if (!sl.getServer().isPvpAllowed()) return false;
                    net.minecraft.server.level.ServerPlayer op = sl.getServer().getPlayerList().getPlayer(oid);
                    if (op == null || (p instanceof net.minecraft.server.level.ServerPlayer tp && !op.canHarmPlayer(tp))) {
                        return false;
                    }
                }
            }
        } else if (oid != null && target instanceof net.minecraft.world.entity.Mob mob && com.codex.blacklight.swarm.SwarmController.bound(mob)) {
            var swarmOrder = com.codex.blacklight.swarm.SwarmController.order(mob);
            UUID swarmOwnerId = swarmOrder.hasUUID("Owner") ? swarmOrder.getUUID("Owner")
                    : (level() instanceof ServerLevel sl ? com.codex.blacklight.swarm.SwarmRoster.get(sl).owner(mob.getUUID()) : null);
            if (swarmOwnerId != null) {
                if (swarmOwnerId.equals(oid)) return false;
                if (level() instanceof ServerLevel sl) {
                    if (!sl.getServer().isPvpAllowed()) return false;
                    net.minecraft.server.level.ServerPlayer op = sl.getServer().getPlayerList().getPlayer(oid);
                    net.minecraft.server.level.ServerPlayer swOwner = sl.getServer().getPlayerList().getPlayer(swarmOwnerId);
                    if (op == null || (swOwner != null && !op.canHarmPlayer(swOwner))) {
                        return false;
                    }
                }
            }
        }
        return BlacklightInfectionSystem.isInfected(target);
    }

    private boolean hasLineOfSight(ServerLevel level, LivingEntity target) {
        Vec3 eye = getEyePosition();
        Vec3 aim = target.getBoundingBox().getCenter();
        if (eye.distanceToSqr(aim) > RECON_NET_RADIUS * RECON_NET_RADIUS) return false;
        if (!com.codex.blacklight.military.vehicle.VehicleDamageBridge.loaded(level, eye, aim)) return false;
        var hit = level.clip(new ClipContext(eye, aim, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this));
        return hit.getType() == HitResult.Type.MISS || hit.getLocation().distanceToSqr(aim) <= 4.0;
    }

    private LivingEntity acquireTarget(ServerLevel level) {
        boolean watch = isLoiterMunition();
        // 1) Primary source: live shared Recon-Fire Network (spotters, HMMWV, Recon UAVs, officers)
        LivingEntity netTarget = ReconFireNet.resolveHighestPriority(level, position(), RECON_NET_RADIUS, watch);
        if (validHostile(netTarget)) {
            return netTarget;
        }
        // 2) Fallback: autonomous EO/IR search within 52 blocks
        LivingEntity local = level.getEntitiesOfClass(LivingEntity.class,
                        getBoundingBox().inflate(AUTONOMOUS_SCAN_RADIUS), this::validHostile)
                .stream()
                .filter(t -> hasLineOfSight(level, t))
                .max(Comparator.comparingInt(MilitaryAttackUav::targetPriority)
                        .thenComparingDouble(t -> -distanceToSqr(t)))
                .orElse(null);
        if (local != null) {
            ReconFireNet.publish(level, local, watch, getUUID(), targetPriority(local));
            long now = level.getGameTime();
            if ((lastSurveyTick == Long.MIN_VALUE || now - lastSurveyTick >= 240L) && CityTravel.isCity(level.dimension())) {
                lastSurveyTick = now;
                UrbanSurvey.reportRecon(level, home == null ? blockPosition() : BlockPos.containing(home),
                        local.blockPosition(), 1, watch);
            }
        }
        return local;
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) return;
        ServerLevel level = (ServerLevel) level();
        if (!isAlive() || isNoAi() || level.getDifficulty() == Difficulty.PEACEFUL) {
            setDeltaMovement(Vec3.ZERO);
            return;
        }
        if (home == null) home = position();
        // Fuel/battery-free Strike UCAVs stay airborne on station and RTB to rearm when missiles run dry;
        // single-use Loitering Munitions still enforce a finite loiter ceiling so abandoned darts never leak.
        if (isLoiterMunition()) {
            if (--battery <= 0) {
                discard();
                return;
            }
        }
        if (fireCooldown > 0) fireCooldown--;

        // Skip target acquisition while flying back to rearm (Winchester RTB)
        if (!isLoiterMunition() && ammo <= 0) {
            lockedTarget = null;
            entityData.set(TARGET_ID, -1);
            phase = PHASE_RTB_REARM;
            tickUcavRearmRtb(level);
            entityData.set(AMMO, ammo);
            entityData.set(PHASE, phase);
            return;
        }

        // Resolve or refresh target
        LivingEntity target = lockedTarget == null ? null
                : (level.getEntity(lockedTarget) instanceof LivingEntity l ? l : null);
        if (target != null && (!validHostile(target) || distanceToSqr(target) > (RECON_NET_RADIUS + 20.0) * (RECON_NET_RADIUS + 20.0))) {
            target = null;
            lockedTarget = null;
        }
        if (target == null && tickCount % 10 == 0) {
            target = acquireTarget(level);
            lockedTarget = target == null ? null : target.getUUID();
        }
        entityData.set(TARGET_ID, target == null ? -1 : target.getId());

        if (isLoiterMunition()) {
            tickLoiterMunition(level, target);
        } else {
            tickStrikeUcav(level, target);
        }
        entityData.set(AMMO, ammo);
        entityData.set(PHASE, phase);
    }

    private void tickStrikeUcav(ServerLevel level, LivingEntity target) {
        // Real ordnance RTB loop: once all 4 micro-missiles are expended, fly back to airbase/helipad to rearm!
        if (ammo <= 0) {
            phase = PHASE_RTB_REARM;
            tickUcavRearmRtb(level);
            return;
        }
        Vec3 anchor = target != null ? target.position() : home;
        double orbitRadius = target != null ? 24.0 : 20.0;
        double orbitSpeed = target != null ? 0.032 : 0.022;
        double angle = tickCount * orbitSpeed + (getUUID().getLeastSignificantBits() & 255) * 0.025;
        double desiredX = anchor.x + Math.cos(angle) * orbitRadius;
        double desiredZ = anchor.z + Math.sin(angle) * orbitRadius;
        int ground = level.hasChunkAt(BlockPos.containing(desiredX, anchor.y, desiredZ))
                ? level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Mth.floor(desiredX), Mth.floor(desiredZ))
                : Mth.floor(anchor.y);
        double desiredY = Math.max(anchor.y + 18.0, ground + 16.0);
        Vec3 desired = new Vec3(desiredX, desiredY, desiredZ);

        Vec3 step = computeDiveStep(position(), desired, Mode.STRIKE_UCAV);
        faceMotion(step, 0.0F);
        moveSafely(level, step);

        if (target != null) {
            phase = PHASE_ENGAGE;
            if (fireCooldown <= 0 && distanceToSqr(target) <= 84.0 * 84.0 && hasLineOfSight(level, target)) {
                launchMicroMissile(level, target);
                ammo--;
                fireCooldown = STRIKE_FIRE_COOLDOWN;
                if (ammo <= 0) {
                    phase = PHASE_RTB_REARM;
                    rearmTicks = 0;
                }
            }
        } else {
            phase = PHASE_ORBIT;
        }
    }

    private int rtbAge;
    private Vec3 cachedRtbGoal;

    private void tickUcavRearmRtb(ServerLevel level) {
        if (++rtbAge > 560) {
            discard();
            return;
        }
        var ledger = com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.getIfPresent(level);
        if (ledger == null || !ledger.hasNodes()) {
            // Standalone non-ledger world: stand down cleanly instead of hovering forever
            if (home == null || position().distanceToSqr(home) <= 12.0 * 12.0 || rtbAge > 200) {
                discard();
                return;
            }
            cachedRtbGoal = home;
        } else if (cachedRtbGoal == null || homeBaseId.isEmpty() || rtbAge % 40 == 1) {
            var base = ledger.findDispatchAirbaseForUav(blockPosition(), true);
            if (base == null) {
                // Smooth high-altitude climb-out exfil instead of jarring mid-air pop-out over the battlefield!
                double ceilY = Math.min(level.getMaxBuildHeight() - 12.0, Math.max(getY() + 1.0, (home != null ? home.y : 88.0) + 42.0));
                if (getY() >= ceilY - 2.0 || rtbAge > 160) {
                    discard();
                    return;
                }
                Vec3 climb = new Vec3(0.18, 0.45, 0.18);
                setDeltaMovement(climb);
                move(net.minecraft.world.entity.MoverType.SELF, climb);
                return;
            }
            homeBaseId = base.id;
            cachedRtbGoal = Vec3.atBottomCenterOf(base.pos.above(4));
        }
        Vec3 rtbGoal = cachedRtbGoal;
        if (rtbGoal == null) {
            discard();
            return;
        }
        double horizSq = (rtbGoal.x - getX()) * (rtbGoal.x - getX()) + (rtbGoal.z - getZ()) * (rtbGoal.z - getZ());
        if (position().distanceToSqr(rtbGoal) <= 10.0 * 10.0) {
            rearmTicks++;
            if (rearmTicks >= 80) {
                if (ledger != null && !homeBaseId.isEmpty()) {
                    int drawn = ledger.drawFromNode(homeBaseId, com.codex.blacklight.military.logistics.OrdnanceType.AGM_MISSILE, STRIKE_MAX_AMMO);
                    if (drawn == 0) {
                        drawn = ledger.drawFromNode(homeBaseId, com.codex.blacklight.military.logistics.OrdnanceType.HELI_70MM, STRIKE_MAX_AMMO);
                    }
                    if (drawn > 0) {
                        ammo = Math.min(STRIKE_MAX_AMMO, drawn);
                        phase = PHASE_ORBIT;
                        rearmTicks = 0;
                        rtbAge = 0;
                        cachedRtbGoal = null;
                        level.sendParticles(ParticleTypes.HAPPY_VILLAGER, getX(), getY(), getZ(), 6, 0.5, 0.3, 0.5, 0.02);
                    } else {
                        // Base ran out of AGM/70mm before we landed -> reset timer and look for another base or stand down
                        rearmTicks = 0;
                        cachedRtbGoal = null;
                        homeBaseId = "";
                        if (ledger.findDispatchAirbaseForUav(blockPosition(), true) == null) {
                            discard();
                        }
                    }
                } else {
                    discard();
                }
            }
            return;
        }
        // Fly at safe transit altitude over city rooftops until horizontally above the landing pad!
        double transitY = horizSq > 16.0 * 16.0
                ? Math.max(getY(), Math.max(rtbGoal.y + 26.0, home != null ? home.y : rtbGoal.y + 26.0))
                : rtbGoal.y;
        Vec3 waypoint = new Vec3(rtbGoal.x, transitY, rtbGoal.z);
        Vec3 step = computeDiveStep(position(), waypoint, Mode.STRIKE_UCAV);
        Vec3 next = position().add(step);
        BlockPos nextBp = BlockPos.containing(next);
        if (!level.hasChunkAt(nextBp) || !level.getWorldBorder().isWithinBounds(nextBp)) {
            if (ledger != null && !homeBaseId.isEmpty()) {
                ledger.recordOffscreenAir(getUUID(),
                        com.codex.blacklight.military.aircraft.AirDiversionPolicy.AirframeClass.STRIKE_UCAV,
                        faction(), homeBaseId, false, 160);
            }
            discard();
            return;
        }
        if (!level.noCollision(this, getBoundingBox().move(step))) {
            // Climb vertically over skyscrapers instead of stalling against a wall
            step = new Vec3(0.0, 0.45, 0.0);
        }
        faceMotion(step, 0.0F);
        moveSafely(level, step);
    }

    private void tickLoiterMunition(ServerLevel level, LivingEntity target) {
        if (target != null && ammo > 0) {
            phase = PHASE_DIVING;
            Vec3 aim = target.getBoundingBox().getCenter();
            Vec3 step = computeDiveStep(position(), aim, Mode.LOITER_MUNITION);
            double horiz = Math.max(0.001, Math.hypot(step.x, step.z));
            float pitch = (float) -Math.toDegrees(Math.atan2(step.y, horiz));
            faceMotion(step, pitch);
            moveSafely(level, step);
            level.sendParticles(ParticleTypes.FLAME, getX(), getY() + 0.1, getZ(), 2, 0.06, 0.06, 0.06, 0.01);
            boolean directHit = position().distanceToSqr(aim) <= 2.6 * 2.6;
            if (directHit || horizontalCollision || verticalCollision) {
                detonatePayload(level, directHit ? aim : position(), Mode.LOITER_MUNITION, directHit ? target : null);
                ammo = 0;
                discard();
            }
            return;
        }
        phase = PHASE_ORBIT;
        double angle = tickCount * 0.038 + (getUUID().getLeastSignificantBits() & 255) * 0.03;
        double desiredX = home.x + Math.cos(angle) * 18.0;
        double desiredZ = home.z + Math.sin(angle) * 18.0;
        int ground = level.hasChunkAt(BlockPos.containing(desiredX, home.y, desiredZ))
                ? level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Mth.floor(desiredX), Mth.floor(desiredZ))
                : Mth.floor(home.y);
        Vec3 desired = new Vec3(desiredX, Math.max(home.y + 15.0, ground + 14.0), desiredZ);
        Vec3 step = computeDiveStep(position(), desired, Mode.STRIKE_UCAV);
        faceMotion(step, 0.0F);
        moveSafely(level, step);
    }

    private void launchMicroMissile(ServerLevel level, LivingEntity target) {
        Vec3 start = position().add(0.0, -0.35, 0.0);
        Vec3 hitPos = target.getBoundingBox().getCenter();
        // Visible glowing missile trail connecting UCAV pylon to impact point
        int steps = Math.clamp((int) Math.ceil(start.distanceTo(hitPos) * 1.4), 6, 48);
        for (int i = 0; i <= steps; i++) {
            double t = (double) i / steps;
            double px = Mth.lerp(t, start.x, hitPos.x);
            double py = Mth.lerp(t, start.y, hitPos.y);
            double pz = Mth.lerp(t, start.z, hitPos.z);
            level.sendParticles(i % 2 == 0 ? ParticleTypes.FLAME : ParticleTypes.CAMPFIRE_COSY_SMOKE,
                    px, py, pz, 1, 0.04, 0.04, 0.04, 0.0);
        }
        level.playSound(null, getX(), getY(), getZ(), SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.HOSTILE, 1.8F, 0.85F);
        detonatePayload(level, hitPos, Mode.STRIKE_UCAV, target);
    }

    private void detonatePayload(ServerLevel level, Vec3 impact, Mode payloadMode, LivingEntity directTarget) {
        double radius = payloadMode == Mode.LOITER_MUNITION ? 5.2 : 4.5;
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, impact.x, impact.y, impact.z, 1, 0.0, 0.0, 0.0, 0.0);
        level.sendParticles(ParticleTypes.FLAME, impact.x, impact.y + 0.4, impact.z, 18, 1.1, 0.7, 1.1, 0.08);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, impact.x, impact.y + 0.8, impact.z, 14, 1.2, 0.9, 1.2, 0.04);
        level.playSound(null, impact.x, impact.y, impact.z, SoundEvents.GENERIC_EXPLODE.value(),
                SoundSource.HOSTILE, 2.2F, payloadMode == Mode.LOITER_MUNITION ? 0.85F : 1.05F);
        DamageSource dmgSource = damageSources().explosion(this, this);
        if (directTarget != null && validHostile(directTarget)) {
            directTarget.hurt(dmgSource, computeDirectDamage(payloadMode));
        }
        AABB box = new AABB(impact.x - radius, impact.y - radius, impact.z - radius,
                impact.x + radius, impact.y + radius, impact.z + radius);
        for (LivingEntity victim : level.getEntitiesOfClass(LivingEntity.class, box, this::validHostile)) {
            if (victim == directTarget) continue;
            double dist = victim.getBoundingBox().getCenter().distanceTo(impact);
            float splash = computeSplashDamage(payloadMode, dist, radius);
            if (splash > 0.0F) {
                victim.hurt(dmgSource, splash);
            }
        }
    }

    private void faceMotion(Vec3 step, float pitchDeg) {
        if (step.horizontalDistanceSqr() > 1e-6) {
            float yaw = (float) Math.toDegrees(Math.atan2(-step.x, step.z));
            setYRot(Mth.approachDegrees(getYRot(), yaw, 16.0F));
            yBodyRot = yHeadRot = getYRot();
        }
        setXRot(Mth.clamp(pitchDeg, -65.0F, 65.0F));
    }

    private void moveSafely(ServerLevel level, Vec3 step) {
        Vec3 next = position().add(step);
        BlockPos nextBlock = BlockPos.containing(next);
        if (level.hasChunkAt(nextBlock) && level.getWorldBorder().isWithinBounds(nextBlock)) {
            move(MoverType.SELF, step);
        }
        setDeltaMovement(Vec3.ZERO);
    }

    @Override
    public void die(DamageSource source) {
        super.die(source);
        if (!deathBurst && level() instanceof ServerLevel) {
            deathBurst = true;
            playSound(VehicleSounds.event("uav_break"), 1.0F, 0.9F);
            VehicleDestructionEffects.emit(this, VehicleDestruction.Chassis.UAV, true, 0, 0, false);
            discard();
        }
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("UavBattery", battery);
        tag.putInt("UavAmmo", ammo);
        tag.putInt("UavPhase", phase);
        if (!homeBaseId.isEmpty()) tag.putString("UavHomeBase", homeBaseId);
        tag.putInt("UavRearmTicks", rearmTicks);
        if (owner != null) tag.putUUID("UavOwner", owner);
        if (home != null) {
            tag.putDouble("UavHomeX", home.x);
            tag.putDouble("UavHomeY", home.y);
            tag.putDouble("UavHomeZ", home.z);
        }
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        int maxBat = mode == Mode.STRIKE_UCAV ? 7200 : 4800;
        battery = tag.contains("UavBattery") ? Math.clamp(tag.getInt("UavBattery"), 0, maxBat) : maxBat;
        ammo = tag.contains("UavAmmo") ? Math.clamp(tag.getInt("UavAmmo"), 0, mode == Mode.STRIKE_UCAV ? STRIKE_MAX_AMMO : 1) : (mode == Mode.STRIKE_UCAV ? STRIKE_MAX_AMMO : 1);
        phase = tag.contains("UavPhase") ? Math.clamp(tag.getInt("UavPhase"), PHASE_ORBIT, PHASE_RTB_REARM) : PHASE_ORBIT;
        homeBaseId = tag.getString("UavHomeBase");
        rearmTicks = Math.max(0, tag.getInt("UavRearmTicks"));
        owner = tag.hasUUID("UavOwner") ? tag.getUUID("UavOwner") : null;
        home = tag.contains("UavHomeX") && tag.contains("UavHomeY") && tag.contains("UavHomeZ")
                ? new Vec3(tag.getDouble("UavHomeX"), tag.getDouble("UavHomeY"), tag.getDouble("UavHomeZ")) : null;
        if (home != null && !Double.isFinite(home.lengthSqr())) home = null;
        entityData.set(LOITER, mode == Mode.LOITER_MUNITION);
        entityData.set(AMMO, ammo);
        entityData.set(PHASE, phase);
    }
}
