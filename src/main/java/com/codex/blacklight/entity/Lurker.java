package com.codex.blacklight.entity;

import com.codex.blacklight.combat.ConsumeControl;
import com.codex.blacklight.swarm.SwarmController;
import com.codex.blacklight.swarm.SwarmUnits;
import java.util.EnumSet;
import java.util.function.BiConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.gameevent.DynamicGameEventListener;
import net.minecraft.world.level.gameevent.EntityPositionSource;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.gameevent.GameEventListener;
import net.minecraft.world.level.gameevent.PositionSource;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** A footfall commits a position. Later steps and target movement cannot steer a launched pounce. */
public final class Lurker extends HiveVariant {
    private static final TagKey<Block> PERCHES = TagKey.create(Registries.BLOCK,
            ResourceLocation.fromNamespaceAndPath("blacklight", "lurker_perches"));
    private static final int CLIMB = 1, HANG = 2, UNHOOK = 3, POUNCE = 4, RECOVER = 5;
    private final DynamicGameEventListener<Footfalls> footfalls = new DynamicGameEventListener<>(new Footfalls());
    private BlockPos roof;
    private Direction wall;
    private Vec3 heardAt;
    private LivingEntity heardSource;
    private int heardTick, warnUntil, nextScan, reportAfter, recoverUntil, launched;
    private boolean hit;

    public Lurker(EntityType<? extends Monster> type, Level level) { super(type, level); }

    @Override public void updateDynamicGameEventListener(BiConsumer<DynamicGameEventListener<?>, ServerLevel> consumer) {
        if (level() instanceof ServerLevel server) consumer.accept(footfalls, server);
    }

    private boolean holdOrder() {
        return SwarmController.bound(this) && "hold".equals(SwarmController.order(this).getString("Order"));
    }

    private boolean perchedOrder() {
        return !SwarmController.bound(this) || holdOrder() || roof != null
                && "attack".equals(SwarmController.order(this).getString("Order"));
    }

    @Override protected void registerGoals() {
        super.registerGoals();
        goalSelector.addGoal(-2, new AmbushGoal());
        goalSelector.addGoal(4, new MeleeAttackGoal(this, 1.1, false) {
            @Override public boolean canUse() { return getTarget() != null && validTarget(getTarget()) && super.canUse(); }
        });
    }

    private final class Footfalls implements GameEventListener {
        private final PositionSource source = new EntityPositionSource(Lurker.this, 0);
        @Override public PositionSource getListenerSource() { return source; }
        @Override public int getListenerRadius() { return 9; }
        @Override public boolean handleGameEvent(ServerLevel level, Holder<GameEvent> event, GameEvent.Context ctx, Vec3 at) {
            if (action() != HANG || !event.is(GameEvent.STEP) || !(ctx.sourceEntity() instanceof LivingEntity enemy)
                    || enemy == Lurker.this || enemy.isSteppingCarefully() || enemy.isSpectator()
                    || enemy.getY() >= getY() || !enemy.isAlive() || isAlliedTo(enemy)
                    || position().distanceToSqr(at) > 81) return false;
            if(holdOrder()&&tickCount>=reportAfter&&enemy instanceof com.codex.blacklight.city.CityResident
                    &&level.getPlayerByUUID(SwarmController.order(Lurker.this).getUUID("Owner")) instanceof net.minecraft.server.level.ServerPlayer keeper){
                com.codex.blacklight.city.StreetTrails.sound(keeper,Lurker.this,BlockPos.containing(at));reportAfter=tickCount+60;
                if(!hasLineOfSight(enemy))return true; // Sound alone cannot lock a pounce.
            }
            if(!hasLineOfSight(enemy))return false;
            if (SwarmController.bound(Lurker.this)) {
                if (!SwarmUnits.validTarget(Lurker.this, enemy)) return false;
                var owner = level.getPlayerByUUID(SwarmController.order(Lurker.this).getUUID("Owner"));
                if (owner == null || !owner.isAlive() || owner.isAlliedTo(enemy) || enemy.isAlliedTo(owner)) return false;
                if (!holdOrder() && !validTarget(enemy)) return false;
                if (holdOrder() && tickCount >= reportAfter) {
                    var pos = BlockPos.containing(at);
                    if(owner instanceof net.minecraft.server.level.ServerPlayer keeper)com.codex.blacklight.city.StreetTrails.sound(keeper,Lurker.this,pos);
                    owner.displayClientMessage(Component.translatable("message.blacklight.swarm.lurker_report",
                            pos.getX(), pos.getY(), pos.getZ()), true);
                    reportAfter = tickCount + 60;
                }
            } else if (!validTarget(enemy)) return false;
            heardAt = at; heardSource = enemy; heardTick = tickCount;
            return true;
        }
    }

