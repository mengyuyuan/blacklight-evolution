package com.codex.blacklight.movement;

import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Collision probes shared by terrain animation and wall entry; never moves the player. */
public final class TerrainTraversal {
    private TerrainTraversal() { }

    /** Continue an existing sprint motor over a short downward terrain step. */
    public static boolean sprintSupported(Player player) {
        if (player.onGround() || WaterRunning.onSurface(player)) return true;
        if (player.isFallFlying() || player.getAbilities().flying || player.isNoGravity()
                || player.isInWater() || player.isInLava()) return false;
        var state = com.codex.blacklight.registry.ModAttachments.getData(player, com.codex.blacklight.registry.ModAttachments.MOVEMENT_STATE);
        if (state.jumpHeld() || state.sprintDrive(player.tickCount).horizontalDistanceSqr() <= 1.0e-8) return false;
        double downward = player.getDeltaMovement().y;
        return downward <= .035 && downward >= -.5 && supportBelow(player, 1.05);
    }

    // Dirt paths and farmland sit one pixel below the surrounding full blocks.
    static final double GROUND_STEP = 1 + 1.0 / 16;
    static final double MAX_HURDLE = GROUND_STEP + .5;

    /** Largest terrain drop a sprint follows down instead of launching off it. */
    public static final double STAIR_FOLLOW = 1.05, STAIR_FOLLOW_MAX = 2.05;
    public static double stairReach(double horizontalSpeed) {
        return com.codex.blacklight.util.MathCompat.clamp(horizontalSpeed + 1.25, STAIR_FOLLOW, STAIR_FOLLOW_MAX);
    }
    /**
     * Distance to drop a sprinting player onto the step just below, or 0. At sprint speed a
     * stair run outpaces gravity, so the body sails off the steps and plays a fall. Vertical
     * collision resolves before horizontal travel, so the body can still report ground while
     * already hanging over the next step. Only bodies at most one tick away from real ground
     * contact qualify: jumps, cliffs and falls that merely pass near a ledge are never pulled.
     */
    public static double stairFollow(Player player, boolean jumpHeld, int airTicks) {
        if (airTicks > 1 || jumpHeld) return 0;
        if (player.isFallFlying() || player.getAbilities().flying || player.isNoGravity()
                || player.isPassenger() || player.isInWater() || player.isInLava()) return 0;
        double vertical = player.getDeltaMovement().y;
        if (vertical > .035 || vertical < -.5) return 0;
        // The step is found only after the body has already moved out over it, so a
        // faster sprint sits higher above the next stair. Real drops beyond this fall.
        double reach = stairReach(player.getDeltaMovement().horizontalDistance());
        Vec3 resolved = Entity.collideBoundingBox(player, new Vec3(0, -reach, 0),
                player.getBoundingBox(), player.level(), List.of());
        double drop = -resolved.y;
        return drop > 1.0e-3 && drop < reach - 1.0e-5 ? drop : 0;
    }

    public static boolean supportBelow(Player player, double distance) {
        Vec3 resolved = Entity.collideBoundingBox(player, new Vec3(0, -distance, 0),
                player.getBoundingBox(), player.level(), List.of());
        return resolved.y > -distance + 1.0e-5;
    }

    public static boolean canStepPast(Player player, Vec3 direction, double distance) {
        return canStepPast(player, direction, distance, direction);
    }

    static boolean canStepPast(Player player, Vec3 direction, double distance, Vec3 intoFace) {
        if (!player.onGround()) {
            double vertical = player.getDeltaMovement().y;
            if (vertical > 0 || vertical < -.5 || !supportBelow(player, .08)) return false;
        }
        double height = stepHeight(player);
        var box = player.getBoundingBox();
        Vec3 up = Entity.collideBoundingBox(player, new Vec3(0, height, 0), box, player.level(), List.of());
        Vec3 across = direction.scale(distance).multiply(1, 0, 1);
        Vec3 raised = Entity.collideBoundingBox(player, across, box.move(0, up.y, 0), player.level(), List.of());
        if (raised.subtract(across).lengthSqr() < 1.0e-8) return true;
        // At sprint speed the next riser can clip even a successful first step.
        Vec3 flat = Entity.collideBoundingBox(player, across, box, player.level(), List.of());
        // Stepping sideways along a tall face must not cancel an intended wall run.
        return raised.subtract(flat).dot(intoFace) > 1.0e-5;
    }

