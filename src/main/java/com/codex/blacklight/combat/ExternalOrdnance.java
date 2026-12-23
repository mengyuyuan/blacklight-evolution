package com.codex.blacklight.combat;

import com.codex.blacklight.firearms.OrdnanceProjectile;
import com.codex.blacklight.firearms.WeaponDefinition;
import com.codex.blacklight.military.vehicle.VehicleDamageBridge;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.function.Predicate;

/** Player-fired shots use the same hull shapes as melee. A protected hull
 * blocks a ray before damage permissions are evaluated, like a solid wall. */
public final class ExternalOrdnance {
    private ExternalOrdnance() {}

    public static boolean passenger(Entity entity) {
        return entity.isPassenger() && ExternalHull.matches(entity.getRootVehicle());
    }

    public static EntityHitResult first(ServerPlayer shooter, Vec3 from, Vec3 to, Predicate<Entity> allowed,
                                        EntityHitResult prior) {
        double limit = from.distanceToSqr(to);
        if (!(limit > 0) || !Double.isFinite(limit) || limit > 512 * 512) return prior;
        if (prior != null) limit = Math.min(limit, from.distanceToSqr(prior.getLocation()));
        EntityHitResult best = prior;
        var region = new AABB(from, to).inflate(4);
        for (var target : shooter.level().getEntities(shooter, region, ExternalHull::matches)) {
            if (!target.isAlive() || target.isRemoved() || target.getRootVehicle() == shooter.getRootVehicle()
                    || !allowed.test(target)) continue;
            for (var box : ExternalHull.boxes(target)) {
                var at = box.contains(from) ? from : box.clip(from, to).orElse(null);
                if (at == null) continue;
                double distance = from.distanceToSqr(at);
                if (distance + 1e-7 >= limit) continue;
                limit = distance;
                best = new EntityHitResult(target, at);
            }
        }
        return best;
    }

    /** Narrow the launcher sweep before the normal projectile impact event.
     * Other mods' own projectiles never enter this path. */
    public static HitResult launcher(ServerPlayer shooter, OrdnanceProjectile round,
                                     Predicate<Entity> allowed, HitResult ordinary) {
        var from = round.position();
        var to = ordinary.getType() == HitResult.Type.MISS ? from.add(round.getDeltaMovement()) : ordinary.getLocation();
        var plate = first(shooter, from, to, allowed, null);
        if (plate == null || !clear(shooter, round, from, plate.getLocation())) return ordinary;
        return plate;
    }

    private static boolean clear(ServerPlayer player, Entity emitter, Vec3 start, Vec3 contact) {
        var level = player.serverLevel();
        return com.codex.blacklight.military.aircraft.HelicopterShotPath.loaded(level, start, contact)
                && level.clip(new ClipContext(start, contact, ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, emitter)).getType() == HitResult.Type.MISS;
    }

    private static boolean ready(ServerPlayer player, Entity hull, Entity emitter, Vec3 from, Vec3 contact) {
        var level = player.serverLevel();
        return VehicleDamageBridge.valid(player, level) && !player.isSpectator()
                && emitter.isAlive() && emitter.level() == level
                && (!(emitter instanceof Projectile projectile) || projectile.getOwner() == player)
                && ExternalHull.selectable(player, hull) && level.mayInteract(player, hull.blockPosition())
                && clear(player, emitter, from, contact);
    }

    public static boolean hit(ServerPlayer player, Entity target, Entity emitter, Vec3 from, Vec3 at,
                              float damage, boolean blast) {
        if (!Float.isFinite(damage) || damage <= 0 || !ready(player, target, emitter, from, at)) return false;
        var eye = player.position();
        var origin = target.position();
        float yaw = target.getYRot(), pitch = target.getXRot();
        if (!VehicleDamageBridge.allowWeaponEvent(player, target)
                || !eye.equals(player.position()) || !origin.equals(target.position())
                || yaw != target.getYRot() || pitch != target.getXRot()
                || !ready(player, target, emitter, from, at)) return false;
        var source = blast ? player.damageSources().explosion(emitter, player)
                : player.damageSources().mobProjectile(emitter, player);
        if (target.isInvulnerableTo(source)) return false;
        return ExternalHull.apply(target, source, damage);
    }

    public static int blast(ServerPlayer owner, WeaponDefinition weapon, Vec3 center, OrdnanceProjectile projectile) {
        double radius = Math.min(6,weapon.radius());
        if (!(radius > 0) || !(weapon.damage() > 0) || weapon.kind() == WeaponDefinition.Kind.INFECTION) return 0;
        int hits = 0, checked = 0;
        var region = new AABB(center, center).inflate(radius + 4);
        for (var hull : owner.level().getEntities(projectile, region, ExternalHull::matches)) {
            if (++checked > 64 || projectile.isRemoved() || projectile.getOwner() != owner) break;
            var surface = ExternalHull.closest(hull, center);
            double distance = center.distanceTo(surface);
            if (distance > radius) continue;
            float damage = weapon.damage() * com.codex.blacklight.firearms.OrdnanceTuning.falloff(weapon,distance);
            if (hit(owner, hull, projectile, center, surface, damage, true)) hits++;
        }
        return hits;
    }
}