    private boolean roofPresent(BlockPos pos) {
        var block = level().getBlockState(pos);
        return block.is(PERCHES) && block.isFaceSturdy(level(), pos, Direction.DOWN);
    }

    private boolean wallPresent(BlockPos pos, Direction side) {
        BlockPos wallBlock = pos.relative(side);
        return level().getBlockState(wallBlock).isFaceSturdy(level(), wallBlock, side.getOpposite());
    }

    private boolean choosePerch() {
        BlockPos feet = blockPosition();
        BlockPos anchor = holdOrder() ? BlockPos.of(SwarmController.order(this).getLong("Pos")) : feet;
        if (!anchor.closerToCenterThan(position(), 5)) return false;
        double nearest = Double.MAX_VALUE;
        for (BlockPos column : BlockPos.betweenClosed(anchor.offset(-2, 0, -2), anchor.offset(2, 0, 2))) {
            var floor = new BlockPos(column.getX(), feet.getY(), column.getZ());
            if (!level().getBlockState(floor.below()).isFaceSturdy(level(), floor.below(), Direction.UP)) continue;
            double distance = distanceToSqr(floor.getBottomCenter());
            if (distance >= nearest) continue;
            for (int height = 1; height <= 5; height++) {
                BlockPos top = floor.above(height);
                if (level().getBlockState(top).getCollisionShape(level(), top).isEmpty()) continue;
                if (height >= 2 && roofPresent(top)) {
                    for (Direction side : Direction.Plane.HORIZONTAL) {
                        boolean climbable = true;
                        for (int y = 0; y < height; y++) {
                            var cell = floor.above(y);
                            if (!wallPresent(cell, side) || !level().getBlockState(cell).getCollisionShape(level(), cell).isEmpty()) {
                                climbable = false; break;
                            }
                        }
                        if (climbable) { roof = top; wall = side; nearest = distance; break; }
                    }
                }
                break;
            }
        }
        return roof != null;
    }

    private void leavePerch() {
        setNoGravity(false);
        roof = null; heardAt = null; heardSource = null;
        setAction(0); nextScan = tickCount + 24;
    }

    @Override public void cancelVariantAction() {
        // Keep the observed footstep when the commander authorizes a waiting ambush.
        if (roof != null && action() == HANG && SwarmController.bound(this) && perchedOrder()) return;
        leavePerch();
    }

    @Override public void tick() {
        super.tick();
        if (!level().isClientSide && (isNoAi() || isPassenger() || !isAlive() || ConsumeControl.ownsMotion(this))
                && (roof != null || action() != 0)) leavePerch();
    }

    @Override public boolean causeFallDamage(float distance, float multiplier, net.minecraft.world.damagesource.DamageSource source) {
        // A normal dismount from a five-block perch is part of this attack's landing animation.
        if (action() == POUNCE && distance <= 5) return false;
        return super.causeFallDamage(distance, multiplier, source);
    }

    @Override public void readAdditionalSaveData(net.minecraft.nbt.CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        // Vanilla saves NoGravity; an unloaded cling must reacquire real support.
        if (tag.getBoolean("LurkerClinging")) setNoGravity(false);
    }

    @Override public void addAdditionalSaveData(net.minecraft.nbt.CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (roof != null && isNoGravity()) tag.putBoolean("LurkerClinging", true);
    }

