package com.codex.blacklight.city;

import java.util.*;
import com.codex.blacklight.entity.MilitarySoldier;
import net.minecraft.core.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.level.block.*;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;

/** An original Minecraft camp upgrade: two stone guard shelters, an open gate and the existing wall. */
final class FortWorks {
    record Piece(BlockPos offset,Block block){}
    static final List<Piece> PLAN;
    static {var out=new ArrayList<Piece>();for(int side:new int[]{-1,1}){for(int y=0;y<2;y++)for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++)if(z==-1||Math.abs(x)==1)out.add(new Piece(new BlockPos(side*7+x,y,-3+z),Blocks.STONE_BRICKS));
        for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++)out.add(new Piece(new BlockPos(side*7+x,2,-3+z),Blocks.STONE_BRICK_SLAB));}PLAN=List.copyOf(out);}
    private FortWorks(){}
    private static BlockPos site(BlockPos bin,BlockPos offset,int turn){
        return bin.offset(offset.rotate(net.minecraft.world.level.block.Rotation.values()[turn]));
    }
    private static int orientation(ServerLevel l,DistrictCampaign.Post p){
        int best=0,highest=-1;
        for(int turn=0;turn<4;turn++){
            int usable=0;
            for(var piece:PLAN){
                var at=site(p.box,piece.offset,turn);
                if(l.isPositionEntityTicking(at)&&l.isEmptyBlock(at)&&
                    (piece.offset.getY()>0||l.getBlockState(at.below()).isFaceSturdy(l,at.below(),Direction.UP)))usable++;
            }
            if(usable>highest){highest=usable;best=turn;}
        }
        return best;
    }
    static void step(ServerLevel l,MilitaryCampaignData d,TheaterArmy army,TheaterArmy.Front f,DistrictCampaign.Post p,MilitarySoldier eng,long now,int side){
        var hand=eng.getOffhandItem();var tag=eng.getPersistentData();boolean ours=tag.hasUUID(DistrictEngineers.DETAIL)&&p.id.equals(tag.getUUID(DistrictEngineers.DETAIL));
        if(!hand.isEmpty()&&!ours){f.workState=DistrictEngineers.SUSPENDED;return;}
        Piece next=null;int completed=0;
        if(p.shelterRotation<0){p.shelterRotation=orientation(l,p);d.setDirty();}
        for(var piece:PLAN){var at=site(p.box,piece.offset,p.shelterRotation);if(!l.isPositionEntityTicking(at))continue;
            if(army.works.contains(at.asLong())){if(l.getBlockState(at).is(piece.block)){completed++;continue;}army.works.remove(at.asLong());d.setDirty();}
            if(side!=0&&Integer.signum(piece.offset.getX())!=side)continue;
            if(!l.getWorldBorder().isWithinBounds(at)||!l.isEmptyBlock(at)||piece.offset.getY()<2&&!l.getBlockState(at.below()).isFaceSturdy(l,at.below(),Direction.UP))continue;
            if(next==null&&(hand.isEmpty()||hand.is(piece.block.asItem())))next=piece;}
        if(f.fortBuilt!=completed){f.fortBuilt=completed;d.setDirty();}if(next==null){if(!hand.isEmpty())DistrictEngineers.returnMaterial(l,p,eng);f.workState=completed==PLAN.size()?DistrictEngineers.COMPLETE:DistrictEngineers.BLOCKED;return;}
        if(hand.isEmpty()){var bin=DistrictOperations.box(l,p.box);int slot=0;if(bin!=null)while(slot<bin.getContainerSize()&&!bin.getItem(slot).is(next.block.asItem()))slot++;
            if(bin==null||slot==bin.getContainerSize()){p.missingMaterial=next.block==Blocks.STONE_BRICKS?9:10;f.workState=DistrictEngineers.EMPTY;return;}f.workState=DistrictEngineers.FETCH;
            if(!p.box.closerToCenterThan(eng.position(),3.4)){eng.walkToWork(p.box.south());return;}
            eng.setItemSlot(EquipmentSlot.OFFHAND,bin.removeItem(slot,1));eng.setDropChance(EquipmentSlot.OFFHAND,1);tag.putUUID(DistrictEngineers.DETAIL,p.id);bin.setChanged();d.setDirty();return;}
        var at=site(p.box,next.offset,p.shelterRotation);f.workState=DistrictEngineers.BUILD;
        if(!at.closerToCenterThan(eng.position(),3.6)||eng.getBoundingBox().intersects(new AABB(at))){var base=at.atY(p.box.getY());var stand=BlockPos.betweenClosedStream(base.offset(-1,0,-1),base.offset(1,0,1)).filter(v->!v.equals(base)&&l.isEmptyBlock(v)&&l.isEmptyBlock(v.above())&&l.getBlockState(v.below()).isFaceSturdy(l,v.below(),Direction.UP)).map(BlockPos::immutable).min(Comparator.comparingDouble(v->v.distToCenterSqr(eng.position())));if(stand.isPresent())eng.walkToWork(stand.get());else f.workState=DistrictEngineers.BLOCKED;return;}
        if(!l.getEntities(null,new AABB(at)).isEmpty()){f.workState=DistrictEngineers.BLOCKED;return;}
        var snap=BlockSnapshot.create(l.dimension(),l,at);if(!l.setBlockAndUpdate(at,next.block.defaultBlockState()))return;
        if(EventHooks.onBlockPlace(eng,snap,Direction.UP)){if(l.getBlockState(at).is(next.block))l.setBlockAndUpdate(at,snap.getState());f.workState=DistrictEngineers.BLOCKED;f.nextWork=now+80;return;}
        if(l.getBlockState(at).is(next.block)){hand.shrink(1);tag.remove(DistrictEngineers.DETAIL);army.works.add(at.asLong());eng.swing(InteractionHand.OFF_HAND,true);f.fortBuilt++;f.nextWork=now+20;d.setDirty();}}
}
