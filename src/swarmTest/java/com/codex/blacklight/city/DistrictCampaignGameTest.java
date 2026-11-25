package com.codex.blacklight.city;

import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.infection.OutbreakData;
import com.codex.blacklight.military.MilitaryRole;
import com.codex.blacklight.military.vehicle.VehicleFleetSystem;
import com.codex.blacklight.network.CityFrontView;
import com.codex.blacklight.network.SwarmCampaignRequestPayload;
import com.codex.blacklight.network.SwarmCampaignRequestPayload.Action;
import com.codex.blacklight.network.SwarmCampaignStatePayload;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.state.EvolutionMilestones;
import com.mojang.authlib.GameProfile;
import io.netty.buffer.Unpooled;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class DistrictCampaignGameTest {
    private static ServerPlayer observer(ServerLevel level, BlockPos at,String name){
        var player=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),name));
        player.setPos(at.getBottomCenter()); player.setGameMode(GameType.CREATIVE); level.addNewPlayer(player);
        var state=player.getData(ModAttachments.PLAYER_STATE);
        state.infect();state.setPrototypeMode(true);player.setData(ModAttachments.PLAYER_STATE,state);
        player.setData(ModAttachments.EVOLUTION_MILESTONES,new EvolutionMilestones(EvolutionMilestones.INFINITE));
        return player;
    }
    private static SwarmCampaignStatePayload request(ServerPlayer p,Action a,UUID dest){
        return SwarmCampaignSystem.control(p,new SwarmCampaignRequestPayload(a,1,dest));
    }
    private static void differentSecond(ServerLevel level,MilitaryCampaignData d) {
        d.lines.forEach(c->c.lastTick=Long.MIN_VALUE);
        DistrictOperations.tick(level,d);
    }
    @GameTest(template="blackwatch_arena",batch="districts_endurance",timeoutTicks=12700)
    public static void twoPostsShareFiniteRationsForTenMinutesOfWorldTicks(GameTestHelper t) {
        var level=t.getLevel();var data=MilitaryCampaignData.get(level);
        var local=t.absolutePos(new BlockPos(4,24,4));
        int border=Math.floorDiv(local.getX()+128,256)*256;
        var depot=new BlockPos(border-18,local.getY(),local.getZ());var a=depot.east(9);var b=depot.east(28);
        var chunks=new java.util.ArrayList<ChunkPos>();
        for(int x=(depot.getX()-8)>>4;x<=(b.getX()+9)>>4;x++)for(int z=(depot.getZ()-8)>>4;z<=(depot.getZ()+14)>>4;z++){
            chunks.add(new ChunkPos(x,z)); level.setChunkForced(x,z,true); level.getChunk(x,z);
        }
        for(int x=-8;x<=37;x++)for(int z=-8;z<=13;z++){
            level.setBlockAndUpdate(depot.offset(x,-1,z),Blocks.STONE.defaultBlockState());
            for(int y=0;y<5;y++)level.setBlockAndUpdate(depot.offset(x,y,z),Blocks.AIR.defaultBlockState());
        }
        for(var at:List.of(depot,a,b))level.setBlockAndUpdate(at,Blocks.BARREL.defaultBlockState());
        var store=DistrictOperations.box(level,depot);store.setItem(0,new ItemStack(Items.BREAD,32));
        DistrictOperations.box(level,a).setItem(0,new ItemStack(Items.BREAD,6));
        var driver=ModEntities.MILITARY_SOLDIER.get().create(level);driver.setCommandRole(MilitaryRole.OFFICER);
        var truck=ModEntities.MILITARY_TRUCK.get().create(level);var dock=DistrictOperations.dock(depot);
        var crew=new java.util.ArrayList<com.codex.blacklight.entity.MilitarySoldier>();
        for(int i=0;i<3;i++){var s=ModEntities.MILITARY_SOLDIER.get().create(level);s.setPos(a.offset(i*2,0,-3).getBottomCenter());crew.add(s);}
        var watch=ModEntities.BLACKWATCH_SOLDIER.get().create(level);watch.setPos(b.north(3).getBottomCenter());crew.add(watch);
        var observers=List.of(observer(level,depot.north(5),"SupplyLongA"),observer(level,b.north(5),"SupplyLongB"));
        var enemies=new java.util.ArrayList<com.codex.blacklight.entity.BlacklightCommonInfected>();
        for(int i=0;i<2;i++){
            var mob=ModEntities.COMMON_INFECTED.get().create(level);mob.setPos(b.offset(i*2,0,-5).getBottomCenter());
            mob.setNoAi(true);mob.setInvulnerable(true);mob.setPersistenceRequired();enemies.add(mob);
        }
        var previous=OutbreakData.get(level.getServer()).save(new CompoundTag(),level.registryAccess());
        t.startSequence().thenWaitUntil(()->t.assertTrue(chunks.stream().allMatch(k->level.isPositionEntityTicking(k.getWorldPosition().atY(depot.getY()))),"wait for two live districts"))
          .thenExecute(()->{
            OutbreakData.get(level.getServer()).start(level.getGameTime());
            truck.setPos(dock.getBottomCenter());driver.setPos(dock.getBottomCenter());driver.setPersistenceRequired();driver.setInvulnerable(true);
            for(var s:crew){s.setPersistenceRequired();s.setInvulnerable(true);level.addFreshEntity(s);}
            level.addFreshEntity(truck);level.addFreshEntity(driver);
            // The reserve starts at its own post. Add the observed hostile roster after normal registration.
            t.assertTrue(driver.startRiding(truck,true)&&DistrictScenarios.bind(level,depot,a,b,truck),"ten-minute supply fixture");
            for(var mob:enemies)data.lines.getFirst().posts.get(1).raiders.add(mob.getUUID());
            // Unloaded enemy bodies are represented by their original IDs and never spawned by logistics.
            for(var mob:enemies){level.addFreshEntity(mob);mob.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);}
          }).thenExecuteAfter(12000,()->{
            var c=data.lines.getFirst();var from=c.posts.getFirst();var to=c.posts.get(1);
            try {
                int atA=DistrictOperations.stock(DistrictOperations.box(level,a)),atB=DistrictOperations.stock(DistrictOperations.box(level,b));
                int stock=DistrictOperations.stock(store),sent=from.delivered+to.delivered;
                t.assertTrue(from.delivered>0 && to.delivered>0 && sent+stock+c.cargo==32,
                        "ten-minute manifest: A="+from.delivered+" B="+to.delivered+" stock="+stock+" inTruck="+c.cargo+" status="+c.transit);
                t.assertTrue(from.guards.size()==2&&to.guards.size()==2 && java.util.Collections.disjoint(from.guards,to.guards)
                        && crew.stream().allMatch(s->from.guards.contains(s.getUUID())||to.guards.contains(s.getUUID())),
                         "one original ally completed reinforcement and two original guards stayed: "+from.guards.size()+"/"+to.guards.size()
                                 +" relief="+c.relief+" lost="+from.lost+"/"+to.lost+" troops="+crew.stream().map(s->s.blockPosition()+":"+s.isAlive()+":"+s.getTarget()).toList());
                t.assertTrue(atA>=0&&atB>=0 && stock+atA+atB+c.cargo<38 && c.lostCargo==0
                        && level.getEntity(c.truck)==truck && level.getEntity(c.driver)==driver,"actual stores consumed without duplicate truck or driver");
                System.out.println("DISTRICT_10MIN ticks=12000 delivered="+from.delivered+"/"+to.delivered+" depot="+stock
                        +" postStock="+atA+"/"+atB+" cargo="+c.cargo+" garrisons="+from.guards.size()+"/"+to.guards.size());
            }finally{
                data.lines.remove(c);data.setDirty();VehicleFleetSystem.remove(level,c.fleet);
                truck.discard();driver.discard();crew.forEach(Entity::discard);observers.forEach(Entity::discard);
                for(var chunk:chunks)level.setChunkForced(chunk.x,chunk.z,false);
                level.getServer().overworld().getDataStorage().set("blacklight_outbreak",OutbreakData.load(previous,level.registryAccess()));
            }
            t.succeed();
          });
    }
    @GameTest(template="blackwatch_arena",batch="districts_local",timeoutTicks=850)
    public static void occupiedTruckPhysicallyDrivesOutAndBackAndCountsWreckOnce(GameTestHelper t) {
        var level=t.getLevel();var data=MilitaryCampaignData.get(level);
        // Above the arena roof, with enough turning clearance for the whole chassis.
        var depot=t.absolutePos(new BlockPos(4,24,4));var post=depot.east(14);
        for(int x=-8;x<=23;x++)for(int z=-5;z<=11;z++){
            level.setBlockAndUpdate(depot.offset(x,-1,z),Blocks.STONE.defaultBlockState());
            for(int h=0;h<5;h++)level.setBlockAndUpdate(depot.offset(x,h,z),Blocks.AIR.defaultBlockState());
        }
        for(var pos:List.of(depot,post))level.setBlockAndUpdate(pos,Blocks.BARREL.defaultBlockState());
        var store=DistrictOperations.box(level,depot);store.setItem(0,new ItemStack(Items.BREAD,8));
        var dock=DistrictOperations.dock(depot);
        var truck=ModEntities.MILITARY_TRUCK.get().create(level);
        var driver=ModEntities.MILITARY_SOLDIER.get().create(level);var guard=ModEntities.MILITARY_SOLDIER.get().create(level);
        var owner=observer(level,depot.north(2),"EscortViewer");
        var previous=OutbreakData.get(level.getServer()).save(new CompoundTag(),level.registryAccess());
        OutbreakData.get(level.getServer()).start(level.getGameTime());
        truck.setPos(dock.getBottomCenter());driver.setPos(dock.getBottomCenter());driver.setCommandRole(MilitaryRole.OFFICER);
        guard.setPos(post.north(2).getBottomCenter());guard.setPersistenceRequired();driver.setPersistenceRequired();
        driver.setInvulnerable(true);guard.setInvulnerable(true);
        for(var entity:List.of((Entity)truck,driver,guard))t.assertTrue(level.addFreshEntity(entity),"real field actor");
        t.assertTrue(driver.startRiding(truck,true) && DistrictScenarios.bind(level,depot,post,null,truck),"single district real crew and fleet");
        var c=data.lineAt(depot);
        t.startSequence().thenWaitUntil(()->t.assertTrue(c.posts.getFirst().delivered==8,
                "waiting for physical delivery "+c.transit+" at "+truck.blockPosition()+" fleet="+VehicleFleetSystem.status(level,c.fleet)
                        +" driver="+driver.isAlive()+"/"+driver.getRemovalReason()+" seat="+truck.occupant(com.codex.blacklight.military.vehicle.VehicleDefinition.Job.DRIVER)
                        +" riding="+driver.isPassenger()+" hp="+driver.getHealth()+" noAI="+driver.isNoAi()+" cargo="+c.cargo))
            .thenExecute(()->{
                t.assertTrue(DistrictOperations.stock(DistrictOperations.box(level,post))==8
                        && truck.position().distanceTo(dock.getBottomCenter())>8 && level.getEntity(c.driver)==driver,"same driver completed the physical journey");
                // Make a second paid shipment; the world confirms destruction before it reaches the barrel.
                var destination=DistrictOperations.box(level,post);destination.clearContent();destination.setChanged();
                store.setItem(0,new ItemStack(Items.BREAD,3));store.setChanged();
            }).thenWaitUntil(()->t.assertTrue(c.cargo==3 && !c.returning,"returned empty and reloaded at source"))
            .thenExecute(()->{
                truck.discard(); DistrictOperations.removed(data,truck);
                t.assertTrue(c.destroyed && c.cargo==0 && c.lostCargo==3 && c.posts.getFirst().delivered==8,"loss recorded once without crediting destination");
                data.lines.remove(c);data.setDirty();VehicleFleetSystem.remove(level,c.fleet);
                guard.discard();driver.discard();owner.discard();
                level.getServer().overworld().getDataStorage().set("blacklight_outbreak",OutbreakData.load(previous,level.registryAccess()));
                t.succeed();
            });
    }
    @GameTest(template="blackwatch_arena",batch="districts_supplies",timeoutTicks=2600)
    public static void conservedCargoAndOriginalPassengersSurviveNearFarHandoffs(GameTestHelper t){
        var level=t.getLevel(); var data=MilitaryCampaignData.get(level);
        var local=t.absolutePos(new BlockPos(4,4,4));
        int boundary=Math.floorDiv(local.getX()+128,256)*256;
        var depot=new BlockPos(boundary-22,local.getY()+6,local.getZ());
        var army=depot.east(12);var watch=depot.east(32);
        var chunks=new java.util.ArrayList<ChunkPos>();
        for(int x=(depot.getX()-6)>>4;x<=(watch.getX()+8)>>4;x++)for(int z=(depot.getZ()-6)>>4;z<=(depot.getZ()+12)>>4;z++){
            var chunk=new ChunkPos(x,z);chunks.add(chunk);level.setChunkForced(x,z,true);level.getChunk(x,z);
        }
        t.startSequence().thenWaitUntil(()->t.assertTrue(chunks.stream().allMatch(k->level.isPositionEntityTicking(k.getWorldPosition().atY(depot.getY()))
                && level.areEntitiesLoaded(k.toLong())),"await loaded origin, route and destination"))
                .thenExecute(()->checkCargo(t,level,data,depot,army,watch,chunks));
    }
    private static void checkCargo(GameTestHelper t,ServerLevel level,MilitaryCampaignData data,BlockPos depot,BlockPos army,
                                   BlockPos watch,List<ChunkPos> chunks) {
        for(int x=-6;x<=40;x++)for(int z=-5;z<=10;z++)level.setBlockAndUpdate(depot.offset(x,-1,z),Blocks.STONE.defaultBlockState());
        for(var pos:List.of(depot,army,watch))level.setBlockAndUpdate(pos,Blocks.BARREL.defaultBlockState());
        var store=DistrictOperations.box(level,depot);store.setItem(0,new ItemStack(Items.BREAD,8));
        DistrictOperations.box(level,army).setItem(0,new ItemStack(Items.BREAD,6));
        var dock=DistrictOperations.dock(depot);
        var truck=ModEntities.MILITARY_TRUCK.get().create(level);
        var driver=ModEntities.MILITARY_SOLDIER.get().create(level);
        var guard=ModEntities.MILITARY_SOLDIER.get().create(level);
        var watchman=ModEntities.BLACKWATCH_SOLDIER.get().create(level);
        var raider=ModEntities.COMMON_INFECTED.get().create(level);
        var raider2=ModEntities.COMMON_INFECTED.get().create(level);
        var owner=observer(level,depot.north(5),"SupplyOne");var peer=observer(level,depot.north(6),"SupplyTwo");
        var previous=OutbreakData.get(level.getServer()).save(new CompoundTag(),level.registryAccess());
        try{
            OutbreakData.get(level.getServer()).start(level.getGameTime());
            truck.setPos(dock.getBottomCenter());driver.setPos(dock.getBottomCenter());driver.setCommandRole(MilitaryRole.OFFICER);
            guard.setPos(army.north(3).getBottomCenter());watchman.setPos(watch.north(3).getBottomCenter());
            raider.setPos(army.north(2).getBottomCenter());raider2.setPos(watch.north(2).getBottomCenter());
            for(var e:List.of((Entity)truck,driver,guard,watchman,raider,raider2))t.assertTrue(level.addFreshEntity(e),"real participant added");
            t.assertTrue(driver.startRiding(truck,true),"officer is in actual truck");
            t.assertTrue(DistrictScenarios.bind(level,depot,army,watch,truck),"supply line registration: registered="+(!data.lines.isEmpty())
                    +" truckTracked="+(truck==level.getEntity(truck.getUUID()))+" driver="+truck.getPassengers().size()
                    +" armed="+MilitaryVehicle.crewOperational(driver)+" guardTracked="+(guard==level.getEntity(guard.getUUID()))
                    +" watchTracked="+(watchman==level.getEntity(watchman.getUUID())));
            var c=data.lines.getFirst();c.manager=owner.getUUID();var destination=c.posts.get(1);
            t.assertTrue(DistrictScenarios.differentDistrict(army,watch),"posts span two district cells");
            differentSecond(level,data);
            t.assertTrue(c.cargo==8 && store.getItem(0).isEmpty() && destination.id.equals(c.target),
                    "scarce load goes once to Blackwatch; stock="+c.depotStock+" cargo="+c.cargo+" target="+c.target);
            var payload=request(owner,Action.CITY_MAP,null); var other=request(peer,Action.CITY_MAP,null);
            var buffer=new FriendlyByteBuf(Unpooled.buffer());
            try {
                SwarmCampaignStatePayload.STREAM_CODEC.encode(buffer,payload);
                t.assertTrue(payload.equals(SwarmCampaignStatePayload.STREAM_CODEC.decode(buffer))&&!buffer.isReadable(),"full map over wire");
            } finally {buffer.release();}
            t.assertTrue(other.city().routes().isEmpty()&&other.city().theater().posts().isEmpty()&&c.cargo==8
                    &&payload.city().routes().size()==1&&payload.city().routes().getFirst().fleet().equals(c.fleet)&&payload.city().routes().getFirst().cargo()==8
                    &&payload.city().markers().stream().anyMatch(m->m.kind()==CityFrontView.Kind.WATCH_POST&&m.stock()==0),"cargo and manifest belong to the line manager");
            raider2.discard();
            owner.setPos(depot.offset(200,0,200).getCenter());peer.setPos(owner.position());
            differentSecond(level,data);
            t.assertTrue(c.travellingBody!=null && level.getEntity(c.truck)==null && level.getEntity(c.driver)==null,
                    "unobserved truck and crew transferred to one stored body: "+c.transit);
            var restored=MilitaryCampaignData.load(data.save(new CompoundTag(),level.registryAccess()),level.registryAccess());
            data.lines.clear();data.lines.addAll(restored.lines);c=data.lines.getFirst();
            t.assertTrue(c.truck.equals(truck.getUUID())&&c.driver.equals(driver.getUUID())&&c.cargo==8
                    &&c.posts.get(1).lost.contains(raider2.getUUID()),"route, crew, cargo and casualty survive reload");
            for(int i=0;i<20&&c.posts.get(1).delivered==0;i++)differentSecond(level,data);
            t.assertTrue(c.posts.get(1).delivered==8 && DistrictOperations.stock(DistrictOperations.box(level,watch))==8
                    && c.cargo==0 && level.getEntity(c.truck) instanceof MilitaryVehicle original
                    && original.getPassengers().stream().anyMatch(e->e.getUUID().equals(driver.getUUID())),
                    "original body and driver deliver exactly one load, phase="+c.transit+" position="+c.position+" cargo="+c.cargo);
            t.assertTrue(c.posts.get(0).delivered==0 && c.posts.get(0).guards.contains(guard.getUUID()),"other post keeps original garrison");
            request(owner,Action.CITY_MAP,null); request(peer,Action.CITY_MAP,null);
            t.assertTrue(c.posts.get(1).delivered==8 && store.isEmpty(),"refresh cannot duplicate receipt");
            t.succeed();
        }finally{
            var c=data.lines.isEmpty()?null:data.lines.removeFirst();data.setDirty();
            if(c!=null)VehicleFleetSystem.remove(level,c.fleet);
            for(var e:List.of((Entity)truck,driver,guard,watchman,raider,raider2,owner,peer)){
                var live=level.getEntity(e.getUUID());if(live!=null)live.discard();
            }
            level.getServer().overworld().getDataStorage().set("blacklight_outbreak",OutbreakData.load(previous,level.registryAccess()));
            for(var k:chunks)level.setChunkForced(k.x,k.z,false);
        }
    }
    @GameTest(template="blackwatch_arena",batch="districts_offscreen")
    public static void millionOrderForcesRetreatAndRedirectsTheOnlySupplyTruck(GameTestHelper t){
        var level=t.getLevel();var data=MilitaryCampaignData.get(level);var start=t.absolutePos(new BlockPos(4,3,4));
        var owner=observer(level,start,"FrontOrder");var other=observer(level,start,"FrontObserver");
        var previous=OutbreakData.get(level.getServer()).save(new CompoundTag(),level.registryAccess());
        var spawnRule=level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING);
        boolean wasSpawning=spawnRule.get();
        var c=new DistrictCampaign(start,UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),start);
        var first=new DistrictCampaign.Post(UUID.randomUUID(),start.offset(100000,0,-100000),false);
        var second=new DistrictCampaign.Post(UUID.randomUUID(),first.box.east(256),true);
        for(int i=0;i<4;i++){first.guards.add(UUID.randomUUID());second.guards.add(UUID.randomUUID());}
        first.stock=4;second.stock=0;c.posts.add(first);c.posts.add(second);data.lines.add(c);
        try{
            spawnRule.set(true,level.getServer());
            OutbreakData.get(level.getServer()).start(level.getGameTime());
            var h=new StrategicHorde();h.ready=1_000_000;data.hordes.put(owner.getUUID(),h);
            data.survey.noteSite(owner.getUUID(),second.id);
            var order=request(owner,Action.HORDE_MARCH,second.id);
            t.assertTrue(c.choose(data)==second && order.affected()==1_000_000,"selected post receives real million order: unlocked="+order.unlocked()+" battle="+order.battleEnabled()+" sent="+order.affected());
            t.assertTrue(request(other,Action.HORDE_RECALL,second.id).affected()==0 && request(owner,Action.HORDE_MARCH,first.id).affected()==0,
                    "no other owner recall or double booking");
            for(int i=0;i<72;i++){h.lastStep=Long.MIN_VALUE;StrategicHordeSystem.step(level,data);}
            t.assertTrue(second.retreat==1200 && data.occupied(second.box) && c.choose(data)==first && h.lastRetreat==4 && h.losses==10 && h.ready==999990,
                    "retreat redirects supply without removing the four original garrison bodies");
            t.assertTrue(first.retreat==0 && SwarmCampaignSystem.districtUnloaded(level,second.box),"independent fronts; map did not load remote terrain");
            t.succeed();
        }finally{
            data.lines.remove(c);data.territories.remove(DistrictTerritory.cell(second.box));data.hordes.remove(owner.getUUID());data.setDirty();owner.discard();other.discard();
            spawnRule.set(wasSpawning,level.getServer());
            level.getServer().overworld().getDataStorage().set("blacklight_outbreak",OutbreakData.load(previous,level.registryAccess()));
        }
    }
}
