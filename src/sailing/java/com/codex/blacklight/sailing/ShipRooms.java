package com.codex.blacklight.sailing;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.*;
import net.minecraft.world.Container;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;

/** A lantern inside each enclosed room designates its inspection point. Walls and
 * closed doors bound the inspection. Water and fires are actual blocks in the ship. */
final class ShipRooms {
    private final List<BlockPos> lamps=new ArrayList<>();
    private int wet,burning;
    ShipRooms(Collection<BlockPos> lights){lamps.addAll(lights);}
    int wet(){return wet;}int burning(){return burning;}
    private static List<BlockPos> interior(ServerLevel l,BlockPos lamp){
        if(!l.getBlockState(lamp).is(Blocks.SEA_LANTERN))return List.of();
        var queue=new ArrayDeque<BlockPos>();var seen=new LinkedHashSet<BlockPos>();var start=lamp.above();queue.add(start);
        while(!queue.isEmpty()&&seen.size()<384){
            var p=queue.removeFirst();
            if(Math.abs(p.getX()-lamp.getX())>5||Math.abs(p.getZ()-lamp.getZ())>5||p.getY()<lamp.getY()||p.getY()>lamp.getY()+4
                    ||seen.contains(p)||!l.getBlockState(p).getCollisionShape(l,p).isEmpty())continue;
            seen.add(p);for(var dir:Direction.values())queue.add(p.relative(dir));
        }
        return List.copyOf(seen);
    }
    void inspect(ServerLevel l,dev.ryanhcode.sable.sublevel.ServerSubLevel hull){
        wet=burning=0;
        for(var lamp:lamps){
            var cells=interior(l,lamp);boolean water=false,fire=false;BlockPos ingress=null;
            for(var p:cells){
                water|=l.getFluidState(p).is(FluidTags.WATER);fire|=l.getBlockState(p).is(BlockTags.FIRE);
                if(ingress==null&&l.isEmptyBlock(p)&&(Math.abs(p.getX()-lamp.getX())==5||Math.abs(p.getZ()-lamp.getZ())==5)){
                    var world=BlockPos.containing(hull.logicalPose().transformPosition(p.getCenter()));
                    if(l.isPositionEntityTicking(world)&&l.getFluidState(world).is(FluidTags.WATER))ingress=p;
                }
            }
            if(ingress!=null&&!water&&l.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_MOBGRIEFING)){
                water=l.setBlockAndUpdate(ingress,Blocks.WATER.defaultBlockState());}
            if(water)wet++;if(fire)burning++;
        }
    }
    boolean attend(ServerLevel l,BlockPos feet,Container bin){
        if(wet+burning==0||!l.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_MOBGRIEFING))return false;
        for(var lamp:lamps)if(feet.distSqr(lamp)<=64)for(var p:interior(l,lamp)){
            boolean fire=l.getBlockState(p).is(BlockTags.FIRE);
            if(feet.distSqr(p)>25||!fire&&!(l.getBlockState(p).is(Blocks.WATER)&&l.getFluidState(p).isSource()))continue;
            for(int i=0;i<bin.getContainerSize();i++){
                var stack=bin.getItem(i);if(!stack.is(fire?Items.WATER_BUCKET:Items.BUCKET))continue;
                int output=i;if(stack.getCount()>1){output=-1;for(int j=0;j<bin.getContainerSize();j++)if(bin.getItem(j).isEmpty()){output=j;break;}if(output<0)continue;}
                if(!l.setBlockAndUpdate(p,Blocks.AIR.defaultBlockState()))return false;
                bin.removeItem(i,1);bin.setItem(output,new ItemStack(fire?Items.BUCKET:Items.WATER_BUCKET));bin.setChanged();return true;
            }
        }
        return false;
    }
    CompoundTag save(){var n=new CompoundTag();n.putLongArray("lamps",lamps.stream().mapToLong(BlockPos::asLong).toArray());n.putInt("wet",wet);n.putInt("fire",burning);return n;}
    static ShipRooms load(CompoundTag n){var r=new ShipRooms(Arrays.stream(n.getLongArray("lamps")).mapToObj(BlockPos::of).toList());r.wet=n.getInt("wet");r.burning=n.getInt("fire");return r;}
}
