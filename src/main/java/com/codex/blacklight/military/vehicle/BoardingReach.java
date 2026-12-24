package com.codex.blacklight.military.vehicle;

import com.codex.blacklight.entity.BlackwatchHelicopter;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.military.aircraft.HelicopterSkinContact;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/** Exterior contact for the grab key only. No changes to attacks or vanilla item reach. */
public final class BoardingReach {
    public static final double REACH = 4.25;
    private BoardingReach() {}

    public static Vec3 surface(Entity rider, Entity vehicle) {
        if (rider == null || vehicle == null || rider.level() != vehicle.level() || vehicle.isRemoved()
                || rider.distanceToSqr(vehicle) > 12 * 12) return null;
        Vec3 eye = rider.getEyePosition();
        Vec3 point;
        if (vehicle instanceof MilitaryVehicle ground) {
            var body = ground.definition();
            Vec3 local = BoardingContact.local(ground, eye);
            // Exclude the projecting barrel. Standing beside a muzzle alone
            // cannot pull the player several extra blocks to the vehicle.
            point = BoardingContact.world(ground, chassis(local, body.width(), body.height(), body.length()));
        } else if (vehicle instanceof BlackwatchHelicopter air) {
            // Posed fuselage, skid, wing or tail. The spinning rotor is excluded.
            point = HelicopterSkinContact.closestPoint(air, eye);
        } else return null;
        return within(point.subtract(eye)) && BoardingContact.visible(rider, eye, point) ? point : null;
    }

    static Vec3 chassis(Vec3 local, double width, double height, double length) {
        return new Vec3(Math.max(-width / 2, Math.min(width / 2, local.x)),
                Math.max(0, Math.min(height, local.y)),
                Math.max(-length / 2, Math.min(length / 2, local.z)));
    }

    static boolean within(Vec3 delta) {
        return delta.lengthSqr() <= REACH * REACH + 1.e-6;
    }

    /** Prefer the panel facing the crosshair, then the nearer vehicle.
     * At arm's length a glancing approach still catches a large flank. */
    public static double score(Vec3 direction, Vec3 panel, Vec3 center) {
        if (!within(panel)) return Double.POSITIVE_INFINITY;
        double distance = panel.length();
        double alignment = Math.max(direction.dot(panel.normalize()), direction.dot(center.normalize()));
        double minimum = distance <= .8 ? -.12 : distance <= 1.75 ? .12 : distance <= 2.75 ? .56 : .86;
        if (alignment < minimum) return Double.POSITIVE_INFINITY;
        return distance + (1 - alignment) * 2.65;
    }
}
