package com.codex.blacklight.movement;

import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Identical collision probes on authority and prediction; no client-only dependencies. */
public final class WallContacts {
    private static final double[] CLEARANCE_STEPS = {0.15, 0.30, 0.46, 0.60};
    private static final double[] UPPER_HEIGHTS = {1.65, 2.25};
    private WallContacts() { }
    public static WallTraversal.Surface sample(Player player, WallTraversal wall) {
        return sample(player,wall,null);
    }
    public static WallTraversal.Surface sample(Player player, WallTraversal wall, WallTraversal.Input input) {
        boolean running = input != null && input.forward()>0 && input.sprint() && !input.detach();
        if (wall.crossing()!=null) return SprintHurdle.follow(player, wall, input);
        // Briefly losing onGround on the downhill side of a step does not make
        // the opposite curb a climb. Deliberate jumps and free fall remain airborne.
        boolean terrain = player.onGround() || running && !wall.attached() && !input.jump()
                && TerrainTraversal.sprintSupported(player);
        Vec3 look=running && !wall.attached() && terrain
                ? TraversalSteering.heading(player, input.forward(), input.sideways())
                : TraversalSteering.forward(player);
        Vec3 into=wall.attached() ? new Vec3(-wall.normalX(),0,-wall.normalZ()) : look;
        double probeReach = wall.attached()
                ? Math.max(MovementTuningSettings.wallDetectDistance(), player.getBbWidth() * 0.5 + 0.68)
                : MovementTuningSettings.wallDetectDistance();
        BlockHitResult torso=hit(player,into,.78,probeReach);
        // An unattached player needs a torso contact to latch. Do not cast a spare shin
        // ray or test foot support on every empty stretch of ground.
        BlockHitResult lower=wall.attached() ? hit(player,into,.16,probeReach) : null;
        // At an inside corner, use the real perpendicular face ahead of the moving shoulder.
        // Both probes must hit that wall so a post, single slab or missing ledge cannot latch.
        if (wall.canTurn(input) && !player.onGround() && !player.isShiftKeyDown()) {
            Vec3 tangent=new Vec3(wall.normalZ()*input.sideways(),0,-wall.normalX()*input.sideways());
            double reach=player.getBbWidth()*.5+.24;
            var side=hit(player,tangent,.84,reach);
            if(side!=null){
                var sideNormal=Vec3.atLowerCornerOf(side.getDirection().getNormal());
                var shin=hit(player,tangent,.24,reach);
                if(shin!=null && shin.getDirection()==side.getDirection() && sideNormal.dot(tangent)<-.96
                        && Math.abs(sideNormal.dot(into))<.1 && player.level().noCollision(player,player.getBoundingBox().move(0,.12,0))) {
                    into=tangent;
                    torso=side;
                    lower=shin;
                }
            }
        }
        if (!wall.attached()) {
            // A lone cube can have a perfectly good landing behind it. Ordinary stepping
            // must win before either a vault or a climb considers that landing.
            if (torso!=null && TerrainTraversal.canStepPast(player, into,
                    Math.max(.72, player.getDeltaMovement().horizontalDistance()),
                    Vec3.atLowerCornerOf(torso.getDirection().getOpposite().getNormal()))) {
                return SprintHurdle.CLEAR;
            }
            if (running && player.onGround() && !input.jump() && !player.isShiftKeyDown()
                    && com.codex.blacklight.power.UtilityPowerSystem.parkourAllowed(player)) {
                var crossing = SprintHurdle.sample(player, look);
                if (crossing != null) return crossing;
            }
            if (torso==null) return SprintHurdle.CLEAR;
            // A blocked step under a low canopy is not a facade. Do not turn it into a
            // wall climb when the head has insufficient space for the ordinary step.
            double step = Math.max(1, TerrainTraversal.stepHeight(player));
            if (terrain && hit(player,into,step+.001,probeReach)==null) return SprintHurdle.CLEAR;
        }
        // A fast upward leap can cross both original probes in one tick. Sweep
        // below the feet by the previous ascent so the roof edge is not skipped.
        if(torso==null && lower==null && wall.attached() && player.getDeltaMovement().y>0) {
            double ascent=Math.min(1.5,player.getDeltaMovement().y);
            for(double height=-.15;height>=-ascent-.15;height-=.20) {
                lower=hit(player,into,height,probeReach);
                if(lower!=null)break;
            }
        }
        BlockHitResult contact=torso!=null?torso:lower;
        Vec3 normal=contact==null?Vec3.ZERO:Vec3.atLowerCornerOf(contact.getDirection().getNormal());
        // Initial latching needs actual proximity, not a long ray through empty air.
        if (!wall.attached() && torso!=null && torso.getLocation().subtract(player.position()).horizontalDistance()>player.getBbWidth()*.5+.22) torso=null;
        boolean ceiling=!player.level().noCollision(player,player.getBoundingBox().move(0,.12,0));
        double overhangOutward = wall.attached() && contact != null
                ? facadeClearance(player, into, normal, ceiling, probeReach) : 0.0;
        double ledgeY = Double.NaN;
        if (ceiling && wall.needsVaultProbe()) {
            ledgeY = TerrainTraversal.vaultLanding(player, into);
        } else if (wall.attached() || player.onGround() && torso != null && com.codex.blacklight.power.UtilityPowerSystem.parkourAllowed(player)) {
            Vec3 inward = wall.attached() ? into : normal.scale(-1);
            double distance = Math.max(.72, contact == null ? 0
                    : contact.getLocation().subtract(player.position()).horizontalDistance() + player.getBbWidth() * .5 + .10);
            double rise = wall.attached() ? .85 : 2.05;
            ledgeY = TerrainTraversal.ledgeHeight(player, inward, distance, rise,
                    rise + (wall.attached() ? 1.5 : .05));
        }
        return new WallTraversal.Surface(torso!=null,lower!=null,ceiling,normal.x,normal.z,look.dot(normal),
                player.onGround(), TerrainTraversal.centerSupported(player), ledgeY, overhangOutward);
    }
    private static double facadeClearance(Player player, Vec3 into, Vec3 normal, boolean ceiling, double probeReach) {
        var level = player.level();
        var box = player.getBoundingBox();
        double out = 0.0;
        double probeDy = ceiling ? 0.25 : 0.75;
        boolean aheadBlocked = ceiling || !level.noCollision(player, box.move(0, probeDy, 0));
        if (aheadBlocked) {
            for (double step : CLEARANCE_STEPS) {
                if (level.noCollision(player, box.move(normal.x * step, 0, normal.z * step))
                        && level.noCollision(player, box.move(normal.x * step, probeDy, normal.z * step))) {
                    out = step;
                    break;
                }
            }
        }
        for (double h : UPPER_HEIGHTS) {
            BlockHitResult upper = hit(player, into, h, probeReach);
            if (upper == null) continue;
            Vec3 upperNormal = Vec3.atLowerCornerOf(upper.getDirection().getNormal());
            if (upperNormal.dot(normal) <= 0.5) continue;
            double upperDist = upper.getLocation().subtract(player.position()).horizontalDistance();
            // Apply the safety margin only to a protrusion, never to a flush wall.
            double intrusion = player.getBbWidth() * 0.5 - upperDist;
            if (intrusion <= 1e-5) continue;
            double needed = intrusion + 0.05;
            // A ray starting inside a deep overhang can report a near-zero distance.
            // Keep the stall timer running unless moving out actually clears the ascent.
            if (needed > out && needed <= 0.60
                    && level.noCollision(player, box.move(normal.x * needed, 0, normal.z * needed))
                    && level.noCollision(player, box.move(normal.x * needed, probeDy, normal.z * needed))) {
                out = needed;
            }
        }
        if (out == 0.0) {
            Vec3 vel = player.getDeltaMovement();
            double lat = vel.x * normal.z - vel.z * normal.x;
            if (Math.abs(lat) > 0.04) {
                double dir = Math.signum(lat) * 0.45;
                double tx = normal.z * dir, tz = -normal.x * dir;
                if (!level.noCollision(player, box.move(tx, 0, tz))) {
                    for (double step : CLEARANCE_STEPS) {
                        if (level.noCollision(player, box.move(normal.x * step, 0, normal.z * step))
                                && level.noCollision(player, box.move(normal.x * step + tx, 0, normal.z * step + tz))) {
                            out = step;
                            break;
                        }
                    }
                }
            }
        }
        return out;
    }
    /**
     * End the final ground stride inside the regular latch window. Only a flush,
     * tall face can shorten the stride. A rail, a branch or a second stair cannot.
     * Recheck contact next tick, so turning away still cancels the wall run.
     */
    static Vec3 approachWall(Player player, Vec3 motion) {
        if (!player.onGround() || player.horizontalCollision || player.isShiftKeyDown()
                || motion.lengthSqr()<.04 || player.getDeltaMovement().y>.035
                || TerrainTraversal.stepHeight(player)>=1.65) return motion;
        double speed=motion.length();
        Vec3 dir=motion.scale(1/speed);
        double half=player.getBbWidth()*.5;
        double reach=Math.min(3.5,speed+half*1.43+.12);
        if (!player.level().hasChunkAt(net.minecraft.core.BlockPos.containing(
                player.position().add(dir.scale(reach))))) return motion;
        var high=hit(player,dir,1.65,reach);
        if (high==null) return motion;
        Vec3 inward=Vec3.atLowerCornerOf(high.getDirection().getOpposite().getNormal());
        double alignment=dir.dot(inward);
        if (alignment<.70) return motion;
        double extent=half/alignment;
        double gap=high.getLocation().subtract(player.position()).dot(dir)-extent;
        double latch=Math.min(half+.22,MovementTuningSettings.wallDetectDistance());
        double margin=Math.min(.12,latch-extent-.012);
        if (margin<=.005 || gap<=margin || gap-margin>=speed || WingFlightSystem.eligible(player))
            return motion;
        var low=hit(player,dir,.78,reach);
        if (low==null || low.getDirection()!=high.getDirection()
                || Math.abs(low.getLocation().subtract(high.getLocation()).dot(inward))>.02) return motion;
        return dir.scale(gap-margin);
    }

    private static BlockHitResult hit(Player player, Vec3 direction, double height, double reach) {
        Vec3 start=player.position().add(0,height,0);
        BlockHitResult hit=player.level().clip(new ClipContext(start,start.add(direction.scale(reach)),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,player));
        return hit.getType()==HitResult.Type.BLOCK && hit.getDirection().getAxis()!=Direction.Axis.Y?hit:null;
    }
}
