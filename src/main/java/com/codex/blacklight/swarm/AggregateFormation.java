package com.codex.blacklight.swarm;

import com.codex.blacklight.city.EvolvedFieldCommand;
import com.codex.blacklight.entity.BlacklightCommonInfected;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;

/** Temporary shoulder lock between six actual bodies. Chunk unload ends the physical formation. */
public final class AggregateFormation {
    private static final int SIZE = 6;
    private final List<BlacklightCommonInfected> members;
    private Vec3 center;
    private float heading;
    private float seam;
    private long lastTick = Long.MIN_VALUE;
    private final long started;

    private AggregateFormation(List<BlacklightCommonInfected> units, Vec3 center, float heading) {
        this.members = new ArrayList<>(units);
        this.center = center;
        this.heading = heading;
        started = units.getFirst().level().getGameTime();
        for (int slot = 0; slot < units.size(); slot++) {
            var unit = units.get(slot);
            unit.cancelAttack();
            unit.getNavigation().stop();
            unit.linkAggregate(this, slot, started);
        }
    }

    private static boolean ready(BlacklightCommonInfected member) {
        return member.aggregate == null && member.combatAvailable() && !member.isBaby() && !member.isPassenger()
                && !member.isVehicle() && !member.isLeashed() && member.hurtTime == 0 && member.attackStarted() < 0
                && member.level().getGameTime() >= member.aggregateRestUntil;
    }

    static boolean form(List<? extends Mob> candidates, float yaw) {
        var available = candidates.stream().filter(BlacklightCommonInfected.class::isInstance)
                .map(BlacklightCommonInfected.class::cast).filter(AggregateFormation::ready).toList();
        for (var pivot : available) {
            var units = available.stream().filter(unit -> unit.distanceToSqr(pivot) <= 36 && (unit == pivot || pivot.hasLineOfSight(unit)))
                    .limit(SIZE).toList();
            if (units.size() != SIZE) continue;
            Vec3 center = Vec3.ZERO;
            for (var unit : units) center = center.add(unit.position());
            center = center.scale(1.0 / SIZE);
            double radians = Math.toRadians(yaw);
            var side = new Vec3(Math.cos(radians), 0, Math.sin(radians));
            var sorted = units.stream().sorted(Comparator.comparingDouble(unit -> unit.position().dot(side))).toList();
            new AggregateFormation(sorted, center, yaw);
            return true;
        }
        return false;
    }

    public static void considerWild(BlacklightCommonInfected member) {
        if (!(member.level() instanceof ServerLevel level) || Math.floorMod(member.tickCount + member.getId(), 100) != 0
                || SwarmController.bound(member) || !ready(member)) return;
        var contact = member.getTarget();
        if (contact == null || !member.hasLineOfSight(contact) || !member.validTarget(contact)
                || contact.distanceToSqr(member) < 16 || !EvolvedFieldCommand.availableToCommander(member)) return;
        var nearby = level.getEntitiesOfClass(BlacklightCommonInfected.class, member.getBoundingBox().inflate(6),
                mob -> mob.getTarget() == contact && ready(mob) && EvolvedFieldCommand.availableToCommander(mob));
        if (nearby.size() >= SIZE) form(nearby, yawTo(member.position(), contact.position()));
    }

    private static float yawTo(Vec3 start, Vec3 end) {
        return (float)Math.toDegrees(Math.atan2(start.x - end.x, end.z - start.z));
    }

    public int leaderId() {
        return members.isEmpty() ? -1 : members.getFirst().getId();
    }

    static List<Mob> includeLinked(List<Mob> units, ServerPlayer player, int radius) {
        var result = new java.util.LinkedHashSet<>(units);
        for (var unit : units) {
            if (unit instanceof BlacklightCommonInfected member && member.aggregate != null) {
                for (var linked : member.aggregate.members) {
                    var tag = SwarmController.order(linked);
                    if (linked.isAlive() && linked.level() == player.level() && linked.distanceToSqr(player) <= radius * radius
                            && tag.hasUUID("Owner") && player.getUUID().equals(tag.getUUID("Owner"))) result.add(linked);
                }
            }
        }
        return List.copyOf(result);
    }

    static int disband(List<Mob> units) {
        var formations = units.stream().filter(BlacklightCommonInfected.class::isInstance)
                .map(BlacklightCommonInfected.class::cast).map(unit -> unit.aggregate)
                .filter(java.util.Objects::nonNull).distinct().toList();
        formations.forEach(AggregateFormation::disband);
        return formations.size();
    }

