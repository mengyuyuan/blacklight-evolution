package com.codex.blacklight.city;

import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.network.SwarmCampaignRequestPayload;
import com.codex.blacklight.state.EvolutionMilestones;
import com.mojang.authlib.GameProfile;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class SandboxContinuityGameTest {
    private static List<ChunkPos> tickets(ServerLevel l,BlockPos at){
        var added=new ArrayList<ChunkPos>();for(int x=(at.getX()-18)>>4;x<=(at.getX()+18)>>4;x++)
            for(int z=(at.getZ()-18)>>4;z<=(at.getZ()+18)>>4;z++)if(l.setChunkForced(x,z,true))added.add(new ChunkPos(x,z));
        return added;
    }
    @GameTest(template="blackwatch_arena",batch="sandbox_relief34",timeoutTicks=1400)
    public static void twoOccupiedSectorsCompeteForOnePhysicalReliefParty(GameTestHelper h){
        var l=h.getLevel().getServer().getLevel(CrisisDistrict.SANDBOX);var d=MilitaryCampaignData.get(l);
        var home=new DistrictCampaign.Post(UUID.randomUUID(),new BlockPos(778,225,1034),false);
        var west=new DistrictCampaign.Post(UUID.randomUUID(),home.box.west(22),false);var north=new DistrictCampaign.Post(UUID.randomUUID(),home.box.north(22),false);
        var sites=List.of(home,west,north);var tickets=new ArrayList<ChunkPos>();for(var p:sites)tickets.addAll(tickets(l,p.box));
        var original=new LinkedHashSet<UUID>();var party=new LinkedHashSet<UUID>();
        h.startSequence().thenWaitUntil(()->h.assertTrue(sites.stream().allMatch(p->SwarmCampaignSystem.returnPositionLoaded(l,p.box)),"three adjacent sector posts loaded"))
          .thenExecute(()->{for(var pos:BlockPos.betweenClosed(home.box.offset(-28,-1,-28),home.box.offset(7,-1,7)))l.setBlockAndUpdate(pos,Blocks.STONE.defaultBlockState());
             for(var p:sites){h.assertTrue(d.crisisPosts.putIfAbsent(p.id,p)==null,"isolated post");l.setBlockAndUpdate(p.box,Blocks.BARREL.defaultBlockState());}
             home.stock=DistrictOperations.transfer(DistrictOperations.box(l,home.box),8,true);
             for(int i=1;i<=3;i++){var s=ModEntities.MILITARY_SOLDIER.get().create(l);s.setPos(home.box.south(i).getBottomCenter());s.setPersistenceRequired();s.setAutomaticUnitJoin(false);h.assertTrue(l.addFreshEntity(s),"original volunteer");original.add(s.getUUID());home.guards.add(s.getUUID());}
             for(var p:List.of(west,north))DistrictTerritory.capture(l,d,p,1,0);
             long now=l.getGameTime();for(var p:List.of(west,north)){var t=d.territories.get(DistrictTerritory.cell(p.box));t.nextAttempt=now;DistrictTerritory.attempt(l,d,t,p,now);}
             party.addAll(d.territories.get(DistrictTerritory.cell(west.box)).party);
             var standby=d.territories.get(DistrictTerritory.cell(north.box));h.assertTrue(party.size()==2&&original.containsAll(party)&&standby.party.isEmpty()&&standby.source==null&&home.stock==4,"two dispatched, one stays; second sector cannot spend the same guards: "+party+" / "+standby.party+" stock="+home.stock);
             var disk=MilitaryCampaignData.load(d.save(new CompoundTag(),l.registryAccess()),l.registryAccess());h.assertTrue(disk.territories.get(DistrictTerritory.cell(west.box)).party.equals(party)&&disk.crisisPosts.get(home.id).stock==4,"paid party survives save");
          }).thenWaitUntil(()->h.assertTrue(!d.occupied(west.box),"relief actually arrived and held the post: "+party.stream().map(l::getEntity).map(e->e==null?"absent":e.position().toString()).toList()))
          .thenExecute(()->{h.assertTrue(d.occupied(north.box)&&home.guards.size()==1&&west.guards.containsAll(party)&&party.stream().noneMatch(home.guards::contains)&&DistrictOperations.stock(DistrictOperations.box(l,home.box))==4,"one transfer, one still occupied");
             System.out.println("RELIEF34 original="+original+" arrived="+party+" remaining="+home.guards+" paid=4 secondOccupied=true");for(var id:original)if(l.getEntity(id)!=null)l.getEntity(id).discard();for(var p:sites){d.crisisPosts.remove(p.id);d.territories.remove(DistrictTerritory.cell(p.box));}tickets.forEach(c->l.setChunkForced(c.x,c.z,false));}).thenSucceed();
    }
    @GameTest(template="blackwatch_arena",batch="sandbox_housing34",timeoutTicks=1600)
    public static void twoOriginalNeighborsReachBedsThenOneResettlesAndOneReturns(GameTestHelper h){
        var l=h.getLevel().getServer().getLevel(CrisisDistrict.SANDBOX);var d=MilitaryCampaignData.get(l);var city=CrisisDistrict.get(l);
        var home=new BlockPos(1012,235,540);var haven=home.east(28);var old=city.ward(home);var dest=city.ward(haven);
        var camp=new DistrictCampaign.Post(UUID.randomUUID(),haven.north(6),false);var evacuated=new ArrayList<CityResident>();
        var ts=tickets(l,home);ts.addAll(tickets(l,haven));var nurse=FakePlayerFactory.get(l,new GameProfile(UUID.randomUUID(),"Resettle34"));
        h.startSequence().thenWaitUntil(()->h.assertTrue(SwarmCampaignSystem.returnPositionLoaded(l,home)&&SwarmCampaignSystem.returnPositionLoaded(l,haven),"both streets updating"))
          .thenExecute(()->{
             for(var pos:BlockPos.betweenClosed(home.offset(-4,-1,-10),haven.offset(9,-1,6)))l.setBlock(pos,Blocks.STONE.defaultBlockState(),2);
             old.market=home;dest.shelter=haven;dest.market=haven.east(5);
             l.setBlockAndUpdate(haven,Blocks.BARREL.defaultBlockState());l.setBlockAndUpdate(camp.box,Blocks.BARREL.defaultBlockState());
             camp.stock=DistrictOperations.transfer(DistrictOperations.box(l,camp.box),7,true);DistrictOperations.transfer(DistrictOperations.box(l,haven),4,true);
             for(int i=0;i<2;i++){var foot=haven.offset(i*2,0,2);var b=Blocks.WHITE_BED.defaultBlockState().setValue(net.minecraft.world.level.block.BedBlock.FACING,net.minecraft.core.Direction.SOUTH);
                 l.setBlock(foot,b,2);l.setBlock(foot.south(),b.setValue(net.minecraft.world.level.block.BedBlock.PART,net.minecraft.world.level.block.state.properties.BedPart.HEAD),3);}
             var s=ModEntities.MILITARY_SOLDIER.get().create(l);s.setPos(camp.box.east(2).getBottomCenter());s.setNoAi(true);l.addFreshEntity(s);camp.guards.add(s.getUUID());d.crisisPosts.put(camp.id,camp);
             for(int i=0;i<2;i++){var r=ModEntities.CITY_RESIDENT.get().create(l);var at=home.south(i+1);r.setPos(at.getBottomCenter());r.setPersistenceRequired();var n=r.saveWithoutId(new CompoundTag());n.putLong("Residence",at.asLong());n.putLong("MeetingPlace",at.asLong());n.putLong("NextMeal",0);r.load(n);
                 r.getPersistentData().putLong(CrisisDistrict.HOME,old.center.asLong());h.assertTrue(l.addFreshEntity(r),"original neighbor joined");old.street.enroll(r);evacuated.add(r);}
             DistrictTerritory.capture(l,d,new DistrictCampaign.Post(UUID.randomUUID(),home,false),1,0);
          }).thenWaitUntil(()->h.assertTrue(camp.campBeds.size()==2&&camp.campBeds.containsValue(false)&&DistrictOperations.stock(DistrictOperations.box(l,haven))==4,"two bed reservations before arrival, no food issued: "+camp.campBeds))
          .thenWaitUntil(()->h.assertTrue(evacuated.stream().allMatch(r->Boolean.TRUE.equals(camp.campBeds.get(r.getUUID()))&&haven.closerToCenterThan(r.position(),5)),"originals at shelter: "+camp.campBeds+" pos="+evacuated.stream().map(r->r.blockPosition()+":"+r.activity()).toList()))
          .thenExecute(()->{
             h.assertTrue(DistrictOperations.stock(DistrictOperations.box(l,haven))==2&&DistrictOperations.stock(DistrictOperations.box(l,camp.box))==7,"intake, not station, provided two portions");
             var moved=evacuated.getFirst();nurse.setGameMode(GameType.SURVIVAL);nurse.setPos(moved.position());nurse.setShiftKeyDown(true);moved.mobInteract(nurse,net.minecraft.world.InteractionHand.MAIN_HAND);
             var copy=CrisisDistrict.load(city.save(new CompoundTag(),l.registryAccess()),l.registryAccess());var housing=copy.known(haven).houses;
             h.assertTrue(housing.size()==1&&Objects.equals(housing.get(moved.getUUID()),moved.residence().asLong())&&dest.street.localResident(moved)&&!old.street.localResident(moved)&&camp.campBeds.size()==1,"same original rehoused and old job vacated");
             d.territories.get(DistrictTerritory.cell(home)).occupied=false;
          }).thenWaitUntil(()->{var r=evacuated.getLast();h.assertTrue(camp.campBeds.isEmpty()&&r.residence().closerToCenterThan(r.position(),4)&&old.street.localResident(r),"original returns to old home: "+r.position()+" "+camp.campBeds);})
          .thenExecute(()->{System.out.println("HOUSING34 rehoused="+evacuated.getFirst().getUUID()+" bed="+evacuated.getFirst().residence()+" returned="+evacuated.getLast().getUUID()+" intake=4->2 campSlots=0");
             for(var r:evacuated)r.discard();for(var id:camp.guards)if(l.getEntity(id)!=null)l.getEntity(id).discard();d.crisisPosts.remove(camp.id);d.territories.remove(DistrictTerritory.cell(home));ts.forEach(c->l.setChunkForced(c.x,c.z,false));}).thenSucceed();
    }
    @GameTest(template="blackwatch_arena",batch="sandbox_city33",timeoutTicks=600)
    public static void originalMarketTruckCarriesAPaidWaybillWithoutAPlayer(GameTestHelper h){
        var l=h.getLevel().getServer().getLevel(CrisisDistrict.SANDBOX);
        var at=new BlockPos(677,225,842);var end=at.east(192);var shelter=end.north(12);var tickets=tickets(l,at);tickets.addAll(tickets(l,end));tickets.addAll(tickets(l,shelter));
        for(var market:List.of(at,end,shelter)){var c=new ChunkPos(market);for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++)l.getChunk(c.x+x,c.z+z);}
        h.startSequence().thenWaitUntil(()->h.assertTrue(SwarmCampaignSystem.returnPositionLoaded(l,at.south())&&SwarmCampaignSystem.returnPositionLoaded(l,end.south())
              &&SwarmCampaignSystem.returnPositionLoaded(l,shelter)&&SwarmCampaignSystem.returnPositionLoaded(l,shelter.south()),"all three trading sites and their receivers ticking"))
          .thenExecute(()->{
            var city=new CrisisDistrict();var a=city.ward(at);var b=city.ward(end);a.market=at;b.market=end;
            var clockWorld=l.getServer().overworld();var before=clockWorld.getDayTime();clockWorld.setDayTime(1000);
            try{
                h.assertTrue(l.getDayTime()==1000,"sandbox observes opening time");
                for(var w:List.of(a,b)){
                    for(var pos:BlockPos.betweenClosed(w.center.offset(-15,-1,-15),w.center.offset(15,-1,15)))l.setBlockAndUpdate(pos,Blocks.STONE.defaultBlockState());
                    l.setBlockAndUpdate(w.center,Blocks.BARREL.defaultBlockState());
                    var resident=ModEntities.CITY_RESIDENT.get().create(l);resident.setPos(w.center.south().getBottomCenter());resident.setNoAi(true);
                    h.assertTrue(l.addFreshEntity(resident)&&l.getEntity(resident.getUUID())==resident,"original market vendor joined at "+w.center);w.street.enroll(resident);
                }
                var src=DistrictOperations.box(l,at);var dst=DistrictOperations.box(l,end);DistrictOperations.transfer(src,16,true);
                city.freight.observe(l,a);city.freight.observe(l,b);h.assertTrue(b.aidRequested&&!b.reported,"shortage without a police quest: staffed="+b.street.isOpen(l,b)+" stock="+DistrictOperations.stock(dst)+" demand="+city.freight.demand(b)+" day="+l.getDayTime());
                b.relief.step(l,city,b);h.assertTrue(b.relief.waybill==0&&DistrictOperations.stock(src)==16,"no driver cannot dispatch");
                a.street.staff(l,a,List.of(),null);b.relief.step(l,city,b);
                h.assertTrue(b.relief.waybill!=0&&DistrictOperations.stock(src)==12,"one original driver, paid manifest and local reserve");
                city.freight.drive(l,city);
                var disk=city.save(new CompoundTag(),l.registryAccess());var restored=CrisisDistrict.load(disk,l.registryAccess());
                var carrier=restored.freight.save().getCompound("carriers").getCompound(""+CrisisDistrict.sector(at));var truck=carrier.getUUID("truck");var driver=carrier.getUUID("driver");
                for(int i=0;i<900&&DistrictOperations.stock(dst)==0;i++){
                    restored.freight.drive(l,restored);restored.freight.advance(l,restored,(l.getGameTime()/200+2+i)*200);
                    restored.freight.observe(l,restored.known(end));
                }
                h.assertTrue(restored.known(end).relief.received&&DistrictOperations.stock(dst)==4&&DistrictOperations.stock(src)==12,"original cargo received once after reload");
                h.assertTrue(restored.freight.carrier(truck,driver),"same driver and truck on return");
                var branch=CrisisDistrict.load(disk,l.registryAccess());var emergency=branch.known(end);
                emergency.stage=3;emergency.shelter=shelter;l.setBlockAndUpdate(emergency.shelter,Blocks.BARREL.defaultBlockState());
                var helper=ModEntities.CITY_RESIDENT.get().create(l);helper.setPos(emergency.shelter.south().getBottomCenter());helper.setNoAi(true);
                helper.getPersistentData().putBoolean("CivicService",true);h.assertTrue(l.addFreshEntity(helper),"shelter receiver");
                var gate=branch.freight.save().getCompound("exchanges");var stock=gate.getCompound(""+CrisisDistrict.sector(end));stock.putLong("inspectedUntil",l.getGameTime()+100000);
                var freight=branch.freight.save();freight.put("exchanges",gate);var reroute=new CivicFreight();reroute.load(freight);
                // Distinct restore branch: the original vehicle UUID can only be materialized once.
                if(l.getEntity(truck) instanceof com.codex.blacklight.entity.MilitaryVehicle v){for(var passenger:List.copyOf(v.getPassengers()))passenger.remove(net.minecraft.world.entity.Entity.RemovalReason.UNLOADED_WITH_PLAYER);v.remove(net.minecraft.world.entity.Entity.RemovalReason.UNLOADED_WITH_PLAYER);}
                for(int i=0;i<1200&&!emergency.relief.received;i++){reroute.drive(l,branch);reroute.advance(l,branch,(l.getGameTime()/200+2+i)*200);}
                h.assertTrue(DistrictOperations.stock(dst)==4&&DistrictOperations.stock(DistrictOperations.box(l,emergency.shelter))==4&&emergency.relief.received,"alternate save delivered original bill only to new station: old="+DistrictOperations.stock(dst)+" shelter="+DistrictOperations.stock(DistrictOperations.box(l,emergency.shelter))+" load="+reroute.save().getList("loads",10)+" pos="+reroute.save().getCompound("carriers").getCompound(""+CrisisDistrict.sector(at)).getLong("pos"));
                var receipt=reroute.save().getList("receipts",10).getLast();h.assertTrue(((CompoundTag)receipt).getLong("originalStop")==end.asLong()&&((CompoundTag)receipt).getLong("stop")==emergency.shelter.asLong(),"both endpoints retained");
                // Replay the departure with a receiver that can accept exactly two loaves. Save at the
                // partial signature, then send the remaining two home on the same physical transport.
                var partial=CrisisDistrict.load(disk,l.registryAccess());var receiving=partial.known(end);var bill=receiving.relief.waybill;
                if(l.getEntity(truck) instanceof com.codex.blacklight.entity.MilitaryVehicle parked){for(var passenger:List.copyOf(parked.getPassengers()))passenger.remove(net.minecraft.world.entity.Entity.RemovalReason.UNLOADED_WITH_PLAYER);parked.remove(net.minecraft.world.entity.Entity.RemovalReason.UNLOADED_WITH_PLAYER);}
                for(int slot=1;slot<dst.getContainerSize();slot++)dst.setItem(slot,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COBBLESTONE,64));
                dst.setItem(0,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BREAD,62));long clock=l.getGameTime()/200+2;
                for(int i=0;i<1200&&!receiving.relief.arrived;i++){partial.freight.drive(l,partial);partial.freight.advance(l,partial,clock++*200);}
                h.assertTrue(receiving.relief.arrived&&!receiving.relief.received&&receiving.relief.waiting==2&&DistrictOperations.stock(dst)==64&&DistrictOperations.stock(src)==12,"two portions signed, two still on board");
                var back=CrisisDistrict.load(partial.save(new CompoundTag(),l.registryAccess()),l.registryAccess());var key=CrisisDistrict.sector(at);
                h.assertTrue(back.freight.returnBill(bill,key)&&!back.freight.returnBill(bill,key),"original bill may return only once");
                for(int i=0;i<1200&&back.known(end).relief.waybill!=0;i++){back.freight.drive(l,back);back.freight.advance(l,back,clock++*200);}
                var receipts=back.freight.save().getList("receipts",10);h.assertTrue(receipts.size()==1,"one completed waybill");var returned=receipts.getCompound(0);
                h.assertTrue(returned.getLong("bill")==bill&&returned.getUUID("truck").equals(truck)&&returned.getUUID("driver").equals(driver)&&returned.getInt("signed")==2&&returned.getInt("returned")==2&&returned.getInt("lost")==0&&back.known(end).relief.waybill==0&&DistrictOperations.stock(src)==14&&DistrictOperations.stock(dst)==64,"signed + returned + lost equals four: "+returned);
                System.out.println("FREIGHT34 partialReload bill="+bill+" truck="+truck+" signed=2 returned=2 lost=0 source=14");
                emergency.relief.ending=2;emergency.reopen("sighting");emergency.reopen("sighting");var reloaded=CrisisDistrict.load(branch.save(new CompoundTag(),l.registryAccess()),l.registryAccess()).known(end);
                h.assertTrue(reloaded.incidentNumber==2&&reloaded.history.size()==1&&reloaded.relief.waybill==0,"second case, original signed record retained once");
                System.out.println("SANDBOX34 reroutedBill="+b.relief.waybill+" from="+end+" to="+emergency.shelter+" repeatedIncident="+reloaded.incidentNumber);
                System.out.println("SANDBOX_FREIGHT33 truck="+truck+" driver="+driver+" original=16 source=12 received=4");
            }finally{clockWorld.setDayTime(before);tickets.forEach(c->l.setChunkForced(c.x,c.z,false));}
          }).thenSucceed();
    }
    @GameTest(template="blackwatch_arena",batch="sandbox_breakdowns34",timeoutTicks=600)
    public static void driverLossAndTruckLossUseOneRealReplacementEach(GameTestHelper h){
        var l=h.getLevel().getServer().getLevel(CrisisDistrict.SANDBOX);var city=new CrisisDistrict();
        var at=new BlockPos(677,238,842);var end=at.east(192);
        var ts=tickets(l,at);ts.addAll(tickets(l,end));var viewer=FakePlayerFactory.get(l,new GameProfile(UUID.randomUUID(),"Freight34"));
        for(var site:List.of(at,end)){var chunk=new ChunkPos(site);for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++)l.getChunk(chunk.x+x,chunk.z+z);}
        h.startSequence().thenWaitUntil(()->h.assertTrue(SwarmCampaignSystem.returnPositionLoaded(l,at.south())&&SwarmCampaignSystem.returnPositionLoaded(l,end.south()),"both dispatch yards loaded"))
          .thenExecute(()->{
            var before=CrisisDistrict.get(l);l.getDataStorage().set("blacklight_crisis",city);
            var clockWorld=l.getServer().overworld();long day=clockWorld.getDayTime();clockWorld.setDayTime(1000);var a=city.ward(at);var b=city.ward(end);
            viewer.setGameMode(GameType.SPECTATOR);viewer.setPos(at.above(8).getBottomCenter());l.addNewPlayer(viewer);
            try{
                h.assertTrue(l.getDayTime()==1000,"replacement dispatch starts during trading hours");
                for(var market:List.of(at,end)){var w=city.known(market);for(var pos:BlockPos.betweenClosed(market.offset(-16,-1,-16),market.offset(16,-1,16)))l.setBlock(pos,Blocks.STONE.defaultBlockState(),2);
                    w.market=market;l.setBlockAndUpdate(market,Blocks.BARREL.defaultBlockState());var seller=ModEntities.CITY_RESIDENT.get().create(l);seller.setPos(market.south().getBottomCenter());seller.setNoAi(true);l.addFreshEntity(seller);w.street.enroll(seller);}
                var src=DistrictOperations.box(l,at);DistrictOperations.transfer(src,20,true);city.freight.observe(l,a);city.freight.observe(l,b);
                for(int i=0;i<2;i++)a.street.staff(l,a,List.of(),null);
                long first=city.freight.requestRelief(l,a,b);h.assertTrue(first!=0&&DistrictOperations.stock(src)==16,"first physical load: stock="+DistrictOperations.stock(src)+" demand="+city.freight.demand(b)+" open="+a.street.isOpen(l,a)+" driver="+a.street.availableDriver(l,at));
                String key=""+CrisisDistrict.sector(at);var carrier=city.freight.save().getCompound("carriers").getCompound(key);var oldDriver=carrier.getUUID("driver");var serial=carrier.getUUID("truck");
                var v=(com.codex.blacklight.entity.MilitaryVehicle)l.getEntity(serial);
                var departed=l.getEntity(oldDriver);departed.stopRiding();departed.discard();var relief=a.street.availableDriver(l,at);
                h.assertTrue(relief!=null,"second driver already on street");var newDriver=relief.getUUID();relief.setPos(v.position().add(2,0,0));
                city.freight.drive(l,city);
                h.assertTrue(city.freight.carrier(serial,newDriver)&&v.getPassengers().contains(relief)&&DistrictOperations.stock(src)==16,"driver replaced without buying cargo again");
                relief.stopRiding();relief.setPos(at.south(3).getBottomCenter());v.discard();
                long now=(l.getGameTime()/200+2)*200;city.freight.advance(l,city,now);
                var failed=city.freight.save().getList("receipts",10).getCompound(0);h.assertTrue(failed.getLong("bill")==first&&failed.getInt("lost")==4&&failed.getInt("signed")==0&&failed.getUUID("originalDriver").equals(oldDriver)&&failed.getUUID("driver").equals(newDriver),"terminal loss retains both identities: "+failed);
                city.freight.observe(l,b);h.assertTrue(city.freight.requestRelief(l,a,b)==0&&DistrictOperations.stock(src)==16,"no spare truck, no second charge");
                var spare=ModEntities.MILITARY_TRUCK.get().create(l);spare.setPos(at.south(4).getBottomCenter());h.assertTrue(l.addFreshEntity(spare),"physical spare delivered");
                long next=city.freight.requestRelief(l,a,b);h.assertTrue(next>first&&DistrictOperations.stock(src)==12&&city.freight.carrier(spare.getUUID(),newDriver)&&spare.getPassengers().contains(relief),"one spare takes new paid load");
                viewer.discard();var restored=CrisisDistrict.load(city.save(new CompoundTag(),l.registryAccess()),l.registryAccess());
                for(int i=0;i<1600&&DistrictOperations.stock(DistrictOperations.box(l,end))==0;i++){restored.freight.drive(l,restored);restored.freight.advance(l,restored,now+(i+1)*200);}
                h.assertTrue(DistrictOperations.stock(DistrictOperations.box(l,end))==4&&DistrictOperations.stock(src)==12&&restored.known(end).relief.received,"20 = 12 home + 4 lost + 4 signed: src="+DistrictOperations.stock(src)+" dst="+DistrictOperations.stock(DistrictOperations.box(l,end))+" destination="+restored.known(end).market);
                System.out.println("BREAKDOWNS34 truck="+serial+" spare="+spare.getUUID()+" driver="+oldDriver+" replacement="+newDriver+" bills="+first+","+next+" ledger=20:12:4:4");
            }finally{if(!viewer.isRemoved())viewer.discard();l.getDataStorage().set("blacklight_crisis",before);clockWorld.setDayTime(day);ts.forEach(c->l.setChunkForced(c.x,c.z,false));}
          }).thenSucceed();
    }
    @GameTest(template="blackwatch_arena",batch="sandbox_wings33",timeoutTicks=600)
    public static void stageChangeAndTwoFrontsShareOneSandboxSave(GameTestHelper h){
        var l=h.getLevel().getServer().getLevel(CrisisDistrict.SANDBOX);var at=new BlockPos(300,218,400);
        var tickets=tickets(l,at);var far=at.east(1600);
        var p=FakePlayerFactory.get(l,new GameProfile(UUID.randomUUID(),"Sandbox33"));var data=MilitaryCampaignData.get(l);
        var spawn=l.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING);boolean old=spawn.get();
        h.startSequence().thenWaitUntil(()->h.assertTrue(l.isPositionEntityTicking(at),"local market ready")).thenExecute(()->{
            spawn.set(true,l.getServer());p.setGameMode(GameType.SURVIVAL);p.setPos(at.getBottomCenter());l.addNewPlayer(p);
            var city=CrisisDistrict.get(l);var home=city.ward(at);home.market=at;home.losses=2;
            var neighbor=city.ward(far);l.setBlockAndUpdate(at,Blocks.BARREL.defaultBlockState());DistrictOperations.transfer(DistrictOperations.box(l,at),7,true);
            for(var pos:BlockPos.betweenClosed(at.offset(-16,-1,-16),at.offset(16,-1,16)))l.setBlockAndUpdate(pos,Blocks.STONE.defaultBlockState());
            for(int stage:new int[]{5,0,5})h.assertTrue(CrisisDistrict.selectStage(p,stage)==1&&home.stage==stage&&p.blockPosition().equals(at),"in-place stage");
            h.assertTrue(neighbor.stage==0&&home.losses==2&&home.seeds==11&&DistrictOperations.stock(DistrictOperations.box(l,at))==7,"stage changes did not refill");
            var s=p.getData(ModAttachments.PLAYER_STATE);s.infect();s.setPrototypeMode(true);p.setData(ModAttachments.PLAYER_STATE,s);
            p.setData(ModAttachments.EVOLUTION_MILESTONES,new EvolutionMilestones(EvolutionMilestones.INFINITE));
            var core=at.east(3);l.setBlockAndUpdate(core,com.codex.blacklight.registry.ModBlocks.BUILDING_CORE.get().defaultBlockState());
            var colonies=com.codex.blacklight.infection.BuildingInfectionData.get(l);
            var colony=colonies.colonies.stream().filter(c->c.origin.equals(core)).findFirst().orElseGet(()->{
                var c=new com.codex.blacklight.infection.BuildingInfectionData.Colony(core);colonies.colonies.add(c);return c;});
            int price=com.codex.blacklight.infection.ColonySupply.broodCost(com.codex.blacklight.infection.OutbreakRules.Tier.FRESH);
            for(int count:new int[]{192,192,128}){
                h.assertTrue(colony.supply.receive(count*price)==count*price,"finite food fixture");
                SwarmCampaignSystem.control(p,new SwarmCampaignRequestPayload(SwarmCampaignRequestPayload.Action.HORDE_LINK,1,null));
            }
            var wing=data.hordes.get(p.getUUID());h.assertTrue(wing!=null&&wing.ready==512&&colony.supply.reserve()==0,"512 first-generation ranks paid at the sandbox mouth");
            var remote=new DistrictCampaign.Post(UUID.randomUUID(),far,false);remote.guards.add(UUID.randomUUID());data.crisisPosts.put(remote.id,remote);
            data.survey.noteSite(p.getUUID(),remote.id);
            var split=SwarmCampaignSystem.control(p,new SwarmCampaignRequestPayload(SwarmCampaignRequestPayload.Action.HORDE_HALF,1,remote.id));
            var rally=SwarmCampaignSystem.control(p,new SwarmCampaignRequestPayload(SwarmCampaignRequestPayload.Action.HORDE_RALLY,1,null));
            h.assertTrue(split.affected()==256&&rally.affected()==256&&wing.wings().size()==2,"two legal sandbox orders");
            wing.travel=0;wing.lastStep=Long.MIN_VALUE;StrategicHordeSystem.step(l,data);
            h.assertTrue(wing.losses==1&&l.getChunkSource().getChunkNow(far.getX()>>4,far.getZ()>>4)==null,"distant contact without chunk ticket");
          }).thenWaitUntil(()->{
            var root=data.hordes.get(p.getUUID());h.assertTrue(!root.detachments.getFirst().field.isEmpty(),"sandbox tick deployed paid local bodies");
          }).thenExecute(()->{
            try{var root=data.hordes.get(p.getUUID());var field=root.detachments.getFirst().field.iterator().next();
                var body=l.getEntity(field);h.assertTrue(body!=null,"local original");body.discard();
                var copy=MilitaryCampaignData.load(data.save(new CompoundTag(),l.registryAccess()),l.registryAccess()).hordes.get(p.getUUID());
                h.assertTrue(copy.living()+copy.losses==512&&copy.wings().size()==2&&!copy.detachments.getFirst().field.contains(field),"correct field casualty and two saved fronts");
                System.out.println("SANDBOX_WINGS33 living="+copy.living()+" losses="+copy.losses+" localField="+copy.detachments.getFirst().field.size());
            }finally{data.hordes.remove(p.getUUID());spawn.set(old,l.getServer());p.discard();tickets.forEach(c->l.setChunkForced(c.x,c.z,false));}
          }).thenSucceed();
    }
}
