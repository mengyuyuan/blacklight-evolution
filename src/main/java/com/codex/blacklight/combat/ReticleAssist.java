package com.codex.blacklight.combat;

import com.codex.blacklight.movement.TraversalSteering;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Server-side intent for a single attack. Damage still requires the move's original contact test. */
final class ReticleAssist {
    private ReticleAssist() {}

    enum Profile {
        MELEE(12, .72, 1.15), GRAB(10, .55, 1.35), WHIP_GRAB(10, .55, 1.35), RANGED(3, .48, 0), DIRECT(0, 0, 0);

        final double slope, margin, lowReach;
        Profile(double degrees, double margin, double lowReach) {
            this.slope = Math.tan(Math.toRadians(degrees));
            this.margin = margin;
            this.lowReach = lowReach;
        }
    }

    record Match(Vec3 point, boolean direct, double depth, double score) {
        // Lower comes first. A body actually crossing the ray always beats a near miss.
        static final Comparator<Match> ORDER = Comparator.comparing(Match::direct).reversed()
                .thenComparingDouble(Match::score).thenComparingDouble(Match::depth);
        Match better(Match other) {
            return other != null && ORDER.compare(other, this) < 0 ? other : this;
        }
    }

    record Choice(LivingEntity target, Match match) {}

    static Vec3 look(ServerPlayer player) {
        return Vec3.directionFromRotation(player.getXRot(), TraversalSteering.cameraYaw(player)).normalize();
    }

    static float correction(float requested, float desired) {
        return CombatPursuit.turnToward(requested, desired, 12);
    }

    static boolean revised(float oldYaw, float oldPitch, float yaw, float pitch) {
        return Math.abs(net.minecraft.util.Mth.wrapDegrees(yaw - oldYaw)) >= 3 || Math.abs(pitch - oldPitch) >= 3;
    }

    /** Snapshot the input once. A side/back attack keeps its own camera-relative heading. */
    static Ray melee(ServerPlayer player, float yaw, double range) {
        float pitch = Math.abs(net.minecraft.util.Mth.wrapDegrees(yaw - TraversalSteering.cameraYaw(player))) < 1
                ? player.getXRot() : 0;
        return new Ray(player.getEyePosition(), Vec3.directionFromRotation(pitch, yaw), range, Profile.MELEE);
    }

    static final class Ray {
        final Vec3 eye, direction, end;
        final double range;
        final Profile profile;
        final AABB bounds;

        Ray(Vec3 eye, Vec3 direction, double range, Profile profile) {
            this.eye = eye;
            this.direction = direction.normalize();
            this.range = Double.isFinite(range) && range > 0 && range <= 512 ? range : 0;
            this.end = eye.add(this.direction.scale(this.range));
            this.profile = profile;
            double side = profile.margin + .001;
            this.bounds = new AABB(eye, end).inflate(side, side + profile.lowReach, side);
        }

        private Match direct(Vec3 point) {
            double depth = eye.distanceTo(point);
            return depth <= range + 1e-6 ? new Match(point, true, depth, depth) : null;
        }

        /** The miss is measured from the visible shape, including its width, not its root. */
        Match match(AABB box, boolean preferred) {
            if (range <= 0 || !(direction.lengthSqr() > .99) || !box.intersects(bounds)) return null;
            double along = box.getCenter().subtract(eye).dot(direction);
            if (along <= 0) return null;
            var hit = box.contains(eye) ? eye : box.clip(eye, end).orElse(null);
            if (hit != null) return direct(hit);
            // Vanilla clip excludes t == 1. Count contact exactly at the endpoint.
            if (CombatTargeting.distanceSquared(end, box) <= 1e-12) return direct(end);
            if (profile == Profile.DIRECT) return null;
            var sample = eye.add(direction.scale(Math.min(along, range)));
            var point = CombatTargeting.closestPoint(sample, box);
            // At the end of a whip cast the centre plane can be outside the
            // reach sphere even while the near surface is legally in range.
            if (profile == Profile.WHIP_GRAB && eye.distanceToSqr(point) > range * range)
                point = CombatTargeting.closestPoint(eye, box);
            return near(point, preferred);
        }