    private final class AmbushGoal extends Goal {
        AmbushGoal() { setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP)); }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        @Override public boolean canUse() {
            if (isPassenger() || !perchedOrder() || isInWaterOrBubble() || hurtTime > 0) return false;
            if (roof != null || action() == POUNCE || action() == RECOVER) return true;
            if (!onGround() || tickCount < nextScan) return false;
            nextScan = tickCount + 30;
            return choosePerch();
        }
        @Override public boolean canContinueToUse() {
            return !isPassenger() && !isInWaterOrBubble() && hurtTime == 0 && perchedOrder()
                    && (roof != null || action() == POUNCE || action() == RECOVER);
        }
        @Override public void stop() { leavePerch(); getNavigation().stop(); }
        @Override public void tick() {
            if (!canContinueToUse()) { stop(); return; }
            if (action() == RECOVER) {
                if (tickCount >= recoverUntil) leavePerch();
                return;
            }
            if (action() == POUNCE) {
                if (!hit && heardSource != null && validTarget(heardSource) && hasLineOfSight(heardSource)
                        && getBoundingBox().inflate(.2).intersects(heardSource.getBoundingBox())) {
                    hit = doHurtTarget(heardSource);
                }
                if (tickCount > launched + 1 && (onGround() || horizontalCollision || tickCount > launched + 24)) {
                    setAction(RECOVER);
                    recoverUntil = tickCount + (hit ? 7 : 20);
                }
                return;
            }
            double underside = roof.getY() - getBbHeight() - .015;
            if (!roofPresent(roof) || getY() > underside + .24) { stop(); return; }
            double clearance = Math.max(0, getBbWidth() * .5 - .5) + .03;
            Vec3 below = new Vec3(roof.getX() + .5 - wall.getStepX() * clearance,
                    getY(), roof.getZ() + .5 - wall.getStepZ() * clearance);
            if (action() == 0 && position().distanceToSqr(below) > .12) {
                if (position().distanceToSqr(below) < 2 && level().clip(new ClipContext(getEyePosition(),
                        below.add(0, getEyeHeight(), 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, Lurker.this))
                        .getType() == HitResult.Type.MISS) {
                    getNavigation().stop();
                    getMoveControl().setWantedPosition(below.x, below.y, below.z, .75);
                } else if (tickCount % 8 == 0 || getNavigation().isDone()) {
                    if (!getNavigation().moveTo(below.x, getY(), below.z, .95)) stop();
                }
                return;
            }
            getNavigation().stop();
            if (action() == 0 || action() == CLIMB) {
                if (!wallPresent(blockPosition(), wall) || position().distanceToSqr(below) > .75) { stop(); return; }
                setNoGravity(true);
                float yaw = wall.toYRot(); setYRot(yaw); setYBodyRot(yaw); setYHeadRot(yaw);
                Vec3 nudge = below.subtract(position()).scale(.32);
                setDeltaMovement(nudge.x, Math.min(.20, Math.max(0, underside - getY())), nudge.z);
                setAction(underside - getY() <= .06 ? HANG : CLIMB);
                return;
            }
            if (Math.abs(getY() - underside) > .28 || position().distanceToSqr(below) > .65) { stop(); return; }
            setDeltaMovement(0, 0, 0);
            if (action() == HANG) {
                if (tickCount % 18 == 0 && level() instanceof ServerLevel server)
                    server.sendParticles(ParticleTypes.ASH, getX(), getY(), getZ(), 2, .2, .04, .2, .015);
                if (SwarmController.bound(Lurker.this) && !holdOrder() && getTarget() != null
                        && (heardSource != getTarget() || tickCount - heardTick > 70)) {
                    stop(); return;
                }
                if (heardAt == null || tickCount - heardTick > 70 || heardSource == null || !validTarget(heardSource)
                        || holdOrder() || SwarmController.bound(Lurker.this) && getTarget() != heardSource) return;
                // Ray to the recorded footstep, with a little clearance over the floor.
                var ray = new ClipContext(getBoundingBox().getCenter(), heardAt.add(0, .35, 0),
                        ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, Lurker.this);
                if (level().clip(ray).getType() != HitResult.Type.MISS) return;
                setAction(UNHOOK); warnUntil = tickCount + 9;
                playSound(SoundEvents.SPIDER_STEP, .7F, .65F);
            } else if (action() == UNHOOK && tickCount >= warnUntil) {
                if (!validTarget(heardSource)) { stop(); return; }
                Vec3 offset = heardAt.subtract(position());
                // Vanilla air travel applies drag and gravity. Choose the initial velocity once.
                double ticks = Math.max(4, Math.sqrt(Math.max(1, -offset.y) / .04));
                double dragSum = (1 - Math.pow(.91, ticks)) / (1 - .91);
                setNoGravity(false); setDeltaMovement(offset.x / dragSum, -.05, offset.z / dragSum);
                hasImpulse = true; launched = tickCount; hit = false; setAction(POUNCE);
                playSound(SoundEvents.SPIDER_AMBIENT, .8F, 1.3F);
            }
        }
    }
}
