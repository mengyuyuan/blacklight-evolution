package com.codex.blacklight.entity;

import com.codex.blacklight.city.UrbanTrafficDisasterSystem;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.military.aircraft.WingAircraft;
import com.codex.blacklight.military.logistics.AmmoDepotCookoffSystem;
import com.codex.blacklight.military.logistics.TheaterLogisticsNetwork;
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
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * R14.1 physical attackable & sinkable Amphibious Ro-Ro Naval Supply Barge (LCU):
 * sails along Futian Harbor's water channel carrying real TheaterLogisticsNetwork ordnance containers,
 * emits bow wake / propeller foam / diesel acoustics, can be boarded, attacked, and sunk by players or
 * infected (triggering multi-stage deck cargo cook-off, sinking roll/pitch animation & sea-lane danger spike),
 * and hands off cargo cleanly onto the Harbor Ro-Ro pier for onward ground delivery.
 */
public final class NavalSupplyBarge extends Entity {
    public static final float MAX_HEALTH = 240.0F;
    public static final int MAX_SINKING_TICKS = 75;
    public static final double WATER_SURFACE_Y = 63.05;

    private static final EntityDataAccessor<Float> HEALTH =
            SynchedEntityData.defineId(NavalSupplyBarge.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> CARGO_LOAD =
            SynchedEntityData.defineId(NavalSupplyBarge.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> SINKING_TICKS =
            SynchedEntityData.defineId(NavalSupplyBarge.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> RAMP_DOWN =
            SynchedEntityData.defineId(NavalSupplyBarge.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> BLACKWATCH =
            SynchedEntityData.defineId(NavalSupplyBarge.class, EntityDataSerializers.BOOLEAN);

    private UUID shipmentId;
    private String targetNodeId = "";
    private float cargoCookoffEnergy = 90.0F;
    private boolean sinkReported;
    private double lastSpeed;
    private double lastActualMoveSq;

    // Client interpolation & smooth visual animation state
    private int lerpSteps;
    private double lerpX, lerpY, lerpZ;
    private double lerpYRot;
    private float lastClientHealth = MAX_HEALTH;
    private boolean clientHealthInitialized;
    private int clientHurtFlashTicks;
    private float clientRampProgress;
    private float prevClientRampProgress;

    public NavalSupplyBarge(EntityType<? extends NavalSupplyBarge> type, Level level) {
        super(type, level);
        this.blocksBuilding = true;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(HEALTH, MAX_HEALTH);
        builder.define(CARGO_LOAD, 100);
        builder.define(SINKING_TICKS, 0);
        builder.define(RAMP_DOWN, false);
        builder.define(BLACKWATCH, false);
    }

    public float health() { return entityData.get(HEALTH); }
    public float maxHealth() { return MAX_HEALTH; }
    public int cargoLoad() { return entityData.get(CARGO_LOAD); }
    public int sinkingTicks() { return entityData.get(SINKING_TICKS); }
    public boolean isSinking() { return sinkingTicks() > 0; }
    public boolean isRampDown() { return entityData.get(RAMP_DOWN); }
    public boolean isBlackwatch() { return entityData.get(BLACKWATCH); }
    public UUID shipmentId() { return shipmentId; }
    public String targetNodeId() { return targetNodeId; }
    public float cargoCookoffEnergy() { return cargoCookoffEnergy; }
    public double lastActualMoveSq() { return lastActualMoveSq; }
    public int clientHurtFlashTicks() { return clientHurtFlashTicks; }
    public float rampProgress(float partial) { return Mth.lerp(partial, prevClientRampProgress, clientRampProgress); }

    /** Yaw-aligned full LCU hull AABB covering bow, cargo well, stern wheelhouse & extended bow ramp! */
    @Override
    protected AABB makeBoundingBox() {
        double rad = Math.toRadians(getYRot());
        double cos = Math.cos(rad);
        double sin = Math.sin(rad);
        double bowZ = isRampDown() ? 6.4 : 5.2;
        double minX = Double.POSITIVE_INFINITY, minZ = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
        for (double lx : new double[]{-2.55, 2.55}) {
            for (double lz : new double[]{-5.35, bowZ}) {
                double wx = lx * cos - lz * sin;
                double wz = lx * sin + lz * cos;
                minX = Math.min(minX, wx);
                maxX = Math.max(maxX, wx);
                minZ = Math.min(minZ, wz);
                maxZ = Math.max(maxZ, wz);
            }
        }
        return new AABB(getX() + minX, getY(), getZ() + minZ, getX() + maxX, getY() + 2.25, getZ() + maxZ);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (RAMP_DOWN.equals(key)) {
            refreshDimensions();
        }
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        return getBoundingBox().inflate(4.5, 3.0, 4.5);
    }

    @Override
    public void lerpTo(double x, double y, double z, float yRot, float xRot, int steps) {
        this.lerpX = x;
        this.lerpY = y;
        this.lerpZ = z;
        this.lerpYRot = yRot;
        this.lerpSteps = Math.max(1, steps);
    }

    public void configure(UUID shipmentId, String targetNodeId, boolean blackwatch, int cargoPct, float cookoffEnergy) {
        this.shipmentId = shipmentId;
        this.targetNodeId = targetNodeId == null ? "" : targetNodeId;
        this.cargoCookoffEnergy = Math.max(20.0F, cookoffEnergy);
        entityData.set(BLACKWATCH, blackwatch);
        entityData.set(CARGO_LOAD, Mth.clamp(cargoPct, 0, 100));
        entityData.set(HEALTH, MAX_HEALTH);
        entityData.set(SINKING_TICKS, 0);
        entityData.set(RAMP_DOWN, false);
        if (shipmentId != null) {
            getPersistentData().putUUID(TheaterLogisticsNetwork.TAG_LOGISTICS_SHIPMENT, shipmentId);
        }
        getPersistentData().putBoolean(TheaterLogisticsNetwork.TAG_LOGISTICS_BARGE, true);
        getPersistentData().putBoolean("BlacklightAssimilationSettled", true);
    }

    public void setRampDown(boolean down) {
        entityData.set(RAMP_DOWN, down);
        refreshDimensions();
    }

    public void setCargoLoad(int pct) {
        entityData.set(CARGO_LOAD, Mth.clamp(pct, 0, 100));
    }

    @Override public boolean isPickable() { return !isRemoved(); }
    @Override public boolean canBeCollidedWith() { return !isRemoved() && sinkingTicks() < 45; }
    @Override public boolean isPushable() { return false; }
    @Override public boolean fireImmune() { return false; }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        return hurtAt(source, amount, null);
    }

    /** Applies hull damage with impact-point sparks & attacking-player HP actionbar feedback. */
    public boolean hurtAt(DamageSource source, float amount, Vec3 impactPos) {
        if (isRemoved() || isInvulnerableTo(source) || !Float.isFinite(amount) || amount <= 0.0F) return false;
        if (level().isClientSide()) return true;
        // Friendly non-infected military fire must never accidentally sink its own naval supply barge!
        Entity attacker = source.getEntity();
        if (isFriendlyMilitary(attacker)) return false;
        if (isSinking()) return false;

        float next = Math.max(0.0F, health() - amount);
        entityData.set(HEALTH, next);
        markHurt();
        if (level() instanceof ServerLevel sl) {
            Vec3 fx = impactPos != null ? impactPos : new Vec3(getX(), getY() + 1.5, getZ());
            sl.sendParticles(ParticleTypes.CRIT, fx.x, fx.y, fx.z, 10, 0.7, 0.4, 0.7, 0.14);
            sl.sendParticles(ParticleTypes.LAVA, fx.x, fx.y, fx.z, 3, 0.35, 0.25, 0.35, 0.05);
            sl.playSound(null, blockPosition(), SoundEvents.IRON_GOLEM_HURT, SoundSource.NEUTRAL, 1.4F, 0.72F);
            if (attacker instanceof net.minecraft.server.level.ServerPlayer sp) {
                sp.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                        "message.blacklight.barge.hp_status", Math.round(next), Math.round(MAX_HEALTH)), true);
            }
            if (next <= 0.0F) {
                beginSinking(sl);
            }
        }
        return true;
    }

    private static boolean isFriendlyMilitary(Entity attacker) {
        if (attacker == null) return false;
        if (attacker instanceof MilitarySoldier s) return !BlacklightInfectionSystem.isInfected(s);
        if (attacker instanceof MilitaryVehicle v) {
            return v.playerOwner() == null && v.getPassengers().stream().noneMatch(Player.class::isInstance);
        }
        if (attacker instanceof BlackwatchHelicopter h) {
            return !h.pilot().owned() && h.getPassengers().stream().noneMatch(Player.class::isInstance);
        }
        return attacker instanceof WingAircraft;
    }

    public void beginSinking(ServerLevel level) {
        if (isSinking()) return;
        entityData.set(SINKING_TICKS, 1);
        entityData.set(HEALTH, 0.0F);
        level.playSound(null, blockPosition(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 3.0F, 0.62F);
        level.playSound(null, blockPosition(), SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 2.0F, 0.55F);
        sendLongRangeParticles(level, ParticleTypes.EXPLOSION_EMITTER, getX(), getY() + 1.8, getZ(), 2, 1.5, 0.8, 1.5, 0.0);
        sendLongRangeParticles(level, ParticleTypes.FLAME, getX(), getY() + 1.6, getZ(), 32, 2.2, 0.9, 2.2, 0.14);
        sendLongRangeParticles(level, ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, getX(), getY() + 2.4, getZ(), 14, 1.8, 1.2, 1.8, 0.05);
        if (!sinkReported) {
            sinkReported = true;
            AmmoDepotCookoffSystem.triggerVehicleCargoCookoff(level, blockPosition().above(), cargoCookoffEnergy);
            TheaterLogisticsNetwork.onNavalBargeSunk(level, this);
        }
    }

    /** Steers the barge smoothly along a harbor water lane toward {@code target}, returning true when progress was made. */
    public boolean steerToward(Vec3 target, double speed) {
        if (isSinking() || target == null) return false;
        double dx = target.x - getX();
        double dz = target.z - getZ();
        double dist = Math.hypot(dx, dz);
        if (dist < 0.5) return true;
        float desiredYaw = Mth.wrapDegrees((float) (Math.toDegrees(Math.atan2(-dx, dz))));
        float curYaw = getYRot();
        float diff = Mth.wrapDegrees(desiredYaw - curYaw);
        float nextYaw = curYaw + Mth.clamp(diff, -4.5F, 4.5F);
        setYRot(nextYaw);
        setYHeadRot(nextYaw);

        double step = Math.min(speed, dist);
        double vx = (dx / dist) * step;
        double vz = (dz / dist) * step;
        double vy = 0.0;
        if (level().getFluidState(blockPosition()).is(FluidTags.WATER)
                || level().getFluidState(blockPosition().below()).is(FluidTags.WATER)) {
            double targetY = findWaterSurfaceY();
            vy = Mth.clamp((targetY - getY()) * 0.25, -0.12, 0.12);
        }
        setDeltaMovement(vx, vy, vz);
        lastSpeed = step;
        return true;
    }

    private double findWaterSurfaceY() {
        BlockPos base = blockPosition();
        for (int dy = 2; dy >= -2; dy--) {
            BlockPos p = base.offset(0, dy, 0);
            if (level().getFluidState(p).is(FluidTags.WATER) && level().getFluidState(p.above()).isEmpty()) {
                return p.getY() + 0.05;
            }
        }
        return getY();
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide()) {
            prevClientRampProgress = clientRampProgress;
            float targetRamp = isRampDown() ? 1.0F : 0.0F;
            clientRampProgress = Mth.approach(clientRampProgress, targetRamp, 0.06F);
            float curHp = health();
            if (!clientHealthInitialized) {
                clientHealthInitialized = true;
                lastClientHealth = curHp;
            } else if (curHp < lastClientHealth - 0.1F) {
                clientHurtFlashTicks = 6;
            } else if (clientHurtFlashTicks > 0) {
                clientHurtFlashTicks--;
            }
            lastClientHealth = curHp;
            if (lerpSteps > 0) {
                double bx = getX(), bz = getZ();
                double nx = getX() + (lerpX - getX()) / lerpSteps;
                double ny = getY() + (lerpY - getY()) / lerpSteps;
                double nz = getZ() + (lerpZ - getZ()) / lerpSteps;
                double dYaw = Mth.wrapDegrees(lerpYRot - getYRot());
                setYRot(getYRot() + (float) (dYaw / lerpSteps));
                setYHeadRot(getYRot());
                setPos(nx, ny, nz);
                setBoundingBox(makeBoundingBox());
                double cdx = nx - bx, cdz = nz - bz;
                if (cdx * cdx + cdz * cdz > 1.0E-6) {
                    AABB bb = getBoundingBox();
                    AABB deck = new AABB(bb.minX + 0.1, bb.maxY - 0.25, bb.minZ + 0.1,
                            bb.maxX - 0.1, bb.maxY + 0.65, bb.maxZ - 0.1);
                    for (Player pl : level().getEntitiesOfClass(Player.class, deck,
                            p -> !p.isRemoved() && !p.isPassenger() && p.onGround() && p.getY() >= bb.maxY - 0.3)) {
                        pl.move(MoverType.SELF, new Vec3(cdx, 0.0, cdz));
                    }
                }
                lerpSteps--;
            }
            return;
        }
        if (level() instanceof ServerLevel sl) {
            if (isSinking()) {
                int st = sinkingTicks() + 1;
                entityData.set(SINKING_TICKS, st);
                setDeltaMovement(getDeltaMovement().scale(0.85).x, -0.065, getDeltaMovement().scale(0.85).z);
                move(MoverType.SELF, getDeltaMovement());
                if (st % 3 == 0) {
                    sendLongRangeParticles(sl, ParticleTypes.LARGE_SMOKE, getX(), getY() + 1.8, getZ(), 6, 1.8, 0.6, 1.8, 0.04);
                    sendLongRangeParticles(sl, ParticleTypes.SPLASH, getX(), Math.max(getY() + 0.6, findWaterSurfaceY()), getZ(), 12, 2.2, 0.3, 2.2, 0.12);
                    if (st < 48) {
                        sendLongRangeParticles(sl, ParticleTypes.FLAME, getX(), getY() + 1.5, getZ(), 6, 1.5, 0.5, 1.5, 0.05);
                    }
                }
                if (st >= MAX_SINKING_TICKS) {
                    discard();
                }
                return;
            }

            // Move smoothly along commanded harbor velocity, carry standing deck boarders & record real displacement
            Vec3 dm = getDeltaMovement();
            if (dm.lengthSqr() > 1.0E-5) {
                double bx = getX(), bz = getZ();
                move(MoverType.SELF, dm);
                double adx = getX() - bx;
                double adz = getZ() - bz;
                lastActualMoveSq = adx * adx + adz * adz;
                setBoundingBox(makeBoundingBox());
                if (lastActualMoveSq > 1.0E-6) {
                    AABB bb = getBoundingBox();
                    AABB deck = new AABB(bb.minX + 0.15, bb.maxY - 0.25, bb.minZ + 0.15,
                            bb.maxX - 0.15, bb.maxY + 0.60, bb.maxZ - 0.15);
                    for (Entity rider : sl.getEntities(this, deck,
                            e -> !e.isRemoved() && !e.isPassenger() && e.onGround()
                                    && e.getY() >= bb.maxY - 0.30
                                    && !(e instanceof NavalSupplyBarge)
                                    && !(e instanceof MilitaryVehicle))) {
                        rider.move(MoverType.SELF, new Vec3(adx, 0.0, adz));
                    }
                }
                setDeltaMovement(dm.x * 0.78, dm.y * 0.5, dm.z * 0.78);
            } else {
                lastSpeed = 0.0;
                lastActualMoveSq = 0.0;
            }

            // Wake spray, diesel engine acoustics & early damage feedback smoke
            if (tickCount % 3 == 0 && lastSpeed > 0.06) {
                double rad = Math.toRadians(getYRot());
                double fwdX = -Math.sin(rad);
                double fwdZ = Math.cos(rad);
                // Bow wake + stern propeller foam
                sl.sendParticles(ParticleTypes.SPLASH, getX() + fwdX * 4.5, getY() + 0.35, getZ() + fwdZ * 4.5, 5, 0.8, 0.1, 0.8, 0.06);
                sl.sendParticles(ParticleTypes.CLOUD, getX() - fwdX * 5.0, getY() + 0.3, getZ() - fwdZ * 5.0, 2, 0.7, 0.05, 0.7, 0.02);
            }
            if (tickCount % 28 == 0 && lastSpeed > 0.06) {
                sl.playSound(null, blockPosition(), SoundEvents.BOAT_PADDLE_WATER, SoundSource.NEUTRAL, 0.65F, 0.62F);
            }
            if (tickCount % 12 == 0) {
                float hpRatio = health() / MAX_HEALTH;
                if (hpRatio < 0.85F) {
                    sl.sendParticles(ParticleTypes.SMOKE, getX(), getY() + 2.2, getZ(), hpRatio < 0.55F ? 5 : 2, 1.1, 0.4, 1.1, 0.025);
                }
                if (hpRatio < 0.55F) {
                    sl.sendParticles(ParticleTypes.LARGE_SMOKE, getX(), getY() + 2.2, getZ(), 4, 1.3, 0.5, 1.3, 0.03);
                }
                if (hpRatio < 0.35F) {
                    sl.sendParticles(ParticleTypes.FLAME, getX(), getY() + 1.9, getZ(), 6, 1.4, 0.4, 1.4, 0.04);
                }
            }
            if (tickCount % 40 == 0) {
                UrbanTrafficDisasterSystem.reportNoiseAttraction(sl, blockPosition(), 48.0);
            }
        }
    }

    private static void sendLongRangeParticles(ServerLevel level, net.minecraft.core.particles.ParticleOptions particle,
                                               double x, double y, double z, int count, double dx, double dy, double dz, double speed) {
        for (net.minecraft.server.level.ServerPlayer sp : level.players()) {
            if (sp.distanceToSqr(x, y, z) <= 160.0 * 160.0) {
                level.sendParticles(sp, particle, true, x, y, z, count, dx, dy, dz, speed);
            }
        }
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        float savedHp = tag.contains("Health") ? tag.getFloat("Health") : MAX_HEALTH;
        entityData.set(HEALTH, Float.isFinite(savedHp) ? Mth.clamp(savedHp, 0.0F, MAX_HEALTH) : MAX_HEALTH);
        entityData.set(CARGO_LOAD, Mth.clamp(tag.getInt("CargoLoad"), 0, 100));
        entityData.set(SINKING_TICKS, Math.max(0, tag.getInt("SinkingTicks")));
        entityData.set(RAMP_DOWN, tag.getBoolean("RampDown"));
        entityData.set(BLACKWATCH, tag.getBoolean("Blackwatch"));
        if (tag.hasUUID("ShipmentId")) shipmentId = tag.getUUID("ShipmentId");
        targetNodeId = tag.getString("TargetNode");
        if (tag.contains("CargoEnergy")) {
            float savedEnergy = tag.getFloat("CargoEnergy");
            cargoCookoffEnergy = Float.isFinite(savedEnergy) ? Math.max(20.0F, savedEnergy) : 90.0F;
        }
        sinkReported = tag.getBoolean("SinkReported");
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putFloat("Health", health());
        tag.putInt("CargoLoad", cargoLoad());
        tag.putInt("SinkingTicks", sinkingTicks());
        tag.putBoolean("RampDown", isRampDown());
        tag.putBoolean("Blackwatch", isBlackwatch());
        if (shipmentId != null) tag.putUUID("ShipmentId", shipmentId);
        tag.putString("TargetNode", targetNodeId);
        tag.putFloat("CargoEnergy", cargoCookoffEnergy);
        tag.putBoolean("SinkReported", sinkReported);
    }
}
