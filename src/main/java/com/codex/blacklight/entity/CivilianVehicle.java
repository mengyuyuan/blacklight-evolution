package com.codex.blacklight.entity;

import com.codex.blacklight.city.CityResident;
import com.codex.blacklight.city.PersistentDisasterSiteLedger;
import com.codex.blacklight.city.UrbanDrivingLogic;
import com.codex.blacklight.city.UrbanTrafficDisasterSystem;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.military.vehicle.VehicleSounds;
import com.codex.blacklight.swarm.SwarmController;
import com.codex.blacklight.swarm.SwarmRoster;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * Interactive 3D Civilian & Municipal Emergency Vehicle (Sedan, Taxi, Police Cruiser,
 * Civilian Ambulance, Fire Truck, Evacuation Bus).
 * Returns null from getControllingPassenger() (matching MilitaryVehicle / BlackwatchHelicopter)
 * so server physics via CivilianDrivePayload are authoritative without vanilla packet fighting.
 */
public final class CivilianVehicle extends Entity {
    public enum Variant {
        SEDAN(0, 72.0F, 0.56F, 4, 2.05F, 4.20F, 1.72F, false),
        TAXI(1, 72.0F, 0.58F, 4, 2.05F, 4.20F, 1.72F, false),
        POLICE(2, 96.0F, 0.66F, 4, 2.10F, 4.35F, 1.76F, true),
        AMBULANCE(3, 110.0F, 0.54F, 4, 2.25F, 4.85F, 2.30F, true),
        FIRE_TRUCK(4, 155.0F, 0.45F, 4, 2.40F, 5.80F, 2.55F, true),
        EVAC_BUS(5, 135.0F, 0.43F, 6, 2.45F, 6.20F, 2.65F, false);

        public final int id;
        public final float maxHealth;
        public final float maxSpeed;
        public final int seats;
        public final float bodyWidth;
        public final float bodyLength;
        public final float bodyHeight;
        public final boolean emergency;

        Variant(int id, float maxHealth, float maxSpeed, int seats,
                float bodyWidth, float bodyLength, float bodyHeight, boolean emergency) {
            this.id = id;
            this.maxHealth = maxHealth;
            this.maxSpeed = maxSpeed;
            this.seats = seats;
            this.bodyWidth = bodyWidth;
            this.bodyLength = bodyLength;
            this.bodyHeight = bodyHeight;
            this.emergency = emergency;
        }

        public static Variant byId(int id) {
            var vals = values();
            return id >= 0 && id < vals.length ? vals[id] : SEDAN;
        }

        public String key() { return name().toLowerCase(Locale.ROOT); }
    }

    public static final int HAZARD_NORMAL = 0;
    public static final int HAZARD_PANIC = 1;
    public static final int HAZARD_JAMMED = 2;
    public static final int HAZARD_BREACHING = 3;
    public static final int HAZARD_WRECKED = 4;

