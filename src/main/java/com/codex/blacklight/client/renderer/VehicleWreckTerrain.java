package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.vehicle.VehicleWreckPhysics;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;

import java.util.ArrayList;
import java.util.List;

/** Shared by local wrecks during a single client tick. Never ask for a missing chunk. */
final class VehicleWreckTerrain implements VehicleWreckPhysics.Terrain {
    private static final List<AABB> AIR=List.of(),SOLID=List.of(new AABB(0,0,0,1,1,1));
    private final Long2ObjectOpenHashMap<List<AABB>> cells=new Long2ObjectOpenHashMap<>(128);
    private final BlockPos.MutableBlockPos cursor=new BlockPos.MutableBlockPos();
    private ClientLevel level;
    void begin(ClientLevel level){
        cells.clear();
        this.level=level;
    }

    @Override public List<AABB> at(int x,int y,int z){
        long key=BlockPos.asLong(x,y,z);
        var found=cells.get(key);
        if(found!=null)return found;
        var boxes=read(x,y,z);
        cells.put(key,boxes);
        return boxes;
    }
    private List<AABB> read(int x,int y,int z){
        if(level.isOutsideBuildHeight(y)||!level.hasChunkAt(cursor.set(x,y,z)))return AIR;
        var state=level.getBlockState(cursor);
        var shape=state.isAir()?Shapes.empty():state.getCollisionShape(level,cursor);
        if(shape==Shapes.block())return SOLID;
        List<AABB> boxes=shape.isEmpty()?AIR:shape.toAabbs();
        // Fence and wall tops extend into the block above the owning state.
        var below=level.getBlockState(cursor.set(x,y-1,z));
        if(!below.isAir()&&below.hasLargeCollisionShape()){
            var extra=below.getCollisionShape(level,cursor);
            if(!extra.isEmpty()&&extra.max(net.minecraft.core.Direction.Axis.Y)>1){
                var list=new ArrayList<>(boxes);
                for(var a:extra.toAabbs())if(a.maxY>1)
                    list.add(new AABB(a.minX,Math.max(0,a.minY-1),a.minZ,a.maxX,a.maxY-1,a.maxZ));
                return list;
            }
        }
        return boxes;
    }
}
