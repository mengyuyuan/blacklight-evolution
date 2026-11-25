package com.codex.blacklight.city;

import com.codex.blacklight.registry.ModEntities;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class CityFreightGameTest {
    private static final net.minecraft.server.level.TicketType<UUID> FREIGHT_TEST=
            net.minecraft.server.level.TicketType.create("blacklight_freight_test",UUID::compareTo);
    @GameTest(template="blackwatch_arena",batch="civic_districts31")
    public static void freshIndependentServiceAreasPrioritizeAnActualShelter(GameTestHelper h){
        var district=new CrisisDistrict();
        var donor=district.ward(new BlockPos(670,64,820));var ordinary=district.ward(new BlockPos(850,64,820));
        var shelter=district.ward(new BlockPos(256,64,858));var other=district.ward(new BlockPos(1024,64,860));
        long now=400;
        for(var ward:List.of(donor,ordinary,shelter,other))ward.market=ward.center;
        for(var ward:List.of(shelter,other)){ward.stage=3;ward.observedThreats=5;ward.assessedAt=now;ward.shelter=ward.center.south();}
        h.assertTrue(district.hotCommunities(now)==2&&district.hotCommunities(now+1201)==0,"reports from two road catchments expire independently of the saved crisis stage");
        var snapshot=new CompoundTag();var stations=new CompoundTag();
        for(var ward:List.of(donor,ordinary,shelter)){var entry=new CompoundTag();entry.putIntArray("stock",new int[]{ward==donor?8:0,ward==donor?0:8,0});
            entry.putLong("inspectedUntil",now+600);stations.put(Long.toString(CrisisDistrict.sector(ward.center)),entry);}
        snapshot.put("exchanges",stations);district.freight.load(snapshot);
        district.freight.advance(district,now);var trips=district.freight.save().getList("loads",Tag.TAG_COMPOUND);
        h.assertTrue(trips.size()==1&&trips.getCompound(0).getLong("to")==CrisisDistrict.sector(shelter.center)
                &&ordinary.stage==0&&donor.stage==0,"city coordinates an original waybill without closing the unaffected markets");
        h.succeed();
    }
    @GameTest(template="blackwatch_arena",batch="mutual_aid31",timeoutTicks=400)
    public static void neighborsShipPaidRationsAndFinishAtTheStaffedReception(GameTestHelper h){
        var level=h.getLevel().getServer().getLevel(CrisisDistrict.STORY);
        var city=new CrisisDistrict();var home=city.ward(new BlockPos(670,215,820));var source=city.ward(new BlockPos(850,215,820));
        home.reported=true;home.market=home.center;source.market=source.center;
        var tickets=new ArrayList<ChunkPos>();
        var lease=UUID.randomUUID();
        for(var w:List.of(home,source)){var c=new ChunkPos(w.center);tickets.add(c);level.getChunkSource().addRegionTicket(FREIGHT_TEST,c,3,lease);
            for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++)level.getChunk(c.x+x,c.z+z);}
        h.startSequence().thenWaitUntil(()->{level.resetEmptyTime();h.assertTrue(SwarmCampaignSystem.returnPositionLoaded(level,home.market)&&SwarmCampaignSystem.returnPositionLoaded(level,source.market),"markets and receivers loaded");})
                .thenExecute(()->{
                    var people=new ArrayList<CityResident>();var p=net.neoforged.neoforge.common.util.FakePlayerFactory.get(level,
                            new com.mojang.authlib.GameProfile(UUID.randomUUID(),"AidRunner"));
                    long day=level.getDayTime();
                    try{
                        level.getServer().overworld().setDayTime(2000);h.assertTrue(level.getDayTime()==2000,"story market observes opening time");
                        for(var w:List.of(home,source)){
                            level.setBlockAndUpdate(w.market,Blocks.BARREL.defaultBlockState());
                            var resident=ModEntities.CITY_RESIDENT.get().create(level);resident.setNoAi(true);resident.setPos(w.market.above().getBottomCenter());
                            level.addFreshEntity(resident);w.street.enroll(resident);people.add(resident);
                        }
                        p.setPos(source.market.above().getBottomCenter());level.addNewPlayer(p);
                        var src=DistrictOperations.box(level,source.market);var dst=DistrictOperations.box(level,home.market);
                        DistrictOperations.transfer(src,12,true);
                        home.relief.step(level,city,home);
                        h.assertTrue(source.market.equals(home.relief.supplier)&&home.relief.waybill==0,"identified connected staffed market; its last twelve loaves stay local");
                        DistrictOperations.transfer(src,4,true);home.relief.step(level,city,home);home.relief.step(level,city,home);
                        h.assertTrue(home.relief.waybill==1&&DistrictOperations.stock(src)==12&&city.freight.save().getList("loads",10).size()==1,"one paid original shipment");
                        var restored=CrisisDistrict.load(city.save(new CompoundTag(),level.registryAccess()),level.registryAccess());
                        var reception=restored.known(home.center);long firstPulse=(level.getGameTime()/200+1)*200;
                        for(long now=firstPulse;now<firstPulse+24000;now+=200)restored.freight.advance(restored,now);
                        h.assertTrue(reception.relief.arrived&&!reception.relief.received&&DistrictOperations.stock(dst)==0,"arrival awaits a receiving person");
                        restored.freight.observe(level,reception);restored.freight.observe(level,reception);
                        reception.relief.step(level,restored,reception);
                        h.assertTrue(reception.relief.received&&!reception.relief.finished&&DistrictOperations.stock(dst)==4,"four portions deposited once; player is still away");
                        p.setPos(home.market.above().getBottomCenter());reception.relief.step(level,restored,reception);
                        h.assertTrue(reception.relief.finished&&restored.freight.save().getLong("serial")==1,"cooperative meeting closes the original case");
                        var alternate=CrisisDistrict.load(restored.save(new CompoundTag(),level.registryAccess()),level.registryAccess());
                        var alternateHome=alternate.known(home.center);
                        alternateHome.assessedAt=level.getGameTime();alternateHome.observedThreats=4;
                        alternateHome.stage=4;alternateHome.shelter=alternateHome.market;
                        alternateHome.relief.step(level,alternate,alternateHome);
                        h.assertTrue(alternateHome.relief.ending==0,"rations alone do not establish a staffed safe zone");
                        var guide=ModEntities.CITY_RESIDENT.get().create(level);guide.setNoAi(true);
                        guide.setPos(p.position());level.addFreshEntity(guide);people.add(guide);alternateHome.street.enroll(guide);
                        guide.getPersistentData().putBoolean("CivicService",true);
                        alternateHome.relief.step(level,alternate,alternateHome);
                        h.assertTrue(alternateHome.relief.ending==2,"evacuation ending needs an actual guide and resident at a provisioned shelter");
                        reception.assessedAt=level.getGameTime();reception.relief.step(level,restored,reception);
                        var ended=CrisisDistrict.load(restored.save(new CompoundTag(),level.registryAccess()),level.registryAccess()).known(home.center);
                        h.assertTrue(ended.relief.ending==1,"peaceful resolution persists without reissuing the mission");
                        var cityCase=new CrisisDistrict();
                        var first=cityCase.ward(home.center);first.preset=0;first.spokeAtMarket=true;
                        first.sighting=home.market.south();first.reported=true;first.relief.finished=true;
                        first.market=home.market;first.street.enroll(people.getFirst());
                        var second=cityCase.ward(new BlockPos(1024,215,860));
                        for(var w:List.of(first,second)){w.stage=4;w.assessedAt=level.getGameTime();w.observedThreats=5;}
                        first.score=70;second.score=65;first.relief.step(level,cityCase,first);
                        h.assertTrue(first.relief.incidentSites.size()==2&&first.relief.visits==0,"two distinct reported communities require two site visits");
                        first.stage=0;first.observedThreats=0;first.relief.step(level,cityCase,first);
                        var remaining=CrisisDistrict.load(cityCase.save(new CompoundTag(),level.registryAccess()),level.registryAccess());
                        var origin=remaining.known(first.center);
                        h.assertTrue(origin.relief.visits==1&&origin.relief.ending==0&&second.center.equals(remaining.assignment(level).goal()),
                                "after restart the map points to the second address, not the completed one");
                        var current=CrisisDistrict.get(level);
                        try{
                            level.getDataStorage().set("blacklight_crisis",remaining);
                            var mapQuery=new com.codex.blacklight.network.SwarmCampaignRequestPayload(
                                    com.codex.blacklight.network.SwarmCampaignRequestPayload.Action.PERSONAL_ATLAS,1,null);
                            var map=SwarmCampaignSystem.control(p,mapQuery).city();
                            h.assertTrue(map.theater().atlas().futian()&&map.chapter().goal().equals(second.center)
                                    &&map.theater().posts().isEmpty(),"story atlas carries the shared next destination and private-observer lens");
                        }finally{level.getDataStorage().set("blacklight_crisis",current);}
                        var next=remaining.known(second.center);next.civilians=8;
                        for(int i=0;i<8;i++){var resident=ModEntities.CITY_RESIDENT.get().create(level);next.street.enroll(resident);next.street.loss(resident.getUUID());}
                        p.setPos(second.center.getBottomCenter());origin.relief.step(level,remaining,origin);
                        h.assertTrue(origin.relief.ending==4&&origin.relief.visits==2&&origin.relief.reopened==1&&origin.relief.lost==1,"city outcome preserves the different local results");
                        System.out.println("CITY31 reports=2 visits=2 reopened=1 lost=1 resumedAtSecondWard=true");
                        System.out.println("AID31 before=16 donor=12 received=4 originalWaybill=1 resumed=true metResident=true");
                    }finally{
                        people.forEach(net.minecraft.world.entity.Entity::discard);p.discard();level.getServer().overworld().setDayTime(day);tickets.forEach(c->level.getChunkSource().removeRegionTicket(FREIGHT_TEST,c,3,lease));
                    }
                }).thenSucceed();
    }
    @GameTest(template="blackwatch_arena",batch="freight29",timeoutTicks=100)
    public static void checkpointClearanceExpiresAfterTheOfficerLeaves(GameTestHelper h){
        var level=h.getLevel();
        var district=new CrisisDistrict();
        var gate=h.absolutePos(new BlockPos(5,3,5));
        var ward=district.ward(gate);
        ward.stage=2;ward.cordon=gate;ward.market=gate.south(2);
        var donor=district.ward(gate.east(128));
        long key=CrisisDistrict.sector(gate),from=CrisisDistrict.sector(donor.center),now=level.getGameTime();
        long next=(now/200+1)*200;
        // The released .29 stored three stock counters and a checked bit beside each in-flight load.
        var old=new CompoundTag();var exchanges=new CompoundTag();
        exchanges.putIntArray(Long.toString(key),new int[]{0,0,2,1});
        exchanges.putIntArray(Long.toString(from),new int[]{3,0,0,0});
        old.put("exchanges",exchanges);old.putLong("last",now);old.putLong("serial",7);
        var trip=new CompoundTag();trip.putLong("id",7);trip.putLong("from",from);trip.putLong("to",key);
        trip.putInt("cargo",4);trip.putLongArray("road",new long[]{gate.asLong()});trip.putLong("due",next);
        var loads=new ListTag();loads.add(trip);old.put("loads",loads);district.freight.load(old);
        h.assertTrue(!district.freight.blocked(district,gate.asLong(),now+600)
                &&district.freight.blocked(district,gate.asLong(),now+601),"old checked bit expires relative to saved world time");
        var guard=ModEntities.MILITARY_SOLDIER.get().create(level);
        guard.setPos(gate.getBottomCenter());guard.getPersistentData().putLong(CrisisDistrict.HOME,ward.center.asLong());
        guard.getPersistentData().putInt("CrisisDuty",2);level.addFreshEntity(guard);
        try{
            ward.street.staff(level,ward,List.of(guard),null);
            district.freight.observe(level,ward);
            var restored=CrisisDistrict.load(district.save(new CompoundTag(),level.registryAccess()),level.registryAccess());
            var post=restored.known(gate);
            h.assertTrue(post.street.inspector(level,post)&&!restored.freight.blocked(restored,gate.asLong(),now+600)
                    &&restored.freight.blocked(restored,gate.asLong(),now+601),"rostered person and finite observation survive save/load");
            guard.setPos(gate.east(10).getBottomCenter());restored.freight.observe(level,post);
            restored.freight.advance(restored,next);
            var held=restored.freight.save().getList("loads",Tag.TAG_COMPOUND);
            h.assertTrue(held.size()==1&&held.getCompound(0).getLong("id")==7&&held.getCompound(0).getInt("step")==0,
                    "original waybill held when the officer steps away");
            guard.setPos(gate.getBottomCenter());restored.freight.observe(level,post);
            restored.freight.advance(restored,next+200);
            guard.discard();restored.freight.observe(level,post);
            var end=restored.freight.save();var stock=end.getCompound("exchanges");
            h.assertTrue(restored.freight.blocked(restored,gate.asLong(),now)&&end.getList("loads",Tag.TAG_COMPOUND).isEmpty()
                    &&stock.getCompound(Long.toString(key)).getIntArray("stock")[2]==6
                    &&stock.getCompound(Long.toString(from)).getIntArray("stock")[0]==3&&end.getLong("serial")==7,
                    "same shipment delivered once after return; missing officer closes gate");
            System.out.println("FREIGHT30 originalWaybill=7 heldAtStep=0 delivered=4 waiting=6 donor=3 missingBlocked=true legacyMigrated=true");
        }finally{if(!guard.isRemoved())guard.discard();}
        h.succeed();
    }
    @GameTest(template="blackwatch_arena",batch="freight29",timeoutTicks=700)
    public static void oneWaybillSurvivesRoadClosureAndReload(GameTestHelper h){
        var l=h.getLevel().getServer().getLevel(CrisisDistrict.SANDBOX);
        var d=new CrisisDistrict();
        var a=d.ward(new BlockPos(670,210,820));var b=d.ward(new BlockPos(850,210,820));
        var chunks=new ArrayList<ChunkPos>();
        var lease=UUID.randomUUID();
        for(var w:List.of(a,b)){
            var c=new ChunkPos(w.center);chunks.add(c);l.getChunkSource().addRegionTicket(FREIGHT_TEST,c,3,lease);
            // Vanilla prepareEntityTickingChunk requires the full 5 x 5 square. The accelerated
            // game-test clock can use up the test window while neighbouring city chunks generate.
            for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++)l.getChunk(c.x+x,c.z+z);
        }
        h.startSequence().thenWaitUntil(()->{l.resetEmptyTime();for(var w:List.of(a,b)){
            var c=new ChunkPos(w.center);h.assertTrue(l.isPositionEntityTicking(w.center)&&l.areEntitiesLoaded(c.toLong()),
                    "market "+c+" full="+l.hasChunkAt(w.center)+" ticking="+l.isPositionEntityTicking(w.center)+" entities="+l.areEntitiesLoaded(c.toLong()));}})
            .thenExecute(()->{
                l.getServer().overworld().setDayTime(2000);h.assertTrue(l.getDayTime()==2000,"waybill starts during trading hours");
                for(var w:List.of(a,b)){
                    w.market=w.center;l.setBlockAndUpdate(w.market,Blocks.BARREL.defaultBlockState());
                    var seller=ModEntities.CITY_RESIDENT.get().create(l);seller.setPos(w.market.above().getBottomCenter());
                    seller.setPersistenceRequired();l.addFreshEntity(seller);w.street.enroll(seller);
                }
                DistrictOperations.transfer(DistrictOperations.box(l,a.market),28,true);
            })
            .thenWaitUntil(()->h.assertTrue(a.street.isOpen(l,a)&&b.street.isOpen(l,b),"two original sellers"))
            .thenExecute(()->{
                var src=DistrictOperations.box(l,a.market);var dest=DistrictOperations.box(l,b.market);
                d.freight.observe(l,a);d.freight.observe(l,b);
                h.assertTrue(DistrictOperations.stock(src)==20&&DistrictOperations.stock(dest)==0,"dispatch warehouse paid eight portions");
                d.freight.advance(d,200);var started=d.freight.save();var trip=started.getList("loads",10).getCompound(0);
                h.assertTrue(trip.getInt("cargo")==4&&trip.getLong("id")==1,"one identified load");
                var restored=CrisisDistrict.load(d.save(new CompoundTag(),l.registryAccess()),l.registryAccess());
                restored.known(b.center).stage=3;
                for(long now=400;now<=24000;now+=200)restored.freight.advance(restored,now);
                var stopped=restored.freight.save().getList("loads",10);
                h.assertTrue(stopped.size()==1&&stopped.getCompound(0).getLong("id")==1&&DistrictOperations.stock(dest)==0,"no arrival through closed road");
                restored.known(b.center).stage=0;
                for(long now=24200;now<=48000;now+=200)restored.freight.advance(restored,now);
                restored.freight.observe(l,restored.known(b.center));
                restored.freight.observe(l,restored.known(b.center));
                h.assertTrue(DistrictOperations.stock(src)==20&&DistrictOperations.stock(dest)==8,"two actual loads collected once");
                System.out.println("FREIGHT29 original=28 donor=20 received=8 closed=true resumed=true, dispatches="+restored.freight.save().getLong("serial"));
                chunks.forEach(c->l.getChunkSource().removeRegionTicket(FREIGHT_TEST,c,3,lease));
            }).thenSucceed();
    }
}
