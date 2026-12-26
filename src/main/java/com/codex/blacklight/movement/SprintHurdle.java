package com.codex.blacklight.movement;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Ground-only lookahead. A distant facade never grants a wall attachment. */
final class SprintHurdle {
    private SprintHurdle() { }
    static final WallTraversal.Surface CLEAR = new WallTraversal.Surface(false,false,false,0,0,0);
    private static final WallTraversal.Surface ABORT = new WallTraversal.Surface(false,false,true,0,0,0);
    private static final double EPS = 1e-5;
    // Measured from takeoff, never from the raised feet. Include one dirt-path pixel.
    private static final double MAX_DESCENT = 3 + TerrainTraversal.GROUND_STEP;

    static WallTraversal.Surface sample(Player p, Vec3 heading) {
        double speed = TraversalSteering.approachSpeed(p, heading);
        double reach = Math.min(3, Math.max(.28, speed * 2 + .06));
        AABB body = p.getBoundingBox();
        // Scan a thin slice just above a normal step. Flat ground and fields of full
        // blocks need no per-obstacle clearance checks. Both shoulders are covered.
        double y = body.minY + Math.max(1, TerrainTraversal.stepHeight(p)) + .001;
        if (y >= body.minY + TerrainTraversal.MAX_HURDLE) return null;
        AABB band = new AABB(body.minX,y,body.minZ,body.maxX,y+.01,body.maxZ);
        AABB area = band.expandTowards(heading.scale(reach));
        if (!loaded(p, area)) return null;
        double gap = reach;
        Vec3 face = null;
        for (var shape : p.level().getBlockCollisions(p, area)) {
            for (var b : shape.toAabbs()) {
                if (b.maxY <= band.minY || b.minY >= band.maxY) continue;
                double x = enter(band.minX,band.maxX,b.minX,b.maxX,heading.x);
                double z = enter(band.minZ,band.maxZ,b.minZ,b.maxZ,heading.z);
                double at = Math.max(x,z);
                if (at < -EPS || at > gap || !Double.isFinite(at)) continue;
                double exit = Math.min(-enter(band.minX,band.maxX,b.minX,b.maxX,-heading.x),
                        -enter(band.minZ,band.maxZ,b.minZ,b.maxZ,-heading.z));
                if (exit <= at+EPS) continue;
                gap = Math.max(0,at);
                face = x > z ? new Vec3(Math.signum(heading.x),0,0) : new Vec3(0,0,Math.signum(heading.z));
            }
        }
        if (face==null || heading.dot(face)<=.70) return null;
        return plan(p, body, heading, face, gap, speed);
    }

    // Entry distance along the direction of travel. A parallel, separate axis cannot hit.
    static double enter(double min, double max, double from, double to, double delta) {
        if (delta > EPS) return (from-max)/delta;
        if (delta < -EPS) return (to-min)/delta;
        return max > from+EPS && min < to-EPS ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY;
    }

    private static WallTraversal.Surface plan(Player p, AABB body, Vec3 dir, Vec3 face, double gap, double speed) {
        var sensor = TerrainTraversal.lipSensor(body.move(dir.scale(gap)),face,body.getXsize()*.5);
        if (!p.level().noCollision(p,sensor)) return null; // tall face, leave to the near probes
        double lip = sensor.minY + collide(p, sensor, new Vec3(0,-1.70,0)).y;
        double rise = lip-body.minY;
        if (rise <= 1+EPS || rise > TerrainTraversal.MAX_HURDLE + EPS) return null;
        double alignment = dir.dot(face);
        // Leave a small clearance while the feet rise. Carry horizontal velocity along
        // the selected keys, not straight along the face normal.
        int lifts = (int)Math.ceil((rise-.01)/.50);
        double runUp = Math.max(0,gap-.08);
        double across = Math.max(.62,Math.min(1.38,speed));
        int steps = (int)Math.ceil(((1.08+body.getXsize())/alignment + gap-runUp)/across);
        Vec3 travel = dir.scale(runUp+across*steps);
        if (!loaded(p,body.expandTowards(travel))) return CLEAR;
        // Sweep the same standing box and Y-before-horizontal steps that the motor
        // will request. This also rejects overhangs, closed gates and a second wall.
        AABB end = body;
        double climb = runUp/lifts;
        for (int i=0;i<lifts+steps;i++) {
            double dy = Math.min(.50,lip+.07-end.minY);
            Vec3 move = dir.scale(i<lifts ? climb : across).add(0,dy,0);
            if (collide(p,end,move).subtract(move).lengthSqr()>1e-8) return CLEAR;
            end = end.move(move);
        }
        double height = end.minY-body.minY;
        var down = new Vec3(0,-height-MAX_DESCENT-.08,0);
        double floor = collide(p,end,down).y+height;
        double center = collide(p,end.deflate(p.getBbWidth()*.35,0,p.getBbWidth()*.35),down).y+height;
        if (Math.abs(rise-center)<.05) return null; // ordinary upper platform
        boolean descent = floor < -.51;
        if (descent) {
            // The edge of a terrace can support the heel one step above the centre.
            // A single block over a pit is insufficient: require a wide strip beyond it.
            if (floor < -MAX_DESCENT-EPS || center < -MAX_DESCENT-EPS
                    || floor-center > TerrainTraversal.GROUND_STEP+EPS
                    || !safeDescent(p,end,dir,body.minY,center)) return CLEAR;
        } else if (!TerrainTraversal.validHurdle(rise,floor,center)) return CLEAR;
        var route = new WallTraversal.Crossing(dir.x,dir.z,climb,across,steps,
                p.getX()+travel.x,p.getZ()+travel.z,body.minY+floor,descent);
        return new WallTraversal.Surface(true,true,false,-face.x,-face.z,-alignment,true,true,lip,0,true,route);
    }

