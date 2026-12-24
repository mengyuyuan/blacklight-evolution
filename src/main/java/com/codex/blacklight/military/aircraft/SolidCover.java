package com.codex.blacklight.military.aircraft;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction.Axis;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;

/**
 * A short-lived proof that every ray to one panel crosses a wall. Project its
 * enclosing box onto the mid-plane of the first blocker. Every cell touched by
 * the projection must be a known full cube. An aperture, stair, moving block,
 * unloaded chunk or ambiguous projection retains the individual visibility rays.
 */
final class SolidCover {
    @FunctionalInterface interface Cells { boolean full(int x,int y,int z); }
    private static final int RADIUS=10,WIDTH=RADIUS*2+1;
    private static final double EPSILON=1e-5;
    private final Axis depth,u,v;
    private final int plane,u0,v0;
    private final double eyeDepth,eyeU,eyeV,offset;
    private final Cells cells;
    private final byte[] sampled=new byte[WIDTH*WIDTH];

    static SolidCover at(Player player,Vec3 eye,BlockHitResult hit){
        var level=player.level();
        if(hit.isInside()||eye.y>level.getMaxBuildHeight())return null;
        var context=CollisionContext.of(player);
        var cursor=new BlockPos.MutableBlockPos();
        return new SolidCover(eye,hit.getBlockPos(),hit.getDirection().getAxis(),(x,y,z)->{
            cursor.set(x,y,z);
            if(level.isOutsideBuildHeight(y))return false;
            var chunk=level instanceof ServerLevel server?server.getChunkSource().getChunkNow(x>>4,z>>4)
                    :level.getChunkSource().getChunk(x>>4,z>>4,net.minecraft.world.level.chunk.status.ChunkStatus.FULL,false);
            if(chunk==null)return false;
            var state=chunk.getBlockState(cursor);
            return !state.isAir()&&!state.getBlock().hasDynamicShape()
                    &&state.getCollisionShape(level,cursor,context)==Shapes.block();
        });
    }

    SolidCover(Vec3 eye,BlockPos block,Axis axis,Cells cells){
        this.cells=cells;
        depth=axis;
        u=axis==Axis.X?Axis.Z:Axis.X;
        v=axis==Axis.Y?Axis.Z:Axis.Y;
        plane=depth.choose(block.getX(),block.getY(),block.getZ());
        u0=u.choose(block.getX(),block.getY(),block.getZ())-RADIUS;
        v0=v.choose(block.getX(),block.getY(),block.getZ())-RADIUS;
        eyeDepth=depth.choose(eye.x,eye.y,eye.z);
        eyeU=u.choose(eye.x,eye.y,eye.z);
        eyeV=v.choose(eye.x,eye.y,eye.z);
        offset=plane+.5-eyeDepth;
    }

    boolean hides(AABB box){
        double a=depth.choose(box.minX,box.minY,box.minZ)-eyeDepth;
        double b=depth.choose(box.maxX,box.maxY,box.maxZ)-eyeDepth;
        if(Math.abs(offset)<=EPSILON)return false;
        if(offset>0 ? a<=offset+EPSILON : b>=offset-EPSILON)return false;
        double t0=offset/a,t1=offset/b;
        double left=u.choose(box.minX,box.minY,box.minZ)-eyeU;
        double right=u.choose(box.maxX,box.maxY,box.maxZ)-eyeU;
        double low=v.choose(box.minX,box.minY,box.minZ)-eyeV;
        double high=v.choose(box.maxX,box.maxY,box.maxZ)-eyeV;
        // With both ends behind the plane, the extrema occur at box corners.
        double minU=eyeU+Math.min(left*t0,left*t1)-EPSILON-u0;
        double maxU=eyeU+Math.max(right*t0,right*t1)+EPSILON-u0;
        double minV=eyeV+Math.min(low*t0,low*t1)-EPSILON-v0;
        double maxV=eyeV+Math.max(high*t0,high*t1)+EPSILON-v0;
        if(!(minU>=0&&minV>=0&&maxU<WIDTH&&maxV<WIDTH))return false;
        for(int i=(int)minU;i<=(int)maxU;i++)for(int j=(int)minV;j<=(int)maxV;j++){
            int index=j*WIDTH+i;
            if(sampled[index]==0){
                int x=depth==Axis.X?plane:u0+i;
                int y=depth==Axis.Y?plane:v0+j;
                int z=depth==Axis.Z?plane:depth==Axis.X?u0+i:v0+j;
                sampled[index]=(byte)(cells.full(x,y,z)?1:-1);
            }
            if(sampled[index]<0)return false;
        }
        return true;
    }
}
