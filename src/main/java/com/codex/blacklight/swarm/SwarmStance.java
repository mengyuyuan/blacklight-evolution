package com.codex.blacklight.swarm;

import java.util.Comparator;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Standing orders share the normal movement and combat goals of the recruited mob. */
final class SwarmStance {
    static final Set<String> ACTIONS = Set.of("stance_guard", "stance_defend", "stance_advance", "stance_delegate", "stance_resume", "stance_off");
    private static final int RADIUS = 12;

    private SwarmStance() {}

    static String mode(CompoundTag tag) {
        return switch (tag.getString("Stance")) {
            case "guard", "defend", "advance", "delegate" -> tag.getString("Stance");
            default -> "off";
        };
    }

    static BlockPos anchor(CompoundTag tag) {
        if ("delegate".equals(mode(tag)) && SwarmDelegation.anchor(tag) != null) return SwarmDelegation.anchor(tag);
        return tag.contains("StanceAnchor", 4) ? BlockPos.of(tag.getLong("StanceAnchor")) : null;
    }

    static void pause(Mob unit) {
        var tag = SwarmController.order(unit);
        if (!tag.contains("Stance")) return;
        tag.putBoolean("StancePaused", true);
        tag.remove("StanceEngagedAt");
    }

    static boolean configure(Mob unit, ServerPlayer owner, String action, BlockPos ground) {
        var tag = SwarmController.order(unit);
        if ("stance_delegate".equals(action)) {
            return SwarmDelegation.configure(unit, owner, ground, true);
        }
        if ("stance_off".equals(action)) {
            if ("off".equals(mode(tag)) && !SwarmDelegation.isDelegated(tag)) return false;
            boolean acting = !tag.getBoolean("StancePaused") && !"campaign".equals(tag.getString("Order"));
            SwarmDelegation.clear(tag);
            tag.remove("Stance");
            tag.remove("StanceAnchor");
            tag.remove("StanceHome");
            tag.remove("StanceDimension");
            tag.remove("StancePaused");
            tag.remove("StanceRetreat");
            tag.remove("StanceEngagedAt");
            if (acting) SwarmController.setOrder(unit, SwarmController.tier(owner) > 0 ? "hold" : "follow", unit.blockPosition(), null);
            return true;
        }
        if ("stance_resume".equals(action)) {
            if ("off".equals(mode(tag)) || (SwarmController.tier(owner) == 0 && !"guard".equals(mode(tag)))) return false;
            if ("delegate".equals(mode(tag))) {
                var pos = SwarmDelegation.anchor(tag);
                if (pos == null || !SwarmDelegation.sameDimension(unit, tag) || !unit.level().hasChunkAt(pos)) return false;
                tag.remove("StancePaused");
                if (!"campaign".equals(tag.getString("Order"))) SwarmController.setOrder(unit, "hold", pos, null);
                return true;
            }
        } else {
            SwarmDelegation.clear(tag);
            tag.putString("Stance", action.substring("stance_".length()));
            tag.putString("StanceDimension", unit.level().dimension().location().toString());
            tag.putLong("StanceHome", unit.blockPosition().asLong());
            tag.remove("StanceRetreat");
            tag.remove("StanceAnchor");
            if (!"stance_guard".equals(action)) tag.putLong("StanceAnchor", ground.asLong());
        }
        tag.remove("StanceEngagedAt");
        tag.remove("StancePaused");
        if (!"campaign".equals(tag.getString("Order"))) {
            // Apply the new baseline immediately. Target scans remain on their staggered timer.
            baseline(unit, owner, tag, mode(tag));
        }
        return true;
    }

    private static void move(Mob unit, String order, BlockPos pos) {
        var tag = SwarmController.order(unit);
        if (!tag.getString("Order").equals(order) || (!"follow".equals(order) && tag.getLong("Pos") != pos.asLong())
                || tag.hasUUID("Target") || tag.hasUUID("GuardTarget")) {
            SwarmController.setOrder(unit, order, pos, null);
        }
    }

    static boolean sameDimension(Mob unit, CompoundTag tag) {
        return unit.level().dimension().location().toString().equals(tag.getString("StanceDimension"));
    }

    private static void baseline(Mob unit, ServerPlayer owner, CompoundTag tag, String mode) {
        if ("guard".equals(mode)) {
            move(unit, "follow", unit.blockPosition());
            return;
        }
        boolean retreat = tag.getBoolean("StanceRetreat");
        var anchor = retreat && "advance".equals(mode) ? BlockPos.of(tag.getLong("StanceHome")) : anchor(tag);
        if (owner == null || anchor == null || !sameDimension(unit, tag) || !unit.level().hasChunkAt(anchor)) {
            move(unit, "hold", unit.blockPosition());
            return;
        }
        move(unit, !retreat && "advance".equals(mode) ? "move" : "hold", anchor);
    }

