package com.codex.blacklight.city;

import com.codex.blacklight.disguise.*;
import com.codex.blacklight.entity.*;
import com.codex.blacklight.infection.OutbreakData;
import com.codex.blacklight.military.MilitaryFaction;
import com.codex.blacklight.network.*;
import com.codex.blacklight.registry.*;
import com.codex.blacklight.state.EvolutionMilestones;
import com.codex.blacklight.swarm.*;
import com.mojang.authlib.GameProfile;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.*;
import static com.codex.blacklight.city.TheaterArmy.*;
import static com.codex.blacklight.network.SwarmCampaignRequestPayload.Action;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class TheaterSiegeGameTest {
    private static ServerPlayer player(ServerLevel l,BlockPos at,String name){
        var p=FakePlayerFactory.get(l,new GameProfile(UUID.randomUUID(),name));p.setGameMode(GameType.CREATIVE);
        p.setPos(at.getBottomCenter());l.addNewPlayer(p);
        var s=p.getData(ModAttachments.PLAYER_STATE);s.infect();s.setPrototypeMode(true);p.setData(ModAttachments.PLAYER_STATE,s);
        p.setData(ModAttachments.EVOLUTION_MILESTONES,new EvolutionMilestones(EvolutionMilestones.INFINITE));return p;
    }
    private static SwarmCampaignStatePayload req(ServerPlayer p,Action action,UUID id){
        return SwarmCampaignSystem.control(p,new SwarmCampaignRequestPayload(action,1,id));
    }
    @GameTest(template="blackwatch_arena",batch="war11_remote")
    public static void millionAtAnUnloadedWallNeverSpawnsRemoteActorsOrRepeatsLosses(GameTestHelper t){
        var l=t.getLevel();var d=MilitaryCampaignData.get(l);var here=t.absolutePos(new BlockPos(4,2,4));var remote=here.offset(120000,0,-140000);
        var p=player(l,here,"TheaterFar");var c=new DistrictCampaign(here,UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),here);
        var post=new DistrictCampaign.Post(UUID.randomUUID(),remote,true);for(int i=0;i<4;i++)post.guards.add(UUID.randomUUID());
        c.posts.add(post);d.lines.add(c);var army=new TheaterArmy(CAPACITY);var previous=d.theaters.put(true,army);
        var front=army.register(post.id);front.readiness=8;c.paused=true;
        front.arms.rounds[0]=army.depot.draw(CorpsStores.Asset.RIFLE,120000);
        var h=new StrategicHorde();h.ready=1000000;d.hordes.put(p.getUUID(),h);
        var outbreak=OutbreakData.get(l.getServer()).save(new CompoundTag(),l.registryAccess());
        var spawn=l.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING);boolean before=spawn.get();
        var e=ModEntities.CHOIR_ARBITER.get().create(l);e.setPos(here.south(2).getBottomCenter());l.addFreshEntity(e);
        try{
            spawn.set(true,l.getServer());OutbreakData.get(l.getServer()).start(l.getGameTime());
            SwarmController.handle(p,"recruit",1,e.getId(),null,List.of());
            t.assertTrue(req(p,Action.HORDE_MARCH,post.id).affected()==0,"unseen remote post cannot be selected");
            d.survey.noteSite(p.getUUID(),post.id);
            t.assertTrue(req(p,Action.HORDE_MARCH,post.id).affected()==1000000&&req(p,Action.HORDE_ELITES,post.id).affected()==1,"paid roster and original mind depart");
            t.assertTrue(l.getEntity(e.getUUID())==null&&h.elites.containsKey(e.getUUID()),"one saved owner during travel");
            long start=System.nanoTime();int pulses=0,peak=0;
            for(int i=0;i<4000&&!d.occupied(remote);i++){
                h.lastStep=Long.MIN_VALUE;StrategicHordeSystem.step(l,d);
                var copy=StrategicHorde.load(h.save());var blue=TheaterArmy.load(army.save());
                t.assertTrue(copy.living()+copy.losses==1000000&&blue.living()+blue.fallen==32768&&h.field.isEmpty()
                        &&l.getChunkSource().getChunkNow(remote.getX()>>4,remote.getZ()>>4)==null,"no remote chunks or actors; both budgets conserved");
                peak=Math.max(peak,army.fallen+front.committed());if(h.contact>0)pulses++;
                long casualties=h.losses;StrategicHordeSystem.step(l,d);t.assertTrue(casualties==h.losses,"duplicate tick is idempotent");
            }
            t.assertTrue(d.occupied(remote)&&peak==32768&&army.fallen>0&&h.losses>0&&h.elites.containsKey(e.getUUID()),
                    "siege outcome: occupied="+d.occupied(remote)+" peak="+peak+" fallen="+army.fallen+" redLoss="+h.losses+" field="+h.field.size()+" escorts="+h.elites.size());
            System.out.printf(Locale.ROOT,"SIEGE_FAR ranks=1000000 corps=%d field=0 chunks=0 elite=1 pulses=%d redLoss=%d blueLoss=%d simulationAndSaveMs=%.2f%n",
                    peak,pulses,h.losses,army.fallen,(System.nanoTime()-start)/1e6);
            t.succeed();
        }finally{d.hordes.remove(p.getUUID());d.lines.remove(c);d.territories.remove(DistrictTerritory.cell(remote));
            if(previous==null)d.theaters.remove(true);else d.theaters.put(true,previous);
            SwarmRoster.get(l).release(e.getUUID());p.discard();spawn.set(before,l.getServer());
            l.getServer().overworld().getDataStorage().set("blacklight_outbreak",OutbreakData.load(outbreak,l.registryAccess()));}
    }
    @GameTest(template="blackwatch_arena",batch="war11_identity")
    public static void commandAuthorityFollowsTheConsumedPostingAndExpiresWhenDetected(GameTestHelper t){
        var l=t.getLevel();var d=MilitaryCampaignData.get(l);var here=t.absolutePos(new BlockPos(6,112,6));
        for(int x=-2;x<=2;x++)for(int z=-2;z<=4;z++){var at=here.offset(x,0,z);l.setBlockAndUpdate(at.below(),Blocks.STONE.defaultBlockState());
            for(int y=0;y<4;y++)l.setBlockAndUpdate(at.above(y),Blocks.AIR.defaultBlockState());}
        var p=player(l,here,"HQIdentity");
        p.setGameMode(GameType.SURVIVAL);
        var c=new DistrictCampaign(here,UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),here);c.natural=true;d.lines.add(c);
        var post=new DistrictCampaign.Post(UUID.randomUUID(),here.east(2),false);
        var distant=new DistrictCampaign.Post(UUID.randomUUID(),here.east(300),false);
        var watch=new DistrictCampaign.Post(UUID.randomUUID(),here.north(3),true);c.posts.addAll(List.of(post,distant,watch));
        var army=new TheaterArmy(CAPACITY);var original=d.theaters.put(false,army);
        var f=army.register(post.id);var remote=army.register(distant.id);
        if(Grade.PLATOON.covers(f.leaf,remote.leaf))army.fronts.put(distant.id,new Front((f.leaf+8)%4096));
        var officer=ModEntities.MILITARY_OFFICER.get().create(l);TheaterCommand.post(officer,army,f,Grade.PLATOON);
        officer.setNoAi(true);officer.setPos(here.south(2).getBottomCenter());l.addFreshEntity(officer);
        try{
            t.assertTrue(req(p,Action.HQ_HOLD,post.id).affected()==0&&!ConvoyManagement.manager(p,c),"no military authority from prototype powers alone");
            p.setYRot(0);p.setXRot(0);p.yBodyRot=0;p.setOnGround(true);
            com.codex.blacklight.combat.ConsumeSystem.request(p);
            var event=new net.neoforged.neoforge.event.tick.PlayerTickEvent.Post(p);
            int capture=com.codex.blacklight.combat.ConsumeVisual.captureDuration(p.getData(ModAttachments.PLAYER_STATE).getActivePower());
            for(int i=0;i<capture+3&&!com.codex.blacklight.combat.ConsumeSystem.holding(p);i++){p.tickCount++;com.codex.blacklight.combat.ConsumeSystem.tick(event);}
            t.assertTrue(com.codex.blacklight.combat.ConsumeSystem.holding(p),"original officer held");
            com.codex.blacklight.combat.ConsumeSystem.consume(p);
            for(int i=0;i<230&&com.codex.blacklight.combat.ConsumeSystem.active(p);i++){p.tickCount++;com.codex.blacklight.combat.ConsumeSystem.tick(event);}
            t.assertTrue(officer.isRemoved()&&p.getData(ModAttachments.DISGUISE_IDENTITY).appearance().getCompound("Posting").hasUUID("army"),"consume settlement grants officer's actual posting");
            t.assertTrue(req(p,Action.ARMY_DESK,null).city().equals(CityFrontView.EMPTY)&&req(p,Action.MILITARY_ATLAS,null).affected()==0,
                    "consumed officer memory alone cannot enter HQ");
            var s=p.getData(ModAttachments.PLAYER_STATE);s.setDisguised(true);p.setData(ModAttachments.PLAYER_STATE,s);
            var signed=req(p,Action.HQ_HOLD,post.id);t.assertTrue(signed.affected()==1&&army.policy(f,l.getGameTime())==Policy.HOLD,"legitimate active disguise signs its branch order: ack="+signed.affected()+" office="+CommandAccess.current(p)+" alert="+s.getAlert()+" morph="+DisguiseSystem.morphing(p)+" wearing="+CommandAccess.wearingOfficer(p));
            t.assertTrue(req(p,Action.HQ_RELIEF,distant.id).affected()==0&&req(p,Action.HQ_CLEAR,watch.id).affected()==0,"another branch and faction reject");
            var staff=req(p,Action.ARMY_DESK,null);
            t.assertTrue(staff.affected()==1&&staff.city().theater().posts().stream().map(i->i.id()).toList().equals(List.of(post.id)),"only assigned branch returned");
            var clone=TheaterArmy.load(army.save());t.assertTrue(clone.policy(clone.fronts.get(post.id),l.getGameTime())==Policy.HOLD,"order survives save");
            DisguiseSystem.detectedByScanner(p);
            t.assertTrue(req(p,Action.HQ_RELIEF,post.id).affected()==0&&!ConvoyManagement.manager(p,c),"scanner exposure removes authority");
            t.assertTrue(req(p,Action.ARMY_DESK,null).city().equals(CityFrontView.EMPTY)&&req(p,Action.MILITARY_ATLAS,null).affected()==0
                    &&FormationDesk.inspect(p,new FormationBook.Query(post.id,f.leaf/64,-1))==null,"exposed identity loses both desks and the manifest");
            System.out.println("IDENTITY16 actualConsume=true capturedOnly=locked worn=ownPost wrongBranch=denied scanner=revoked");
            t.succeed();
        }finally{com.codex.blacklight.combat.ConsumeSystem.cancel(p);if(!officer.isRemoved())officer.discard();
            if(original==null)d.theaters.remove(false);else d.theaters.put(false,original);d.lines.remove(c);p.discard();}
    }
    @GameTest(template="blackwatch_arena",batch="war11_pressure")
    public static void backpressureStopsAdmissionAndRecoversWithoutTouchingSavedTroops(GameTestHelper t){
        var budget=new BattlefieldBudget();budget.sample(20,1);t.assertTrue(budget.slots(1)==8,"normal admission");
        budget.sample(150,2);t.assertTrue(budget.slots(3)==0,"expensive server tick pauses arrivals");
        for(int n=3;n<30;n++)budget.sample(10,n);t.assertTrue(budget.slots(30)==8,"recovery");
        for(int i=0;i<40;i++)budget.sample(40,40+i);t.assertTrue(budget.slots(80)==2,"sustained pressure reduces batch");
        t.succeed();
    }
    @GameTest(template="blackwatch_arena",batch="succession34",timeoutTicks=640)
    public static void consumedOfficerLosesSignatureAfterReplacementNotice(GameTestHelper t){
        var l=t.getLevel();var d=MilitaryCampaignData.get(l);var here=t.absolutePos(new BlockPos(4,122,4));
        for(var b:BlockPos.betweenClosed(here.offset(-4,-1,-4),here.offset(5,-1,6)))l.setBlock(b,Blocks.STONE.defaultBlockState(),2);
        var p=player(l,here,"Succession34");p.setGameMode(GameType.SURVIVAL);
        var line=new DistrictCampaign(here,UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),here);
        var site=new DistrictCampaign.Post(UUID.randomUUID(),here.east(3),false);line.posts.add(site);d.lines.add(line);
        var army=new TheaterArmy(CAPACITY);var previous=d.theaters.put(false,army);var f=army.register(site.id);var grade=Grade.PLATOON;int seat=army.appointment(f.leaf,grade);
        var chief=ModEntities.MILITARY_OFFICER.get().create(l);chief.setPos(here.south(2).getBottomCenter());chief.setNoAi(true);l.addFreshEntity(chief);site.guards.add(chief.getUUID());TheaterCommand.post(chief,army,f,grade);
        var next=new MilitarySoldier[1];var event=new net.neoforged.neoforge.event.tick.PlayerTickEvent.Post(p);
        t.startSequence().thenExecute(()->{
            p.setYRot(0);p.setXRot(0);p.yBodyRot=0;p.setOnGround(true);
            com.codex.blacklight.combat.ConsumeSystem.request(p);
            for(int i=0;i<100&&!com.codex.blacklight.combat.ConsumeSystem.holding(p);i++){p.tickCount++;com.codex.blacklight.combat.ConsumeSystem.tick(event);}
            t.assertTrue(com.codex.blacklight.combat.ConsumeSystem.holding(p),"original platoon officer held");com.codex.blacklight.combat.ConsumeSystem.consume(p);
            for(int i=0;i<240&&com.codex.blacklight.combat.ConsumeSystem.active(p);i++){p.tickCount++;com.codex.blacklight.combat.ConsumeSystem.tick(event);}
            var tag=p.getData(ModAttachments.DISGUISE_IDENTITY).appearance().getCompound("Posting");
            t.assertTrue(chief.isRemoved()&&tag.hasUUID("holder")&&tag.getUUID("holder").equals(chief.getUUID())&&CommandAccess.current(p)==null,"captured original UUID, no signature before morph");
            DisguiseSystem.request(p);t.assertTrue(DisguiseSystem.morphing(p)&&CommandAccess.current(p)==null,"morph is not a signed posting");
          }).thenWaitUntil(()->{DisguiseSystem.tick(event);t.assertTrue(CommandAccess.current(p)!=null,"finished unobserved disguise enters office: alert="+p.getData(ModAttachments.PLAYER_STATE).getAlert());})
          .thenExecute(()->{
            t.assertTrue(req(p,Action.HQ_HOLD,site.id).affected()==1,"old holder issued a legitimate order");
            var officer=next[0]=ModEntities.MILITARY_OFFICER.get().create(l);officer.setPos(here.east(4).getBottomCenter());officer.setNoAi(true);l.addFreshEntity(officer);site.guards.add(officer.getUUID());TheaterCommand.post(officer,army,f,grade);
            t.assertTrue(officer.getUUID().equals(army.localOffices.get(seat))&&chief.getUUID().equals(army.former.get(seat)),"new officer physically present and old recorded: "+army.former);
          }).thenExecuteAfter(199,()->{
            var disk=TheaterArmy.load(army.save());
            t.assertTrue(disk.localOffices.get(seat).equals(next[0].getUUID())&&disk.announced.get(seat).equals(army.announced.get(seat))&&req(p,Action.HQ_RELIEF,site.id).affected()==1,"old signature valid on tick 199; succession clock and incumbent saved");
          }).thenExecuteAfter(1,()->{
            t.assertTrue(CommandAccess.current(p)==null&&req(p,Action.HQ_HOLD,site.id).affected()==0&&p.getData(ModAttachments.DISGUISE_IDENTITY).valid(),"at tick 200 old appearance remains but the signature expires");
            System.out.println("SUCCESSION34 consumed="+chief.getUUID()+" successor="+next[0].getUUID()+" morph=true tick199=signed tick200=revoked");
            next[0].discard();p.discard();d.lines.remove(line);if(previous==null)d.theaters.remove(false);else d.theaters.put(false,previous);
          }).thenSucceed();
    }
    @GameTest(template="blackwatch_arena",batch="war11_eight_waves")
    public static void eightMillionQueueKeepsSurvivorsAndStoresBetweenWaves(GameTestHelper t){
        var l=t.getLevel();var at=t.absolutePos(new BlockPos(4,3,4)).offset(140000,0,140000);
        var result=new long[3];
        for(int mode=0;mode<3;mode++){
            var d=defence(at,mode);var p=d.lines.getFirst().posts.getFirst();var a=d.theaters.get(true);var f=a.fronts.get(p.id);
            long originalAmmo=a.depot.ammunition()+f.arms.ammunition(),losses=0,surviving=0;int held=0,met=0;
            for(int wave=1;wave<=8;wave++){
                var h=new StrategicHorde();h.ready=1000000;h.dispatch(p.id,h.ready,0);boolean broken=false;int steps=0;
                while(h.marching>0&&!broken&&++steps<20000)broken=SiegeBattle.far(l,d,p,h,4);
                t.assertTrue(steps<20000,"one wave reaches a result in finite work");
                met++;losses+=h.losses;surviving+=h.marching;
                t.assertTrue(h.living()+h.losses==1000000&&a.living()+a.fallen==32768,"personnel conserved");
                t.assertTrue(originalAmmo==a.depot.ammunition()+f.arms.ammunition()+f.arms.spent+a.depot.spent,"exact primary-round receipts across waves");
                if(broken)break;
                held++;
                a=TheaterArmy.load(a.save());d.theaters.put(true,a);f=a.fronts.get(p.id);
            }
            t.assertTrue(losses+surviving+(8-met)*1000000L==8000000L,"unarrived waves are not counted as dead");
            result[mode]=losses;
            System.out.printf("SIEGE_SERIES case=%s queued=8000000 corps=32768 APC=128 tank=64 AA=32 SPG=32 air=16 met=%d held=%d redLoss=%d redPast=%d unarrived=%d blueLoss=%d spent=%d ammoLeft=%d%n",
                    List.of("connected","empty_heavy","cut_quarter").get(mode),met,held,losses,surviving,(8-met)*1000000,a.fallen,
                    f.arms.spent+a.depot.spent,a.depot.ammunition()+f.arms.ammunition());
        }
        t.assertTrue(result[0]>result[1]&&result[0]>result[2],"real ammunition changes the game result "+Arrays.toString(result));t.succeed();
    }
    private static MilitaryCampaignData defence(BlockPos at,int mode){
        return defence(at,mode,true,new TheaterArmy(CAPACITY));
    }
    private static MilitaryCampaignData defence(BlockPos at,int mode,boolean watch,TheaterArmy a){
        var d=new MilitaryCampaignData();var c=new DistrictCampaign(at.west(50),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),at.west(50));
        var p=new DistrictCampaign.Post(UUID.randomUUID(),at,watch);c.posts.add(p);d.lines.add(c);c.depotStock=48;c.paused=mode==2;
        d.theaters.put(watch,a);var f=a.register(p.id,at);f.readiness=8;a.mobilize(f,Grade.CORPS,a.establishment);a.depot.supply(f.arms,f.committed());
        for(var k:CorpsStores.Asset.values()){int i=k.ordinal(),back=3*f.arms.rounds[i]/4;
            f.arms.rounds[i]-=back;a.depot.rounds[i]+=back;if(mode==1&&k!=CorpsStores.Asset.RIFLE)a.depot.rounds[i]=f.arms.rounds[i]=0;}
        for(var k:CorpsStores.Extra.values()){int i=k.ordinal(),back=3*f.arms.extras[i]/4;
            f.arms.extras[i]-=back;a.depot.extras[i]+=back;if(mode==1)a.depot.extras[i]=f.arms.extras[i]=0;}
        return d;
    }
    @GameTest(template="blackwatch_arena",batch="war13_establishments")
    public static void nativeFactionsDefendWithTheirOwnEstablishmentAndKeepLegacyPersonnel(GameTestHelper t){
        var l=t.getLevel();var at=t.absolutePos(new BlockPos(3,2,3)).offset(145000,0,145000);
        for(boolean watch:new boolean[]{true,false}){
            var a=new TheaterArmy(watch);int size=watch?3050:FutianForce.TOTAL;
            t.assertTrue(a.living()==size&&a.depot.hulls[CorpsStores.Asset.TANK.ordinal()]==(watch?12:28),"faction issue");
            var d=defence(at,0,watch,a);var p=d.lines.getFirst().posts.getFirst();var h=new StrategicHorde();h.ready=1000000;h.dispatch(p.id,h.ready,0);
            var front=a.fronts.get(p.id);a.standDown(front);front.readiness=8;
            t.assertTrue(a.ready()==size&&front.committed()==0,"the wave must trigger mobilization itself");
            int turns=1;boolean lost=SiegeBattle.far(l,d,p,h,4);int called=front.committed()+a.fallen;
            t.assertTrue(h.siegeCommitted&&called==size&&a.ready()==0,"actual opposing wave calls both regular and attached personnel");
            while(++turns<20000&&h.marching>0&&!lost)lost=SiegeBattle.far(l,d,p,h,4);
            t.assertTrue(turns<20000&&a.living()+a.fallen==size&&TheaterArmy.load(a.save()).living()==a.living(),"own roster survives");
            int held=0,broken=0;
            for(int n=25000;n<=1000000;n+=25000){
                var fresh=defence(at,0,watch,new TheaterArmy(watch));var site=fresh.lines.getFirst().posts.getFirst();var wave=new StrategicHorde();wave.ready=n;wave.dispatch(site.id,n,0);
                int i=0;while(++i<20000&&wave.marching>0&&!SiegeBattle.far(l,fresh,site,wave,4)){}
                t.assertTrue(i<20000,"bounded comparison");
                if(wave.marching>0){broken=n;break;}held=n;
            }
            System.out.println("SIEGE_NATIVE faction="+(watch?"blackwatch":"military")+" strength="+size+" mobilized="+called+" held="+held+" breached="+broken+
                    " millionLost="+lost+" redLoss="+h.losses+" blueLoss="+a.fallen+" spent="+a.fronts.get(p.id).arms.spent);
        }
        var legacy=new TheaterArmy(CAPACITY);var before=legacy.save();before.remove("establishment");var copy=TheaterArmy.load(before);
        t.assertTrue(copy.establishment==32768&&copy.ready()==32768&&copy.id.equals(legacy.id)&&copy.depot.ammunition()==legacy.depot.ammunition(),"old world is not demobilized");
        t.succeed();
    }
    @GameTest(template="blackwatch_arena",batch="war11_single_waves")
    public static void bracketTheFirstBreachWithFreshSingleWaves(GameTestHelper t){
        var l=t.getLevel();var at=t.absolutePos(new BlockPos(3,2,3)).offset(140000,0,140000);
        for(int mode=0;mode<3;mode++){
            int held=0,broken=0;
            for(int ranks=25000;ranks<=1000000;ranks+=25000){
                var d=defence(at,mode);var p=d.lines.getFirst().posts.getFirst();var h=new StrategicHorde();h.ready=ranks;h.dispatch(p.id,ranks,0);
                boolean breached=false;int steps=0;
                while(h.marching>0&&!breached&&steps++<20000)breached=SiegeBattle.far(l,d,p,h,4);
                t.assertTrue(steps<20000&&h.living()+h.losses==ranks&&d.theaters.get(true).living()+d.theaters.get(true).fallen==32768,"single-wave accounts");
                if(breached){broken=ranks;break;}
                t.assertTrue(h.marching==0,"a held wave was fully stopped");held=ranks;
            }
            t.assertTrue(held>0&&broken-held==25000,"observed wins and losses bound each single-wave case");
            System.out.printf("SIEGE_SINGLE case=%s held=%d breached=%d step=25000%n",List.of("connected","empty_heavy","cut_quarter").get(mode),held,broken);
        }t.succeed();
    }
    @GameTest(template="blackwatch_arena",batch="war11_city",timeoutTicks=1200)
    public static void displacedHouseholdWalksBetweenDistrictsAndEatsOnlyAtReception(GameTestHelper t){
        var l=t.getLevel();var d=MilitaryCampaignData.get(l);var orig=t.absolutePos(new BlockPos(5,25,5));
        int border=Math.floorDiv(orig.getX()+128,256)*256;
        var home=new BlockPos(border-7,orig.getY(),orig.getZ());var haven=home.east(17);
        var chunks=new ArrayList<net.minecraft.world.level.ChunkPos>();
        for(int x=(home.getX()-5)>>4;x<=(haven.getX()+5)>>4;x++)for(int z=(home.getZ()-5)>>4;z<=(home.getZ()+5)>>4;z++){
            var k=new ChunkPos(x,z);if(!l.getForcedChunks().contains(k.toLong())){l.setChunkForced(x,z,true);chunks.add(k);}l.getChunk(x,z);}
        for(int x=-5;x<23;x++)for(int z=-4;z<5;z++){var at=home.offset(x,0,z);l.setBlockAndUpdate(at.below(),Blocks.STONE.defaultBlockState());
            for(int y=0;y<4;y++)l.setBlockAndUpdate(at.above(y),Blocks.AIR.defaultBlockState());}
        var c=new DistrictCampaign(home.north(2),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),home);d.lines.add(c);
        var from=new DistrictCampaign.Post(UUID.randomUUID(),home,false);var to=new DistrictCampaign.Post(UUID.randomUUID(),haven,true);
        var guard=ModEntities.BLACKWATCH_SOLDIER.get().create(l);guard.setNoAi(true);guard.setPos(haven.south(2).getBottomCenter());l.addFreshEntity(guard);
        c.posts.addAll(List.of(from,to));to.guards.add(guard.getUUID());l.setBlockAndUpdate(haven,Blocks.BARREL.defaultBlockState());var box=DistrictOperations.box(l,haven);
        box.setItem(0,new ItemStack(Items.WHEAT,6));
        var world=l.getServer().overworld();var prev=OutbreakData.get(l.getServer()).save(new CompoundTag(),l.registryAccess());
        var eco=CityEcologyData.get(l);var before=eco.save(new CompoundTag(),l.registryAccess());var cell=CityEcology.key(l,home);
        long day=l.getDayTime();l.setDayTime(2000);OutbreakData.get(l.getServer()).start(l.getGameTime());
        eco.purge(cell,0,10000,true,0);eco.purge(CityEcology.key(l,haven),0,10000,true,0);
        var resident=ModEntities.CITY_RESIDENT.get().create(l);
        while(resident.job()!=CityResident.Job.NEIGHBOUR)resident.setUUID(UUID.randomUUID());
        var tag=resident.saveWithoutId(new CompoundTag());tag.putLong("Residence",home.asLong());tag.putUUID("RationPost",from.id);tag.putLong("NextMeal",l.getGameTime()+2000);
        resident.load(tag);resident.setPersistenceRequired();resident.setPos(home.getBottomCenter());l.addFreshEntity(resident);
        t.startSequence().thenWaitUntil(()->t.assertTrue(CityEcology.zone(l,home)==DistrictThreat.Zone.GREEN&&resident.activity()==CityResident.Activity.WORK,"green district work"))
          .thenExecute(()->eco.release(cell))
           .thenWaitUntil(()->t.assertTrue(CityEcology.zone(l,home)==DistrictThreat.Zone.YELLOW&&resident.activity()==CityResident.Activity.MEET,"yellow district assembly"))
           // Issue the resident's single loaf outside the garrison's real 1,200-tick meal window.
           .thenWaitUntil(()->t.assertTrue(l.getGameTime()%1200<960,"waiting for a clear delivery window"))
           .thenExecute(()->{
               t.assertTrue(DistrictOperations.bake(l,haven)&&box.getItem(0).getCount()==3,"three actual wheat pay for one loaf");
               to.stock=DistrictOperations.stock(box);
               eco.observe(cell,l.getGameTime()+1,24000,2,24000,new DistrictThreat.Signal(20,3,2,4,0,0));
              var saved=resident.saveWithoutId(new CompoundTag());saved.putLong("NextMeal",0);resident.load(saved);
          })
           .thenWaitUntil(()->t.assertTrue(CityEcology.zone(l,home)==DistrictThreat.Zone.RED&&resident.activity()==CityResident.Activity.EVACUATE,
                   "red district evacuation: state="+resident.activity()+" receptionStock="+DistrictOperations.stock(box)+" refuge="+CityEcology.zone(l,haven)))
          .thenExecute(()->t.assertTrue(DistrictOperations.stock(box)==1&&!resident.registeredAt(to.id),"unarrived resident cannot take receipt or food"))
          .thenWaitUntil(()->t.assertTrue(resident.registeredAt(to.id)&&resident.activity()==CityResident.Activity.DISPLACED,"physically arrived: "+resident.blockPosition()))
          .thenExecute(()->{
              t.assertTrue(resident.residence().equals(home)&&DistrictOperations.stock(box)==0&&haven.closerToCenterThan(resident.position(),6),"same household registered; original home kept");
              eco.purge(cell,0,10000,true,0);
          }).thenWaitUntil(()->t.assertTrue(!resident.sheltering()&&resident.residence().equals(home),"resumes home activity after clearance"))
          .thenExecute(()->{
              System.out.println("WAR11_SOCIAL green=WORK yellow=MEET red=EVACUATE reception=ARRIVED breadFromWheat=1 homePreserved=true");
              d.lines.remove(c);resident.discard();guard.discard();chunks.forEach(k->l.setChunkForced(k.x,k.z,false));l.setDayTime(day+t.getTick());
              world.getDataStorage().set("blacklight_outbreak",OutbreakData.load(prev,l.registryAccess()));l.getDataStorage().set("blacklight_city_ecology",CityEcologyData.load(before,l.registryAccess()));t.succeed();
          });
    }
}
