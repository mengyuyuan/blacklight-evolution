package com.codex.blacklight.city;

import com.codex.blacklight.entity.*;
import com.codex.blacklight.military.MilitaryRole;
import com.codex.blacklight.military.vehicle.*;
import com.codex.blacklight.network.CityFrontView;
import com.codex.blacklight.network.SwarmCampaignRequestPayload.Action;
import com.codex.blacklight.registry.ModEntities;
import com.mojang.authlib.GameProfile;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class DistrictLifeGameTest {
    private static ServerPlayer viewer(ServerLevel level,BlockPos pos,String name){
        var p=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),name));
        p.setPos(pos.getBottomCenter());p.setGameMode(GameType.SURVIVAL);level.addNewPlayer(p);return p;
    }
    private static <E extends Entity>E place(ServerLevel l,E e,BlockPos pos){
        e.setPos(pos.getBottomCenter());
        if(!l.addFreshEntity(e))throw new AssertionError("World rejected "+e.getType());
        return e;
    }
    private static void bin(ServerLevel l,BlockPos p,int n){
        l.setBlockAndUpdate(p,Blocks.BARREL.defaultBlockState());
        if(n>0)DistrictOperations.box(l,p).setItem(0,new ItemStack(Items.BREAD,n));
    }
    @GameTest(template="blackwatch_arena",batch="life_manifest",timeoutTicks=2200)
    public static void loadedWithdrawalMigrationAndShutdownKeepTheOriginalCrewAndGoods(GameTestHelper t){
        var l=t.getLevel();var d=MilitaryCampaignData.get(l);var depot=t.absolutePos(new BlockPos(5,24,5));
        var old=depot.east(12);var other=depot.east(24);var next=depot.east(8).north(4);
        for(int x=-7;x<=33;x++)for(int z=-10;z<=14;z++){
            l.setBlockAndUpdate(depot.offset(x,-1,z),Blocks.STONE.defaultBlockState());
            for(int y=0;y<5;y++)l.setBlockAndUpdate(depot.offset(x,y,z),Blocks.AIR.defaultBlockState());
        }
        bin(l,depot,14);bin(l,old,0);bin(l,other,3);bin(l,next,0);
        var player=viewer(l,depot.north(2),"Manifest10");
        var truck=place(l,ModEntities.MILITARY_TRUCK.get().create(l),DistrictOperations.dock(depot));
        var driver=place(l,ModEntities.MILITARY_OFFICER.get().create(l),truck.blockPosition());
        var a=place(l,ModEntities.MILITARY_SOLDIER.get().create(l),old.north(2));
        var b=place(l,ModEntities.BLACKWATCH_SOLDIER.get().create(l),other.north(2));
        for(var s:List.of(a,b,driver)){s.setPersistenceRequired();s.setInvulnerable(true);}
        t.assertTrue(driver.startRiding(truck,true)&&DistrictScenarios.bind(l,depot,List.of(new DistrictScenarios.Stop(old,false),
                new DistrictScenarios.Stop(other,true)),truck),"bound 2 stores, one original truck");
        var c=d.lineAt(depot);c.manager=player.getUUID();c.civilianSupply=true;
        var first=c.posts.getFirst();var second=c.posts.getLast();var routeId=c.id;
        var peer=viewer(l,depot.north(3),"Bystander10");
        t.startSequence().thenWaitUntil(()->t.assertTrue(c.cargo==8&&first.id.equals(c.target),"waiting for loaded departure"))
            .thenExecute(()->{
                t.assertTrue(ConvoyManagement.edit(peer,Action.ROUTE_REMOVE_POST,first.id)==0,"another manager cannot remove a stop");
                t.assertTrue(ConvoyManagement.edit(player,Action.ROUTE_REMOVE_POST,first.id)==1 && !DistrictScenarios.taken(d,old)
                        &&second.id.equals(c.target)&&c.cargo==8,"removed reservation and original eight redirected");
                var restored=DistrictCampaign.load(c.save());
                t.assertTrue(restored.id.equals(routeId)&&restored.truck.equals(truck.getUUID())&&restored.cargo==8
                        &&restored.posts.size()==1&&restored.target.equals(second.id),"in-transit reload");
            }).thenWaitUntil(()->t.assertTrue(c.deliveredTotal==8,"waiting for eight at alternate post: "+c.position+" "+c.transit))
            .thenExecute(()->{
                t.assertTrue(DistrictOperations.stock(DistrictOperations.box(l,old))==0 && c.posts.getFirst().delivered==8,"single receipt");
                t.assertTrue(ConvoyManagement.edit(player,Action.ROUTE_PAUSE,routeId)==1,"pause after delivery");
                t.assertTrue(ConvoyManagement.edit(player,Action.ROUTE_MOVE_DEPOT,routeId)==1,"choose new depot");
                player.setPos(next.north(2).getBottomCenter());ConvoySurvey.mark(player,next);
                t.assertTrue(next.equals(c.movingTo),"new depot reserved");
            }).thenWaitUntil(()->t.assertTrue(c.depot.equals(next),"migration using same truck: "+c.transit+" "+c.position+" cargo="+c.cargo))
            .thenExecute(()->{
                t.assertTrue(c.paused && c.cargo==0 && DistrictOperations.stock(DistrictOperations.box(l,next))==6
                        && DistrictOperations.stock(DistrictOperations.box(l,depot))==0 && l.getEntity(c.truck)==truck
                        && driver.getVehicle()==truck,"6 warehouse + 8 original shipment, same vehicle and driver");
                t.assertTrue(ConvoyManagement.edit(player,Action.ROUTE_RESUME,routeId)==1
                        && ConvoyManagement.edit(player,Action.ROUTE_RETIRE,routeId)==1,"resume then close");
            }).thenWaitUntil(()->t.assertTrue(d.line(routeId)==null,"release route only after empty at depot"))
            .thenExecute(()->{
                t.assertTrue(l.getEntity(truck.getUUID())==truck&&driver.getVehicle()==truck,"independent crew survives retirement");
                for(var e:List.of((Entity)truck,driver,a,b,player,peer))e.discard();
                t.succeed();
            });
    }
    @GameTest(template="blackwatch_arena",batch="life_chapter",timeoutTicks=320)
    public static void convoyWitnessesHavePersonalBranchesAndAnActualNextTask(GameTestHelper t){
        var l=t.getLevel();var d=MilitaryCampaignData.get(l);var pos=t.absolutePos(new BlockPos(3,3,3));
        var dest=pos.east(9);var spare=pos.south(8);bin(l,pos,0);bin(l,dest,0);bin(l,spare,0);
        var truck=place(l,ModEntities.MILITARY_TRUCK.get().create(l),pos);
        var c=new DistrictCampaign(pos,truck.getUUID(),UUID.randomUUID(),UUID.randomUUID(),pos);d.lines.add(c);
        var post=new DistrictCampaign.Post(UUID.randomUUID(),dest,false);var alternate=new DistrictCampaign.Post(UUID.randomUUID(),spare,true);
        alternate.guards.add(UUID.randomUUID());alternate.stock=0;post.guards.add(UUID.randomUUID());c.posts.addAll(List.of(post,alternate));
        c.trip=1;c.cargo=8;c.target=post.id;truck.getPersistentData().putInt(DistrictOperations.CARGO,8);
        var escort=viewer(l,pos.north(2),"Escort10");var witness=viewer(l,pos.north(3),"Witness10");var interceptor=viewer(l,pos.north(4),"Intercept10");
        var e=ConvoyChapter.discover(escort,d,c);var w=ConvoyChapter.discover(witness,d,c);
        t.onEachTick(()->{
            if(e.step!=ConvoyChapter.Step.FIRST)return;
            // Drive the fixture along a fixed path and walk one observer beside it; the other remains at the start.
            double x=pos.getX()+.5+Math.min(10,t.getTick()*.115);
            truck.setPos(x,pos.getY(),pos.getZ()+.5);escort.setPos(x,pos.getY(),pos.getZ()-2);
        });
        t.startSequence().thenWaitUntil(()->t.assertTrue(e.samples>=2&&e.walking>=40,"waiting for movement observed on two world updates"))
            .thenExecute(()->{
                c.deliveredTotal=8;ConvoyChapter.outcome(l,d,c,dest,false);
                t.assertTrue(e.step==ConvoyChapter.Step.REQUEST && w.step==ConvoyChapter.Step.CHECKPOINT,"actual escort and stationary observer differ");
                escort.setPos(dest.getBottomCenter());escort.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,new ItemStack(Items.BREAD,2));
                t.assertTrue(ConvoyChapter.donate(escort,dest)&&e.step==ConvoyChapter.Step.RETURN&&DistrictOperations.stock(DistrictOperations.box(l,dest))==2,"aid task spends two real loaves");
                c.trip++;var i=ConvoyChapter.discover(interceptor,d,c);
                truck.hurt(l.damageSources().playerAttack(interceptor),truck.maxHealth()*2);
                t.assertTrue(i.step==ConvoyChapter.Step.TRACE&&i.goal.equals(spare)&&alternate.id.equals(c.requestedPost)
                        && e.step==ConvoyChapter.Step.RETURN,"only credited driver of the loss hears the detour");
                var copy=MilitaryCampaignData.load(d.save(new CompoundTag(),l.registryAccess()),l.registryAccess());
                t.assertTrue(copy.chapters.get(interceptor.getUUID()).goal.equals(spare)&&copy.chapters.get(escort.getUUID()).role==ConvoyChapter.Role.ESCORT,"independent journals survive reload");
                ConvoyChapter.retired(l,d,c);d.lines.remove(c);escort.setPos(pos.getCenter());
            }).thenWaitUntil(()->t.assertTrue(e.step==ConvoyChapter.Step.COMPLETE,"can finish at old depot after line retires"))
            .thenExecute(()->{for(var p:List.of(escort,witness,interceptor)){d.chapters.remove(p.getUUID());p.discard();}t.succeed();});
    }
    @GameTest(template="blackwatch_arena",batch="life_guard")
    public static void garrisonSizeChangesTheOutcomeOfTheSameReliefParty(GameTestHelper t){
        var l=t.getLevel();var d=MilitaryCampaignData.get(l);var at=t.absolutePos(new BlockPos(4,3,4));var owner=UUID.randomUUID();
        var c=new DistrictCampaign(at,UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),at);d.lines.add(c);
        var post=new DistrictCampaign.Post(UUID.randomUUID(),at,false);var donor=new DistrictCampaign.Post(UUID.randomUUID(),at.east(260),false);
        c.posts.addAll(List.of(post,donor));
        var s1=place(l,ModEntities.MILITARY_SOLDIER.get().create(l),at);var s2=place(l,ModEntities.MILITARY_SOLDIER.get().create(l),at.south());
        var army=new StrategicHorde();army.ready=24;d.hordes.put(owner,army);army.send(post.id,24,0);army.keepAtPost(8);
        DistrictTerritory.capture(l,d,post,24,0);var land=StrategicHordeSystem.territory(d,post.id);land.victor=owner;
        try{
            for(int held:List.of(8,1)){
                army.keepAtPost(held);land.nextAttempt=0;land.started=l.getGameTime();land.source=donor.id;land.progress=180;
                land.party.addAll(List.of(s1.getUUID(),s2.getUUID()));donor.guards.addAll(land.party);
                var restored=StrategicHorde.load(army.save());
                t.assertTrue(restored.held()==held&&restored.ready+restored.held()==24,"station only actual original ranks");
                DistrictTerritory.step(l,d);
                t.assertTrue(land.occupied==(held==8),"same two physical arrivals against "+held+" garrison");
            }
            t.assertTrue(army.living()==23&&army.losses==1,"23 returned and the defeated garrison counted once");
        }finally{d.territories.remove(DistrictTerritory.cell(at));d.hordes.remove(owner);d.lines.remove(c);s1.discard();s2.discard();}
        t.succeed();
    }
    @GameTest(template="blackwatch_arena",batch="life_command",timeoutTicks=360)
    public static void bothHierarchiesReplaceMissingChiefsAndRelayToActualMembers(GameTestHelper t){
        var l=t.getLevel();var d=MilitaryCampaignData.get(l);var at=t.absolutePos(new BlockPos(5,24,5));
        for(int x=-4;x<=12;x++)for(int z=-5;z<=10;z++)l.setBlockAndUpdate(at.offset(x,-1,z),Blocks.STONE.defaultBlockState());
        // Hide the original guards locally. Sending them 62 blocks off this raised floor can
        // drop/unload them and turn the succession fixture into a real capture of the whole district.
        for(int x=6;x<=12;x++)for(int z=-4;z<=0;z++)if(x==6||x==12||z==-4||z==0)
            for(int y=0;y<=3;y++)l.setBlockAndUpdate(at.offset(x,y,z),Blocks.STONE.defaultBlockState());
        var c=new DistrictCampaign(at,UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),at);c.civilianSupply=true;
        var post=new DistrictCampaign.Post(UUID.randomUUID(),at,false);c.posts.add(post);d.lines.add(c);
        var chief=place(l,ModEntities.MILITARY_OFFICER.get().create(l),at);
        var captain=place(l,ModEntities.MILITARY_TEAM_LEADER.get().create(l),at.east(2));
        var member=place(l,ModEntities.MILITARY_SOLDIER.get().create(l),at.east(4));
        var arbiter=place(l,ModEntities.CHOIR_ARBITER.get().create(l),at.south(7));var seer=place(l,ModEntities.TRAIL_SEER.get().create(l),at.south(6).east(2));
        var rank=place(l,ModEntities.COMMON_INFECTED.get().create(l),at.south(8).east(3));
        post.guards.addAll(List.of(chief.getUUID(),captain.getUUID(),member.getUUID()));post.raiders.add(rank.getUUID());
        for(var e:List.of(chief,captain,member,arbiter,seer,rank)){e.setInvulnerable(true);e.setPersistenceRequired();}
        t.startSequence().thenWaitUntil(()->t.assertTrue(post.human!=null&&post.swarm!=null&&rank.chorusActive(),"await battlefield relays"))
            .thenExecute(()->{
                t.assertTrue(post.human.chief().equals(chief.getUUID())&&post.human.captain().equals(captain.getUUID())
                        &&post.human.followers()==1&&post.swarm.chief().equals(arbiter.getUUID())&&post.swarm.captain().equals(seer.getUUID()),"named officers and real field units");
                t.assertTrue(arbiter.lastSight()!=null,"arbiter remembers only a witnessed position");
                int i=0;for(var soldier:List.of(chief,captain,member))soldier.teleportTo(at.getX()+7.5+i++,at.getY(),at.getZ()-1.5);
            }).thenWaitUntil(()->t.assertTrue(post.swarm!=null&&post.swarm.intent()==com.codex.blacklight.network.CityFrontView.Intent.SCOUT&&post.swarm.goal().equals(arbiter.lastSight()),"search last seen spot instead of tracking absent troops"))
            .thenExecute(()->{System.out.println("CHOIR21 lostContact=true scoutAt="+post.swarm.goal()+" originalRank="+rank.getUUID());captain.teleportTo(at.getX()+2.5,at.getY(),at.getZ()+.5);member.teleportTo(at.getX()+4.5,at.getY(),at.getZ()+.5);seer.teleportTo(at.getX()+2.5,at.getY(),at.getZ()+6.5);chief.discard();arbiter.discard();})
            .thenWaitUntil(()->t.assertTrue(post.human!=null&&post.human.chief().equals(captain.getUUID())&&post.human.acting()
                     &&post.swarm!=null&&post.swarm.chief().equals(seer.getUUID())&&post.swarm.acting(),"surviving seconds take command: "+post.human+" / "+post.swarm+" seer="+seer.position()+" captain="+captain.position()+" active="+captain.tacticsAvailable()))
            .thenExecute(()->{d.lines.remove(c);for(var e:List.of(captain,member,seer,rank))e.discard();t.succeed();});
    }
    @GameTest(template="blackwatch_arena",batch="life_services",timeoutTicks=260)
    public static void parkedWorkshopAndClinicSpendOnlyForRealJobs(GameTestHelper t){
        var l=t.getLevel();var at=t.absolutePos(new BlockPos(4,3,4));
        var clinic=place(l,ModEntities.MILITARY_APC.get().create(l),at);
        var workshop=place(l,ModEntities.MILITARY_TRUCK.get().create(l),at.east(4));
        var resident=place(l,ModEntities.CITY_RESIDENT.get().create(l),at.south(3));resident.setNoAi(true);
        clinic.fitEquipment(FieldEquipment.MEDICAL);clinic.loadServiceStock(2);
        workshop.fitEquipment(FieldEquipment.WORKSHOP);workshop.loadServiceStock(1);
        resident.setHealth(resident.getMaxHealth()-4);clinic.hurt(l.damageSources().generic(),12);
        t.startSequence().thenWaitUntil(()->t.assertTrue(clinic.health()==clinic.maxHealth()&&resident.getHealth()==resident.getMaxHealth(),"actual patient and chassis serviced"))
            .thenExecuteAfter(45,()->{
                t.assertTrue(clinic.serviceStock()==1&&workshop.serviceStock()==0,"no repeat spending on healthy targets");
                var restored=ModEntities.MILITARY_APC.get().create(l);var tag=new CompoundTag();clinic.saveWithoutId(tag);restored.load(tag);
                t.assertTrue(restored.fieldEquipment()==FieldEquipment.MEDICAL&&restored.serviceStock()==1,"mounted equipment and remaining charge persist");
                clinic.discard();workshop.discard();resident.discard();t.succeed();
            });
    }
    @GameTest(template="blackwatch_arena",batch="life_society",timeoutTicks=650)
    public static void courierTakesRealBreadFeedsANeighbourAndSharesAnAlarm(GameTestHelper t){
        var l=t.getLevel();var d=MilitaryCampaignData.get(l);var at=t.absolutePos(new BlockPos(5,24,5));
        long day=l.getDayTime();l.setDayTime(2000);
        for(int x=-5;x<=12;x++)for(int z=-4;z<=8;z++)l.setBlockAndUpdate(at.offset(x,-1,z),Blocks.STONE.defaultBlockState());
        bin(l,at,3);var c=new DistrictCampaign(at.west(8),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),at.west(8));
        var post=new DistrictCampaign.Post(UUID.randomUUID(),at,false);c.posts.add(post);d.lines.add(c);
        var courier=ModEntities.CITY_RESIDENT.get().create(l);
        while(courier.job()!=CityResident.Job.COURIER)courier.setUUID(UUID.randomUUID());
        var state=new CompoundTag();courier.saveWithoutId(state);state.putLong("Residence",at.east(5).asLong());
        state.putLong("NextMeal",0);state.putUUID("RationPost",post.id);courier.load(state);place(l,courier,at.north(2));
        var neighbour=place(l,ModEntities.CITY_RESIDENT.get().create(l),at.east(5));neighbour.setNoAi(true);
        var threat=ModEntities.COMMON_INFECTED.get().create(l);threat.setNoAi(true);
        t.startSequence().thenWaitUntil(()->t.assertTrue(!neighbour.hungry() && courier.provisions()==1
                        && DistrictOperations.stock(DistrictOperations.box(l,at))==0,"three loaves: one eaten, one handed to a neighbour, one still in pantry"))
            .thenExecute(()->place(l,threat,at.east(8)))
            .thenWaitUntil(()->t.assertTrue(courier.sheltering(),"resident witnesses alarm and takes shelter"))
            .thenExecute(()->{
                var saved=new CompoundTag();neighbour.saveWithoutId(saved);
                t.assertTrue(saved.getLong("HeardAlarmUntil")>l.getGameTime(),"second resident received warning from courier");
                saved=new CompoundTag();courier.saveWithoutId(saved);var loaded=ModEntities.CITY_RESIDENT.get().create(l);loaded.load(saved);
                t.assertTrue(loaded.getUUID().equals(courier.getUUID())&&loaded.job()==courier.job()&&loaded.provisions()==1
                        && saved.getUUID("RationPost").equals(post.id),"household and pantry survive reload");
                l.setDayTime(day+t.getTick());d.lines.remove(c);courier.discard();neighbour.discard();threat.discard();t.succeed();
            });
    }
    @GameTest(template="blackwatch_arena",batch="life_vehicle_command")
    public static void oneActualCrewAcceptsOneDistrictCallAndYieldsToManualOrders(GameTestHelper t){
        var l=t.getLevel();var at=t.absolutePos(new BlockPos(4,3,4));
        var outbreak=com.codex.blacklight.infection.OutbreakData.get(l.getServer());var before=outbreak.save(new CompoundTag(),l.registryAccess());
        var spawn=l.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING);boolean initial=spawn.get();
        var v=place(l,ModEntities.MILITARY_TRUCK.get().create(l),at);var driver=place(l,ModEntities.MILITARY_OFFICER.get().create(l),at);
        driver.startRiding(v,true);v.fitEquipment(FieldEquipment.KITCHEN);v.loadServiceStock(4);
        var fleet=VehicleFleetSystem.create(l,List.of(v),driver.getUUID()).orElseThrow();
        var f=VehicleFleetSavedData.get(l).fleet(fleet).orElseThrow();f.automaticPatrol(true);f.ambientPatrol(true);
        v.getPersistentData().putBoolean("BlacklightRedZonePatrol",true);
        v.getPersistentData().putString("BlacklightPatrolDimension",l.dimension().location().toString());
        var post=UUID.randomUUID();var other=UUID.randomUUID();long now=l.getGameTime();
        try{
            spawn.set(true,l.getServer());outbreak.start(now);
            t.assertTrue(VehiclePatrolSystem.districtSupport(l,post,at.east(8),false,CityFrontView.Intent.AID,now)==v
                    &&f.mission()==VehicleFleet.Mission.MOVE,"command sent to the same occupied kitchen fleet");
            t.assertTrue(VehiclePatrolSystem.districtSupport(l,other,at.north(7),false,CityFrontView.Intent.AID,now)==null
                    &&v.serviceStock()==4,"no double allocation and no consumption at request time");
            VehicleFleetSystem.setMission(l,fleet,"GUARD",at);
            t.assertTrue(VehiclePatrolSystem.districtSupport(l,post,at.east(8),false,CityFrontView.Intent.AID,now+40)==null
                    &&f.mission()==VehicleFleet.Mission.GUARD,"explicit order keeps priority even during the lease");
        }finally{
            VehicleFleetSystem.remove(l,fleet);v.discard();driver.discard();spawn.set(initial,l.getServer());
            l.getServer().overworld().getDataStorage().set("blacklight_outbreak",com.codex.blacklight.infection.OutbreakData.load(before,l.registryAccess()));
        }
        t.succeed();
    }
    @GameTest(template="blackwatch_arena",batch="theater_vehicles")
    public static void specializedVehiclesUsePhysicalCrewsAmmunitionAndMigrateLegacyStocks(GameTestHelper t){
        var l=t.getLevel();var at=t.absolutePos(new BlockPos(5,3,5));
        var aa=place(l,ModEntities.MILITARY_AA.get().create(l),at);
        var gun=place(l,ModEntities.WATCH_SPG.get().create(l),at.east(6));
        var flyer=net.minecraft.world.entity.EntityType.PHANTOM.create(l);
        var ground=ModEntities.COMMON_INFECTED.get().create(l);
        try{
            t.assertTrue(aa.fixedEquipment()&&gun.fixedEquipment()&&aa.fieldEquipment().accepts(flyer)&&!aa.fieldEquipment().accepts(ground)
                    &&gun.fieldEquipment().accepts(ground)&&!gun.fieldEquipment().accepts(flyer),"different registered hull roles");
            t.assertTrue(aa.inventory().addAmmunition("autocannon_round",3)==3 && gun.inventory().addAmmunition("tank_he_shell",2)==2
                    && !VehicleThreatBridge.engage(aa,flyer)&&!VehicleThreatBridge.engage(gun,ground)&&aa.serviceStock()==3&&gun.serviceStock()==2,
                    "uncrewed guns cannot spend or create ammunition");
            var original=ModEntities.MILITARY_TANK.get().create(l);var nbt=original.saveWithoutId(new CompoundTag());
            nbt.putInt("FieldEquipment",4);nbt.putInt("ServiceStock",16);original.load(nbt);
            t.assertTrue(original.fieldEquipment()==FieldEquipment.HOWITZER&&original.serviceStock()==0,"old mounted crystals never mint ammunition");
        }finally{aa.discard();gun.discard();}
        t.succeed();
    }
}
