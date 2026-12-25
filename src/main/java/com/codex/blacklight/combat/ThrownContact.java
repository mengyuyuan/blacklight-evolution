package com.codex.blacklight.combat;

import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.military.vehicle.VehicleDamageBridge;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.*;
import net.minecraft.world.phys.*;
import java.util.*;
import java.util.function.Predicate;

/** One server sweep for carried blocks and thrown bodies. The center stops the projectile;
 * the witness on the other shape locates the mark, impulse and positional sound. */
public final class ThrownContact {
    private static final double TIE = 1.e-5;
    private final EntityHitResult victim;
    private final Entity hull;
    private final ProjectileSphereContact.Hit plate;
    private final Vec3 center;
    private final List<Entity> checked;

    private ThrownContact(EntityHitResult victim, Entity hull, ProjectileSphereContact.Hit plate,
                          Vec3 center, List<Entity> checked) {
        this.victim = victim;
        this.hull = hull;
        this.plate = plate;
        this.center = center;
        this.checked = checked;
    }

    public EntityHitResult victim() { return victim; }
    public Entity hull() { return hull; }
    public Vec3 center() { return center; }
    public Vec3 point() { return plate == null ? center : plate.point(); }
    public Vec3 normal() { return plate == null ? Vec3.ZERO : plate.normal(); }

    static boolean wins(double distance, double victimDistance, double wallDistance) {
        return Double.isFinite(distance) && distance >= 0 && distance + TIE < wallDistance
                && distance <= victimDistance + TIE;
    }

    static ProjectileSphereContact.Hit sweep(List<HydraContact.Box> skin, AABB query,
                                             Vec3 from, Vec3 to, Vec3 half) {
        ProjectileSphereContact.Hit first = null;
        for (var box : skin) {
            if (!box.bounds.intersects(query)) continue;
            var hit = box.sweepBox(from, to, half);
            if (hit == null || first != null && hit.fraction() >= first.fraction()) continue;
            // Do not catch an object already scraping away from a plate at launch.
            if (hit.fraction() <= 1.e-8 && to.subtract(from).dot(hit.normal()) >= -1.e-8) continue;
            first = hit;
        }
        return first;
    }

    public static ThrownContact trace(ServerLevel level, Entity object, Entity owner,
                                      Vec3 from, Vec3 end, Vec3 half, Vec3 wall, Predicate<Entity> eligible) {
        Vec3 to = wall == null ? end : wall;
        double span = from.distanceTo(to);
        double wallDistance = wall == null ? Double.POSITIVE_INFINITY : span;
        var victim = BlockThrowCollision.living(level, object, from, to, half,
                target -> (!(target instanceof LivingEntity living) || ExplicitTarget.exposed(living))
                        && eligible.test(target));
        double victimDistance = victim == null ? Double.POSITIVE_INFINITY : from.distanceTo(victim.getLocation());
        if (victimDistance + TIE >= wallDistance) victim = null;
        var query = new AABB(from, to).inflate(half.x + TIE, half.y + TIE, half.z + TIE);
        Entity hull = null;
        ProjectileSphereContact.Hit first = null;
        List<Entity> checked = null;
        // Caller already tested the swept chunks and finite motion, capped to 64 blocks per tick.
        if (span > 1.e-8 && span <= 64.00001 && half.x <= 8 && half.y <= 8 && half.z <= 8) {
            for (var part : level.getEntities(object, query.inflate(.3),
                    e -> VehicleDamageBridge.vehicle(e) != null || ExplicitTarget.mechanical(e))) {
                Entity candidate = VehicleDamageBridge.vehicle(part);
                if (candidate == null) candidate = part;
                if (candidate.isRemoved() || !candidate.isAlive() || candidate == owner
                        || owner != null && candidate == owner.getRootVehicle()
                        || checked != null && checked.contains(candidate)) continue;
                var skin = ExplicitTarget.hullBoxes(candidate);
                if (skin.isEmpty()) continue;
                if (checked == null) checked = new ArrayList<>(2);
                checked.add(candidate);
                var hit = sweep(skin, query, from, to, half);
                if (hit != null && (first == null || hit.fraction() < first.fraction())
                        && wins(span * hit.fraction(), victimDistance, wallDistance)) {
                    first = hit;
                    hull = candidate;
                }
            }
        }
        if (first != null) victim = null;
        return new ThrownContact(victim, hull, first, first != null ? first.center()
                : victim != null ? victim.getLocation() : to, checked);
    }

    // Walking shapes are a stepped approximation. Once the projectile sweep has checked that
    // specific chassis, clipping against its walking hull a second time can erase a valid hit.
    // Keep all block, border and unrelated entity collisions and restore the scope even on error.
    private record Step(Mob mover, List<Entity> checked) {}
    private static final ThreadLocal<Step> MOVING = new ThreadLocal<>();
    public static boolean swept(Entity mover, Entity part) {
        if (!(mover instanceof Mob)) return false;
        var step = MOVING.get();
        if (step == null || step.mover != mover) return false;
        var vehicle = VehicleDamageBridge.vehicle(part);
        return step.checked.contains(vehicle == null ? part : vehicle);
    }

    void move(Mob mob, Vec3 from) {
        Vec3 step = center.subtract(from);
        if (checked == null) {
            mob.move(MoverType.SELF, step);
            return;
        }
        var previous = MOVING.get();
        MOVING.set(new Step(mob, checked));
        try {
            mob.move(MoverType.SELF, step);
        } finally {
            if (previous == null) MOVING.remove(); else MOVING.set(previous);
        }
    }

    public boolean strike(Entity owner, Entity projectile, Vec3 velocity, float damage, float charge) {
        if (hull == null || plate == null || projectile.isRemoved() || projectile.level() != hull.level()) return false;
        if (!(owner instanceof ServerPlayer player)) {
            return owner instanceof LivingEntity living && hull instanceof MilitaryVehicle ground
                    && VehicleDamageBridge.hurtPhysical(living, ground, damage, projectile, point());
        }
        boolean body = projectile instanceof Mob;
        var tool = body ? HullImpact.THROWN_BODY : HullImpact.THROWN_BLOCK;
        var at = projectile.position();
        return tool.thrown(player, hull, projectile, damage, plate, velocity, charge,
                () -> !projectile.isRemoved() && projectile.isAlive() && projectile.position().equals(at)
                        && projectile.level() == player.level()
                        && (!(projectile instanceof net.minecraft.world.entity.projectile.Projectile shot)
                        || shot.getOwner() == player));
    }

    /** Reflect the inward component, retain a short skid, and let the body fall under gravity. */
    static Vec3 rebound(Vec3 velocity, Vec3 normal) {
        double into = Math.min(0, velocity.dot(normal));
        var slide = velocity.subtract(normal.scale(into));
        double speed = slide.length();
        return slide.scale(Math.min(.20, .48 / Math.max(.01, speed)))
                .add(normal.scale(Math.min(.52, -into * .16)));
    }
}
