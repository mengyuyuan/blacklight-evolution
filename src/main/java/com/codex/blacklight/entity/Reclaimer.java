package com.codex.blacklight.entity;

import com.codex.blacklight.combat.ConsumeControl;
import com.codex.blacklight.swarm.SwarmController;
import com.codex.blacklight.swarm.SwarmUnits;
import java.util.Comparator;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.vehicle.DismountHelper;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Moves the actual wounded hunter, including its health, hitbox and swarm membership. */
public final class Reclaimer extends HiveVariant {
    private BlockPos den;
    private BlockPos destination;
    private BlacklightHunter patient;
    private int liftTicks;
    private int nextSearch;
    private int lowerUntil;
    private int progressTick;
    private Vec3 progressPos = Vec3.ZERO;

    public Reclaimer(EntityType<? extends Monster> type, Level level) { super(type, level); }

    @Override protected void registerGoals() {
        super.registerGoals();
        goalSelector.addGoal(-2, new RescueGoal());
        goalSelector.addGoal(4, new MeleeAttackGoal(this, 1, false) {
            @Override public boolean canUse() {
                return tickCount >= lowerUntil && validTarget(getTarget()) && super.canUse();
            }
        });
    }

    private BlockPos post() {
        if (!SwarmController.bound(this)) {
            if (den == null) den = blockPosition();
            return den;
        }
        var order = SwarmController.order(this);
        return "hold".equals(order.getString("Order")) && order.contains("Pos", 4)
                ? BlockPos.of(order.getLong("Pos")) : null;
    }

    private boolean sameSide(BlacklightHunter hunter) {
        if (SwarmController.bound(this) != SwarmController.bound(hunter)) return false;
        if (!SwarmController.bound(this)) return true;
        var orders = SwarmController.order(hunter);
        return orders.getUUID("Owner").equals(SwarmController.order(this).getUUID("Owner"))
                && ("hold".equals(orders.getString("Order")) || "follow".equals(orders.getString("Order")));
    }

    private boolean available(BlacklightHunter hunter) {
        return hunter.isAlive() && !hunter.isRemoved() && !hunter.isNoAi() && !hunter.isVehicle()
                && (!hunter.isPassenger() || hunter.getVehicle() == this) && sameSide(hunter)
                && !hunter.parasite() && !hunter.isBeingConsumed() && !hunter.isConsumeRemains()
                && !hunter.getPersistentData().hasUUID("BlacklightHiveGuard")
                && !hunter.getPersistentData().hasUUID("BlacklightGreeneOwner")
                && !hunter.getPersistentData().hasUUID("EncounterOwner") && !SwarmUnits.isPlayerOwned(hunter)
                && !ConsumeControl.ownsMotion(hunter);
    }
    public boolean canCarryOrder(BlacklightHunter hunter){return available(hunter)&&hunter.getHealth()<=hunter.getMaxHealth()*.4&&!hunter.isPassenger()&&!isVehicle()&&!underAttack();}

    private boolean underAttack() {
        var enemy = getTarget();
        return hurtTime > 0 || enemy != null && validTarget(enemy) && distanceToSqr(enemy) < 16 && hasLineOfSight(enemy);
    }

    @Override protected boolean canAddPassenger(Entity passenger) {
        return passenger instanceof BlacklightHunter && getPassengers().isEmpty();
    }

    @Override public LivingEntity getControllingPassenger() { return null; }

