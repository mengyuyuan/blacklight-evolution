package com.codex.blacklight.military.vehicle;

import com.codex.blacklight.entity.MilitaryVehicle;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * A time slice may end between two turn envelopes or two one-block sweeps.
 * No level, chunk, block state or vehicle reference is retained between ticks.
 * The live chassis checks each move again before applying it.
 */
final class VehicleRouteSearch {
    static final long SLICE_NS = 3_000_000L;
    private static final int ROAD_STEP = 2;
    private static final int RADIUS = VehicleWorkBudget.SEARCH_RADIUS / ROAD_STEP;
    private static final int[] DX = {0,1,1,1,0,-1,-1,-1}, DZ = {1,1,0,-1,-1,-1,0,1};
    private record Node(int x, int z, int y, int heading, double cost, double estimate, Node parent, Vec3 position) {}
    private record Cell(int x, int z, int y, int heading) {}
    private final PriorityQueue<Node> queue = new PriorityQueue<>(Comparator.comparingDouble(Node::estimate)
            .thenComparingDouble(Node::cost));
    private final Map<Cell,Double> best = new HashMap<>();
    private final Map<Vec3,Boolean> clearTurns = new HashMap<>();
    private final Vec3 start, goal, destination;
    private final float yaw, turret, pitch;
    private final VehicleDefinition definition;
    private final VehicleHullShape shape;
    private final boolean docking;
    private int visited, nextHeading;
    private Node node;
    private Edge edge;
    private boolean finishing;
    private List<Vec3> route;

    VehicleRouteSearch(MilitaryVehicle vehicle, Vec3 destination, boolean docking) {
        this.destination = destination;
        this.docking = docking;
        start = vehicle.position();
        yaw = vehicle.getYRot();
        turret = vehicle.turretYaw();
        pitch = vehicle.gunPitch();
        definition = vehicle.definition();
        shape = VehicleHullShape.from(definition, turret, pitch);
        Vec3 direction = destination.subtract(start);
        double horizontal = direction.horizontalDistance();
        goal = horizontal > 88 ? start.add(direction.scale(88 / horizontal)) : destination;
        int heading = Math.floorMod(Math.round(yaw / 45), 8);
        node = new Node(0, 0, Mth.floor(start.y * 2), heading, 0, start.distanceTo(goal), null, start);
        visited = 1;
        best.put(new Cell(0, 0, node.y, heading), 0D);
        // Test the straight road once. Even an open road otherwise expands eight
        // full turning sweeps per grid point. A failed shortcut falls back to A*.
        finishing = true;
        edge = new Edge(start, goal, yaw);
    }

    boolean matches(MilitaryVehicle vehicle, Vec3 target, boolean exact) {
        return exact == docking && destination.distanceToSqr(target) <= (docking ? 1e-8 : 4)
                && vehicle.position().distanceToSqr(start) <= 1e-8 && vehicle.definition() == definition
                && Math.abs(Mth.wrapDegrees(yaw - vehicle.getYRot())) < .001F
                && Math.abs(turret - vehicle.turretYaw()) < .001F && Math.abs(pitch - vehicle.gunPitch()) < .001F;
    }

    int visited() { return visited; }

    /** Null means suspended, an empty route means exhausted. */
    List<Vec3> advance(MilitaryVehicle vehicle, long deadline) {
        do {
            if (edge != null) {
                if (!edge.step(vehicle)) continue;
                if (edge.at != null) acceptEdge(edge.at);
                edge = null;
                finishing = false;
                if (route != null) return route;
            } else if (nextHeading < 8) {
                int nx = node.x + DX[nextHeading], nz = node.z + DZ[nextHeading];
                nextHeading++;
                if (nx * nx + nz * nz > RADIUS * RADIUS) continue;
                var candidate = new Vec3(start.x + nx * ROAD_STEP, node.position.y, start.z + nz * ROAD_STEP);
                edge = new Edge(node.position, candidate, node.parent == null ? yaw : node.heading * 45);
            } else {
                if (queue.isEmpty() || visited >= VehicleWorkBudget.MAX_NODES) return List.of();
                Node candidate = queue.poll();
                var cell = new Cell(candidate.x, candidate.z, candidate.y, candidate.heading);
                if (candidate.cost > best.getOrDefault(cell, Double.POSITIVE_INFINITY)) continue;
                // When every heading was proven clear at this exact point, another
                // arrival angle can never open a previously unreachable exit.
                if (Boolean.TRUE.equals(clearTurns.get(candidate.position))) continue;
                visited++;
                node = candidate;
                nextHeading = 0;
                if (node.position.distanceToSqr(goal) <= 16) {
                    if (node.position.distanceToSqr(goal) <= 1e-8) return finish(node.position);
                    finishing = true;
                    edge = new Edge(node.position, goal, node.heading * 45);
                }
            }
        } while (System.nanoTime() - deadline < 0);
        return null;
    }

