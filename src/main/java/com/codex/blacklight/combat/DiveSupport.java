package com.codex.blacklight.combat;

import com.codex.blacklight.entity.BlackwatchHelicopter;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.entity.VehicleHullPart;
import com.codex.blacklight.military.aircraft.HelicopterSkinContact;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** A floor made of entities stops vanilla movement but is absent from the
 * block-only terrain probe. Resolve it at the feet, independently of aim,
 * ownership and attack permissions. Only the server can commit a landing. */
final class DiveSupport {
    private DiveSupport() {}

    // Two 1/16 collision cells cover a rasterized deck and a small pose change
    // between client and server. Without a ground flag require actual contact.
    private static final double DECK_SLOP = .125;
    private static final double EPS = 1e-5;

    static boolean probe(boolean grounded, double previousY, double y) {
        // Do not enumerate entities along a high-altitude flight. A stopped
        // descent can also be on a moving deck that lost its ground flag.
        return grounded || Math.abs(previousY - y) <= EPS;
    }

    private static AABB sole(AABB body, double margin) {
        return new AABB(body.minX, body.minY - margin - EPS, body.minZ,
                body.maxX, body.minY + margin + .25, body.maxZ);
    }

    // The aircraft's root envelope ends at +3.75, but the fixed hub can
    // support a player at +4.0625. Search down through the rotor clearance
    // (+5.8), then give the walk solver ONLY the original thin foot slab.
    static AABB candidates(AABB sole) {
        return sole.expandTowards(0,-2.125,0);
    }

    static Entity platform(ServerPlayer player) {
        AABB body = player.getBoundingBox();
        double margin = player.onGround() ? DECK_SLOP : EPS;
        AABB query = sole(body, margin);
        Entity floor = null;
        double top = Double.NEGATIVE_INFINITY;
        for (Entity other : player.level().getEntities(player, candidates(query),
                EntitySelector.NO_SPECTATORS.and(player::canCollideWith))) {
            if (player.isPassengerOfSameVehicle(other) || ThrownContact.swept(player,other)) continue;
            Entity hull = other instanceof VehicleHullPart part ? part.getParent() : other;
            if (hull == floor || hull.isRemoved()) continue;
            // Use the same narrow, posed walk surfaces as the movement solver.
            // Spinning blades and the empty corners of the aircraft are not floors.
            VoxelShape shape = hull instanceof BlackwatchHelicopter craft
                    ? HelicopterSkinContact.walkingShape(craft,query)
                    : hull instanceof MilitaryVehicle vehicle ? vehicle.contactCollisionShape(query)
                    : Shapes.create(hull.getBoundingBox());
            double y = top(body, shape, margin);
            if (y > top) {
                top = y;
                floor = hull;
            }
        }
        return floor;
    }

    /** A downward clip rejects vertical sides, the underside of a panel, and
     * a nearby vehicle that the player is merely looking at. */
    static double top(AABB body, VoxelShape shape, double margin) {
        if (shape.isEmpty()) return Double.NEGATIVE_INFINITY;
        double lift = margin + EPS;
        double step = shape.collide(Direction.Axis.Y, body.move(0,lift,0), -2*lift);
        return step > -2*lift + EPS*.5 ? body.minY + lift + step : Double.NEGATIVE_INFINITY;
    }

    /** A vanilla 0.08-block recovery step cannot see the root below the
     * hub. Revalidate the physical panel every tick, without snapping the
     * player to it or carrying them with a departing aircraft. */
    static boolean onHub(ServerPlayer player, Entity deck) {
        if (!(deck instanceof BlackwatchHelicopter craft) || craft.isRemoved()
                || !player.onGround() || !player.canCollideWith(craft)) return false;
        var body = player.getBoundingBox();
        if (body.minY <= craft.getBoundingBox().maxY) return false;
        var surface = HelicopterSkinContact.walkingShape(craft,sole(body,EPS));
        return Double.isFinite(top(body,surface,EPS));
    }

    static Vec3 contact(ServerPlayer player, Entity hull) {
        if (!ExplicitTarget.mechanical(hull) || !ExplicitTarget.selectable(player,hull)) return null;
        var feet = player.position();
        double radius = player.getBbWidth() * .5;
        var point = HullImpact.footing(ExplicitTarget.hullBoxes(hull), feet, radius);
        if (point != null) return point;
        // Square footprint corners and an upward moving plate can miss the
        // inscribed circle. A real collision was already proven above.
        point = ExplicitTarget.hullPoint(feet,hull);
        return nearFoot(feet, point, radius) ? point : null;
    }

    static boolean nearFoot(Vec3 feet, Vec3 point, double radius) {
        return point != null && Math.abs(point.y-feet.y) <= 2*DECK_SLOP
                && Math.abs(point.x-feet.x) <= radius + DECK_SLOP
                && Math.abs(point.z-feet.z) <= radius + DECK_SLOP;
    }
}