    private static final EntityDataAccessor<Integer> VARIANT = SynchedEntityData.defineId(CivilianVehicle.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> PAINT = SynchedEntityData.defineId(CivilianVehicle.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> HEALTH = SynchedEntityData.defineId(CivilianVehicle.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> HAZARD_STATE = SynchedEntityData.defineId(CivilianVehicle.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> SIREN_ON = SynchedEntityData.defineId(CivilianVehicle.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> BREACH_PROGRESS = SynchedEntityData.defineId(CivilianVehicle.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> FORWARD_SPEED = SynchedEntityData.defineId(CivilianVehicle.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> WRECK_ROLL = SynchedEntityData.defineId(CivilianVehicle.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> STEER_ANGLE = SynchedEntityData.defineId(CivilianVehicle.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> DRIVE_FLAGS = SynchedEntityData.defineId(CivilianVehicle.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DENT_MASK = SynchedEntityData.defineId(CivilianVehicle.class, EntityDataSerializers.INT);

    private static final DustParticleOptions CRIMSON_SPRAY =
            new DustParticleOptions(new Vector3f(0.68F, 0.06F, 0.08F), 1.35F);
    private static final DustParticleOptions DARK_SOOT =
            new DustParticleOptions(new Vector3f(0.14F, 0.12F, 0.12F), 1.7F);
    private static final DustParticleOptions TIRE_SMOKE =
            new DustParticleOptions(new Vector3f(0.76F, 0.78F, 0.80F), 1.15F);

    private static final Map<ServerLevel, Set<CivilianVehicle>> ACTIVE = new WeakHashMap<>();

    private float inputForward;
    private float inputSteer;
    private boolean inputHandbrake;
    private int inputTimeout;
    private int reverseHoldTicks;
    private double chassisVx;
    private double chassisVz;
    private int hornCooldown;
    private int breachDecayTimer;
    private int wreckAgeTicks;
    private int wreckFireRemaining;
    private int wreckSalvageHits;
    private long lastSalvageHitTick = -10L;
    private boolean wreckCommitted;
    private boolean trafficManaged;
    private int lerpSteps;
    private double lerpX, lerpY, lerpZ;
    private float lerpYaw;

    public CivilianVehicle(EntityType<? extends CivilianVehicle> type, Level level) {
        super(type, level);
        this.blocksBuilding = true;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(VARIANT, Variant.SEDAN.id);
        builder.define(PAINT, 0);
        builder.define(HEALTH, Variant.SEDAN.maxHealth);
        builder.define(HAZARD_STATE, HAZARD_NORMAL);
        builder.define(SIREN_ON, false);
        builder.define(BREACH_PROGRESS, 0);
        builder.define(FORWARD_SPEED, 0.0F);
        builder.define(WRECK_ROLL, 0.0F);
        builder.define(STEER_ANGLE, 0.0F);
        builder.define(DRIVE_FLAGS, 0);
        builder.define(DENT_MASK, 0);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (VARIANT.equals(key)) {
            refreshDimensions();
        }
    }

    @Override
    public EntityDimensions getDimensions(Pose pose) {
        Variant v = variant();
        float ds = displayScale();
        float w = Math.min(3.55F, Math.max(v.bodyWidth * ds, v.bodyLength * ds * 0.52F));
        return EntityDimensions.scalable(w, v.bodyHeight * ds);
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        Variant v = variant();
        float ds = displayScale();
        double half = Math.max(v.bodyWidth, v.bodyLength) * ds * 0.60;
        return new AABB(getX() - half, getY() - 0.2, getZ() - half,
                getX() + half, getY() + v.bodyHeight * ds + 0.6, getZ() + half);
    }

    @Override
    public float getPickRadius() {
        float extra = Math.max(0.0F, (variant().bodyLength * displayScale() - getBbWidth()) * 0.5F);
        return Math.min(2.2F, extra);
    }

    public float displayScale() {
        return com.codex.blacklight.military.vehicle.VehicleDisplayScale.civilianVariant(variant());
    }

    public static List<CivilianVehicle> activeIn(ServerLevel level) {
        synchronized (ACTIVE) {
            var set = ACTIVE.get(level);
            if (set == null || set.isEmpty()) return List.of();
            set.removeIf(v -> v == null || v.isRemoved() || !v.isAlive());
            return set.isEmpty() ? List.of() : List.copyOf(set);
        }
    }

    @Override
    public void onAddedToLevel() {
        super.onAddedToLevel();
        if (level() instanceof ServerLevel sl) {
            trackActive(sl);
        }
    }

    private void trackActive(ServerLevel level) {
        synchronized (ACTIVE) {
            ACTIVE.computeIfAbsent(level, k -> Collections.newSetFromMap(new WeakHashMap<>())).add(this);
        }
    }

    public Variant variant() { return Variant.byId(entityData.get(VARIANT)); }
    public int paint() { return entityData.get(PAINT); }
    public float health() { return entityData.get(HEALTH); }
    public float maxHealth() { return variant().maxHealth; }
    public int hazardState() { return entityData.get(HAZARD_STATE); }
    public boolean sirenOn() { return entityData.get(SIREN_ON); }
    public int breachProgress() { return entityData.get(BREACH_PROGRESS); }
    public float forwardSpeed() { return entityData.get(FORWARD_SPEED); }
    public float wreckRoll() { return entityData.get(WRECK_ROLL); }
    public float steerAngle() { return entityData.get(STEER_ANGLE); }
    public int driveFlags() { return entityData.get(DRIVE_FLAGS); }
    public int dentMask() { return entityData.get(DENT_MASK); }
    public int frontDent() { return dentMask() & 3; }
    public int leftDent() { return (dentMask() >> 2) & 3; }
    public int rightDent() { return (dentMask() >> 4) & 3; }
    public boolean doorsRipped() { return (dentMask() & 0x40) != 0; }
    public void addDent(int zone) {
        if (level().isClientSide || zone < 0 || zone > 2) return;
        int shift = zone * 2;
        int cur = (dentMask() >> shift) & 3;
        if (cur < 3) {
            entityData.set(DENT_MASK, (dentMask() & ~(3 << shift)) | ((cur + 1) << shift));
        }
    }
    public boolean isBraking() { return (driveFlags() & UrbanDrivingLogic.FLAG_BRAKING) != 0; }
    public boolean isReversing() { return (driveFlags() & UrbanDrivingLogic.FLAG_REVERSING) != 0; }
    public boolean isDrifting() { return (driveFlags() & UrbanDrivingLogic.FLAG_DRIFTING) != 0; }
    public boolean isHandbraking() { return (driveFlags() & UrbanDrivingLogic.FLAG_HANDBRAKE) != 0; }
    public boolean isBurningWreck() { return isWrecked() && wreckFireRemaining > 0; }
    public int wreckFireRemaining() { return wreckFireRemaining; }
    public void coolWreckFire(int ticks) {
        if (!level().isClientSide && isWrecked() && ticks > 0) {
            wreckFireRemaining = Math.max(0, wreckFireRemaining - ticks);
        }
    }
    public boolean engineRunning() { return !isRemoved() && !isWrecked() && !getPassengers().isEmpty(); }
    public float driveLoad() {
        float max = Math.max(0.1F, variant().maxSpeed);
        float speedLoad = Mth.clamp(Math.abs(forwardSpeed()) / max, 0.0F, 1.0F);
        return Mth.clamp(speedLoad + (isDrifting() ? 0.25F : 0.0F), 0.0F, 1.0F);
    }
    public int speedKmh() { return Math.round(Math.abs(forwardSpeed()) * 135.0F); }
    public boolean isWrecked() { return wreckCommitted || hazardState() == HAZARD_WRECKED || health() <= 0.0F; }
    public boolean isTrafficManaged() { return trafficManaged; }
    public void setTrafficManaged(boolean managed) { this.trafficManaged = managed; }

    /** Internal driver accessor (seat 0); vanilla getControllingPassenger() intentionally returns null. */
    public LivingEntity driver() {
        return getFirstPassenger() instanceof LivingEntity living ? living : null;
    }

    public void configure(Variant variant, int paint, boolean siren) {
        Variant v = variant == null ? Variant.SEDAN : variant;
        entityData.set(VARIANT, v.id);
        entityData.set(PAINT, Math.floorMod(paint, 5));
        entityData.set(HEALTH, v.maxHealth);
        entityData.set(SIREN_ON, siren && v.emergency);
        entityData.set(HAZARD_STATE, HAZARD_NORMAL);
        entityData.set(BREACH_PROGRESS, 0);
        entityData.set(WRECK_ROLL, 0.0F);
        entityData.set(STEER_ANGLE, 0.0F);
        entityData.set(DRIVE_FLAGS, 0);
        entityData.set(DENT_MASK, 0);
        chassisVx = 0.0;
        chassisVz = 0.0;
        reverseHoldTicks = 0;
        wreckFireRemaining = 0;
        wreckCommitted = false;
        refreshDimensions();
    }

    public void setHazardState(int state) {
        if (!level().isClientSide && !isWrecked()) {
            entityData.set(HAZARD_STATE, Mth.clamp(state, HAZARD_NORMAL, HAZARD_BREACHING));
        }
    }

    public void setSirenOn(boolean on) {
        if (!level().isClientSide) {
            entityData.set(SIREN_ON, on && variant().emergency && !isWrecked());
        }
    }

    public void applyPlayerInput(ServerPlayer player, float forward, float steer, boolean handbrake, boolean horn) {
        if (level().isClientSide || isWrecked() || driver() != player) return;
        if (!Float.isFinite(forward) || !Float.isFinite(steer)) return;
        this.inputForward = Mth.clamp(forward, -1.0F, 1.0F);
        this.inputSteer = Mth.clamp(steer, -1.0F, 1.0F);
        this.inputHandbrake = handbrake;
        this.inputTimeout = 10;
        if (horn && hornCooldown <= 0) {
            if (variant().emergency) {
                setSirenOn(!sirenOn());
                playSound(VehicleSounds.event("checkpoint_clear"), 0.85F, sirenOn() ? 1.25F : 0.78F);
                hornCooldown = 12;
            } else {
                soundHorn();
            }
        }
    }

    /** Used by UrbanTrafficDisasterSystem to steer AI civilian/emergency drivers cleanly. */
    public void applyAiDrive(float throttle, float targetYawDeg, boolean panic) {
        applyAiDrive(throttle, targetYawDeg, panic, false);
    }

    /** AI driving control with explicit brake-hold support (lights brake lamps neatly at red lights & checkpoints). */
    public void applyAiDrive(float throttle, float targetYawDeg, boolean panic, boolean brakeHold) {
        if (level().isClientSide || isWrecked() || driver() instanceof Player) return;
        float yawDiff = Mth.wrapDegrees(targetYawDeg - getYRot());
        this.inputForward = brakeHold ? 0.0F : Mth.clamp(throttle, -0.55F, panic ? 1.0F : 0.78F);
        this.inputSteer = brakeHold ? 0.0F : Mth.clamp(-yawDiff / 20.0F, -1.0F, 1.0F);
        this.inputHandbrake = brakeHold;
        this.inputTimeout = 8;
        if (panic && hazardState() == HAZARD_NORMAL) {
            setHazardState(HAZARD_PANIC);
        }
    }

    public void soundHorn() {
        if (hornCooldown > 0 || isWrecked()) return;
        hornCooldown = 18;
        boolean heavy = variant() == Variant.EVAC_BUS || variant() == Variant.FIRE_TRUCK;
        level().playSound(null, blockPosition(), VehicleSounds.event(heavy ? "civ_horn_heavy" : "civ_horn_car"),
                SoundSource.NEUTRAL, 1.15F, heavy ? 0.96F : 1.0F);
        // Startle calm pedestrians standing directly in the vehicle's lane so they briskly step onto the sidewalk!
        if (level() instanceof ServerLevel sl) {
            UrbanTrafficDisasterSystem.reportNoiseAttraction(sl, blockPosition(), 26.0);
            double rad = Math.toRadians(getYRot());
            double fx = -Math.sin(rad), fz = Math.cos(rad);
            double rx = -Math.cos(rad), rz = -Math.sin(rad);
            Vec3 ahead = position().add(fx * 7.0, 0.5, fz * 7.0);
            AABB hornBox = new AABB(ahead, ahead).inflate(5.5, 2.0, 5.5);
            for (CityResident ped : sl.getEntitiesOfClass(CityResident.class, hornBox,
                    r -> r.isAlive() && !r.isPassenger() && !BlacklightInfectionSystem.isInfected(r))) {
                double relX = ped.getX() - getX();
                double relZ = ped.getZ() - getZ();
                double side = relX * rx + relZ * rz >= 0.0 ? 1.0 : -1.0;
                ped.getNavigation().moveTo(ped.getX() + rx * side * 3.8, ped.getY(), ped.getZ() + rz * side * 3.8, 1.22);
            }
        }
    }

    /**
     * WWZ "Car Rip-Open (开盒车子搞人)": infected pound doors/windows until 100%, shattering glass
     * and violently dragging trapped civilian drivers/passengers out onto the asphalt!
     */
    public boolean applyZombieBreach(Mob attacker) {
        if (!(level() instanceof ServerLevel sl) || isRemoved() || isWrecked() || attacker == null || !attacker.isAlive()) {
            return false;
        }
        if (Math.abs(forwardSpeed()) >= 0.24F) return false;
        boolean isHunter = attacker instanceof BlacklightHunter;
        boolean heavy = variant() == Variant.FIRE_TRUCK || variant() == Variant.AMBULANCE || variant() == Variant.EVAC_BUS;
        int next = Math.min(100, breachProgress() + UrbanTrafficDisasterSystem.computeBreachStep(isHunter, heavy));
        entityData.set(BREACH_PROGRESS, next);
        entityData.set(HAZARD_STATE, HAZARD_BREACHING);
        breachDecayTimer = 50;
        if (next >= 50) {
            double rad = Math.toRadians(getYRot());
            double rx = -Math.cos(rad), rz = -Math.sin(rad);
            double sideDot = (attacker.getX() - getX()) * rx + (attacker.getZ() - getZ()) * rz;
            addDent(sideDot >= 0.0 ? 2 : 1);
        }

        sl.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.GLASS.defaultBlockState()),
                getX(), getY() + 1.15, getZ(), isHunter ? 10 : 5, 0.75, 0.35, 0.75, 0.08);
        sl.sendParticles(ParticleTypes.CRIT, getX(), getY() + 1.0, getZ(), 4, 0.65, 0.25, 0.65, 0.1);
        sl.playSound(null, blockPosition(),
                next >= 60 ? SoundEvents.GLASS_HIT : SoundEvents.ZOMBIE_ATTACK_WOODEN_DOOR,
                SoundSource.HOSTILE, 1.1F, isHunter ? 0.68F : 0.88F);
        hurt(attacker.damageSources().mobAttack(attacker), isHunter ? 5.0F : 2.0F);
        if (isWrecked()) return true;

        if (!getPassengers().isEmpty() && driver() instanceof CityResident && hornCooldown <= 0) {
            soundHorn();
        }
        for (Entity passenger : getPassengers()) {
            if (passenger instanceof ServerPlayer sp && sp.connection != null) {
                sp.displayClientMessage(Component.translatable("message.blacklight.wwz.car_breaching", next), true);
            }
        }

        if (next >= 100) {
            sl.playSound(null, blockPosition(), SoundEvents.GLASS_BREAK, SoundSource.HOSTILE, 1.5F, 0.85F);
            sl.playSound(null, blockPosition(), SoundEvents.ZOMBIE_BREAK_WOODEN_DOOR, SoundSource.HOSTILE, 1.35F, 0.72F);
            sl.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.LIGHT_BLUE_STAINED_GLASS.defaultBlockState()),
                    getX(), getY() + 1.25, getZ(), 24, 0.9, 0.45, 0.9, 0.14);
            sl.sendParticles(CRIMSON_SPRAY, getX(), getY() + 1.1, getZ(), 18, 0.85, 0.45, 0.85, 0.06);

            boolean draggedAny = false;
            for (Entity passenger : List.copyOf(getPassengers())) {
                if ((passenger instanceof CityResident || UrbanTrafficDisasterSystem.isTrafficSoldier(passenger))
                        && passenger instanceof LivingEntity aiOccupant && aiOccupant.isAlive()
                        && (!SwarmController.bound(attacker) || SwarmController.permits(attacker, aiOccupant))) {
                    aiOccupant.stopRiding();
                    Vec3 pull = attacker.position().subtract(position()).multiply(1, 0, 1);
                    if (pull.lengthSqr() < 0.01) pull = new Vec3(1, 0, 0);
                    pull = pull.normalize();
                    Vec3 dropPos = findSafeExitPos(sl, pull, 1.85);
                    aiOccupant.setPos(dropPos.x, dropPos.y, dropPos.z);
                    aiOccupant.setDeltaMovement(pull.x * 0.35, 0.18, pull.z * 0.35);
                    aiOccupant.hurtMarked = true;
                    boolean hurt = aiOccupant.hurt(attacker.damageSources().mobAttack(attacker), isHunter ? 9.0F : 5.0F);
                    if (hurt && aiOccupant instanceof CityResident && aiOccupant.isAlive() && sl.random.nextFloat() < 0.65F) {
                        BlacklightInfectionSystem.infectNaturally(aiOccupant, attacker);
                    }
                    attacker.setTarget(aiOccupant);
                    draggedAny = true;
                } else if (passenger instanceof ServerPlayer sp && sp.isAlive() && !sp.isCreative() && !sp.isSpectator()
                        && (!com.codex.blacklight.swarm.SwarmController.bound(attacker)
                        || com.codex.blacklight.swarm.SwarmController.permits(attacker, sp))) {
                    sp.hurt(attacker.damageSources().mobAttack(attacker), isHunter ? 7.0F : 4.0F);
                    sp.displayClientMessage(Component.translatable("message.blacklight.wwz.car_breached"), true);
                    if (isHunter || sl.random.nextFloat() < 0.45F) {
                        sp.stopRiding();
                    }
                    draggedAny = true;
                }
            }
            entityData.set(DENT_MASK, dentMask() | 0x40);
            entityData.set(BREACH_PROGRESS, draggedAny ? 55 : 70);
            return true;
        }
        return false;
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) {
            if (lerpSteps > 0) {
                double nx = getX() + (lerpX - getX()) / lerpSteps;
                double ny = getY() + (lerpY - getY()) / lerpSteps;
                double nz = getZ() + (lerpZ - getZ()) / lerpSteps;
                float nyaw = getYRot() + Mth.wrapDegrees(lerpYaw - getYRot()) / lerpSteps;
                lerpSteps--;
                setPos(nx, ny, nz);
                setYRot(nyaw);
            }
            return;
        }

        ServerLevel sl = (ServerLevel) level();
        trackActive(sl);
        if (hornCooldown > 0) hornCooldown--;

        if (isWrecked()) {
            wreckAgeTicks++;
            if (wreckFireRemaining > 0) wreckFireRemaining--;
            chassisVx = 0.0;
            chassisVz = 0.0;
            entityData.set(FORWARD_SPEED, 0.0F);
            entityData.set(STEER_ANGLE, 0.0F);
            entityData.set(DRIVE_FLAGS, 0);
            Vec3 dm = getDeltaMovement();
            setDeltaMovement(dm.x * 0.72, onGround() ? 0.0 : Math.max(-0.5, dm.y - 0.05), dm.z * 0.72);
            move(MoverType.SELF, getDeltaMovement());
            // Throttle cooled-wreck smoke to sparse wisps (every 36t) so 24 wrecks never flood 80+ particle packets/sec!
            int phaseTick = tickCount + getId();
            if (wreckFireRemaining > 0) {
                if (phaseTick % 10 == 0) {
                    sl.sendParticles(ParticleTypes.LARGE_SMOKE, getX(), getY() + 1.25, getZ(), 2, 0.45, 0.2, 0.45, 0.02);
                    sl.sendParticles(DARK_SOOT, getX(), getY() + 1.0, getZ(), 2, 0.55, 0.25, 0.55, 0.015);
                    if (phaseTick % 20 == 0) {
                        sl.sendParticles(ParticleTypes.FLAME, getX(), getY() + 1.05, getZ(), 2, 0.35, 0.15, 0.35, 0.02);
                    }
                }
            } else if (phaseTick % 36 == 0) {
                sl.sendParticles(ParticleTypes.LARGE_SMOKE, getX(), getY() + 1.25, getZ(), 1, 0.40, 0.18, 0.40, 0.015);
            }
            // R14 M4: Early-outbreak wrecks NEVER vanish on a 2400-tick timer — PersistentDisasterSiteLedger handles dual-layer archival!
            return;
        }

        if (breachProgress() > 0) {
            if (Math.abs(forwardSpeed()) >= 0.24F) {
                entityData.set(BREACH_PROGRESS, Math.max(0, breachProgress() - 4));
            } else if (--breachDecayTimer <= 0) {
                entityData.set(BREACH_PROGRESS, Math.max(0, breachProgress() - 2));
                breachDecayTimer = 15;
            }
            if (breachProgress() == 0 && hazardState() == HAZARD_BREACHING) {
                entityData.set(HAZARD_STATE, HAZARD_PANIC);
            }
        }

        // Continuous sirens are played client-side by VehicleAudio.CivSirenLoop (wail/yelp/hilo);
        // server-side sirenOn() sync still attracts nearby infected via noise awareness!
        if (sirenOn() && tickCount % 40 == 0) {
            UrbanTrafficDisasterSystem.reportNoiseAttraction(sl, blockPosition(), 30.0);
        }

        float hpRatio = health() / Math.max(1.0F, maxHealth());
        if (hpRatio < 0.55F && tickCount % 8 == 0) {
            Vec3 hood = bumperPos(false);
            sl.sendParticles(hpRatio < 0.28F ? ParticleTypes.LARGE_SMOKE : ParticleTypes.CAMPFIRE_COSY_SMOKE,
                    hood.x, hood.y + 0.9, hood.z, hpRatio < 0.28F ? 3 : 1, 0.25, 0.12, 0.25, 0.02);
            if (hpRatio < 0.28F && tickCount % 16 == 0) {
                sl.sendParticles(ParticleTypes.FLAME, hood.x, hood.y + 0.85, hood.z, 2, 0.2, 0.12, 0.2, 0.02);
            }
        }

        if (inputTimeout > 0) {
            inputTimeout--;
        } else {
            inputForward = 0.0F;
            inputSteer = 0.0F;
            inputHandbrake = false;
        }

        boolean hasDriver = !getPassengers().isEmpty();
        float targetSteer = hasDriver ? inputSteer : 0.0F;
        float curSteer = steerAngle();
        float nextSteer = curSteer + (targetSteer - curSteer) * 0.42F;
        if (Math.abs(nextSteer) < 0.02F && Math.abs(targetSteer) < 0.02F) nextSteer = 0.0F;
        if (Math.abs(nextSteer - curSteer) >= 0.025F || (nextSteer == 0.0F && curSteer != 0.0F)) {
            entityData.set(STEER_ANGLE, Mth.clamp(nextSteer, -1.0F, 1.0F));
        }

        var profile = UrbanDrivingLogic.profileForVariant(variant().id);
        boolean wetRoad = sl.isRainingAt(blockPosition());
        var step = UrbanDrivingLogic.stepChassis(
                profile, getYRot(), chassisVx, chassisVz,
                inputForward, inputSteer, inputHandbrake,
                hasDriver, reverseHoldTicks, wetRoad);
        setYRot(step.nextYawDeg());
        reverseHoldTicks = step.nextReverseHold();
        double vx = step.nextVx();
        double vz = step.nextVz();
        float speed = step.forwardSpeed();
        double vy = onGround() ? -0.02 : Math.max(-0.55, getDeltaMovement().y - 0.055);

        Vec3 prePos = position();
        setDeltaMovement(vx, vy, vz);
        move(MoverType.SELF, getDeltaMovement());
        Vec3 actualDelta = position().subtract(prePos);
        double actualHoriz = actualDelta.horizontalDistance();
        double intendedHoriz = Math.hypot(vx, vz);

        if (horizontalCollision && intendedHoriz >= 0.28 && actualHoriz < intendedHoriz * 0.58) {
            // Head-on or heavy oblique crash: recoil, sparks, dust & hull damage
            float impactSpeed = (float) Math.max(Math.abs(speed), intendedHoriz);
            float impactDmg = impactSpeed * 22.0F;
            hurt(damageSources().flyIntoWall(), impactDmg);
            addDent(0);
            sl.playSound(null, blockPosition(), SoundEvents.ANVIL_LAND, SoundSource.NEUTRAL, 0.85F, 0.65F);
            Vec3 hood = bumperPos(speed < 0.0F);
            sl.sendParticles(ParticleTypes.CLOUD, hood.x, hood.y + 0.8, hood.z, 8, 0.4, 0.2, 0.4, 0.04);
            sl.sendParticles(ParticleTypes.CRIT, hood.x, hood.y + 0.6, hood.z, 6, 0.4, 0.2, 0.4, 0.14);
            vx = -vx * 0.16;
            vz = -vz * 0.16;
            speed *= -0.16F;
            if (!isWrecked() && hazardState() == HAZARD_PANIC && breachProgress() == 0) {
                setHazardState(HAZARD_JAMMED);
            }
        } else if (horizontalCollision && intendedHoriz > 0.06) {
            // Glancing wall / curb scrape: slide smoothly along actual motion instead of dead-stopping
            vx = actualDelta.x * 0.78;
            vz = actualDelta.z * 0.78;
            double nRad = Math.toRadians(getYRot());
            speed = (float) (vx * (-Math.sin(nRad)) + vz * Math.cos(nRad));
        } else if (intendedHoriz > 0.08 && actualHoriz < intendedHoriz * 0.35) {
            vx *= 0.45;
            vz *= 0.45;
            speed *= 0.45F;
        }
        chassisVx = vx;
        chassisVz = vz;
        entityData.set(FORWARD_SPEED, speed);

        int nextFlags = UrbanDrivingLogic.packDriveFlags(
                step.braking() || (inputHandbrake && Math.abs(speed) < 0.05F && hasDriver),
                step.reversing(),
                step.drifting(),
                inputHandbrake && hasDriver);
        if (nextFlags != driveFlags()) {
            entityData.set(DRIVE_FLAGS, nextFlags);
        }

        // Tire smoke & subtle skid feedback during GTA handbrake power-slides or hard braking!
        if ((step.drifting() || (step.braking() && Math.abs(speed) >= 0.24F)) && onGround()) {
            double rad = Math.toRadians(getYRot());
            double fx = -Math.sin(rad), fz = Math.cos(rad);
            double rx = -Math.cos(rad), rz = -Math.sin(rad);
            double ds = displayScale();
            double rearDist = -variant().bodyLength * ds * 0.34;
            double wheelHalf = variant().bodyWidth * ds * 0.42;
            if (tickCount % 2 == 0) {
                for (double side : new double[]{-wheelHalf, wheelHalf}) {
                    double wx = getX() + fx * rearDist + rx * side;
                    double wz = getZ() + fz * rearDist + rz * side;
                    sl.sendParticles(TIRE_SMOKE, wx, getY() + 0.18, wz, 2, 0.12, 0.05, 0.12, 0.015);
                    if (step.drifting()) {
                        sl.sendParticles(ParticleTypes.SMOKE, wx, getY() + 0.14, wz, 1, 0.08, 0.04, 0.08, 0.01);
                    }
                }
            }
        } else if (hasDriver && Math.abs(speed) > 0.34F && tickCount % 8 == 0 && onGround()) {
            // Subtle tailpipe exhaust puff under heavy throttle
            Vec3 tail = bumperPos(true);
            sl.sendParticles(ParticleTypes.SMOKE, tail.x, tail.y + 0.32, tail.z, 1, 0.08, 0.04, 0.08, 0.01);
        }

        if (Math.abs(speed) >= 0.16F && tickCount % 2 == 0) {
            ramEntitiesAhead(sl, speed);
        }
    }

    private void ramEntitiesAhead(ServerLevel sl, float speed) {
        Vec3 bumper = bumperPos(speed < 0.0F);
        double halfSpan = variant().bodyWidth * displayScale() * 0.62;
        AABB hitBox = new AABB(position(), bumper).inflate(halfSpan, 1.25, halfSpan);
        boolean heavy = variant() == Variant.FIRE_TRUCK || variant() == Variant.EVAC_BUS || variant() == Variant.AMBULANCE;
        float dmg = UrbanTrafficDisasterSystem.computeRamDamage(speed, heavy);
        if (dmg <= 0.0F) return;
        ServerPlayer spDriver = driver() instanceof ServerPlayer sp ? sp : null;
        int hits = 0;
        for (LivingEntity target : sl.getEntitiesOfClass(LivingEntity.class, hitBox,
                e -> e.isAlive() && !hasPassenger(e) && !(e instanceof Player p && (p.isCreative() || p.isSpectator())))) {
            if (!BlacklightInfectionSystem.isInfected(target)
                    && !(target instanceof BlacklightCommonInfected)
                    && !(target instanceof BlacklightHunter)) {
                continue;
            }
            // Enforce PvP protection when ramming infected players
            if (target instanceof ServerPlayer victimPlayer) {
                if (spDriver == null || !sl.getServer().isPvpAllowed() || !spDriver.canHarmPlayer(victimPlayer)) {
                    continue;
                }
            }
            // Respect commander & non-PvP ally Swarm ownership (never shields enemy PvP swarm units!)
            if (spDriver != null && target instanceof Mob targetMob && SwarmController.bound(targetMob)) {
                var swarmOrder = SwarmController.order(targetMob);
                UUID ownerId = swarmOrder.hasUUID("Owner")
                        ? swarmOrder.getUUID("Owner")
                        : SwarmRoster.get(sl).owner(targetMob.getUUID());
                if (ownerId != null) {
                    if (ownerId.equals(spDriver.getUUID())) continue;
                    ServerPlayer ownerPlayer = sl.getServer().getPlayerList().getPlayer(ownerId);
                    if (!sl.getServer().isPvpAllowed() || (ownerPlayer != null && !spDriver.canHarmPlayer(ownerPlayer))) {
                        continue;
                    }
                }
            }
            Vec3 away = target.position().subtract(position()).multiply(1, 0, 1);
            if (away.lengthSqr() < 0.01) away = Vec3.directionFromRotation(0, getYRot());
            away = away.normalize();
            DamageSource src = spDriver != null ? damageSources().playerAttack(spDriver) : damageSources().flyIntoWall();
            if (target.hurt(src, dmg)) {
                target.setDeltaMovement(away.x * (0.65 + Math.abs(speed)), 0.48, away.z * (0.65 + Math.abs(speed)));
                target.hurtMarked = true;
                sl.sendParticles(CRIMSON_SPRAY, target.getX(), target.getY() + 0.9, target.getZ(), 8, 0.35, 0.3, 0.35, 0.06);
                sl.sendParticles(ParticleTypes.CRIT, target.getX(), target.getY() + 0.8, target.getZ(), 5, 0.3, 0.25, 0.3, 0.14);
                sl.playSound(null, target.blockPosition(), SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.NEUTRAL, 0.95F, 0.65F);
                entityData.set(FORWARD_SPEED, speed * (heavy ? 0.92F : 0.84F));
                chassisVx *= (heavy ? 0.92 : 0.84);
                chassisVz *= (heavy ? 0.92 : 0.84);
                hurt(damageSources().generic(), heavy ? 1.0F : 2.2F);
                if (++hits >= 4 || isWrecked()) break;
            }
        }
    }

    public Vec3 bumperPos(boolean reverse) {
        double rad = Math.toRadians(getYRot());
        double dist = variant().bodyLength * displayScale() * (reverse ? -0.45 : 0.45);
        return new Vec3(getX() - Math.sin(rad) * dist, getY(), getZ() + Math.cos(rad) * dist);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (level().isClientSide || isRemoved() || isInvulnerableTo(source)
                || !Float.isFinite(amount) || amount <= 0.0F) {
            return false;
        }
        ServerLevel sl = (ServerLevel) level();
        // Allow players to salvage/clear wrecked hulls (3 distinct hits with 6-tick i-frame breaks wreck & clears persistent record!)
        if (isWrecked()) {
            if (source.getEntity() instanceof ServerPlayer salvager && !salvager.isSpectator()
                    && sl.mayInteract(salvager, blockPosition())
                    && (salvager.isCreative() || salvager.mayBuild())) {
                long now = sl.getGameTime();
                if (!salvager.isCreative() && now < lastSalvageHitTick + 6L) {
                    return false;
                }
                lastSalvageHitTick = now;
                wreckSalvageHits++;
                markHurt();
                sl.playSound(null, blockPosition(), SoundEvents.IRON_GOLEM_HURT, SoundSource.NEUTRAL, 0.9F, 0.72F);
                sl.sendParticles(ParticleTypes.CRIT, getX(), getY() + 0.8, getZ(), 8, 0.7, 0.4, 0.7, 0.12);
                if (salvager.isCreative() || wreckSalvageHits >= 3) {
                    boolean usedPickaxe = salvager.getMainHandItem().is(net.minecraft.tags.ItemTags.PICKAXES);
                    var ledger = PersistentDisasterSiteLedger.getIfPresent(sl);
                    var pd = getPersistentData();
                    if (ledger != null && pd.hasUUID(PersistentDisasterSiteLedger.TAG_PERSISTENT_WRECK_ID)) {
                        ledger.clearWreck(sl, pd.getUUID(PersistentDisasterSiteLedger.TAG_PERSISTENT_WRECK_ID));
                    }
                    if (!isRemoved()) {
                        discard();
                    }
                    if (!salvager.isCreative() && isRemoved()) {
                        if (usedPickaxe) {
                            spawnAtLocation(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_INGOT, 2 + sl.random.nextInt(3)));
                            salvager.getMainHandItem().hurtAndBreak(1, salvager, net.minecraft.world.entity.EquipmentSlot.MAINHAND);
                        } else {
                            // Bare-hand demolition clears road obstacles with minimal scrap (rewarding proper pickaxe salvage!)
                            spawnAtLocation(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_NUGGET, 1 + sl.random.nextInt(2)));
                        }
                    }
                    sl.playSound(null, blockPosition(), SoundEvents.ANVIL_BREAK, SoundSource.NEUTRAL, 0.85F, 0.8F);
                    salvager.displayClientMessage(Component.translatable("message.blacklight.vehicle.wreck_cleared"), true);
                } else {
                    salvager.displayClientMessage(Component.translatable("message.blacklight.vehicle.wreck_salvage_progress",
                            wreckSalvageHits, 3), true);
                }
                return true;
            }
            return false;
        }
        // Protect Creative-driven vehicle from ambient mob attrition
        if (driver() instanceof Player p && p.isCreative() && source.getEntity() instanceof Mob) {
            return false;
        }
        // Protect player-occupied cars from non-PvP player griefing
        if (source.getEntity() instanceof ServerPlayer attacker) {
            for (Entity passenger : getPassengers()) {
                if (passenger instanceof ServerPlayer rider && rider != attacker
                        && (!sl.getServer().isPvpAllowed() || !attacker.canHarmPlayer(rider))) {
                    return false;
                }
            }
        }
        float next = Math.max(0.0F, health() - amount);
        entityData.set(HEALTH, next);
        markHurt();
        if (UrbanTrafficDisasterSystem.shouldCommitWreckDetonation(next, wreckCommitted, hazardState() == HAZARD_WRECKED)) {
            detonateIntoWreck();
        }
        return true;
    }

    private void detonateIntoWreck() {
        if (!(level() instanceof ServerLevel sl) || wreckCommitted || hazardState() == HAZARD_WRECKED) return;
        wreckCommitted = true;
        entityData.set(HEALTH, 0.0F);
        entityData.set(HAZARD_STATE, HAZARD_WRECKED);
        entityData.set(SIREN_ON, false);
        entityData.set(BREACH_PROGRESS, 100);
        entityData.set(FORWARD_SPEED, 0.0F);
        entityData.set(WRECK_ROLL, (sl.random.nextBoolean() ? 1.0F : -1.0F) * (8.0F + sl.random.nextFloat() * 10.0F));
        entityData.set(DRIVE_FLAGS, 0);
        chassisVx = 0.0;
        chassisVz = 0.0;
        wreckAgeTicks = 0;
        wreckFireRemaining = 600;

        for (Entity passenger : List.copyOf(getPassengers())) {
            passenger.stopRiding();
            if (passenger instanceof LivingEntity living && !(living instanceof Player p && (p.isCreative() || p.isSpectator()))) {
                living.hurt(damageSources().explosion(this, null), 10.0F);
                living.igniteForSeconds(4);
            }
        }

        // Zero-griefing fuel-tank detonation (ExplosionInteraction.NONE keeps Futian roads intact!)
        sl.explode(this, getX(), getY() + 0.9, getZ(), 2.8F, false, Level.ExplosionInteraction.NONE);
        sl.sendParticles(ParticleTypes.EXPLOSION_EMITTER, getX(), getY() + 1.2, getZ(), 1, 0.0, 0.0, 0.0, 0.0);
        sl.sendParticles(ParticleTypes.FLAME, getX(), getY() + 1.1, getZ(), 26, 1.3, 0.8, 1.3, 0.14);
        sl.sendParticles(ParticleTypes.LARGE_SMOKE, getX(), getY() + 1.8, getZ(), 20, 1.2, 0.9, 1.2, 0.05);
        sl.sendParticles(DARK_SOOT, getX(), getY() + 1.2, getZ(), 18, 1.4, 0.8, 1.4, 0.04);
        if (UrbanTrafficDisasterSystem.supportsTraffic(sl) || PersistentDisasterSiteLedger.getIfPresent(sl) != null) {
            PersistentDisasterSiteLedger.get(sl).registerCivilianWreck(sl, this);
        }
    }

    /** Initialize a pre-existing burned-out ambient wreck silently without triggering a live spawn explosion. */
    public void initializeAsWreck(net.minecraft.util.RandomSource random) {
        if (wreckCommitted) return;
        wreckCommitted = true;
        entityData.set(HEALTH, 0.0F);
        entityData.set(HAZARD_STATE, HAZARD_WRECKED);
        entityData.set(SIREN_ON, false);
        entityData.set(BREACH_PROGRESS, 100);
        entityData.set(FORWARD_SPEED, 0.0F);
        entityData.set(WRECK_ROLL, (random.nextBoolean() ? 1.0F : -1.0F) * (8.0F + random.nextFloat() * 10.0F));
        entityData.set(DRIVE_FLAGS, 0);
        chassisVx = 0.0;
        chassisVz = 0.0;
        wreckAgeTicks = 0;
        wreckFireRemaining = 600;
        if (level() instanceof ServerLevel sl
                && (UrbanTrafficDisasterSystem.supportsTraffic(sl) || PersistentDisasterSiteLedger.getIfPresent(sl) != null)) {
            PersistentDisasterSiteLedger.get(sl).registerCivilianWreck(sl, this);
        }
    }

    /** Hydrates a permanent disaster wreck from PersistentDisasterSiteLedger with exact pose, variant, paint & fire/cooled state. */
    public void restorePersistentWreck(Variant variant, int paint, float roll, int fireRemaining) {
        configure(variant, paint, false);
        wreckCommitted = true;
        entityData.set(HEALTH, 0.0F);
        entityData.set(HAZARD_STATE, HAZARD_WRECKED);
        entityData.set(SIREN_ON, false);
        entityData.set(BREACH_PROGRESS, 100);
        entityData.set(FORWARD_SPEED, 0.0F);
        entityData.set(WRECK_ROLL, Float.isFinite(roll) ? Mth.clamp(roll, -25.0F, 25.0F) : 10.0F);
        entityData.set(DRIVE_FLAGS, 0);
        chassisVx = 0.0;
        chassisVz = 0.0;
        wreckAgeTicks = fireRemaining <= 0 ? 1200 : 0;
        wreckFireRemaining = Math.max(0, fireRemaining);
    }

    public Vec3 findSafeExitPos(ServerLevel sl, Vec3 preferredDir, double minDist) {
        Vec3 base = preferredDir.lengthSqr() > 1e-4 ? preferredDir.normalize() : new Vec3(1, 0, 0);
        Vec3 left = new Vec3(-base.z, 0, base.x);
        Vec3 right = new Vec3(base.z, 0, -base.x);
        Vec3 back = base.scale(-1.0);
        Vec3[] dirs = {
                base,
                base.add(left).normalize(),
                base.add(right).normalize(),
                left,
                right,
                back.add(left).normalize(),
                back.add(right).normalize(),
                back
        };
        float bbW = getBbWidth();
        // Ring 1: exact AABB-clearing roadside distance; Ring 2: +0.65m outer curb step (excludes self-collision!)
        for (double extra : new double[]{0.0, 0.65}) {
            for (Vec3 d : dirs) {
                if (d.lengthSqr() < 1e-4) continue;
                Vec3 n = d.normalize();
                double dist = Math.max(minDist, UrbanDrivingLogic.computeSafeExitDistance(bbW, n.x, n.z)) + extra;
                double tx = getX() + n.x * dist;
                double ty = getY() + 0.12;
                double tz = getZ() + n.z * dist;
                BlockPos bp = BlockPos.containing(tx, ty, tz);
                if (!sl.hasChunkAt(bp) || !sl.getWorldBorder().isWithinBounds(tx, tz)) continue;
                AABB probe = new AABB(tx - 0.32, ty, tz - 0.32, tx + 0.32, ty + 1.82, tz + 0.32);
                if (!getBoundingBox().intersects(probe) && sl.noCollision(this, probe)) {
                    return new Vec3(tx, ty, tz);
                }
            }
        }
        // Ground-level curb-step fallback (full AABB collision check — zero wall suffocation/clipping!)
        for (double dy : new double[]{0.12, 0.55}) {
            for (Vec3 d : dirs) {
                if (d.lengthSqr() < 1e-4) continue;
                Vec3 n = d.normalize();
                double dist = UrbanDrivingLogic.computeSafeExitDistance(bbW, n.x, n.z) + 1.15;
                double tx = getX() + n.x * dist;
                double ty = getY() + dy;
                double tz = getZ() + n.z * dist;
                BlockPos bp = BlockPos.containing(tx, ty, tz);
                if (!sl.hasChunkAt(bp) || !sl.getWorldBorder().isWithinBounds(tx, tz)) continue;
                AABB probe = new AABB(tx - 0.32, ty, tz - 0.32, tx + 0.32, ty + 1.82, tz + 0.32);
                if (!getBoundingBox().intersects(probe) && sl.noCollision(this, probe)) {
                    return new Vec3(tx, ty, tz);
                }
            }
        }
        // Tunnel-safe roof fallback: verify roof clearance first, otherwise try outer 2.2m ground ring
        double roofY = getY() + variant().bodyHeight * displayScale() + 0.1;
        AABB roofProbe = new AABB(getX() - 0.32, roofY, getZ() - 0.32, getX() + 0.32, roofY + 1.82, getZ() + 0.32);
        if (sl.noCollision(this, roofProbe)) {
            return new Vec3(getX(), roofY, getZ());
        }
        for (Vec3 d : dirs) {
            if (d.lengthSqr() < 1e-4) continue;
            Vec3 n = d.normalize();
            double dist = UrbanDrivingLogic.computeSafeExitDistance(bbW, n.x, n.z) + 2.1;
            double tx = getX() + n.x * dist;
            double ty = getY() + 0.12;
            double tz = getZ() + n.z * dist;
            BlockPos bp = BlockPos.containing(tx, ty, tz);
            if (!sl.hasChunkAt(bp) || !sl.getWorldBorder().isWithinBounds(tx, tz)) continue;
            AABB probe = new AABB(tx - 0.32, ty, tz - 0.32, tx + 0.32, ty + 1.82, tz + 0.32);
            if (!getBoundingBox().intersects(probe) && sl.noCollision(this, probe)) {
                return new Vec3(tx, ty, tz);
            }
        }
        return new Vec3(getX(), roofY, getZ());
    }

    @Override
    public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
        int idx = getPassengers().indexOf(passenger);
        int sideSlot = idx >= 0 ? idx : Math.floorMod(passenger.getId(), 2);
        double rad = Math.toRadians(getYRot() + (sideSlot % 2 == 0 ? 90.0F : -90.0F));
        Vec3 sideDir = new Vec3(-Math.sin(rad), 0.0, Math.cos(rad));
        double exitDist = UrbanDrivingLogic.computeSafeExitDistance(getBbWidth(), sideDir.x, sideDir.z);
        if (level() instanceof ServerLevel sl) {
            return findSafeExitPos(sl, sideDir, exitDist);
        }
        return new Vec3(getX() + sideDir.x * exitDist, getY() + 0.12, getZ() + sideDir.z * exitDist);
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND || player.isSpectator()) {
            return InteractionResult.PASS;
        }
        var held = player.getMainHandItem();
        // Explicit player salvage of a permanent disaster wreck (Sneak + Pickaxe): clears record & drops scrap iron!
        if (isWrecked()) {
            if (isRemoved()) return InteractionResult.PASS;
            if (player.isShiftKeyDown() && held.is(net.minecraft.tags.ItemTags.PICKAXES)) {
                if (level().isClientSide) return InteractionResult.SUCCESS;
                ServerLevel sl = (ServerLevel) level();
                if (!player.isCreative() && (!sl.mayInteract(player, blockPosition()) || !player.mayBuild())) {
                    return InteractionResult.FAIL;
                }
                var ledger = PersistentDisasterSiteLedger.getIfPresent(sl);
                var pd = getPersistentData();
                if (ledger != null && pd.hasUUID(PersistentDisasterSiteLedger.TAG_PERSISTENT_WRECK_ID)) {
                    ledger.clearWreck(sl, pd.getUUID(PersistentDisasterSiteLedger.TAG_PERSISTENT_WRECK_ID));
                }
                if (!isRemoved()) {
                    discard();
                }
                if (!player.isCreative() && isRemoved()) {
                    spawnAtLocation(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_INGOT, 2 + sl.random.nextInt(3)));
                    held.hurtAndBreak(1, player, net.minecraft.world.entity.EquipmentSlot.MAINHAND);
                }
                sl.sendParticles(ParticleTypes.CRIT, getX(), getY() + 0.9, getZ(), 12, 0.7, 0.4, 0.7, 0.10);
                sl.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, getX(), getY() + 1.0, getZ(), 5, 0.4, 0.3, 0.4, 0.02);
                sl.playSound(null, blockPosition(), SoundEvents.ANVIL_BREAK, SoundSource.BLOCKS, 0.85F, 1.05F);
                if (player instanceof ServerPlayer sp) {
                    sp.displayClientMessage(Component.translatable("message.blacklight.vehicle.wreck_cleared"), true);
                }
                return InteractionResult.CONSUME;
            }
            if (!level().isClientSide && player instanceof ServerPlayer sp) {
                sp.displayClientMessage(Component.translatable("message.blacklight.vehicle.wreck_salvage_hint"), true);
            }
            return InteractionResult.PASS;
        }
        if (!held.isEmpty()) {
            // Field repair with vehicle_repair_parts or iron ingot!
            var repairParts = com.codex.blacklight.military.vehicle.VehicleRegistry.item("vehicle_repair_parts");
            boolean isRepairItem = held.is(repairParts) || held.is(net.minecraft.world.item.Items.IRON_INGOT);
            if (isRepairItem && (health() < maxHealth() || dentMask() != 0)) {
                if (level().isClientSide) return InteractionResult.SUCCESS;
                boolean usedRepairParts = held.is(repairParts);
                if (!player.isCreative()) held.shrink(1);
                float healAmt = usedRepairParts ? maxHealth() * 0.55F : maxHealth() * 0.25F;
                entityData.set(HEALTH, Math.min(maxHealth(), health() + healAmt));
                entityData.set(DENT_MASK, 0);
                entityData.set(BREACH_PROGRESS, 0);
                if (hazardState() == HAZARD_BREACHING) entityData.set(HAZARD_STATE, HAZARD_NORMAL);
                level().playSound(null, blockPosition(), SoundEvents.ANVIL_USE, SoundSource.NEUTRAL, 0.75F, 1.15F);
                if (player instanceof ServerPlayer sp) {
                    sp.displayClientMessage(Component.translatable("message.blacklight.vehicle.repaired",
                            Math.round(health()), Math.round(maxHealth())), true);
                }
                return InteractionResult.CONSUME;
            }
            if (!level().isClientSide && player instanceof ServerPlayer sp && !player.isShiftKeyDown()) {
                sp.displayClientMessage(Component.translatable("message.blacklight.vehicle.empty_hand_to_board"), true);
            }
            return InteractionResult.PASS;
        }
        if (level().isClientSide) return InteractionResult.SUCCESS;
        if (player.isPassengerOfSameVehicle(this)) return InteractionResult.PASS;
        ServerLevel sl = (ServerLevel) level();