        Match match(HydraContact.Box box, boolean preferred) {
            if (range <= 0 || !(direction.lengthSqr() > .99) || !box.bounds.intersects(bounds)) return null;
            double along = box.center.subtract(eye).dot(direction);
            if (along <= 0) return null;
            var hit = box.clip(eye, end).orElse(null);
            if (hit != null) return direct(hit);
            if (box.contains(end)) return direct(end);
            if (profile == Profile.DIRECT) return null;
            return near(box.nearest(eye.add(direction.scale(Math.min(along, range)))), preferred);
        }

        private Match near(Vec3 point, boolean preferred) {
            var delta = point.subtract(eye);
            double depth = delta.dot(direction);
            if (!(depth > .01 && delta.lengthSqr() <= range * range + 1e-6)) return null;
            var error = delta.subtract(direction.scale(depth));
            double vertical = Math.abs(error.y);
            // Keep a close low grab playable when looking level, e.g. chickens or swimming prey.
            if (error.y < 0 && Math.abs(direction.y) < .38 && profile.lowReach > 0) {
                // A level whip aimed directly above a low body catches its top.
                // Keep the narrow horizontal lane and both obstruction tests.
                boolean inLane = profile == Profile.WHIP_GRAB && error.horizontalDistanceSqr() <= .08 * .08;
                double weight = inLane ? 1 : Math.min(1, Math.max(0, 4 - depth));
                vertical = Math.max(0, vertical - profile.lowReach * weight);
            }
            double miss = Math.sqrt(error.horizontalDistanceSqr() + vertical * vertical);
            if (miss > Math.min(profile.margin, depth * profile.slope)) return null;
            // At equivalent alignment, keep the prepared shot. A new direct hit always wins.
            double score = miss / depth + .014 * depth / range + .012 * Math.abs(error.y)
                    - (preferred ? .009 : 0);
            return new Match(point, false, depth, score);
        }

        Match match(LivingEntity target, boolean preferred) {
            Match best = null;
            var body = AnimatedHurtBody.of(target);
            if (body != null) {
                for (var region : body.hurtRegions(0)) for (var box : region.boxes()) {
                    Match match = match(box, preferred);
                    best = best == null ? match : best.better(match);
                }
            } else if (CombatTargeting.multipart(target)) {
                for (var box : CombatTargeting.hitboxes(target)) {
                    Match match = match(box, preferred);
                    best = best == null ? match : best.better(match);
                }
            } else {
                best = match(target.getBoundingBox(), preferred);
            }
            return best;
        }

        boolean clear(ServerPlayer player, Match match) {
            if (!CombatTargeting.clearRay(player, eye, match.point())) return false;
            // A target peeking beside the wall under the crosshair can't pull a cast around it.
            return match.direct() || CombatTargeting.clearRay(player, eye, eye.add(direction.scale(match.depth())));
        }

        List<Choice> ranked(ServerPlayer player, int preferred, Predicate<LivingEntity> eligible) {
            if (range <= 0 || !(direction.lengthSqr() > .99)) return List.of();
            var choices = new ArrayList<Choice>();
            // First do a narrow spatial query. Cast block rays only for the best candidates.
            for (var target : CombatTargeting.candidates(player, bounds, e -> e != player && e.isAlive()
                    && !e.isRemoved() && !e.isSpectator() && !e.isInvisibleTo(player) && ExplicitTarget.exposed(e))) {
                Match match = match(target, target.getId() == preferred);
                if (match == null || QuillHarvest.protectedPet(target)) continue;
                // Passive mobs and players may be aimed at deliberately. Only a grab can
                // receive close-range help on them without an actual reticle intersection.
                if (!match.direct() && profile != Profile.GRAB && profile != Profile.WHIP_GRAB && !(target instanceof Enemy)
                        && !(target instanceof Mob mob && mob.getTarget() == player)) continue;
                if (eligible.test(target)) choices.add(new Choice(target, match));
            }
            choices.sort(Comparator.comparing(Choice::match, Match.ORDER).thenComparingInt(c -> c.target().getId()));
            return choices;
        }

        Choice first(ServerPlayer player, int preferred, Predicate<LivingEntity> eligible) {
            for (var choice : ranked(player, preferred, eligible)) {
                if (clear(player, choice.match()) && CombatTargeting.visibleWithinRange(player, choice.target(), range))
                    return choice;
            }
            return null;
        }
    }
}