    public static boolean centerSupported(Player player) {
        var box = player.getBoundingBox().deflate(player.getBbWidth() * .3, 0, player.getBbWidth() * .3);
        return Entity.collideBoundingBox(player, new Vec3(0, -.12, 0), box,
                player.level(), List.of()).y > -.12 + 1.0e-5;
    }

    /** Use the same effective step as the loader's Entity collision solver. */
    static double stepHeight(Player player) {
        return player.getStepHeight();
    }

    // Full shoulder width across the obstacle but only a thin strip into the
    // face. The height is measured with a foot probe. Headroom is swept below.
    static AABB lipSensor(AABB box, Vec3 into, double distance) {
        var face=box.move(into.scale(distance+.065));
        double dx=Math.abs(into.x)*Math.max(0,box.getXsize()*.5-.04);
        double dz=Math.abs(into.z)*Math.max(0,box.getZsize()*.5-.04);
        return new AABB(face.minX+dx,box.minY+1.68,face.minZ+dz,
                face.maxX-dx,box.minY+1.72,face.maxZ-dz);
    }

    static boolean validHurdle(double rise,double floor,double center) {
        // A fence can border a one-block higher path. Its far side still
        // needs stable footing below the lip, and the same drop limit.
        return rise>=.88 && rise<=MAX_HURDLE+1e-5 && floor>=-.51 && floor<=Math.min(GROUND_STEP+1e-5,rise-.05)
                && Math.abs(floor-center)<.06;
    }

    /** Find a reachable top in front of the body; no teleport or collision bypass. */
    public static double ledgeHeight(Player player, Vec3 into, double distance, double rise, double drop) {
        return ledgeHeight(player, player.getBoundingBox(), into, distance, rise, drop);
    }

    /** Check the same outward arc the controller will attempt before committing to a vault. */
    public static double vaultLanding(Player player, Vec3 into) {
        AABB start = player.getBoundingBox(), box = start;
        Vec3 impulse = into.scale(-WallTraversal.VAULT_OUT).add(0, WallTraversal.VAULT_UP, 0);
        for (int tick = 0; tick < WallTraversal.VAULT_OUT_TICKS; tick++) {
            box = box.move(Entity.collideBoundingBox(player, impulse, box, player.level(), List.of()));
        }
        double outward = start.getCenter().subtract(box.getCenter()).dot(into);
        double clearance = player.getBbHeight() + 1.05;
        double rise = Math.max(0, start.minY + clearance - box.minY);
        double top = ledgeHeight(player, box, into, outward, rise, clearance);
        return top > start.minY + .1 ? top : Double.NaN;
    }

    private static double ledgeHeight(Player player, AABB box, Vec3 into, double distance, double rise, double drop) {
        Vec3 up = Entity.collideBoundingBox(player, new Vec3(0, rise, 0), box, player.level(), List.of());
        Vec3 across = into.scale(distance).multiply(1, 0, 1);
        var raised = box.move(0, up.y, 0);
        Vec3 resolved = Entity.collideBoundingBox(player, across, raised, player.level(), List.of());
        if (resolved.subtract(across).lengthSqr() > 1.0e-8) return Double.NaN;
        var landing = raised.move(across).deflate(player.getBbWidth() * .3, 0, player.getBbWidth() * .3);
        double down = Entity.collideBoundingBox(player, new Vec3(0, -drop, 0), landing,
                player.level(), List.of()).y;
        return down > -drop + 1.0e-5 ? raised.minY + down : Double.NaN;
    }
}