    private void disband() {
        for (var member : List.copyOf(members)) unlink(member);
    }

    public void shed(BlacklightCommonInfected member) {
        unlink(member);
        if (members.size() < 2) disband();
    }

    private void unlink(BlacklightCommonInfected member) {
        members.remove(member);
        member.linkAggregate(null, -1, 0);
        member.aggregateRestUntil = member.level().getGameTime() + 100;
        member.getNavigation().stop();
    }

    private Vec3 destination(BlacklightCommonInfected lead) {
        if (!SwarmController.bound(lead)) return lead.getTarget() == null ? center : lead.getTarget().position();
        var tag = SwarmController.order(lead);
        return switch (tag.getString("Order")) {
            case "follow" -> lead.level().getPlayerByUUID(tag.getUUID("Owner")) instanceof ServerPlayer owner
                    && SwarmController.active(owner) && owner.distanceToSqr(center) < 64 * 64
                    && owner.distanceToSqr(center) > 9 ? owner.position() : center;
            case "move" -> net.minecraft.core.BlockPos.of(tag.getLong("Pos")).getBottomCenter();
            case "hold" -> SwarmController.stanceAnchor(lead) != null && "defend".equals(SwarmController.stanceOf(lead))
                    && !SwarmController.stancePaused(lead) ? SwarmController.stanceAnchor(lead).getBottomCenter() : center;
            case "attack" -> lead.getTarget() != null && SwarmController.permits(lead, lead.getTarget()) ? lead.getTarget().position() : center;
            default -> center;
        };
    }

    private Vec3 position(int slot, long elapsed) {
        double gap = Math.max(0, 1 - elapsed / 30.0) * .72 + seam * .44;
        double lateral = (slot - 2.5) * .70 + Math.copySign(gap, slot - 2.5);
        double radians = Math.toRadians(heading);
        return center.add(lateral * Math.cos(radians), 0, lateral * Math.sin(radians));
    }

    private void advance(long now) {
        if (now == lastTick) return;
        lastTick = now;
        var lead = members.getFirst();
        long age = now - started;
        var destination = destination(lead);
        var delta = destination.subtract(center).multiply(1, 0, 1);
        seam = Math.max(0, seam - .06F);
        if (age < 30 || delta.lengthSqr() < .25) return;
        float desired = yawTo(center, destination);
        float error = Mth.wrapDegrees(desired - heading);
        if (Math.abs(error) > 35) seam = 1;
        boolean together = members.stream().allMatch(member -> member.position().subtract(position(member.aggregateSlot(), age))
                .horizontalDistanceSqr() < 1.55);
        if (!together) return;
        heading = Mth.approachDegrees(heading, desired, 4);
        if (Math.abs(error) < 24) center = center.add(delta.normalize().scale(.105));
        if (Math.abs(destination.y - center.y) > .25)
            center = center.add(0, Math.clamp(destination.y - center.y, -.15, .15), 0);
    }

    public static final class MemberGoal extends Goal {
        private final BlacklightCommonInfected member;
        public MemberGoal(BlacklightCommonInfected member) {
            this.member = member;
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
        }
        @Override public boolean canUse() { return member.aggregate != null; }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        @Override public void tick() {
            var form = member.aggregate;
            if (form == null) return;
            if (member.distanceToSqr(form.center) > 12 * 12) {
                form.shed(member);
                return;
            }
            var now = member.level().getGameTime();
            form.advance(now);
            var point = form.position(member.aggregateSlot(), now - form.started);
            if (member.position().subtract(point).horizontalDistanceSqr() > .016) {
                if (member.distanceToSqr(point) > 3 || Math.abs(member.getY() - point.y) > .7) {
                    if ((member.tickCount & 3) == 0) member.getNavigation().moveTo(point.x, point.y, point.z, .88);
                } else {
                    member.getNavigation().stop();
                    member.getMoveControl().setWantedPosition(point.x, point.y, point.z, .78);
                }
            } else member.getNavigation().stop();
            member.setYBodyRot(form.heading);
            member.setYHeadRot(form.heading);
            var target = member.getTarget();
            if (now - form.started > 30 && target != null && member.validTarget(target) && member.hasLineOfSight(target)
                    && member.isWithinMeleeAttackRange(target) && (now + member.aggregateSlot() * 3) % 26 == 0) {
                member.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
                member.doHurtTarget(target);
            }
        }
        @Override public void stop() { member.getNavigation().stop(); }
    }
}
