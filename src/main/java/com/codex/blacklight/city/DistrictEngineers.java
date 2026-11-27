package com.codex.blacklight.city;

import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.military.MilitaryFaction;
import com.codex.blacklight.military.MilitaryRole;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;

/** A short local detail drawn from the original garrison. The carried block lives in the soldier's inventory. */
final class DistrictEngineers {
    static final String DETAIL="BlacklightEngineerPost";
    static final int IDLE=0, FETCH=1, BUILD=2, EMPTY=3, BLOCKED=4, COMPLETE=5, VACANT=6, SUSPENDED=7;
    private DistrictEngineers(){}
    static BlockPos site(BlockPos bin,int slot){
        // Leave a two-block pedestrian opening. Keep the original .14 wall positions readable separately.
        int[] offsets={-2,2,-3,3,-4,4,-5,5};
        return bin.offset(offsets[slot],0,-4);
    }
    static java.util.List<BlockPos> plannedSites(ServerLevel level,DistrictCampaign.Post post){
        if(post.defenseStakeStart!=null&&post.defenseStakeEnd!=null){
            var staked=DynamicBarricadePlanner.planStakeLine(post.defenseStakeStart,post.defenseStakeEnd);
            if(!staked.isEmpty())return staked.stream().map(DynamicBarricadePlanner.Slot::pos).toList();
        }
        if(CitySystem.futian(level)&&FutianMap.inside(post.box.getX(),post.box.getZ())
                &&ReliefRoads.roadAxis(post.box)==Direction.Axis.X){
            return DynamicBarricadePlanner.planForRoad(post.box,Direction.Axis.X).stream()
                    .limit(8).map(DynamicBarricadePlanner.Slot::pos).toList();
        }
        var out=new java.util.ArrayList<BlockPos>(8);
        for(int i=0;i<8;i++)out.add(site(post.box,i));
        return out;
    }
    private static boolean barricadeItem(net.minecraft.world.item.ItemStack stack){
        return stack.is(Items.COBBLESTONE_WALL)||stack.is(Items.IRON_BARS)
                ||stack.is(com.codex.blacklight.registry.MilitaryFacilityBlocks.SANDBAG_COVER.asItem())
                ||stack.is(com.codex.blacklight.registry.MilitaryFacilityBlocks.FIELD_BARRIER.asItem());
    }
    private static boolean barricadeBlock(net.minecraft.world.level.block.state.BlockState state){
        return state.is(Blocks.COBBLESTONE_WALL)||state.is(Blocks.IRON_BARS)
                ||state.is(com.codex.blacklight.registry.MilitaryFacilityBlocks.SANDBAG_COVER.get())
                ||state.is(com.codex.blacklight.registry.MilitaryFacilityBlocks.FIELD_BARRIER.get());
    }
    private static net.minecraft.world.level.block.Block blockFor(net.minecraft.world.item.ItemStack stack){
        if(stack.is(Items.IRON_BARS))return Blocks.IRON_BARS;
        if(stack.is(com.codex.blacklight.registry.MilitaryFacilityBlocks.SANDBAG_COVER.asItem()))return com.codex.blacklight.registry.MilitaryFacilityBlocks.SANDBAG_COVER.get();
        if(stack.is(com.codex.blacklight.registry.MilitaryFacilityBlocks.FIELD_BARRIER.asItem()))return com.codex.blacklight.registry.MilitaryFacilityBlocks.FIELD_BARRIER.get();
        return Blocks.COBBLESTONE_WALL;
    }
    static void step(ServerLevel level,MilitaryCampaignData data,DistrictCampaign line,DistrictCampaign.Post post){
        var army=data.theaters.get(post.watch);var front=army==null?null:army.fronts.get(post.id);
        if(front==null||!level.isPositionEntityTicking(post.box)||!level.hasChunkAt(post.box))return;
        long now=level.getGameTime();
        var targets=plannedSites(level,post);
        int built=0,removed=0;
        for(int n=0;n<targets.size();n++)for(var at:new BlockPos[]{targets.get(n),post.box.offset(n-4,0,-5)}){
            if(!army.works.contains(at.asLong())||!level.hasChunkAt(at))continue;
            if(barricadeBlock(level.getBlockState(at)))built++;else if(army.works.remove(at.asLong()))removed++;
        }
        front.built=Math.min(targets.size(),built);
        if(removed>0){front.readiness=Math.max(0,front.readiness-removed);data.setDirty();}
        if(data.occupied(post.box)||post.retreat>0||!level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING)){
            front.workState=SUSPENDED;return;
        }
        boolean alarm=front.worksPlan>=2||front.pressure>0&&front.observed>=now-100||StrategicHordeSystem.committed(data,post.id)
                ||CityEcology.zone(level,post.box)==DistrictThreat.Zone.RED;
        int goal=Math.min(targets.size(),alarm?targets.size():front.worksPlan==1?5:2);
        boolean fort=front.worksPlan==3&&front.built>=goal;
        if(!fort&&front.engineer!=null&&level.getEntity(front.engineer) instanceof MilitarySoldier worker&&worker.getPersistentData().hasUUID(DETAIL)&&post.id.equals(worker.getPersistentData().getUUID(DETAIL))&&!worker.getOffhandItem().isEmpty()&&!barricadeItem(worker.getOffhandItem())){
            if(eligible(level,data,line,post,worker))returnMaterial(level,post,worker);return;}
        if(front.built>=goal&&!fort){front.workState=COMPLETE;if(now>=front.nextWork&&now%40==0)markCamp(level,data,line,post,front,now);return;}
        if(now<front.nextWork)return;
        var eng=front.engineer==null?null:level.getEntity(front.engineer) instanceof MilitarySoldier s?s:null;
        if(front.engineer!=null&&eng==null&&!post.lost.contains(front.engineer)&&post.guards.contains(front.engineer)){front.workState=VACANT;return;}
        if(eng==null||!post.guards.contains(eng.getUUID())||post.lost.contains(eng.getUUID())){
            eng=null;
            for(var id:post.guards)if(!post.lost.contains(id)&&level.getEntity(id) instanceof MilitarySoldier s&&
                    s.commandRole()==MilitaryRole.TROOPER&&s.getOffhandItem().isEmpty()&&eligible(level,data,line,post,s)){
                eng=s;break;}
            front.engineer=eng==null?null:eng.getUUID();
        }
        if(eng==null){front.workState=VACANT;return;}
        if(!eligible(level,data,line,post,eng)||!EventHooks.canEntityGrief(level,eng)){front.workState=SUSPENDED;return;}
        if(fort){
            MilitarySoldier helper=null;
            for(var id:post.guards){
                if(id.equals(eng.getUUID())||post.lost.contains(id)||post.company.knows(id))continue;
                if(level.getEntity(id) instanceof MilitarySoldier s&&s.commandRole()==MilitaryRole.TROOPER&&eligible(level,data,line,post,s)
                        &&EventHooks.canEntityGrief(level,s)&&(s.getOffhandItem().isEmpty()||post.id.equals(s.getPersistentData().hasUUID(DETAIL)?s.getPersistentData().getUUID(DETAIL):null))){helper=s;break;}
            }
            FortWorks.step(level,data,army,front,post,eng,now,helper==null?0:-1);
            if(helper!=null){int primaryState=front.workState;FortWorks.step(level,data,army,front,post,helper,now,1);
                if(front.workState==BLOCKED&&primaryState!=COMPLETE)front.workState=primaryState;}
            return;
        }
        MilitarySoldier helper=null;
        for(var id:post.guards){
            if(id.equals(eng.getUUID())||post.lost.contains(id)||post.company.knows(id))continue;
            if(level.getEntity(id) instanceof MilitarySoldier s&&s.commandRole()==MilitaryRole.TROOPER&&eligible(level,data,line,post,s)
                    &&EventHooks.canEntityGrief(level,s)&&(s.getOffhandItem().isEmpty()||post.id.equals(s.getPersistentData().hasUUID(DETAIL)?s.getPersistentData().getUUID(DETAIL):null))){helper=s;break;}
        }
        stepWallWorker(level,data,army,front,post,eng,targets,alarm,now,helper!=null?0:-1);
        if(helper!=null&&front.built<goal){
            int primaryState=front.workState;
            stepWallWorker(level,data,army,front,post,helper,targets,alarm,now,1);
            if(front.workState==BLOCKED&&primaryState!=COMPLETE)front.workState=primaryState;
        }
    }
    private static void stepWallWorker(ServerLevel level,MilitaryCampaignData data,TheaterArmy army,TheaterArmy.Front front,DistrictCampaign.Post post,MilitarySoldier eng,java.util.List<BlockPos> targets,boolean alarm,long now,int parity){
        var carried=eng.getOffhandItem();var tag=eng.getPersistentData();
        if(!barricadeItem(carried)||!tag.hasUUID(DETAIL)||!tag.getUUID(DETAIL).equals(post.id)){
            var bin=DistrictOperations.box(level,post.box);
            if(bin==null||!carried.isEmpty()){front.workState=EMPTY;return;}
            int slot=-1;
            for(int i=0;i<bin.getContainerSize();i++)if(bin.getItem(i).is(Items.COBBLESTONE_WALL)){slot=i;break;}
            if(slot<0)for(int i=0;i<bin.getContainerSize();i++)if(barricadeItem(bin.getItem(i))){slot=i;break;}
            if(slot<0){post.missingMaterial=8;front.workState=EMPTY;return;}
            front.workState=FETCH;
            if(!post.box.closerToCenterThan(eng.position(),3.4)){eng.holdDistrictSlot(post.box.south(),false);return;}
            eng.setItemSlot(EquipmentSlot.OFFHAND,bin.removeItem(slot,1));eng.setDropChance(EquipmentSlot.OFFHAND,1);
            tag.putUUID(DETAIL,post.id);bin.setChanged();data.setDirty();return;
        }
        var placing=blockFor(carried);
        for(int pass=0;pass<2;pass++)for(int i=0;i<targets.size();i++){
            if(pass==0&&parity>=0&&(i&1)!=parity)continue;
            var at=targets.get(i);
            if(!level.isPositionEntityTicking(at)||!level.getWorldBorder().isWithinBounds(at)||!level.isEmptyBlock(at)||
                    !level.getBlockState(at.below()).isFaceSturdy(level,at.below(),Direction.UP)||!level.getEntities(null,new AABB(at)).isEmpty())continue;
            front.workState=BUILD;
            if(!at.closerToCenterThan(eng.position(),3.5)){eng.holdDistrictSlot(at.south(),false);return;}
            var snapshot=BlockSnapshot.create(level.dimension(),level,at);
            if(!level.setBlockAndUpdate(at,placing.defaultBlockState()))continue;
            if(EventHooks.onBlockPlace(eng,snapshot,Direction.UP)){
                if(level.getBlockState(at).is(placing))level.setBlockAndUpdate(at,snapshot.getState());
                front.workState=BLOCKED;front.nextWork=now+80;return;
            }
            if(!level.getBlockState(at).is(placing)){front.workState=BLOCKED;return;}
            carried.shrink(1);tag.remove(DETAIL);eng.swing(InteractionHand.OFF_HAND,true);
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.CLOUD,at.getX()+0.5,at.getY()+0.6,at.getZ()+0.5,4,0.25,0.2,0.25,0.02);
            level.playSound(null,at,net.minecraft.sounds.SoundEvents.STONE_PLACE,net.minecraft.sounds.SoundSource.BLOCKS,0.7F,0.9F);
            army.works.add(at.asLong());front.built++;front.readiness=Math.min(targets.size(),Math.max(front.readiness,front.built));
            front.nextWork=now+(alarm?20:80);front.workState=IDLE;data.setDirty();return;
        }
        front.workState=BLOCKED;
    }
    /** Optional camp furniture: a real garrison member uses a supplied sign, never overwrites a build. */
    private static void markCamp(ServerLevel level,MilitaryCampaignData data,DistrictCampaign line,DistrictCampaign.Post post,TheaterArmy.Front front,long now){
        var bin=DistrictOperations.box(level,post.box);if(bin==null||front.engineer==null||!(level.getEntity(front.engineer) instanceof MilitarySoldier eng)
                ||!eligible(level,data,line,post,eng)||!EventHooks.canEntityGrief(level,eng)||!eng.getOffhandItem().isEmpty())return;
        int slot=0;while(slot<bin.getContainerSize()&&!bin.getItem(slot).is(Items.OAK_SIGN))slot++;
        if(slot==bin.getContainerSize())return;
        String[] labels={"entrance","food","rest"};BlockPos[] spots={post.box.offset(1,0,-4),post.box.west(),post.box.offset(2,0,3)};
        for(int i=0;i<spots.length;i++){
            var at=spots[i];var sign=Blocks.OAK_SIGN.defaultBlockState();
            if(!level.isPositionEntityTicking(at)||!level.getWorldBorder().isWithinBounds(at)||!level.isEmptyBlock(at)||!sign.canSurvive(level,at))continue;
            if(!at.closerToCenterThan(eng.position(),5)||!post.box.closerToCenterThan(eng.position(),5)){
                front.workState=BUILD;var mid=BlockPos.containing(post.box.getCenter().lerp(at.getCenter(),.5));
                eng.marchForDistrict(mid.equals(post.box)?at:mid,1);return;
            }
            var snapshot=BlockSnapshot.create(level.dimension(),level,at);
            if(!level.setBlockAndUpdate(at,sign))return;
            if(EventHooks.onBlockPlace(eng,snapshot,Direction.UP)){level.setBlockAndUpdate(at,snapshot.getState());front.nextWork=now+100;return;}
            if(level.getBlockEntity(at) instanceof net.minecraft.world.level.block.entity.SignBlockEntity board){
                var label=net.minecraft.network.chat.Component.translatable("desk.blacklight.sign_"+labels[i]);
                var text=board.getFrontText().setMessage(1,label);board.setText(text,true);board.setText(text,false);
                bin.removeItem(slot,1);bin.setChanged();eng.swing(InteractionHand.MAIN_HAND,true);front.nextWork=now+40;data.setDirty();
            }return;
        }
    }
    private static boolean eligible(ServerLevel l,MilitaryCampaignData data,DistrictCampaign line,DistrictCampaign.Post p,MilitarySoldier s){
        return s.tacticsAvailable()&&(s.faction()==MilitaryFaction.BLACKWATCH)==p.watch&&s.distanceToSqr(p.box.getCenter())<=32*32
                &&!s.getUUID().equals(line.relief)&&!DistrictTerritory.assigned(data,s.getUUID())&&!MilitaryHomeSystem.ordered(s)
                &&!MilitaryCampaignSystem.active(s)&&(s.getTarget()==null||s.distanceToSqr(s.getTarget())>12*12);
    }
    static boolean working(TheaterArmy.Front f,MilitarySoldier guard){return f!=null&&(guard.getUUID().equals(f.engineer)||guard.getPersistentData().hasUUID(DETAIL))&&(f.workState==FETCH||f.workState==BUILD);}
    static void returnMaterial(ServerLevel level,DistrictCampaign.Post post,MilitarySoldier eng){var bin=DistrictOperations.box(level,post.box);if(bin==null)return;if(!post.box.closerToCenterThan(eng.position(),3.4)){eng.marchForDistrict(post.box.south(),1);return;}var hand=eng.getOffhandItem();for(int i=0;i<bin.getContainerSize();i++){var there=bin.getItem(i);if(there.isEmpty()){bin.setItem(i,hand.copy());hand.setCount(0);}else if(net.minecraft.world.item.ItemStack.isSameItemSameComponents(there,hand)&&there.getCount()+hand.getCount()<=there.getMaxStackSize()){there.grow(hand.getCount());hand.setCount(0);}else continue;bin.setChanged();eng.getPersistentData().remove(DETAIL);return;}}
}