        // Carjacking AI-driven car: safely eject all AI residents / traffic cops so player ALWAYS takes passenger index 0 (driver seat)!
        if (driver() instanceof CityResident || UrbanTrafficDisasterSystem.isTrafficSoldier(driver())) {
            double rad = Math.toRadians(getYRot() + 90.0F);
            Vec3 sideDir = new Vec3(-Math.sin(rad), 0.0, Math.cos(rad));
            for (Entity existing : List.copyOf(getPassengers())) {
                if (existing instanceof CityResident || UrbanTrafficDisasterSystem.isTrafficSoldier(existing)) {
                    existing.stopRiding();
                    Vec3 safe = findSafeExitPos(sl, sideDir, 2.05);
                    existing.setPos(safe.x, safe.y, safe.z);
                }
            }
            if (getPassengers().isEmpty()) {
                return player.startRiding(this, true) ? InteractionResult.CONSUME : InteractionResult.FAIL;
            }
        }
        if (getPassengers().size() < variant().seats) {
            return player.startRiding(this) ? InteractionResult.CONSUME : InteractionResult.FAIL;
        }
        return InteractionResult.FAIL;
    }

    @Override
    protected boolean canAddPassenger(Entity passenger) {
        return !isWrecked() && getPassengers().size() < variant().seats;
    }

    /** Intentionally returns null so vanilla ServerboundMoveVehiclePacket never fights server physics! */
    @Override
    public LivingEntity getControllingPassenger() {
        return null;
    }

    @Override
    protected void positionRider(Entity passenger, MoveFunction callback) {
        int idx = getPassengers().indexOf(passenger);
        if (idx < 0) return;
        Variant v = variant();
        float ds = displayScale();
        double side = ((idx % 2 == 0) ? 0.45 : -0.45) * ds;
        double fwd;
        double seatY;
        switch (v) {
            case AMBULANCE -> {
                fwd = (idx < 2 ? 1.05 : -0.85) * ds;
                seatY = passenger instanceof Player ? 0.84 : 0.48;
            }
            case FIRE_TRUCK -> {
                fwd = (idx < 2 ? 1.12 : 0.28) * ds;
                seatY = passenger instanceof Player ? 1.24 : 1.05;
            }
            case EVAC_BUS -> {
                fwd = (1.02 - (idx / 2) * 1.15) * ds;
                seatY = passenger instanceof Player ? 1.18 : 0.95;
            }
            default -> {
                fwd = (idx < 2 ? 0.12 : -0.68) * ds;
                seatY = passenger instanceof Player ? 0.18 : 0.02;
            }
        }
        // Keep seated hitbox strictly inside collision AABB half-width so nose-first wall bumps never suffocate the driver!
        double maxInside = Math.max(0.42, getBbWidth() * 0.5 - 0.38);
        fwd = Mth.clamp(fwd, -maxInside, maxInside);
        side = Mth.clamp(side, -maxInside, maxInside);
        double rad = Math.toRadians(getYRot());
        double cos = Math.cos(rad), sin = Math.sin(rad);
        double wx = getX() + side * cos - fwd * sin;
        double wz = getZ() + side * sin + fwd * cos;
        callback.accept(passenger, wx, getY() + seatY, wz);
    }

    @Override public float maxUpStep() { return 1.05F; }
    @Override public boolean isPickable() { return !isRemoved(); }
    @Override public boolean canBeCollidedWith() { return !isRemoved(); }
    @Override public boolean canCollideWith(Entity other) { return !isPassengerOfSameVehicle(other) && other.canBeCollidedWith(); }
    @Override public boolean isPushable() { return false; }

    @Override
    public void lerpTo(double x, double y, double z, float yaw, float pitch, int steps) {
        this.lerpX = x;
        this.lerpY = y;
        this.lerpZ = z;
        this.lerpYaw = yaw;
        this.lerpSteps = Math.max(1, steps);
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putInt("Variant", variant().id);
        tag.putInt("Paint", paint());
        tag.putFloat("Health", health());
        tag.putInt("HazardState", hazardState());
        tag.putBoolean("SirenOn", sirenOn());
        tag.putInt("BreachProgress", breachProgress());
        tag.putFloat("WreckRoll", wreckRoll());
        tag.putInt("WreckAge", wreckAgeTicks);
        tag.putInt("WreckFire", wreckFireRemaining);
        tag.putInt("DentMask", dentMask());
        tag.putBoolean("WreckCommitted", wreckCommitted);
        tag.putBoolean("TrafficManaged", trafficManaged);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        Variant v = Variant.byId(tag.getInt("Variant"));
        entityData.set(VARIANT, v.id);
        entityData.set(PAINT, Math.floorMod(tag.getInt("Paint"), 5));
        float hp = tag.contains("Health") ? tag.getFloat("Health") : v.maxHealth;
        entityData.set(HEALTH, Float.isFinite(hp) ? Mth.clamp(hp, 0.0F, v.maxHealth) : v.maxHealth);
        int hz = Mth.clamp(tag.getInt("HazardState"), HAZARD_NORMAL, HAZARD_WRECKED);
        entityData.set(HAZARD_STATE, hz);
        entityData.set(SIREN_ON, tag.getBoolean("SirenOn"));
        entityData.set(BREACH_PROGRESS, Mth.clamp(tag.getInt("BreachProgress"), 0, 100));
        entityData.set(WRECK_ROLL, Mth.clamp(tag.getFloat("WreckRoll"), -25.0F, 25.0F));
        wreckAgeTicks = Math.max(0, tag.getInt("WreckAge"));
        wreckFireRemaining = tag.contains("WreckFire") ? Math.max(0, tag.getInt("WreckFire")) : (hz == HAZARD_WRECKED && wreckAgeTicks < 600 ? 600 - wreckAgeTicks : 0);
        entityData.set(DENT_MASK, tag.getInt("DentMask") & 0x7F);
        wreckCommitted = tag.getBoolean("WreckCommitted") || hz == HAZARD_WRECKED;
        trafficManaged = tag.getBoolean("TrafficManaged");
        refreshDimensions();
    }

    /** Finds a valid road surface Y in [refY-1 .. refY+3] that clears the vehicle footprint cleanly. */
    public static BlockPos findSpawnSurface(ServerLevel level, int x, int z, int refY) {
        return findSpawnSurface(level, x, z, refY, null);
    }

    public static BlockPos findSpawnSurface(ServerLevel level, int x, int z, int refY, Variant variant) {
        for (int dy : new int[]{0, 1, -1, 2, 3}) {
            BlockPos p = new BlockPos(x, refY + dy, z);
            if (canSpawnAt(level, p, variant)) return p;
        }
        return null;
    }

    /** Convenience helper: safe flat road clearance test before spawning a civilian car. */
    public static boolean canSpawnAt(ServerLevel level, BlockPos pos) {
        return canSpawnAt(level, pos, null);
    }

    public static boolean canSpawnAt(ServerLevel level, BlockPos pos, Variant variant) {
        if (!level.hasChunkAt(pos) || !level.getWorldBorder().isWithinBounds(pos)) return false;
        BlockPos below = pos.below();
        if (level.getBlockState(below).getCollisionShape(level, below).isEmpty()) return false;
        double half;
        double h;
        if (variant != null) {
            float ds = com.codex.blacklight.military.vehicle.VehicleDisplayScale.civilianVariant(variant);
            half = Math.min(3.55, Math.max(variant.bodyWidth * ds, variant.bodyLength * ds * 0.52)) * 0.5;
            h = variant.bodyHeight * ds + 0.25;
        } else {
            half = 1.30;
            h = 2.55;
        }
        AABB box = new AABB(pos.getX() + 0.5 - half, pos.getY() + 0.08, pos.getZ() + 0.5 - half,
                pos.getX() + 0.5 + half, pos.getY() + h, pos.getZ() + 0.5 + half);
        return level.noCollision(box) && level.getEntitiesOfClass(CivilianVehicle.class, box.inflate(0.85)).isEmpty()
                && level.getEntitiesOfClass(MilitaryVehicle.class, box.inflate(1.2)).isEmpty();
    }
}
