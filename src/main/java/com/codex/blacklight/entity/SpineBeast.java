package com.codex.blacklight.entity;

import java.util.EnumSet;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

/** The planted animal can elevate a shot, but turning its supporting arm costs a new windup. */
@EventBusSubscriber(modid = "blacklight")
public final class SpineBeast extends HiveVariant {
    private int charge;
    private int readyAt;
    private float plantedYaw;
    private Vec3 footprint;
    private LivingEntity sighted;

    public SpineBeast(EntityType<? extends Monster> type, Level level) { super(type, level); }

    @Override protected void registerGoals() {
        super.registerGoals();
        goalSelector.addGoal(2, new VolleyGoal());
    }

    @Override public void cancelVariantAction() {
        super.cancelVariantAction();
        charge = 0;
        sighted = null;
    }

    private Vec3 muzzle() { return position().add(0, getBbHeight() * .84, 0); }

    private Vec3 launchDirection(Vec3 displacement) {
        // Vanilla arrows retain .99 of their velocity each tick and lose .05 vertical speed.
        // Re-estimate flight time after elevating the shot, including for targets below a ledge.
        Vec3 direction = displacement;
        for (int i = 0; i < 3; i++) {
            double travel = direction.length() / 1.9;
            double ticks = Math.log1p(-.01 * travel) / Math.log(.99);
            direction = displacement.add(0, 5 * (ticks - travel), 0);
        }
        return direction;
    }

    private boolean clearLane(LivingEntity target) {
        Vec3 from = muzzle();
        Vec3 to = target.getBoundingBox().getCenter();
        if (level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this))
                .getType() != HitResult.Type.MISS) return false;
        return level().getEntitiesOfClass(LivingEntity.class, new AABB(from, to).inflate(.4),
                e -> e != this && e != target && e.isAlive() && !e.isSpectator() && !validTarget(e)
                        && (e.getBoundingBox().inflate(.3).contains(from)
                        || e.getBoundingBox().inflate(.3).clip(from, to).isPresent())).isEmpty();
    }

    // A unit can walk into the lane after the spine leaves its owner.
    @SubscribeEvent public static void spineImpact(LivingIncomingDamageEvent event) {
        if (event.getSource().getDirectEntity() instanceof Arrow && event.getSource().getEntity() instanceof SpineBeast beast
                && !beast.validTarget(event.getEntity())) event.setCanceled(true);
    }

    private final class VolleyGoal extends Goal {
        VolleyGoal() { setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }
        @Override public boolean canUse() {
            var target = getTarget();
            return target != null && validTarget(target) && !isPassenger();
        }
        @Override public boolean canContinueToUse() { return canUse(); }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        @Override public void stop() { cancelVariantAction(); }
        @Override public void tick() {
            var target = getTarget();
            if (target == null || !canUse()) { cancelVariantAction(); return; }
            if (!onGround() || distanceToSqr(target) > 26 * 26 || !hasLineOfSight(target)) {
                cancelVariantAction();
                if (tickCount % 8 == 0) getNavigation().moveTo(target, 1.0);
                return;
            }
            getNavigation().stop();
            Vec3 aim = target.getBoundingBox().getCenter().subtract(muzzle());
            float yaw = (float) Math.toDegrees(Math.atan2(-aim.x, aim.z));
            if (!clearLane(target)) { cancelVariantAction(); return; }
            if (charge != 0 && (target != sighted || Math.abs(Mth.wrapDegrees(yaw - plantedYaw)) > 12
                    || position().distanceToSqr(footprint) > .16)) cancelVariantAction();
            float facing = charge == 0 ? Mth.rotLerp(.45F, getYRot(), yaw) : plantedYaw;
            setYRot(facing); setYBodyRot(facing); setYHeadRot(facing);
            if (tickCount < readyAt) {
                setAction(tickCount + 26 < readyAt ? 4 : 0);
                return;
            }
            if (charge == 0) {
                if (Math.abs(Mth.wrapDegrees(yaw - facing)) > 5) return;
                sighted = target; footprint = position(); plantedYaw = facing;
            }
            charge++;
            int stage = Math.min(3, 1 + (charge - 1) / 8);
            if (stage != action()) {
                setAction(stage);
                playSound(SoundEvents.SKELETON_STEP, .85F, .65F + .17F * stage);
            }
            if (charge < 25) return;
            var spine = new Arrow(com.codex.blacklight.registry.ModEntities.SPINE_QUILL.get(), level());
            spine.setOwner(SpineBeast.this);
            spine.setPos(muzzle());
            spine.setBaseDamage(3.2);
            spine.pickup = AbstractArrow.Pickup.DISALLOWED;
            Vec3 direction = launchDirection(aim);
            spine.shoot(direction.x, direction.y, direction.z, 1.9F, 0);
            level().addFreshEntity(spine);
            playSound(SoundEvents.SKELETON_SHOOT, 1F, .75F);
            charge = 0; sighted = null; readyAt = tickCount + 34; setAction(4);
        }
    }
}
