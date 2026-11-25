package com.codex.blacklight.city;

import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.network.TheaterView;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class CivicRoadGameTest {
    @GameTest(template="blackwatch_arena",batch="civil_road_network",timeoutTicks=4200)
    public static void originalApplicantsChangeCampsWithoutDuplicatingPeopleOrFood(GameTestHelper h){
        var l=h.getLevel().getServer().getLevel(CityTravel.CITY);var d=MilitaryCampaignData.get(l);var home=new BlockPos(214,64,78);var prior=d.theaters.put(false,new TheaterArmy(false));var a=d.theaters.get(false);
        var storage=l.getServer().overworld().getDataStorage();var outbreak=com.codex.blacklight.infection.OutbreakData.get(l.getServer());storage.set("blacklight_outbreak",new com.codex.blacklight.infection.OutbreakData());
        var spawning=l.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING);boolean prevSpawn=spawning.get();spawning.set(false,l.getServer());
        var c=new DistrictCampaign(home.west(4),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),home);d.lines.add(c);var tickets=new ArrayList<ChunkPos>();var actors=new ArrayList<Entity>();
        for(int x=12;x<=22;x++)for(int z=4;z<=5;z++){if(l.setChunkForced(x,z,true))tickets.add(new ChunkPos(x,z));l.getChunk(x,z);}
        for(var at:BlockPos.betweenClosed(home.offset(-10,-1,-7),home.offset(138,3,7)))l.setBlock(at,at.getY()==63?Blocks.STONE.defaultBlockState():Blocks.AIR.defaultBlockState(),2);
        for(int x:new int[]{214,298,338}){var p=new DistrictCampaign.Post(UUID.randomUUID(),new BlockPos(x,64,81),false);c.posts.add(p);var f=a.register(p.id,p.box);f.nextMuster=l.getGameTime()+2400;
            l.setBlockAndUpdate(p.box,Blocks.BARREL.defaultBlockState());DistrictOperations.box(l,p.box).setItem(0,new ItemStack(Items.BREAD,x==214?1:x==298?7:4));
            for(int i=0;i<2;i++){var wall=DistrictEngineers.site(p.box,i);l.setBlockAndUpdate(wall,Blocks.COBBLESTONE_WALL.defaultBlockState());a.works.add(wall.asLong());var s=(i==0?ModEntities.MILITARY_COMMANDER:ModEntities.MILITARY_SOLDIER).get().create(l);s.setPos(p.box.offset(i*2,0,2).getBottomCenter());s.setPersistenceRequired();s.setAutomaticUnitJoin(false);s.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0);l.addFreshEntity(s);actors.add(s);p.guards.add(s.getUUID());if(i==0)TheaterCommand.post(s,a,f,TheaterArmy.Grade.CORPS);}f.built=2;}
        var origin=c.posts.getFirst();var first=c.posts.get(1);var last=c.posts.getLast();var ids=new ArrayList<UUID>();long key=DistrictTerritory.cell(home);a.fronts.get(origin.id).wardPlan=2;
        var alarm=ModEntities.COMMON_INFECTED.get().create(l);alarm.setNoAi(true);alarm.setInvulnerable(true);alarm.setPos(home.west(5).getBottomCenter());l.addFreshEntity(alarm);
        h.startSequence().thenWaitUntil(()->h.assertTrue(CivilProtection.capacity(l,d,first)==8&&CivilProtection.capacity(l,d,last)==8,"two safe guarded camps: "+CivilProtection.capacity(l,d,first)+" / "+CivilProtection.capacity(l,d,last)+" ticking="+l.isPositionEntityTicking(first.box)+" risk="+CityEcology.zone(l,first.box)))
            .thenExecute(()->{DistrictOperations.box(l,origin.box).setItem(0,new ItemStack(Items.BREAD,8));DistrictOperations.box(l,first.box).setItem(0,new ItemStack(Items.BREAD,7));DistrictOperations.box(l,last.box).setItem(0,new ItemStack(Items.BREAD,4));
                for(int i=0;i<2;i++){var r=ModEntities.CITY_RESIDENT.get().create(l);var n=r.saveWithoutId(new CompoundTag());n.putLong("Residence",home.asLong());n.putUUID("RationPost",origin.id);n.putLong("NextMeal",l.getGameTime()+6000);r.load(n);r.setPos(home.south(i).getBottomCenter());r.setHealth(13+i);r.setPersistenceRequired();l.addFreshEntity(r);ids.add(r.getUUID());}})
            .thenWaitUntil(()->{DistrictCommand.decide(l,d,c,origin);h.assertTrue(d.civil.at(home)!=null&&d.civil.at(home).npc()!=null,"NPC signs after a real local observation: ward="+origin.ward+" local="+origin.residents);})
            .thenExecute(()->{System.out.println("CIVIC_AI21 signer="+d.civil.at(home).npc());alarm.discard();origin.retreat=10000;})
            .thenWaitUntil(()->h.assertTrue(first.campBeds.size()==2&&ids.stream().noneMatch(id->l.getEntity(id)!=null),"two original bodies departed off-camera, roll="+d.evacuees.summary(key,origin.id)))
            .thenExecute(()->{var copy=MilitaryCampaignData.load(d.save(new CompoundTag(),l.registryAccess()),l.registryAccess());h.assertTrue(copy.evacuees.save().equals(d.evacuees.save())&&copy.civil.at(home).network().size()==3&&copy.evacuees.summary(key,origin.id).moving()==2,"road cursors, body NBT and reception reservations survive save/load");first.retreat=10000;})
            .thenWaitUntil(()->h.assertTrue(first.campBeds.isEmpty()&&last.campBeds.size()==2,"rerouted original reservations: "+first.campBeds+" / "+last.campBeds))
            .thenWaitUntil(()->h.assertTrue(d.evacuees.summary(key,origin.id).arrived()==2&&ids.stream().allMatch(id->Boolean.TRUE.equals(last.campBeds.get(id))),"physical arrivals: "+d.evacuees.summary(key,origin.id)+" beds="+last.campBeds))
            .thenExecute(()->{for(int i=0;i<2;i++){var r=(CityResident)l.getEntity(ids.get(i));h.assertTrue(r!=null&&r.getHealth()==13+i&&r.residence().equals(home)&&r.provisions()==1,"same original, health, home and one loaf");}
                h.assertTrue(DistrictOperations.stock(DistrictOperations.box(l,first.box))==7&&DistrictOperations.stock(DistrictOperations.box(l,last.box))==2,"no ghost delivery or doubled food");
                 System.out.println("CIVIC21 ids="+ids+" home="+home+" campA="+first.box+" campB="+last.box+" A=7>7 B=4>2");
                 // Certify this particular scenario road as passable. The normal ledger must stop at actual obstructions.
                 for(var spot:ReliefRoads.between(ReliefRoads.boarding(key),last.box))if(l.hasChunkAt(spot)){l.setBlockAndUpdate(spot.below(),Blocks.STONE.defaultBlockState());l.setBlockAndUpdate(spot,Blocks.AIR.defaultBlockState());l.setBlockAndUpdate(spot.above(),Blocks.AIR.defaultBlockState());}spawning.set(true,l.getServer());})
            .thenWaitUntil(()->h.assertTrue(last.campBeds.size()==3,"one strategic applicant joined, gate="+ReliefRoads.boarding(key)+" counts="+Arrays.toString(d.households.counts(key))))
            .thenExecute(()->{spawning.set(false,l.getServer());var third=last.campBeds.keySet().stream().filter(id->!ids.contains(id)).findFirst().orElseThrow();ids.add(third);h.assertTrue(d.households.counts(key)[CityHouseholds.ROAD]==1&&DistrictOperations.stock(DistrictOperations.box(l,last.box))==2,"abstract departure debits one district resident and reserves, not consumes, one loaf");})
            .thenWaitUntil(()->h.assertTrue(Boolean.TRUE.equals(last.campBeds.get(ids.get(2)))&&l.getEntity(ids.get(2)) instanceof CityResident,"strategic enrollee arrives as the original booked body"))
             .thenExecute(()->{int[] n=d.households.counts(key);h.assertTrue(n[CityHouseholds.CAMP]==3&&n[CityHouseholds.ROAD]==0&&DistrictOperations.stock(DistrictOperations.box(l,last.box))==1,"strategic arrival conserves resident and rations");System.out.println("CENSUS21 district="+Arrays.toString(n)+" original="+ids.get(2));
                var office=new CommandAccess.Office(a,TheaterArmy.Grade.CORPS,a.fronts.get(last.id).leaf,false);
                int sectors=d.civil.citywide(d,office,last,l.getGameTime());long covered=0;
                for(long cell:d.households.sectors()){
                    var center=new BlockPos(ChunkPos.getX(cell)*256+128,64,ChunkPos.getZ(cell)*256+128);
                    h.assertTrue(d.civil.at(center)!=null&&d.civil.at(center).rule()==TheaterView.CivilRule.EVACUATE,"all home sectors received the same citywide dispatch");
                    covered+=Arrays.stream(d.households.counts(cell)).sum();
                }
                h.assertTrue(covered==10_000_000&&sectors==d.households.sectors().size(),"all ten million covered");
                int homeBefore=d.households.counts(key)[0];var gate=ReliefRoads.boarding(key);
                for(int i=0;i<16;i++)d.evacuees.sendRegistered(l,d,gate,last,d.civil.at(home));
                h.assertTrue(last.promisedMeals()==1&&d.households.counts(key)[0]==homeBefore-1&&DistrictOperations.stock(DistrictOperations.box(l,last.box))==1,"only one remaining ration reserved; further departures blocked");
                h.assertTrue(CivilProtection.openings(l,d,last)==0,"dispatch closes before food or beds can be overbooked");
                System.out.println("CITYORDER28 residents="+covered+" sectors="+sectors+" attempts=16 started=1");
                d.civil.retire(last.id);
                for(var id:ids)l.getEntity(id).discard();d.civil.retire(origin.id);d.lines.remove(c);if(prior==null)d.theaters.remove(false);else d.theaters.put(false,prior);actors.forEach(Entity::discard);tickets.forEach(t->l.setChunkForced(t.x,t.z,false));spawning.set(prevSpawn,l.getServer());storage.set("blacklight_outbreak",outbreak);}).thenSucceed();
    }
}
