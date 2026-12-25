package com.codex.blacklight.animation;

import com.codex.blacklight.combat.ClawAttackMotion;
import com.codex.blacklight.combat.ClawCombatState;
import com.codex.blacklight.combat.CombatTargeting;
import com.codex.blacklight.combat.CombatMotion;
import com.codex.blacklight.combat.LocalWeaponMotion;
import com.codex.blacklight.combat.WeaponMove;
import com.codex.blacklight.network.NativeRootMotionPayload;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;
import com.codex.blacklight.forge.PacketDistributor;

/** Coord drives the physical actor once, on the server, before that tick's swept contacts. */
public final class NativeRootMotion {
    /** Committed-swing travel multiplier per hit tier, applied on top of the authored clip path. */
    public static double travelScale(com.codex.blacklight.combat.WeaponMove move) {
        return switch (com.codex.blacklight.combat.ImpactTier.of(move)) { case LIGHT -> 1.12; case MEDIUM -> 1.2; case HEAVY -> 1.32; case FINISHER -> 1.4; };
    }
    private NativeRootMotion() {}

    public static boolean controlsGroundRoot(ServerPlayer player) {
        if (!player.isAlive() || player.isSpectator() || player.isPassenger() || !player.onGround()
                || player.getAbilities().flying || player.isInWater() || player.isInLava()
                || !com.codex.blacklight.mode.PrototypeModeSystem.isActive(player)
                || com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.CONSUMING)) return false;
        var visual = com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.WEAPON_VISUAL);
        var move = visual.spec();
        if (move != null) return !move.aerial() && !visual.traveling()
                && player.level().getGameTime() - visual.started() <= (visual.charging() ? 180 : move.duration);
        return switch (com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.CLAW_COMBAT).action()) {
            case AUTO_1, AUTO_2, AUTO_3 -> true;
            default -> false;
        };
    }

    public static Vec3 clipStep(MatrixMotionClip clip, float previous, float current, float yaw) {
        if (current <= previous || !clip.joints().contains("Coord")) return Vec3.ZERO;
        var from = clip.sample("Coord", Math.max(0, previous), false);
        var to = clip.sample("Coord", Math.max(0, current), false);
        // Coord is authored in Blender's Z-up space. Convert its independent
        // displacement just like the root calibration: +Y is forward, +Z is up.
        double right = to.m30() - from.m30(), forward = to.m31() - from.m31();
        double angle = Math.toRadians(yaw), sin = Math.sin(angle), cos = Math.cos(angle);
        // The same actor-local right/forward basis is used by authored contact boxes.
        return new Vec3(-cos * right - sin * forward, 0, -sin * right + cos * forward);
    }

    public static Vec3 standOff(Vec3 step, Vec3 towardTarget, double available) {
        var horizontal = towardTarget.multiply(1, 0, 1);
        double distance = horizontal.length();
        if (distance < .0001) return step;
        var toward = horizontal.scale(1 / distance);
        double advance = step.dot(toward);
        return advance > Math.max(0, available) ? step.subtract(toward.scale(advance - Math.max(0, available))) : step;
    }

    /** Only Coord's horizontal travel belongs to physics; the body clip contains the hop. */
    public static void hammerComboStep(ServerPlayer player,com.codex.blacklight.combat.WeaponVisual visual,float yaw) {
        double now=player.level().getGameTime();
        var current=WeaponMotionClock.sample(visual,now);
        var previous=WeaponMotionClock.sample(visual,now-1);
        if(current!=null&&previous!=null)
            apply(player,clipStep(MotionLibrary.clip(current.key()),previous.seconds(),current.seconds(),yaw));
    }
    public static void weapon(ServerPlayer player, WeaponMove move, int elapsedTick, float offset, float yaw) {
        weapon(player,move,elapsedTick,offset,yaw,0);
    }

    public static void weapon(ServerPlayer player, WeaponMove move, int elapsedTick, float offset, float yaw, float charge) {
        var visual = com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.WEAPON_VISUAL);
        // These actions already have authoritative flight/approach/ballistic velocity.
        if (move.aerial() || move == WeaponMove.BLADE_RUSH || visual.charging() || visual.traveling()) return;
        var local = LocalWeaponMotion.find(move.id);
        if (local.isEmpty() && CombatMotion.GroundStep.forMove(move) == null
                && !MotionLibrary.clip(move.id).joints().contains("Coord")) return;
        float transition = local.map(LocalWeaponMotion.Definition::transitionSeconds)
                .orElseGet(() -> MotionLibrary.transition(move.id));
        float previous = weaponClock(elapsedTick - 1, offset, transition);
        float current = weaponClock(elapsedTick, offset, transition);
        Vec3 step;
        if (com.codex.blacklight.combat.HammerQuakeContact.owns(move)) {
            // A standalone ground strike follows the authored stride only when the player drives forward.
            // The light-to-heavy combo owns its separate hop in hammerComboStep.
            if (ModAttachments.getData(player, ModAttachments.MOVEMENT_STATE).wallInput().forward() <= 0) return;
            step=clipStep(MotionLibrary.clip("hammer_ground_stroke"),MotionLibrary.hammerReleaseSeconds(previous),
                    MotionLibrary.hammerReleaseSeconds(current),yaw);
            step=com.codex.blacklight.combat.HammerQuakeContact.limitWallAdvance(player,move,step,yaw);
        } else {
            var motion = MotionLibrary.clip(move.id);
            step = clipStep(motion,previous,current,yaw).scale(travelScale(move));
            var travel = CombatMotion.GroundStep.forMove(move);
            if (travel != null) {
                // Held attacks seek to the actual release. Direct/tap callers start at clip time zero.
                float release = offset>0 ? offset : local.flatMap(LocalWeaponMotion.Definition::charge).map(LocalWeaponMotion.Charge::releaseTime).orElse(0F);
                float begin = Math.max(previous,release+travel.begin);
                float end = Math.min(current,release+travel.end);
                if (end > begin) {
                    var forward = Vec3.directionFromRotation(0,yaw);
                    double baked = clipStep(motion,begin,end,yaw).dot(forward)*travelScale(move);
                    double advance = travel.advance(charge,end-begin);
                    step = step.add(forward.scale(advance-baked));
                }
            }
        }
        if ((!move.rush() || move==WeaponMove.MUSCLE_RUSH) && !move.quake()) {
            var target = player.level().getEntity(visual.targetId());
            if (target instanceof LivingEntity living && living.isAlive()) {
                step = targetStandOff(player, living, step);
            }
        }
        apply(player, step);
    }

    /** A regional lock already names a receiving surface. Parent width belongs
     * to a root-to-root separation and must not be subtracted from that surface
     * again. This only limits the existing Coord step; it adds no travel/reach. */
    public static Vec3 targetStandOff(ServerPlayer player, LivingEntity target, Vec3 step) {
        boolean multipart=CombatTargeting.multipart(target);
        var destination=multipart?CombatTargeting.aimPoint(player,player.getEyePosition(),target):target.position();
        var delta=destination.subtract(player.position());
        double spacing=Math.max(.8,(player.getBbWidth()+(multipart?0:target.getBbWidth()))*.5+.15);
        var limited=standOff(step,delta,Math.max(0,delta.horizontalDistance()-spacing));
        if(multipart || limited.horizontalDistanceSqr()<1e-10)return limited;
        // Radial spacing alone can overlap the corners of two axis-aligned bodies on a diagonal dash.
        var body=player.getBoundingBox();
        var obstacle=target.getBoundingBox().inflate(body.getXsize()*.5+.01,body.getYsize()*.5,body.getZsize()*.5+.01);
        return stopAtBody(obstacle,body.getCenter(),limited);
    }

    static Vec3 stopAtBody(net.minecraft.world.phys.AABB obstacle,Vec3 center,Vec3 step) {
        // A ray beginning on the previous tick's contact plane has no entry hit.
        // Keep sliding and retreat, but drop the component pushing into the nearest face.
        double west=center.x-obstacle.minX, east=obstacle.maxX-center.x;
        double north=center.z-obstacle.minZ, south=obstacle.maxZ-center.z;
        double x=Math.min(west,east), z=Math.min(north,south);
        if (center.y>obstacle.minY && center.y<obstacle.maxY && x>=-1e-7 && z>=-1e-7) {
            if (x<z) return (west<east ? step.x>0 : step.x<0) ? new Vec3(0,step.y,step.z) : step;
            return (north<south ? step.z>0 : step.z<0) ? new Vec3(step.x,step.y,0) : step;
        }
        return obstacle.clip(center,center.add(step)).map(hit->hit.subtract(center)).orElse(step);
    }

    public static float weaponClock(int elapsedTick,float offset,float transition) {
        float correction=offset-Math.round(offset*20)/20F;
        return Math.max(offset,elapsedTick/20F-transition+correction);
    }

    /** The displacement callback owns the same tick as its sharp-edge sweep.
     * A velocity packet lets client frame/packet timing move this attack an extra
     * tick, changing which tissue the otherwise identical ribbon intersects. */
    public static void bladeRush(ServerPlayer player,Vec3 direction,double distance) {
        bladeRush(player,direction,distance,null);
    }

    /** A committed rush closes the gap to its own receiver and stops at blade spacing;
     * it never phases the actor through a living body it is about to cut. */
    public static void bladeRush(ServerPlayer player,Vec3 direction,double distance,LivingEntity target) {
        groundAdvance(player,direction,distance,target);
    }

    public static void groundAdvance(ServerPlayer player,Vec3 direction,double distance,LivingEntity target) {
        player.setDeltaMovement(0,player.getDeltaMovement().y,0);
        player.hurtMarked=true;
        var step=direction.scale(distance);
        if (target!=null && target.isAlive() && target.level()==player.level()) {
            step=targetStandOff(player,target,step);
        }
        apply(player,step);
    }

    public static void claw(ServerPlayer player, ClawCombatState combat) {
        double distance = ClawAttackMotion.forwardStep(combat.action(), combat.elapsedTicks());
        var direction = new Vec3(combat.dashX(), 0, combat.dashZ());
        if (direction.horizontalDistanceSqr() < .000001) return;
        var step = direction.normalize().scale(distance);
        var target = CombatTargeting.locked(player);
        if (target != null && target.isAlive()) {
            step=targetStandOff(player,target,step);
        }
        // Legacy claws keep the live walk/run beneath their additive authored lunge.
        // Since this window suppresses stale absolute packets, its ordinary step is owned here too.
        if (controlsGroundRoot(player)) {
            var movement = com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.MOVEMENT_STATE);
            var input = movement.wallInput();
            if (input.forward() != 0 || input.sideways() != 0) {
                float yaw = movement.cameraYaw(player.getYRot())
                        + (float)Math.toDegrees(Math.atan2(input.sideways(), input.forward()));
                double speed = player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED) * 2.16;
                if (input.sprint() && input.forward() > 0)
                    speed = Math.max(speed, player.getDeltaMovement().horizontalDistance());
                step = step.add(Vec3.directionFromRotation(0, yaw).scale(speed));
            }
        }
        apply(player, step);
    }

    private static void apply(ServerPlayer player, Vec3 step) {
        if (!player.isAlive()||player.isSpectator()||step.horizontalDistanceSqr() < 1e-10) return;
        var floor=player.level().getBlockState(net.minecraft.core.BlockPos.containing(
                player.getX(),player.getBoundingBox().minY-1,player.getZ()));
        boolean soulSpeed=floor.is(net.minecraft.tags.BlockTags.SOUL_SPEED_BLOCKS)
                &&net.minecraft.world.item.enchantment.EnchantmentHelper.getEnchantmentLevel(
                        net.minecraft.world.item.enchantment.Enchantments.SOUL_SPEED,player)>0;
        if(!soulSpeed)step=step.scale(floor.getBlock().getSpeedFactor());
        step=com.codex.blacklight.combat.ExplicitTarget.limitWeaponStep(player, step);
        if (step.horizontalDistanceSqr() < 1e-10) return;
        var before = player.position();
        boolean grounded = player.onGround();
        player.move(MoverType.SELF, step);
        // A horizontal Coord step must not remove grounded jump/landing eligibility.
        if (grounded && player.level().getBlockCollisions(player,
                player.getBoundingBox().move(0, -.01, 0)).iterator().hasNext()) player.setOnGround(true);
        player.connection.resetPosition();
        if (player.position().distanceToSqr(before) < 1e-10) return;
        // Unregistered utility actors have no chunk subscription to update.
        if(player.serverLevel().players().contains(player))player.serverLevel().getChunkSource().move(player);
        var action = com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.PLAYER_ACTION);
        PacketDistributor.sendToPlayer(player, new NativeRootMotionPayload(player.level().getGameTime(),
                action.revision(), player.getX(), player.getY(), player.getZ()));
    }
}