    private static boolean safeDescent(Player p, AABB end, Vec3 dir, double takeoff, double center) {
        var next = end.move(dir.scale(.85));
        var area = end.minmax(next).inflate(.4,0,.4);
        if (!loaded(p,area) || !p.level().noCollision(p,end.minmax(next))) return false;
        // Sample the next step and both shoulders. A missed cast lies below the limit.
        double height = next.minY-takeoff;
        Vec3 drop = new Vec3(0,-height-MAX_DESCENT-.08,0);
        var foot = next.deflate(p.getBbWidth()*.35,0,p.getBbWidth()*.35);
        double lowest = center;
        for (int side=-1;side<=1;side++) {
            double offset = side*(p.getBbWidth()*.5+.30);
            var sample = foot.move(dir.z*offset,0,-dir.x*offset);
            double surface = collide(p,sample,drop).y+height;
            if (surface < -MAX_DESCENT-EPS || Math.abs(center-surface)>TerrainTraversal.GROUND_STEP+EPS)
                return false;
            lowest = Math.min(lowest,surface);
        }
        var bottom = BlockPos.containing(area.minX,takeoff+lowest-.01,area.minZ);
        var top = BlockPos.containing(area.maxX,area.maxY,area.maxZ);
        for (var pos : BlockPos.betweenClosed(bottom,top)) {
            var state = p.level().getBlockState(pos);
            if (state.isAir()) continue;
            if (state.getFluidState().is(FluidTags.LAVA) || state.is(BlockTags.FIRE)
                    || state.is(Blocks.MAGMA_BLOCK) || state.is(Blocks.CACTUS)
                    || state.is(Blocks.POWDER_SNOW) || state.is(Blocks.POINTED_DRIPSTONE)
                    || state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE)) return false;
        }
        return true;
    }

    static WallTraversal.Surface follow(Player p, WallTraversal wall, WallTraversal.Input input) {
        if (input==null || input.forward()<=0 || input.jump() || input.detach() || !input.sprint()
                || p.isShiftKeyDown()) return ABORT;
        var route = wall.crossing();
        // Holding forward against the rail produces a vanilla horizontal hit while
        // the feet are still rising. After the lift, any further hit is a real block.
        double rise = wall.hurdleRise(p.getY());
        if (p.horizontalCollision && rise<=.08) return ABORT;
        Vec3 heading = TraversalSteering.heading(p,input.forward(),input.sideways());
        if (heading.x*route.dx()+heading.z*route.dz()<.75) return ABORT;
        var box = p.getBoundingBox();
        var end = box.move(route.endX()-p.getX(),route.floorY()-box.minY,route.endZ()-p.getZ());
        double up = Math.max(.12,Math.min(.5,rise));
        if (!loaded(p,end) || !p.level().noCollision(p,box.expandTowards(0,up,0)) || !p.level().noCollision(p,end))
            return ABORT;
        var center = end.deflate(p.getBbWidth()*.35,0,p.getBbWidth()*.35);
        double support = route.descent() ? TerrainTraversal.GROUND_STEP+.01 : .08;
        return collide(p,center,new Vec3(0,-support,0)).y > -support+EPS ? CLEAR : ABORT;
    }

    private static Vec3 collide(Player p, AABB box, Vec3 move) {
        return Entity.collideBoundingBox(p,move,box,p.level(),List.of());
    }

    private static boolean loaded(Player p, AABB box) {
        return p.level().hasChunksAt(BlockPos.containing(box.minX,box.minY,box.minZ),
                BlockPos.containing(box.maxX,box.maxY,box.maxZ));
    }
}