    /** Runs once per ten ticks per member. The target permission check also applies on each hit. */
    static boolean update(Mob unit, ServerLevel level, CompoundTag tag) {
        if (!tag.contains("Stance") || tag.getBoolean("StancePaused")) return false;
        if (Math.floorMod(unit.tickCount + unit.getId(), 10) != 0) return true;
        String mode = mode(tag);
        var player = level.getPlayerByUUID(tag.getUUID("Owner"));
        if (!(player instanceof ServerPlayer owner) || !SwarmController.active(owner)
                || (!"guard".equals(mode) && (!sameDimension(unit, tag) || SwarmController.tier(owner) == 0))) {
            move(unit, "hold", unit.blockPosition());
            return true;
        }
        if (unit instanceof com.codex.blacklight.entity.RelayHost && "defend".equals(mode)) {
            baseline(unit, owner, tag, mode);
            return true;
        }
        boolean retreat = tag.getBoolean("StanceRetreat");
        float health = unit.getHealth() / unit.getMaxHealth();
        if (health <= .30F) retreat = true;
        else if (health >= .55F) retreat = false;
        tag.putBoolean("StanceRetreat", retreat);
        if (!retreat) {
            if (tag.hasUUID("Target") && level.getEntity(tag.getUUID("Target")) instanceof Mob enemy
                    && SwarmController.permits(unit, enemy) && unit.hasLineOfSight(enemy)) {
                if (unit.getTarget() != enemy) SwarmUnits.setTarget(unit, enemy);
                return true;
            }
            tag.remove("StanceEngagedAt");
            var origin = origin(unit, owner, tag, mode);
            if (origin != null && unit.distanceToSqr(origin) <= RADIUS * RADIUS) {
                var area = new AABB(origin, origin).inflate(RADIUS);
                var enemy = level.getEntitiesOfClass(Mob.class, area, candidate ->
                        !owner.isAlliedTo(candidate) && !candidate.isAlliedTo(owner)
                                && permittedEnemy(unit, owner, candidate, mode, origin)
                                && SwarmUnits.validTarget(unit, candidate) && unit.hasLineOfSight(candidate))
                        .stream().min(Comparator.comparingDouble(unit::distanceToSqr)).orElse(null);
                if (enemy != null) {
                    tag.putLong("StanceEngagedAt", unit.blockPosition().asLong());
                    SwarmController.setOrder(unit, "attack", unit.blockPosition(), enemy);
                    return true;
                }
            }
        }
        baseline(unit, owner, tag, mode);
        return true;
    }

    private static Vec3 origin(Mob unit, ServerPlayer owner, CompoundTag tag, String mode) {
        if ("guard".equals(mode)) return owner.position();
        if (!sameDimension(unit, tag)) return null;
        if ("defend".equals(mode)) {
            var post = anchor(tag);
            return post == null ? null : post.getBottomCenter();
        }
        return tag.contains("StanceEngagedAt", 4)
                ? BlockPos.of(tag.getLong("StanceEngagedAt")).getBottomCenter() : unit.position();
    }

    static boolean allows(Mob unit, ServerPlayer owner, LivingEntity target, CompoundTag tag) {
        if (!tag.contains("Stance") || tag.getBoolean("StancePaused")) return true;
        if ("delegate".equals(mode(tag))) {
            var post = SwarmDelegation.anchor(tag);
            return post != null && SwarmDelegation.sameDimension(unit, tag)
                    && !SwarmDelegation.exceedsLeash(post, unit.blockPosition(), target.blockPosition(), SwarmDelegation.leash(tag));
        }
        if (tag.getBoolean("StanceRetreat") || unit.getHealth() <= .30F * unit.getMaxHealth()) return false;
        var mode = mode(tag);
        var origin = origin(unit, owner, tag, mode);
        return origin != null && unit.distanceToSqr(origin) <= RADIUS * RADIUS && target instanceof Mob enemy
                && permittedEnemy(unit, owner, enemy, mode, origin);
    }

    private static boolean permittedEnemy(Mob unit, ServerPlayer owner, Mob enemy, String mode, Vec3 origin) {
        if (enemy.distanceToSqr(origin) > RADIUS * RADIUS) return false;
        if ("advance".equals(mode) && !onApproach(SwarmController.order(unit), enemy.position())) return false;
        var victim = enemy.getTarget();
        if (victim == owner || victim == unit || (victim instanceof Mob ally && SwarmController.bound(ally)
                && owner.getUUID().equals(SwarmController.order(ally).getUUID("Owner")))) return true;
        if (owner.getLastHurtByMob() == enemy && owner.tickCount - owner.getLastHurtByMobTimestamp() < 100) return true;
        if (unit.getLastHurtByMob() == enemy && unit.tickCount - unit.getLastHurtByMobTimestamp() < 100) return true;
        return "advance".equals(mode) && enemy instanceof Enemy && !(enemy instanceof NeutralMob);
    }

    private static boolean onApproach(CompoundTag tag, Vec3 position) {
        var destination = anchor(tag);
        if (destination == null) return false;
        var start = BlockPos.of(tag.getLong("StanceHome")).getBottomCenter();
        var route = destination.getBottomCenter().subtract(start);
        double fraction = route.lengthSqr() < .01 ? 0 : Math.clamp(position.subtract(start).dot(route) / route.lengthSqr(), 0, 1);
        return position.distanceToSqr(start.add(route.scale(fraction))) <= RADIUS * RADIUS;
    }
}
