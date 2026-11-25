package com.codex.blacklight.city;

import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.infection.OutbreakData;
import com.codex.blacklight.network.CityFrontView;
import com.codex.blacklight.network.SwarmCampaignRequestPayload;
import com.codex.blacklight.network.SwarmCampaignRequestPayload.Action;
import com.codex.blacklight.network.SwarmCampaignStatePayload;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.registry.ModBlocks;
import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.state.EvolutionMilestones;
import com.mojang.authlib.GameProfile;
import io.netty.buffer.Unpooled;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.*;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class CityCampaignNetworkGameTest {
    static ServerPlayer player(ServerLevel l,BlockPos at,String name,boolean commander){
        var p=FakePlayerFactory.get(l,new GameProfile(UUID.randomUUID(),name));p.setGameMode(GameType.SURVIVAL);p.setPos(at.getCenter());l.addNewPlayer(p);
        if(commander){var state=p.getData(ModAttachments.PLAYER_STATE);state.infect();state.setPrototypeMode(true);
            p.setData(ModAttachments.PLAYER_STATE,state);p.setData(ModAttachments.EVOLUTION_MILESTONES,new EvolutionMilestones(EvolutionMilestones.INFINITE));}return p;
    }
    static SwarmCampaignStatePayload act(ServerPlayer p,Action a,UUID id){return SwarmCampaignSystem.control(p,new SwarmCampaignRequestPayload(a,1,id));}
    @GameTest(template="blackwatch_arena",batch="mind_observation")
    public static void listeningIsSeparateFromOwnershipAndUsesActualSight(GameTestHelper h){
        var level=h.getLevel();
        var at=h.absolutePos(new BlockPos(6,22,6));
        var viewer=player(level,at,"MindSurvey",false);
        var body=ModEntities.COMMON_INFECTED.get().create(level);
        body.setNoAi(true);body.setPos(at.south(3).getBottomCenter());level.addFreshEntity(body);
        try{
            h.assertTrue(com.codex.blacklight.city.InfectedIntelligence.listen(viewer).nodes().isEmpty(),"ordinary overworld observer without compass");
            viewer.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,new ItemStack(Items.COMPASS));
            var web=InfectedIntelligence.listen(viewer);
            var seen=web.nodes().stream().filter(n->n.id().equals(body.getUUID())).findFirst().orElseThrow();
            h.assertTrue(seen.group()==0&&web.edges().stream().noneMatch(e->e.to().equals(body.getUUID())),"observed independent body did not join a squad");
            var buf=new FriendlyByteBuf(Unpooled.buffer());
            try{com.codex.blacklight.network.MindWeb.CODEC.encode(buf,web);h.assertTrue(web.equals(com.codex.blacklight.network.MindWeb.CODEC.decode(buf))&&!buf.isReadable(),"standalone observation round trip");}
            finally{buf.release();}
            com.codex.blacklight.swarm.SwarmController.handle(viewer,"hold",1,-1,null,List.of(body.getId()));
            h.assertTrue(!com.codex.blacklight.swarm.SwarmController.bound(body),"observation cannot grant orders");
            viewer.setGameMode(GameType.SPECTATOR);h.assertTrue(InfectedIntelligence.listen(viewer).nodes().isEmpty(),"spectator has no neural view");
            h.succeed();
        }finally{viewer.discard();body.discard();}
    }
    static DistrictCampaign line(BlockPos depot,BlockPos first,BlockPos second){
        var c=new DistrictCampaign(depot,UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),depot);
        for(var at:List.of(first,second)){var post=new DistrictCampaign.Post(UUID.randomUUID(),at,at.equals(second));post.stock=0;
            for(int i=0;i<4;i++)post.guards.add(UUID.randomUUID());c.posts.add(post);}return c;
    }
    @GameTest(template="blackwatch_arena",batch="swarm9_survey",timeoutTicks=2600)
    public static void survivalCompassBuildsFourStopsWithoutReissuingAChassisOrGuard(GameTestHelper t){
        var l=t.getLevel();var d=MilitaryCampaignData.get(l);var start=t.absolutePos(new BlockPos(5,20,5));
        var bins=List.of(start,start.east(12),start.east(36),start.east(60),start.east(84),start.east(108));
        var chunks=new ArrayList<ChunkPos>();for(int cx=(start.getX()-4)>>4;cx<=(start.getX()+116)>>4;cx++)for(int cz=(start.getZ()-5)>>4;cz<=(start.getZ()+9)>>4;cz++){
            var chunk=new ChunkPos(cx,cz);chunks.add(chunk);l.setChunkForced(cx,cz,true);l.getChunk(cx,cz);}
        t.startSequence().thenWaitUntil(()->t.assertTrue(chunks.stream().allMatch(k->l.areEntitiesLoaded(k.toLong()) && l.isPositionEntityTicking(k.getWorldPosition().atY(start.getY()))),"survey area loaded"))
          .thenExecute(()->{
            var p=player(l,start,"CompassCourier",false);var truck=ModEntities.MILITARY_TRUCK.get().create(l);var driver=ModEntities.MILITARY_SOLDIER.get().create(l);
            var second=ModEntities.MILITARY_TRUCK.get().create(l);var officer=ModEntities.MILITARY_SOLDIER.get().create(l);
            var westDepot=bins.getLast().west(12);
            var troops=new ArrayList<MilitarySoldier>();
            try{
                for(var b:bins){l.setBlockAndUpdate(b,Blocks.BARREL.defaultBlockState());
                    if(!b.equals(start)){var guard=ModEntities.BLACKWATCH_SOLDIER.get().create(l);guard.setPos(b.north(2).getCenter());l.addFreshEntity(guard);troops.add(guard);}}
                var dock=DistrictOperations.dock(start);truck.setPos(dock.getCenter());driver.setPos(dock.getCenter());driver.setCommandRole(com.codex.blacklight.military.MilitaryRole.OFFICER);
                l.addFreshEntity(truck);l.addFreshEntity(driver);t.assertTrue(driver.startRiding(truck,true),"original officer boards");
                p.setShiftKeyDown(true);p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,new ItemStack(Items.COMPASS));
                for(int i=1;i<bins.size();i++)for(var b:List.of(start,bins.get(i))){
                    p.setPos(b.west(2).getCenter());var hit=new net.minecraft.world.phys.BlockHitResult(b.getCenter(),net.minecraft.core.Direction.WEST,b,false);
                    var event=new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock(p,net.minecraft.world.InteractionHand.MAIN_HAND,b,hit);
                    net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(event);t.assertTrue(event.isCanceled(),"normal compass block event handled");
                }
                var line=d.lineAt(start);
                t.assertTrue(line!=null && line.civilianSupply && line.truck.equals(truck.getUUID()) && line.posts.size()==4,"one actual chassis, up to four posts");
                var guards=new HashSet<UUID>();for(var stop:line.posts)for(var id:stop.guards)t.assertTrue(guards.add(id),"no duplicated real guard");
                // The fifth guard was not consumed by a rejected survey and is free to accept a separate truck.
                l.setBlockAndUpdate(westDepot,Blocks.BARREL.defaultBlockState());
                var westDock=DistrictOperations.dock(westDepot);second.setPos(westDock.getCenter());officer.setPos(westDock.getCenter());
                officer.setCommandRole(com.codex.blacklight.military.MilitaryRole.OFFICER);l.addFreshEntity(second);l.addFreshEntity(officer);
                t.assertTrue(officer.startRiding(second,true),"other actual driver boards");
                ConvoySurvey.mark(p,start);ConvoySurvey.mark(p,westDepot);ConvoySurvey.mark(p,bins.getLast());
                var west=d.lineAt(westDepot);t.assertTrue(west!=null&&west.truck.equals(second.getUUID()),"separate line registered");
                DistrictOperations.box(l,westDepot).setItem(0,new ItemStack(Items.BREAD,3));
                DistrictOperations.box(l,start).setItem(0,new ItemStack(Items.BREAD,5));DistrictOperations.tick(l,d);
                DistrictOperations.tick(l,d);
                t.assertTrue(line.cargo==5 && west.cargo==3 && DistrictOperations.stock(DistrictOperations.box(l,westDepot))==0
                        && DistrictOperations.stock(DistrictOperations.box(l,start))==0 && d.hordes.get(p.getUUID())==null,
                        "two convoys dispatch simultaneously, same tick cannot drain the depots twice");
                System.out.println("SWARM9_COMPASS lines=2 stops=4+1 fifthRefused=true simultaneousCargo=5+3 grantedArmy=false");t.succeed();
            }finally{var line=d.lineAt(start);if(line!=null){d.lines.remove(line);com.codex.blacklight.military.vehicle.VehicleFleetSystem.remove(l,line.fleet);}
                var west=d.lineAt(westDepot);if(west!=null){d.lines.remove(west);com.codex.blacklight.military.vehicle.VehicleFleetSystem.remove(l,west.fleet);}
                troops.forEach(Entity::discard);p.discard();driver.discard();truck.discard();second.discard();officer.discard();chunks.forEach(k->l.setChunkForced(k.x,k.z,false));d.setDirty();}
        });
    }
    @GameTest(template="blackwatch_arena",batch="swarm9_split")
    public static void fourDistinctFrontsShareOnePaidReserveAndRecallOnlyOwnRanks(GameTestHelper t){
        var l=t.getLevel();var data=MilitaryCampaignData.get(l);var at=t.absolutePos(new BlockPos(4,4,4));var far=at.east(110000);
        int priorRoutes=data.lines.size();
        var a=line(at,far,far.east(256));var b=line(at.north(32),far.south(512),far.south(512).east(256));
        data.lines.add(a);data.lines.add(b);var owner=player(l,at,"FourFronts",true);var other=player(l,at,"OtherRoster",true);
        a.manager=b.manager=owner.getUUID();
        var rule=l.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING);boolean old=rule.get();
        var outbreak=OutbreakData.get(l.getServer()).save(new CompoundTag(),l.registryAccess());
        var core=at.east();var previous=l.getBlockState(core);
        try{
            rule.set(true,l.getServer());OutbreakData.get(l.getServer()).start(l.getGameTime());
            l.setBlockAndUpdate(core,ModBlocks.BUILDING_CORE.get().defaultBlockState());
            var h=new StrategicHorde();h.ready=1_000_000;data.hordes.put(owner.getUUID(),h);
            t.assertTrue(act(owner,Action.HORDE_LINK,null).horde().hatch().equals(core),"real hatch linked");
            var guard=act(owner,Action.HORDE_GUARD,null);var ga=h.operation;
            var a1=a.posts.get(0).id;var b1=b.posts.get(0).id;var b2=b.posts.get(1).id;
            t.assertTrue(guard.affected()==1000&&act(owner,Action.HORDE_HALF,a1).affected()==499500&&act(owner,Action.HORDE_VANGUARD,b1).affected()==1000
                    &&act(owner,Action.HORDE_HALF,b2).affected()==249250,"dispatch hatch guard, half, vanguard, half without minting units");
            t.assertTrue(act(owner,Action.HORDE_MARCH,a.posts.get(1).id).affected()==0&&act(other,Action.HORDE_RECALL,a1).affected()==0,"front cap and foreign recall");
            var m=act(owner,Action.CITY_MAP,null);var buf=new FriendlyByteBuf(Unpooled.buffer());
            try{SwarmCampaignStatePayload.STREAM_CODEC.encode(buf,m);t.assertTrue(m.equals(SwarmCampaignStatePayload.STREAM_CODEC.decode(buf))&&!buf.isReadable(),"wire carries all routes and armies");}finally{buf.release();}
            t.assertTrue(m.city().routes().size()==2&&act(other,Action.PERSONAL_ATLAS,null).city().routes().isEmpty()&&m.city().routes().stream().anyMatch(r->r.id().equals(a.id))
                    &&m.city().routes().stream().anyMatch(r->r.id().equals(b.id))&&m.city().forces().size()==4&&h.ready==249250&&h.living()==1_000_000,"map and reserve reconcile");
            var guardPin=m.city().markers().stream().filter(pin->ga.equals(pin.id())).findFirst().orElseThrow();
            var postPin=m.city().markers().stream().filter(pin->b1.equals(pin.id())).findFirst().orElseThrow();
            t.assertTrue(m.city().route(guardPin)==null && m.city().route(postPin).fleet().equals(b.fleet),"hatch guard shows global logistics; post shows its actual convoy");
            var child=h.ordered(a1);var casualty=UUID.randomUUID();t.assertTrue(child.deploy(casualty)&&child.loseField(casualty),"one recorded casualty on child front");
            var saved=MilitaryCampaignData.load(data.save(new CompoundTag(),l.registryAccess()),l.registryAccess());
            var loaded=saved.hordes.get(owner.getUUID());data.hordes.put(owner.getUUID(),loaded);
            t.assertTrue(saved.lines.size()==priorRoutes+2&&saved.line(a.id)!=null&&saved.line(b.id)!=null && loaded.ordered(ga)!=null&&loaded.losses==1&&loaded.living()==999999,"restore independent assignments and one death");
            t.assertTrue(act(owner,Action.HORDE_RECALL,a1).affected()==1&&act(owner,Action.HORDE_RECALL,a1).affected()==0
                    &&loaded.ready==748749&&loaded.ordered(b1)!=null&&loaded.ordered(b2)!=null&&loaded.ordered(ga)!=null,"exact recall and no double credit");
            var legacy=new CompoundTag();legacy.put("districtSupplyLine",a.save());
            var migrated=MilitaryCampaignData.load(legacy,l.registryAccess());var once=MilitaryCampaignData.load(migrated.save(new CompoundTag(),l.registryAccess()),l.registryAccess());
            t.assertTrue(once.lines.size()==1&&once.lines.getFirst().truck.equals(a.truck)&&once.lines.getFirst().posts.getFirst().id.equals(a1),"swarm.8 route migrates once with all identities");
            System.out.println("SWARM9_FRONTS routes=2 active=4 initial=1000000 casualty=1 afterSelectiveRecall=748749 retained=3");t.succeed();
        }finally{data.lines.remove(a);data.lines.remove(b);data.hordes.remove(owner.getUUID());data.setDirty();owner.discard();other.discard();l.setBlockAndUpdate(core,previous);
            rule.set(old,l.getServer());l.getServer().overworld().getDataStorage().set("blacklight_outbreak",OutbreakData.load(outbreak,l.registryAccess()));}
    }

    @GameTest(template="blackwatch_arena",batch="swarm9_occupation",timeoutTicks=2600)
    public static void lostDistrictRemainsLostReroutesTheCargoAndNeedsPaidBootsToRecapture(GameTestHelper t){
        var l=t.getLevel();var d=MilitaryCampaignData.get(l);var pos=t.absolutePos(new BlockPos(4,10,4));
        int boundary=Math.floorDiv(pos.getX()+128,256)*256;
        var target=new BlockPos(boundary+6,pos.getY()+14,pos.getZ());var depot=target.west(27);
        var a=line(depot,depot.east(4),target);var b=line(depot.east(8),depot.east(15),depot.east(18));
        a.natural=b.natural=true;var donor=b.posts.getFirst();var p=a.posts.get(1);
        var chunks=new ArrayList<ChunkPos>();
        for(int x=(depot.getX()-5)>>4;x<=(target.getX()+4)>>4;x++)for(int z=(depot.getZ()-4)>>4;z<=(depot.getZ()+6)>>4;z++){
            chunks.add(new ChunkPos(x,z));l.setChunkForced(x,z,true);l.getChunk(x,z);
        }
        t.startSequence().thenWaitUntil(()->t.assertTrue(chunks.stream().allMatch(k->l.isPositionEntityTicking(k.getWorldPosition().atY(depot.getY())) && l.areEntitiesLoaded(k.toLong())),"await short cross-border road"))
                .thenExecute(()->{d.lines.add(a);d.lines.add(b);
        var troops=new ArrayList<MilitarySoldier>();var binPos=donor.box;var old=l.getBlockState(binPos);
        Runnable cleanup=()->{d.territories.remove(DistrictTerritory.cell(p.box));d.lines.remove(a);d.lines.remove(b);troops.forEach(Entity::discard);
            l.setBlockAndUpdate(binPos,old);chunks.forEach(k->l.setChunkForced(k.x,k.z,false));d.setDirty();};
        try{
            for(int x=-3;x<=32;x++)for(int z=-5;z<=9;z++){
                l.setBlockAndUpdate(depot.offset(x,-1,z),Blocks.STONE.defaultBlockState());
                for(int y=0;y<4;y++)l.setBlockAndUpdate(depot.offset(x,y,z),Blocks.AIR.defaultBlockState());
            }
            l.setBlockAndUpdate(a.posts.getFirst().box,Blocks.BARREL.defaultBlockState());
            l.setBlockAndUpdate(p.box,Blocks.BARREL.defaultBlockState());
            l.setBlockAndUpdate(binPos,Blocks.BARREL.defaultBlockState());var box=DistrictOperations.box(l,binPos);
            box.setItem(0,new ItemStack(Items.BREAD,4));donor.stock=4;donor.guards.clear();
            for(int i=0;i<4;i++){
                var s=ModEntities.MILITARY_SOLDIER.get().create(l);s.setPersistenceRequired();s.setInvulnerable(true);
                s.setPos(binPos.north(2).getBottomCenter().add(i,0,0));l.addFreshEntity(s);donor.guards.add(s.getUUID());troops.add(s);
            }
            a.target=p.id;a.cargo=8;
            DistrictTerritory.capture(l,d,p,1000,4);var territory=d.territories.get(DistrictTerritory.cell(p.box));
            var copy=MilitaryCampaignData.load(d.save(new CompoundTag(),l.registryAccess()),l.registryAccess());
            t.assertTrue(copy.occupied(p.box)&&!copy.occupied(donor.box),"ownership independent and survives disk read");
            var time=l.getGameTime();p.retreat=0;territory.nextAttempt=time+100000;
            DistrictOperations.tick(l,d);
            t.assertTrue(d.occupied(p.box)&&a.posts.getFirst().id.equals(a.target)&&a.cargo==8&&d.reports.stream().anyMatch(r->r.event()==CityFrontView.Event.REROUTED),
                    "expired retreat is not recapture; same cargo is diverted: goal="+a.target+" stock="+a.posts.getFirst().stock+" cargo="+a.cargo);
            // Supply and original identities are real; set test time to a scheduler boundary without time-warping the world.
            territory.nextAttempt=time;DistrictTerritory.attempt(l,d,territory,p,time);
            t.assertTrue(territory.party.size()==2&&box.isEmpty()&&d.occupied(p.box),"counterattack debits four rations and leaves two guards");
            var saved=MilitaryCampaignData.load(d.save(new CompoundTag(),l.registryAccess()),l.registryAccess());
            var back=saved.territories.get(DistrictTerritory.cell(p.box));t.assertTrue(back.party.equals(territory.party)&&back.source.equals(donor.id),"paid expedition roundtrip");
            DistrictTerritory.step(l,d);t.assertTrue(territory.progress==0,"nobody arrives by timer");
            var ids=Set.copyOf(territory.party);
            t.runAfterDelay(800,()->{try{
            long recaptures=d.reports.stream().filter(report->report.event()==CityFrontView.Event.RECLAIMED
                    && report.from().equals(donor.box)&&report.to().equals(p.box)&&report.amount()==ids.size()).count();
            t.assertTrue(!d.occupied(p.box)&&territory.changes==2&&donor.guards.size()==2&&p.guards.containsAll(ids)&&recaptures==1,
                    "only original arriving party restores control: control="+territory.occupied+" changes="+territory.changes+" progress="+territory.progress
                            +" from="+donor.guards.size()+" hasOriginals="+p.guards.containsAll(ids)+" loaded="+l.hasChunkAt(p.box)+" last="+d.reports.getLast().event());
            t.assertTrue(MilitaryCampaignData.load(d.save(new CompoundTag(),l.registryAccess()),l.registryAccess()).territories.get(DistrictTerritory.cell(p.box)).changes==2,"recapture persists too");
            System.out.println("SWARM9_TERRITORY captured=1 reroutedCargo=8 recaptureCost=4 walkedOriginalTroops=2 persistedTransitions=2");t.succeed();
            }finally{cleanup.run();}});
        }catch(RuntimeException|AssertionError ex){cleanup.run();throw ex;}});
    }
}
