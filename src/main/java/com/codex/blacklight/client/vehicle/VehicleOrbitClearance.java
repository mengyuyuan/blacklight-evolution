package com.codex.blacklight.client.vehicle;

import com.codex.blacklight.entity.BlackwatchHelicopter;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.military.aircraft.HelicopterSkinContact;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** Keep the on-foot camera on the player's side of a parked or passing vehicle. */
public final class VehicleOrbitClearance {
    private AABB region;
    private int tick;
    private List<Entity> nearby = List.of();

    public void reset() {
        region = null;
        nearby = List.of();
    }

    public Vec3 clear(LocalPlayer player, Vec3 from, Vec3 to, double radius) {
        if (player.isPassenger() || from.distanceToSqr(to) < 1e-5) return to;
        // Cache only the broad phase, never a ray result. An ordinary orbit needs one query per tick.
        if (region == null || tick != player.tickCount || !region.contains(from) || !region.contains(to)) {
            tick = player.tickCount;
            region = new AABB(from, to).inflate(1.5);
            nearby = player.level().getEntities(player, region, e ->
                    e instanceof MilitaryVehicle || e instanceof BlackwatchHelicopter);
        }
        for (Entity e : nearby) {
            if (e.isRemoved() || e.level() != player.level()) continue;
            if (e instanceof MilitaryVehicle truck) {
                var body = truck.definition();
                to = hull(from, to, truck.position(), truck.getYRot(), body.width(), body.length(), body.height(), radius);
            } else if (e instanceof BlackwatchHelicopter heli) {
                var hit = HelicopterSkinContact.raycast(heli, from, to);
                if (hit.isPresent()) to = stop(from, to, from.distanceTo(hit.get()), radius);
            }
        }
        return to;
    }

    static Vec3 hull(Vec3 from, Vec3 to, Vec3 base, float yaw, double width, double length, double height, double radius) {
        float angle = (float) Math.toRadians(-yaw);
        var a = from.subtract(base).yRot(angle);
        var b = to.subtract(base).yRot(angle);
        var box = new AABB(-width / 2, 0, -length / 2, width / 2, height, length / 2);
        // A large morph or a passenger leaving a door can start slightly inside the bounds.
        // Let the camera escape in that case.
        if (box.contains(a)) return to;
        var hit = box.clip(a, b);
        return hit.isPresent() ? stop(from, to, a.distanceTo(hit.get()), radius) : to;
    }

    private static Vec3 stop(Vec3 from, Vec3 to, double distance, double radius) {
        double size = from.distanceTo(to);
        if (size < 1e-5) return to;
        return from.lerp(to, Math.min(1, Math.max(0, distance - radius - .05) / size));
    }
}