    private void acceptEdge(Vec3 at) {
        if (finishing) {
            if (!docking || !goal.equals(destination) || at.distanceToSqr(goal) <= 1e-8) route = finish(at);
            return;
        }
        int heading = nextHeading - 1;
        double cost = node.cost + node.position.distanceTo(at) + Math.abs(Mth.wrapDegrees((heading-node.heading)*45))*.02;
        var key = new Cell(node.x + DX[heading], node.z + DZ[heading], Mth.floor(at.y*2), heading);
        if (cost >= best.getOrDefault(key, Double.POSITIVE_INFINITY)) return;
        best.put(key, cost);
        queue.add(new Node(key.x, key.z, key.y, heading, cost, cost + at.distanceTo(goal), node, at));
    }

    private List<Vec3> finish(Vec3 end) {
        var points = new ArrayDeque<Vec3>();
        for (Node current = node; current.parent != null; current = current.parent) points.addFirst(current.position);
        if (points.isEmpty() || node.position.distanceToSqr(end) > 1e-8) points.add(end);
        return List.copyOf(points);
    }

    private final class Edge {
        final Vec3 from, delta;
        final float heading;
        final int steps;
        List<VehicleHullShape.Bounds> turn = List.of();
        int turnIndex, step;
        float oldYaw, turnEnd;
        Vec3 at;

        Edge(Vec3 from, Vec3 to, float oldYaw) {
            this.from = at = from;
            delta = to.subtract(from);
            heading = delta.horizontalDistanceSqr() < 1e-10 ? oldYaw : (float)Math.toDegrees(Math.atan2(delta.x, delta.z));
            steps = Math.max(1, (int)Math.ceil(delta.horizontalDistance()));
            float change = Mth.wrapDegrees(heading - oldYaw);
            if (Math.abs(change) > .001F) {
                turnIndex = -1;
                this.oldYaw = oldYaw;
                this.turnEnd = oldYaw + change;
            }
        }

        boolean step(MilitaryVehicle vehicle) {
            if (turnIndex < 0) {
                if (clearTurns.computeIfAbsent(from, p -> canRotateHere(vehicle, p))) {
                    turnIndex = 0;
                    return false;
                }
                // A turn may still fit when only part of a full circle is open.
                turn = shape.sweepRotation(local(from), oldYaw, turnEnd);
                var all = turn.get(0);
                for (int n = 1; n < turn.size(); n++) all = all.union(turn.get(n));
                if (VehicleKinematics.checkEnvelope(vehicle, all) == VehicleKinematics.StopReason.NONE) {
                    turnIndex = turn.size();
                } else {
                    // Test the final orientation first before sampling a blocked turn.
                    turnIndex = 0;
                    if (VehicleKinematics.checkEnvelope(vehicle, turn.get(turn.size()-1)) != VehicleKinematics.StopReason.NONE) {
                        at = null;
                        return true;
                    }
                }
                return false;
            }
            if (turnIndex < turn.size()) {
                if (VehicleKinematics.checkEnvelope(vehicle, turn.get(turnIndex++)) == VehicleKinematics.StopReason.NONE) return false;
                at = null;
                return true;
            }
            double t = (double)++step / steps;
            double x = from.x + delta.x * t, z = from.z + delta.z * t;
            double y = ground(vehicle, x, at.y, z, heading);
            if (!Double.isFinite(y)) { at = null; return true; }
            var next = new Vec3(x, y, z);
            var bend = y > at.y ? new Vec3(at.x, y, at.z) : new Vec3(x, at.y, z);
            if (VehicleKinematics.clearTranslation(vehicle, shape, at, bend, heading) != VehicleKinematics.StopReason.NONE
                    || VehicleKinematics.clearTranslation(vehicle, shape, bend, next, heading) != VehicleKinematics.StopReason.NONE) {
                at = null;
                return true;
            }
            at = next;
            return step == steps;
        }
    }