    @Override public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
        BlockPos feet = BlockPos.containing(cradle());
        Vec3 ground = DismountHelper.findSafeDismountLocation(passenger.getType(), level(), feet, true);
        if (ground != null) return ground;
        for (var side : DismountHelper.offsetsForDirection(getDirection())) {
            var spot = blockPosition().offset(side[0], 0, side[1]);
            ground = DismountHelper.findSafeDismountLocation(passenger.getType(), level(), spot, true);
            if (ground != null) return ground;
        }
        return passenger.position();
    }

    private Vec3 cradle() {
        // The hauling rig faces backwards relative to vanilla navigation yaw on both peers.
        double yaw = Math.toRadians(getYRot() + (action() == 2 ? 180 : 0));
        return position().add(-Math.sin(yaw) * 1.05, .18, Math.cos(yaw) * 1.05);
    }

    @Override protected void positionRider(Entity passenger, Entity.MoveFunction move) {
        if (!(passenger instanceof BlacklightHunter hunter)) { super.positionRider(passenger, move); return; }
        Vec3 at = cradle();
        var bounds = hunter.getBoundingBox().move(at.subtract(hunter.position())).deflate(.01);
        if (!level().isClientSide && level().getBlockCollisions(hunter, bounds).iterator().hasNext()) {
            lower();
            return;
        }
        move.accept(passenger, at.x, at.y, at.z);
    }

    private void lower() {
        boolean loaded = isVehicle();
        ejectPassengers();
        patient = null;
        liftTicks = 0;
        destination = null;
        getNavigation().stop();
        lowerUntil = tickCount + (loaded ? 9 : 0);
        nextSearch = tickCount + 36;
        setAction(loaded ? 3 : 0);
    }

    @Override public void cancelVariantAction() {
        if (isVehicle() || patient != null) lower();
        else if (tickCount >= lowerUntil) super.cancelVariantAction();
    }

    @Override public boolean hurt(DamageSource source, float amount) {
        boolean hit = super.hurt(source, amount);
        if (hit && !level().isClientSide && (isVehicle() || patient != null)) lower();
        return hit;
    }

    @Override public void tick() {
        super.tick();
        if (level().isClientSide) return;
        if (isVehicle() && (isNoAi() || !isAlive() || isPassenger() || ConsumeControl.ownsMotion(this))) lower();
        if (action() == 3 && tickCount >= lowerUntil) setAction(0);
    }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (den != null) tag.putLong("ReclaimerDen", den.asLong());
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        den = tag.contains("ReclaimerDen", 4) ? BlockPos.of(tag.getLong("ReclaimerDen")) : null;
    }

    private final class RescueGoal extends Goal {
        RescueGoal() { setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        @Override public boolean canUse() {
            if (getFirstPassenger() instanceof BlacklightHunter carried) {
                patient = carried; destination = post();
                if (canContinueToUse()) return true;
                lower(); return false;
            }
            if (tickCount < nextSearch || isPassenger() || isInWaterOrBubble() || underAttack()) return false;
            nextSearch = tickCount + 16;
            destination = post();
            if (destination == null) return false;
            var orders=SwarmController.order(Reclaimer.this);if(orders.hasUUID("Patient")){
                var original=((net.minecraft.server.level.ServerLevel)level()).getEntity(orders.getUUID("Patient"));
                if(original instanceof BlacklightHunter hunter&&canCarryOrder(hunter)&&distanceToSqr(hunter)<=48*48&&hasLineOfSight(hunter)){patient=hunter;return true;}return false;}
            if(!destination.closerToCenterThan(position(),16))return false;
            Vec3 home = destination.getBottomCenter();
            patient = level().getEntitiesOfClass(BlacklightHunter.class, new AABB(destination).inflate(12, 5, 12),
                    hunter -> available(hunter) && !hunter.isPassenger() && hunter.getHealth() <= hunter.getMaxHealth() * .4
                            && hunter.distanceToSqr(home) > 9 && hasLineOfSight(hunter)).stream()
                    .min(Comparator.comparingDouble(Reclaimer.this::distanceToSqr)).orElse(null);
            return patient != null;
        }

        @Override public boolean canContinueToUse() {
            return patient != null && available(patient) && destination != null && destination.equals(post())
                    && !isPassenger() && !underAttack() && !ConsumeControl.ownsMotion(Reclaimer.this);
        }

        @Override public void start() {
            progressPos = position(); progressTick = tickCount;
            if (isVehicle()) setAction(2);
        }

        @Override public void stop() {
            if (patient != null || isVehicle()) lower();
        }

        @Override public void tick() {
            if (!canContinueToUse()) { stop(); return; }
            boolean loaded = patient.getVehicle() == Reclaimer.this;
            Vec3 goal = loaded ? destination.getBottomCenter() : patient.position();
            if (distanceToSqr(goal) <= (loaded ? 2.25 : 3.8)) {
                getNavigation().stop();
                if (loaded) {var order=SwarmController.order(Reclaimer.this);if(order.hasUUID("Patient")&&order.getUUID("Patient").equals(patient.getUUID()))order.remove("Patient");lower();return;}
                getLookControl().setLookAt(patient);
                setAction(1);
                if (++liftTicks >= 7) {
                    patient.cancelAttack();
                    patient.getNavigation().stop();
                    if (!patient.startRiding(Reclaimer.this)) { lower(); return; }
                    setAction(2);
                    progressPos = position(); progressTick = tickCount;
                }
                return;
            }
            liftTicks = 0;
            setAction(loaded ? 2 : 0);
            if (tickCount % 8 == 0 || getNavigation().isDone()) {
                if (!getNavigation().moveTo(goal.x, goal.y, goal.z, loaded ? .78 : 1.05)) { lower(); return; }
            }
            if (position().distanceToSqr(progressPos) > .16) {
                progressTick = tickCount; progressPos = position();
            } else if (tickCount - progressTick > 22) lower();
        }
    }
}
