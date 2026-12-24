package com.codex.blacklight.military.aircraft;

import com.codex.blacklight.entity.BlackwatchHelicopter;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.military.vehicle.VehicleKinematics;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** A body already touching the airframe may leave it, but cannot enter farther.
 * This is a Minecraft collision policy, not a source-game flight parameter. */
public final class HelicopterMovementClearance {
    private HelicopterMovementClearance() {}

    /** Extrema of the four corners, including the longer tail behind the pivot. */
    public static AABB envelope(Vec3 at,float yaw,boolean rotor) {
        if(rotor)return new AABB(at.x-7,at.y+2.3,at.z-7,at.x+7,at.y+5.8,at.z+7);
        double radians=Math.toRadians(yaw),sin=Math.sin(radians),cos=Math.cos(radians);
        double dx=Math.abs(3.1*cos),dz=Math.abs(3.1*sin);
        return new AABB(at.x+(Math.min(-6.4*sin,4.9*sin)-dx),at.y,at.z+(Math.min(-6.4*cos,4.9*cos)-dz),
                at.x+(Math.max(-6.4*sin,4.9*sin)+dx),at.y+3.75,at.z+(Math.max(-6.4*cos,4.9*cos)+dz));
    }

    public static boolean clear(BlackwatchHelicopter craft,AABB before,AABB after) {
        var level=craft.level();var swept=before.minmax(after);
        var terrain=VehicleKinematics.survey(level,swept.inflate(1));
        if(terrain==VehicleKinematics.Terrain.UNLOADED||!level.getWorldBorder().isWithinBounds(swept))return false;
        // Keep the existing sub-millimetre contact tolerance, not a tunnelling margin.
        var start=before.deflate(.001);var end=after.deflate(.001);
        var query=swept.deflate(.001);
        if(terrain!=VehicleKinematics.Terrain.EMPTY) {
            for(var shape:level.getBlockCollisions(craft,query))
                for(var box:shape.toAabbs())if(!permits(start,end,box))return false;
        }
        for(var shape:level.getEntityCollisions(craft,query))
            for(var box:shape.toAabbs())if(!permits(start,end,box))return false;
        // Ordinary living bodies do not all expose solid collision shapes.
        for(var entity:level.getEntities(craft,swept,e->e instanceof LivingEntity living&&living.isAlive()
                &&!craft.hasPassenger(e)&&!(e instanceof MilitarySoldier soldier&&HelicopterRappel.belongs(soldier,craft))))
            if(!permits(start,end,entity.getBoundingBox()))return false;
        return true;
    }

    /**
     * A route can span many empty sections even if one contains a tree or wall.
     * The caller already checked the loaded corridor plus the one-block halo.
     * Read the remaining cells once for both liquids and collision. A protruding
     * shape on the rim or a dynamic shape defers to the level's collision policy.
     */
    public static boolean clearTerrain(BlackwatchHelicopter craft,AABB box){
        if(!(craft.level() instanceof ServerLevel level))return false;
        int x0=Mth.floor(box.minX),x1=Mth.floor(Math.nextDown(box.maxX));
        int y0=Mth.floor(box.minY),y1=Mth.floor(Math.nextDown(box.maxY));
        int z0=Mth.floor(box.minZ),z1=Mth.floor(Math.nextDown(box.maxZ));
        int left=Mth.floor(box.minX-1e-7)-1,right=Mth.floor(box.maxX+1e-7)+1;
        int low=Mth.floor(box.minY-1e-7)-1,high=Mth.floor(box.maxY+1e-7)+1;
        int back=Mth.floor(box.minZ-1e-7)-1,front=Mth.floor(box.maxZ+1e-7)+1;
        if(low<level.getMinBuildHeight()||high>=level.getMaxBuildHeight())return false;
        var pos=new BlockPos.MutableBlockPos();
        CollisionContext context=null;
        for(int cx=left>>4;cx<=right>>4;cx++)for(int cz=back>>4;cz<=front>>4;cz++){
            var chunk=level.getChunkSource().getChunkNow(cx,cz);
            if(chunk==null)return false;
            for(int sy=low>>4;sy<=high>>4;sy++){
                var section=chunk.getSection(level.getSectionIndex(sy<<4));
                if(section.hasOnlyAir())continue;
                int endX=Math.min(right,(cx<<4)+15),endZ=Math.min(front,(cz<<4)+15),endY=Math.min(high,(sy<<4)+15);
                for(int y=Math.max(low,sy<<4);y<=endY;y++)
                    for(int z=Math.max(back,cz<<4);z<=endZ;z++)
                        for(int x=Math.max(left,cx<<4);x<=endX;x++){
                            var state=section.getBlockState(x&15,y&15,z&15);
                            if(state.isAir())continue;
                            boolean inside=x>=x0&&x<=x1&&y>=y0&&y<=y1&&z>=z0&&z<=z1;
                            if(inside&&!state.getFluidState().isEmpty())return false;
                            if((!inside&&state.hasLargeCollisionShape())||state.is(Blocks.MOVING_PISTON)||state.getBlock().hasDynamicShape()){
                                return !level.getBlockCollisions(craft,box).iterator().hasNext()&&!level.containsAnyLiquid(box);
                            }
                            if(!inside)continue;
                            if(context==null)context=CollisionContext.of(craft);
                            var shape=state.getCollisionShape(level,pos.set(x,y,z),context);
                            if(shape==Shapes.block())return false;
                            if(!shape.isEmpty()&&Shapes.joinIsNotEmpty(shape.move(x,y,z),Shapes.create(box),BooleanOp.AND))return false;
                        }
            }
        }
        return true;
    }

    public static boolean permits(AABB before,AABB after,AABB obstacle) {
        var swept=before.minmax(after);
        if(!swept.intersects(obstacle))return true;
        if(!before.intersects(obstacle))return false;
        double initial=overlap(before,obstacle);
        // The whole path must not claim more of an existing obstacle than the initial pose.
        if(overlap(swept,obstacle)>initial+1e-9||overlap(after,obstacle)>initial+1e-9)return false;
        // Complete containment can leave the overlap volume unchanged for several steps.
        // Only movement away from that obstacle is allowed during this plateau.
        return after.getCenter().distanceToSqr(obstacle.getCenter())
                >before.getCenter().distanceToSqr(obstacle.getCenter())+1e-12;
    }

    private static double overlap(AABB a,AABB b) {
        return Math.max(0,Math.min(a.maxX,b.maxX)-Math.max(a.minX,b.minX))
                *Math.max(0,Math.min(a.maxY,b.maxY)-Math.max(a.minY,b.minY))
                *Math.max(0,Math.min(a.maxZ,b.maxZ)-Math.max(a.minZ,b.minZ));
    }
}