    private boolean canRotateHere(MilitaryVehicle vehicle, Vec3 p) {
        var bounds = shape.bounds(local(p), 0);
        // A corner arc is at most .125 blocks in sweepRotation. Growing by a
        // full arc length also contains its conservative horizontal margin.
        double r = shape.radius() + .126;
        var circle = new VehicleHullShape.Bounds(p.x-r,bounds.minY(),p.z-r,p.x+r,bounds.maxY(),p.z+r);
        return VehicleKinematics.checkEnvelope(vehicle, circle) == VehicleKinematics.StopReason.NONE;
    }

    private static double ground(MilitaryVehicle vehicle,double x,double y,double z,float yaw){
        var level=(ServerLevel)vehicle.level();var view=new RoadView(level);double min=Double.POSITIVE_INFINITY,max=Double.NEGATIVE_INFINITY;
        double angle=Math.toRadians(yaw),sin=Math.sin(angle),cos=Math.cos(angle);
        for(double dx:new double[]{-vehicle.definition().width()/2+1e-5,0,vehicle.definition().width()/2-1e-5})
            for(double dz:new double[]{-vehicle.definition().length()/2+1e-5,0,vehicle.definition().length()/2-1e-5}){
                double px=x+dx*cos+dz*sin,pz=z+dz*cos-dx*sin;var chunk=level.getChunkSource().getChunkNow(Mth.floor(px)>>4,Mth.floor(pz)>>4);if(chunk==null)return Double.NaN;
                double top=Double.NEGATIVE_INFINITY;int bx=Mth.floor(px),bz=Mth.floor(pz);
                for(int by=Mth.floor(y-1)-1;by<=Mth.floor(y+1);by++){
                    var position=new BlockPos(bx,by,bz);var state=chunk.getBlockState(position);if(!state.getFluidState().isEmpty())return Double.NaN;
                    var collision=state.getCollisionShape(view,position);
                    if(collision.isEmpty())continue;
                    if(collision==net.minecraft.world.phys.shapes.Shapes.block()){
                        if(by+1>=y-1-1e-5&&by+1<=y+1+1e-5)top=Math.max(top,by+1);
                        continue;
                    }
                    for(var box:collision.toAabbs()){
                        double height=by+box.maxY;if(height<y-1-1e-5||height>y+1+1e-5)continue;
                        if(px>=bx+box.minX-1e-5&&px<=bx+box.maxX+1e-5&&pz>=bz+box.minZ-1e-5&&pz<=bz+box.maxZ+1e-5)top=Math.max(top,height);
                    }
                }
                if(view.unknownRead)return Double.NaN;
                if(!Double.isFinite(top))return Double.NaN;min=Math.min(min,top);max=Math.max(max,top);
            }
        return max-min<=1+1e-5?max:Double.NaN;
    }
    private static final class RoadView implements net.minecraft.world.level.BlockGetter {
        private final ServerLevel level;boolean unknownRead;
        RoadView(ServerLevel level){this.level=level;}
        @Override public net.minecraft.world.level.block.state.BlockState getBlockState(BlockPos position){
            if(level.isOutsideBuildHeight(position))return net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
            var chunk=level.getChunkSource().getChunkNow(position.getX()>>4,position.getZ()>>4);
            if(chunk==null){unknownRead=true;return net.minecraft.world.level.block.Blocks.BARRIER.defaultBlockState();}return chunk.getBlockState(position);
        }
        @Override public net.minecraft.world.level.material.FluidState getFluidState(BlockPos position){return getBlockState(position).getFluidState();}
        @Override public net.minecraft.world.level.block.entity.BlockEntity getBlockEntity(BlockPos position){
            var chunk=level.getChunkSource().getChunkNow(position.getX()>>4,position.getZ()>>4);
            if(chunk==null){unknownRead=true;return null;}return chunk.getBlockEntity(position,net.minecraft.world.level.chunk.LevelChunk.EntityCreationType.CHECK);
        }
        @Override public int getHeight(){return level.getHeight();}
        @Override public int getMinBuildHeight(){return level.getMinBuildHeight();}
    }
    private static VehicleDefinition.Vec3 local(Vec3 p){return new VehicleDefinition.Vec3(p.x,p.y,p.z);}
}
