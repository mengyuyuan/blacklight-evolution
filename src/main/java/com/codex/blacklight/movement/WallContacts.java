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
        Vec3 look=TraversalSteering.forward(player);
        Vec3 into=wall.attached() ? new Vec3(-wall.normalX(),0,-wall.normalZ()) : look;
        double probeReach = wall.attached()
                ? Math.max(MovementTuningSettings.wallDetectDistance(), player.getBbWidth() * 0.5 + 0.68)
                : MovementTuningSettings.wallDetectDistance();
        BlockHitResult torso=hit(player,into,.78,probeReach),lower=hit(player,into,.16,probeReach);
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
        if (input!=null && input.forward()>0 && input.sprint() && !input.detach() && !input.jump()
                && !wall.attached() && (torso!=null || player.horizontalCollision) && player.onGround()
                && !player.isShiftKeyDown() && com.codex.blacklight.power.UtilityPowerSystem.parkourAllowed(player)) {
            var crossing=hurdle(player,look,torso);
            if (crossing!=null) return crossing;
        }
        // Let vanilla step over a ledge before treating it as a wall. Both sides
        // must make this decision, otherwise one frame switches RUN to CLIMB.
        if (!wall.attached() && torso != null && TerrainTraversal.canStepPast(player, into,
                Math.max(.72, player.getDeltaMovement().horizontalDistance()),
                Vec3.atLowerCornerOf(torso.getDirection().getOpposite().getNormal()))) {
            torso = null;
            lower = null;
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
    private static WallTraversal.Surface hurdle(Player player, Vec3 look, BlockHitResult torso) {
        // A thin post can block one shoulder while both centre rays see open air.
        // Only probe the full width on a real collision; flat sprinting stays cheap.
        Vec3 inward;
        double distance;
        if (player.horizontalCollision) {
            inward=Math.abs(look.x)>Math.abs(look.z) ? new Vec3(Math.signum(look.x),0,0)
                    : new Vec3(0,0,Math.signum(look.z));
            distance=TerrainTraversal.obstacleDistance(player,inward);
            if (!Double.isFinite(distance) && torso!=null) {
                inward=Vec3.atLowerCornerOf(torso.getDirection().getOpposite().getNormal());
                distance=TerrainTraversal.obstacleDistance(player,inward);
            }
        } else {
            inward=Vec3.atLowerCornerOf(torso.getDirection().getOpposite().getNormal());
            distance=torso.getLocation().subtract(player.position()).dot(inward);
        }
        double alignment=look.dot(inward);
        if (!(alignment>.70 && distance>0 && distance<=player.getBbWidth()*.5+.28)) return null;
        double lip=TerrainTraversal.hurdleTop(player,inward,distance);
        if (lip==TerrainTraversal.BLOCKED_HURDLE)
            return new WallTraversal.Surface(false,false,false,0,0,0);
        return Double.isFinite(lip) ? new WallTraversal.Surface(true,true,false,
                -inward.x,-inward.z,-alignment,true,true,lip,0,true) : null;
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
    private static BlockHitResult hit(Player player, Vec3 direction, double height) {
        return hit(player, direction, height, MovementTuningSettings.wallDetectDistance());
    }
    private static BlockHitResult hit(Player player, Vec3 direction, double height, double reach) {
        Vec3 start=player.position().add(0,height,0);
        BlockHitResult hit=player.level().clip(new ClipContext(start,start.add(direction.scale(reach)),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,player));
        return hit.getType()==HitResult.Type.BLOCK && hit.getDirection().getAxis()!=Direction.Axis.Y?hit:null;
    }
}
