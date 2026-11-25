package com.codex.blacklight.sailing;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;

/** A bounded sample of original solid positions. Sable remains the owner of every block. */
final class HullSurvey {
    private final long[][] samples=new long[4][];
    private int failed;
    private int descent;
    private int bottom=48;
    private boolean foundering;

    HullSurvey(Collection<BlockPos> blocks){
        int min=blocks.stream().mapToInt(BlockPos::getZ).min().orElseThrow();
        int span=blocks.stream().mapToInt(BlockPos::getZ).max().orElseThrow()-min+1;
        for(int i=0;i<4;i++){
            final int section=i;
            var positions=blocks.stream().filter(p->(p.getZ()-min)*4/span==section)
                    .sorted(Comparator.comparingLong(p->net.minecraft.util.Mth.getSeed(p))).toList();
            samples[i]=positions.stream().limit(48).mapToLong(BlockPos::asLong).toArray();
        }
    }
    private HullSurvey(CompoundTag n){
        for(int i=0;i<4;i++)samples[i]=n.getLongArray("part"+i);
        failed=n.getInt("failed");descent=n.getInt("descent");foundering=n.getBoolean("foundering");
        if(n.contains("bottom"))bottom=n.getInt("bottom");
    }
    boolean inspect(ServerLevel l){
        int previous=failed,depth=descent;failed=0;
        for(int i=0;i<4;i++){
            int missing=0;
            for(long sample:samples[i]){
                var at=BlockPos.of(sample);
                if(l.getBlockState(at).getCollisionShape(l,at).isEmpty())missing++;
            }
            if(missing>0&&missing*3>=samples[i].length)failed|=1<<i;
        }
        if(Integer.bitCount(failed)>=2)foundering=true;
        else if(descent<8){foundering=false;descent=0;}
        if(foundering)descent=Math.min(bottom,descent+1);
        return previous!=failed||depth!=descent;
    }
    boolean disabled(){return foundering;}
    double depth(){return descent*.25;}
    int state(){return !foundering?(failed==0?0:1):descent<bottom?2:3;}
    void sound(ServerLevel l,BlockPos at){
        if(foundering)return;
        int water=0;
        for(int i=0;i<48;i++){
            var pos=at.below(i);
            if(!l.getBlockState(pos).getCollisionShape(l,pos).isEmpty())break;
            if(l.getFluidState(pos).is(net.minecraft.tags.FluidTags.WATER))water++;
            else if(i>3&&water==0)return;
        }
        if(water>0)bottom=Math.max(4,water*4);
    }
    boolean patch(ServerLevel level,BlockPos worker,net.minecraft.world.Container bin){
        if(failed==0||descent>=8)return false;
        int slot=0;while(slot<bin.getContainerSize()&&!bin.getItem(slot).is(net.minecraft.world.item.Items.OAK_PLANKS))slot++;
        if(slot==bin.getContainerSize())return false;
        for(int part=0;part<4;part++)if((failed&(1<<part))!=0)for(long sample:samples[part]){
            var at=BlockPos.of(sample);
            if(at.distSqr(worker)>7*7||!level.isEmptyBlock(at))continue;
            if(level.setBlockAndUpdate(at,net.minecraft.world.level.block.Blocks.OAK_PLANKS.defaultBlockState())){
                bin.removeItem(slot,1);bin.setChanged();return true;
            }
        }
        return false;
    }
    int failed(){return failed;}
    CompoundTag save(){var n=new CompoundTag();for(int i=0;i<4;i++)n.putLongArray("part"+i,samples[i]);n.putInt("failed",failed);n.putInt("descent",descent);n.putInt("bottom",bottom);n.putBoolean("foundering",foundering);return n;}
    static HullSurvey load(CompoundTag n){return new HullSurvey(n);}
}
