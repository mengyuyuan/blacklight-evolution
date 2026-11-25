package com.codex.blacklight.city;

import com.codex.blacklight.disguise.DisguiseIdentity;
import com.codex.blacklight.disguise.DisguiseSystem;
import com.codex.blacklight.network.SwarmCampaignRequestPayload;
import com.codex.blacklight.network.SwarmCampaignRequestPayload.Action;
import com.codex.blacklight.network.TheaterView;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.registry.ModEntities;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class CivilProtectionGameTest {
    private static int issue(ServerPlayer officer,Action action,DistrictCampaign.Post post,BlockPos home){
        return SwarmCampaignSystem.control(officer,new SwarmCampaignRequestPayload(action,1,post.id,home)).affected();
    }
    private static CityResident household(ServerLevel level,BlockPos home,UUID post){
        var person=ModEntities.CITY_RESIDENT.get().create(level);
        var nbt=person.saveWithoutId(new CompoundTag());
        nbt.putLong("Residence",home.asLong());nbt.putUUID("RationPost",post);nbt.putLong("NextMeal",level.getGameTime()+12000);
        person.load(nbt);person.setPos(home.getBottomCenter());person.setPersistenceRequired();level.addFreshEntity(person);return person;
    }
    @GameTest(template="blackwatch_arena",batch="civil_protection",timeoutTicks=1600)
    public static void homeSectorPolicyMovesTheOriginalHouseholdAcrossARealCampAndBack(GameTestHelper t){
        var level=t.getLevel();var data=MilitaryCampaignData.get(level);
        var center=t.absolutePos(new BlockPos(6,30,6));
        var border=new BlockPos(Math.floorDiv(center.getX()+128,256)*256,center.getY()+70,Math.floorDiv(center.getZ(),256)*256+128);
        var home=border.west(26);var eastHome=border.east(27);
        var west=new DistrictCampaign.Post(UUID.randomUUID(),border.west(8),false);
        var east=new DistrictCampaign.Post(UUID.randomUUID(),border.east(14),false);
        var line=new DistrictCampaign(home.north(7),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),home);
        line.posts.add(west);line.posts.add(east);data.lines.add(line);
        var army=new TheaterArmy(false);var old=data.theaters.put(false,army);
        var actors=new ArrayList<Entity>();var tickets=new ArrayList<ChunkPos>();
        for(int x=(home.getX()-5)>>4;x<=(eastHome.getX()+5)>>4;x++)for(int z=(home.getZ()-7)>>4;z<=(home.getZ()+7)>>4;z++){
            var chunk=new ChunkPos(x,z);if(!level.getForcedChunks().contains(chunk.toLong())){level.setChunkForced(x,z,true);tickets.add(chunk);}level.getChunk(x,z);
        }
        for(var floor:BlockPos.betweenClosed(home.offset(-5,-1,-7),eastHome.offset(5,3,7)))
            level.setBlock(floor,floor.getY()<home.getY()?Blocks.STONE.defaultBlockState():Blocks.AIR.defaultBlockState(),2);
        var officer=CityCampaignNetworkGameTest.player(level,west.box.north(5),"CampDesk",true);actors.add(officer);
        var outsider=CityCampaignNetworkGameTest.player(level,west.box.north(4),"CampGuest",true);actors.add(outsider);
        for(var post:line.posts){
            var front=army.register(post.id,post.box);
            level.setBlockAndUpdate(post.box,Blocks.BARREL.defaultBlockState());
            DistrictOperations.box(level,post.box).setItem(0,new ItemStack(Items.BREAD,4));post.stock=4;
            for(int i=0;i<2;i++){
                var wall=DistrictEngineers.site(post.box,i);level.setBlockAndUpdate(wall,Blocks.COBBLESTONE_WALL.defaultBlockState());army.works.add(wall.asLong());
                var guard=ModEntities.MILITARY_SOLDIER.get().create(level);guard.setPos(post.box.offset(i*2,0,3).getBottomCenter());
                guard.setAutomaticUnitJoin(false);guard.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0);level.addFreshEntity(guard);
                post.guards.add(guard.getUUID());actors.add(guard);
            }
            DistrictEngineers.step(level,data,line,post);
            if(post==west){
                var chief=ModEntities.MILITARY_COMMANDER.get().create(level);TheaterCommand.post(chief,army,front,TheaterArmy.Grade.CORPS);
                DisguiseSystem.captured(officer,DisguiseIdentity.capture(chief));officer.getData(ModAttachments.PLAYER_STATE).setDisguised(true);
                officer.getData(ModAttachments.PLAYER_STATE).activate(com.codex.blacklight.power.PowerForm.NONE);
            }
        }
        var person=household(level,home,west.id);var neighbour=household(level,eastHome,east.id);actors.add(person);actors.add(neighbour);
        var identity=person.getUUID();long day=level.getDayTime();level.setDayTime(14500);
        var westStore=DistrictOperations.box(level,west.box);var eastStore=DistrictOperations.box(level,east.box);
        t.startSequence().thenWaitUntil(()->{
                for(var station:line.posts)DistrictEngineers.step(level,data,line,station);
                t.assertTrue(CivilProtection.capacity(level,data,west)==8&&CivilProtection.capacity(level,data,east)==8,"both camps open: west="+CivilProtection.capacity(level,data,west)+" east="+CivilProtection.capacity(level,data,east)+" work="+army.fronts.get(west.id).built+"/"+army.fronts.get(east.id).built+" risk="+CityEcology.zone(level,west.box)+"/"+CityEcology.zone(level,east.box));
            })
            .thenExecute(()->{
                t.assertTrue(issue(outsider,Action.CIVIL_CAMP,west,home)==0,"guest cannot issue a civilian policy");
                t.assertTrue(issue(officer,Action.CIVIL_HOME,east,eastHome)==1&&issue(officer,Action.CIVIL_CAMP,west,home)==1,"two distinct policies accepted");
                t.assertTrue(issue(officer,Action.CIVIL_RATIONS,west,home)==1&&west.id.equals(line.dispatchChoice(data).id)
                        &&issue(officer,Action.CIVIL_RATIONS,west,home)==0&&westStore.getItem(0).getCount()==4,"prioritized existing delivery without taking food at order time");
            }).thenWaitUntil(()->t.assertTrue(Boolean.FALSE.equals(west.campBeds.get(identity))&&person.activity()==CityResident.Activity.EVACUATE,"household leaves home before receipt"))
            .thenExecute(()->{
                t.assertTrue(westStore.getItem(0).getCount()==4&&!east.campBeds.containsKey(neighbour.getUUID()),"no food debited in transit");
                var held=westStore.removeItem(0,3);
                t.assertTrue(CivilProtection.destination(level,data,data.civil.at(home),home)==null,"last loaf already promised to the travelling resident");
                westStore.getItem(0).grow(held.getCount());westStore.setChanged();
                var disk=MilitaryCampaignData.load(data.save(new CompoundTag(),level.registryAccess()),level.registryAccess());
                t.assertTrue(disk.civil.at(home).rule()==TheaterView.CivilRule.CAMP&&disk.civil.at(eastHome).rule()==TheaterView.CivilRule.HOME
                        &&Boolean.FALSE.equals(disk.lineFor(west.id).post(west.id).campBeds.get(identity)),"policy and pending place survive reload");
            }).thenWaitUntil(()->t.assertTrue(Boolean.TRUE.equals(west.campBeds.get(identity))&&west.box.closerToCenterThan(person.position(),6),"original resident reached local camp"))
            .thenExecute(()->{
                t.assertTrue(person.provisions()==1&&DistrictOperations.stock(westStore)==3&&neighbour.activity()==CityResident.Activity.SHELTER
                        &&eastHome.closerToCenterThan(neighbour.position(),3),"one meal issued, neighbour stayed home");
                var foreign=new SwarmCampaignRequestPayload(Action.CIVIL_EVACUATE,1,west.id,home,UUID.randomUUID());
                t.assertTrue(SwarmCampaignSystem.control(officer,foreign).affected()==0,"unknown destination cannot replace the order");
                var order=new SwarmCampaignRequestPayload(Action.CIVIL_EVACUATE,1,west.id,home,east.id);
                t.assertTrue(SwarmCampaignSystem.control(officer,order).affected()==1&&data.civil.at(home).receiver().equals(east.id),"explicit receiving camp independent of signer");
                data.survey.remember(officer.getUUID(),CommandAccess.current(officer),data);
                var notes=data.trails.view(officer,null);t.assertTrue(notes.stream().anyMatch(n->n.source()==TheaterView.Source.FILE&&east.box.equals(n.goal()))&&data.trails.view(outsider,null).isEmpty(),"only copied orders contain intended destination");
             }).thenWaitUntil(()->t.assertTrue(Boolean.TRUE.equals(east.campBeds.get(identity))&&!west.campBeds.containsKey(identity),"same person checked into another sector"))
             .thenExecute(()->{
                 t.assertTrue(person.residence().equals(home)&&DistrictOperations.stock(eastStore)==4,"original home and carried loaf preserved");
                 var primary=new SwarmCampaignRequestPayload(Action.CIVIL_CAMP,1,west.id,home,east.id);
                 var backup=new SwarmCampaignRequestPayload(Action.CIVIL_FALLBACK,1,west.id,home,west.id);
                 t.assertTrue(SwarmCampaignSystem.control(officer,primary).affected()==1&&SwarmCampaignSystem.control(outsider,backup).affected()==0&&SwarmCampaignSystem.control(officer,backup).affected()==1,"fallback requires explicit authorization from signer");
                 east.retreat=1200;
                 var disk=MilitaryCampaignData.load(data.save(new CompoundTag(),level.registryAccess()),level.registryAccess());
                 t.assertTrue(west.id.equals(disk.civil.at(home).fallback()),"signed fallback saved");
             }).thenWaitUntil(()->t.assertTrue(Boolean.TRUE.equals(west.campBeds.get(identity))&&!east.campBeds.containsKey(identity)&&west.box.closerToCenterThan(person.position(),6),"original evacuee walked into fallback camp"))
             .thenExecute(()->{
                 System.out.println("FALLBACK18 resident="+identity+" closed="+east.id+" checkedIn="+west.id);east.retreat=0;
                 t.assertTrue(issue(officer,Action.CIVIL_ROUTINE,west,home)==1,"order lifted for this home sector");
            }).thenWaitUntil(()->t.assertTrue(home.closerToCenterThan(person.position(),3)&&!east.campBeds.containsKey(identity),"same person physically returned home"))
            .thenExecute(()->{
                t.assertTrue(data.civil.at(eastHome).rule()==TheaterView.CivilRule.HOME&&data.civil.view(data,null).isEmpty(),"other policy persisted without a personal policy overlay");
                 System.out.println("CIVIL16 resident="+identity+" regionA=camp>evacuate>routine regionB=home capacity=8 route=home>westCamp>eastCamp>home westFood=4>3 campLedger=0");
                 westStore.setItem(0,new ItemStack(Items.BREAD,12));actors.add(household(level,home.south(),west.id));actors.add(household(level,home.north(),west.id));
                 t.assertTrue(issue(officer,Action.CIVIL_CAMP_PAIR,west,home)==1&&issue(officer,Action.CIVIL_CAMP_PAIR,west,home)==0,"one signed batch of two");
             }).thenWaitUntil(()->t.assertTrue(west.campBeds.size()==2&&west.campBeds.values().stream().allMatch(Boolean.TRUE::equals),"two original arrivals"))
             .thenIdle(40).thenExecute(()->{t.assertTrue(west.campBeds.size()==2&&issue(outsider,Action.CIVIL_MORE,west,home)==0&&issue(officer,Action.CIVIL_MORE,west,home)==1&&issue(officer,Action.CIVIL_MORE,west,home)==0,"third waits for new signature");})
             .thenWaitUntil(()->t.assertTrue(west.campBeds.size()==3&&west.campBeds.values().stream().allMatch(Boolean.TRUE::equals),"third original arrived"))
             .thenExecute(()->{System.out.println("BATCH19 before=2 after=3 original="+identity);
                data.civil.retire(east.id);data.civil.retire(west.id);data.lines.remove(line);
                if(old==null)data.theaters.remove(false);else data.theaters.put(false,old);
                actors.forEach(Entity::discard);tickets.forEach(k->level.setChunkForced(k.x,k.z,false));level.setDayTime(day+t.getTick());
            }).thenSucceed();
    }
}
