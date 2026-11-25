package com.codex.blacklight.city;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class CrisisProgressionGameTest {
    @GameTest(template="blackwatch_arena",batch="crisis_officers",timeoutTicks=2600)
    public static void singleCommanderCanFindBothHighCommandsAndSignOnlyForOwnBranch(GameTestHelper h){
        var level=h.getLevel().getServer().getLevel(CrisisDistrict.SANDBOX);
        var at=new BlockPos(1104,214,1060);
        var tickets=new java.util.ArrayList<net.minecraft.world.level.ChunkPos>();
        for(int x=(at.getX()-18)>>4;x<=(at.getX()+18)>>4;x++)for(int z=(at.getZ()-18)>>4;z<=(at.getZ()+18)>>4;z++)
            if(level.setChunkForced(x,z,true))tickets.add(new net.minecraft.world.level.ChunkPos(x,z));
        var ward=new CrisisDistrict.Ward(at);ward.market=at.west(7);ward.cordon=at.east(9);ward.base=at;ward.stage=5;
        var player=net.neoforged.neoforge.common.util.FakePlayerFactory.get(level,new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(),"SoloCommand"));
        var data=MilitaryCampaignData.get(level);
        var spawning=level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING);boolean oldSpawning=spawning.get();
        h.startSequence().thenWaitUntil(()->h.assertTrue(level.isPositionEntityTicking(at),"base loaded"))
          .thenExecute(()->{
              spawning.set(true,level.getServer());
              for(var spot:BlockPos.betweenClosed(at.offset(-16,-1,-16),at.offset(16,-1,16)))level.setBlockAndUpdate(spot,net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
              player.setGameMode(net.minecraft.world.level.GameType.CREATIVE);player.setPos(at.south(7).getBottomCenter());level.addNewPlayer(player);
          }).thenWaitUntil(()->{
              if(level.getGameTime()%400==0)System.out.println("OFFICERS32 waiting ground="+SwarmFieldBattle.ground(level,at).size()+" config="+CityConfig.SPAWNS.get()+" rule="+spawning.get()+" budget="+BattlefieldBudget.remaining(level.getServer())+" players="+level.players().stream().map(p->Math.round(p.distanceToSqr(at.getCenter()))).toList()+" posts="+data.crisisPosts.size()+" officers="+data.theaters.values().stream().map(a->a.officers.size()).toList());
              if(level.getGameTime()%40==0)ward.street.staff(level,ward,java.util.List.of(),null);
              for(boolean side:java.util.List.of(false,true)){
                  var army=data.theaters.get(side);
                  h.assertTrue(army!=null&&army.supremeCommander()!=null&&level.getEntity(army.supremeCommander()) instanceof com.codex.blacklight.entity.MilitarySoldier,"waiting for both staffed headquarters");
              }
          }).thenExecute(()->{
              try{
                  var army=data.theaters.get(false);var watch=data.theaters.get(true);
                  var chief=(com.codex.blacklight.entity.MilitarySoldier)level.getEntity(army.supremeCommander());
                  var identity=com.codex.blacklight.disguise.DisguiseIdentity.capture(chief);
                  var office=CommandAccess.fromIdentity(data,identity);h.assertTrue(office!=null&&office.grade()==TheaterArmy.Grade.CORPS,"actual general carries corps posting");
                  var ours=data.crisisPosts.values().stream().filter(p->p.box.equals(at)&&!p.watch).findFirst().orElseThrow();
                  var theirs=data.crisisPosts.values().stream().filter(p->p.box.equals(at)&&p.watch).findFirst().orElseThrow();
                  h.assertTrue(office.commands(ours)&&!office.commands(theirs),"separate command chains");
                  var theater=TheaterCommand.view(level,data,player,office);
                   var station=theater.station(ours.id);
                   h.assertTrue(station.people().stream().anyMatch(person->person.id().equals(chief.getUUID())&&ours.box.equals(person.base())&&person.leaf()==office.leaf()),"general dossier identifies actual base and jurisdiction");
                   h.assertTrue(theater.posts().stream().anyMatch(row->row.id().equals(ours.id)&&row.crisis()),"client sees restricted base capability");
                  var grades=station.people().stream().filter(p->p.present()&&p.grade()>=0).map(p->p.grade()).collect(java.util.stream.Collectors.toSet());
                  for(var grade:TheaterArmy.Grade.values())if(army.covers(grade,office.leaf(),office.leaf()))
                      h.assertTrue(grades.contains(grade.ordinal()),"actual serving officer at grade "+grade);
                  var otherChief=watch.supremeCommander();
                  var copy=MilitaryCampaignData.load(data.save(new net.minecraft.nbt.CompoundTag(),level.registryAccess()),level.registryAccess());
                  h.assertTrue(copy.crisisPosts.containsKey(ours.id)&&chief.getUUID().equals(copy.theaters.get(false).supremeCommander()),"same general and same station from save");
                  com.codex.blacklight.disguise.DisguiseSystem.captured(player,identity);
                  var state=player.getData(com.codex.blacklight.registry.ModAttachments.PLAYER_STATE);state.infect();state.setPrototypeMode(true);state.setDisguised(true);
                  player.setData(com.codex.blacklight.registry.ModAttachments.PLAYER_STATE,state);
                  var hold=com.codex.blacklight.network.SwarmCampaignRequestPayload.Action.HQ_HOLD;
                  h.assertTrue(TheaterCommand.issue(player,hold,ours.id,null,null)==1&&TheaterCommand.issue(player,hold,theirs.id,null,null)==0,"general signs for own force only");
                  h.assertTrue(TheaterCommand.standingOrder(level,army,army.fronts.get(ours.id),false)==TheaterArmy.Policy.HOLD,"base receives the signed order");
                  var original=chief.getUUID();chief.discard();
                   h.assertTrue(army.supremeCommander()==null&&otherChief.equals(watch.supremeCommander()),"confirmed removal vacates only this branch");
                   h.assertTrue(original.equals(army.former.get(army.appointment(office.leaf(),TheaterArmy.Grade.CORPS)))&&army.living()+army.fallen==army.establishment,"persistent predecessor and conserved physical garrison");
                  System.out.println("OFFICERS32 branch=regular grades="+grades+" chief="+original+" watch="+otherChief+" restored=true signed=true");
              }finally{spawning.set(oldSpawning,level.getServer());player.discard();tickets.forEach(c->level.setChunkForced(c.x,c.z,false));}
          }).thenSucceed();
    }
    @GameTest(template="blackwatch_arena",batch="incident_unload",timeoutTicks=500)
    public static void staleUnloadDoesNotRequeueAnActiveIncidentChunk(GameTestHelper h){
        var server=h.getLevel().getServer();
        var worlds=java.util.List.of(server.getLevel(CrisisDistrict.STORY),server.getLevel(CrisisDistrict.SANDBOX));
        var at=new BlockPos(670,64,820);
        var pos=new net.minecraft.world.level.ChunkPos(at);
        var tickets=worlds.stream().filter(l->l.setChunkForced(pos.x,pos.z,true)).toList();
        h.startSequence().thenWaitUntil(()->h.assertTrue(worlds.stream().allMatch(l->l.isPositionEntityTicking(at)),"both incident districts are live"))
                .thenExecute(()->{
                    try{
                        var type=net.minecraft.server.level.ChunkMap.class;
                        var field=type.getDeclaredField("updatingChunkMap");field.setAccessible(true);
                        var work=type.getDeclaredField("unloadQueue");work.setAccessible(true);
                        var schedule=type.getDeclaredMethod("scheduleUnload",long.class,net.minecraft.server.level.ChunkHolder.class);schedule.setAccessible(true);
                        for(var world:worlds){
                            var map=world.getChunkSource().chunkMap;
                            var holders=(it.unimi.dsi.fastutil.longs.Long2ObjectMap<?>)field.get(map);
                            var holder=(net.minecraft.server.level.ChunkHolder)holders.get(pos.toLong());
                            h.assertTrue(holder!=null&&holder.getSaveSyncFuture().isDone(),"reclaimed holder has a completed save future");
                            var queue=(java.util.Queue<?>)work.get(map);int size=queue.size();
                            schedule.invoke(map,pos.toLong(),holder);
                            h.assertTrue(queue.size()==size&&holders.get(pos.toLong())==holder,"obsolete callback must not requeue or remove the live holder");
                        }
                    }catch(ReflectiveOperationException failure){throw new AssertionError(failure);}
                    finally{tickets.forEach(l->l.setChunkForced(pos.x,pos.z,false));}
                }).thenSucceed();
    }
    @GameTest(template="blackwatch_arena",batch="story_first_report",timeoutTicks=400)
    public static void witnessReportsTheSameSightingAfterReload(GameTestHelper h){
        var level=h.getLevel().getServer().getLevel(CrisisDistrict.STORY);
        var start=new BlockPos(706,215,841);var chunk=new net.minecraft.world.level.ChunkPos(start);
        boolean ticket=level.setChunkForced(chunk.x,chunk.z,true);
        for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++)level.getChunk(chunk.x+x,chunk.z+z);
        h.startSequence().thenWaitUntil(()->{level.resetEmptyTime();h.assertTrue(SwarmCampaignSystem.returnPositionLoaded(level,start),"market witness chunk ready");})
                .thenExecute(()->{
                    var data=new CrisisDistrict();data.start(start,0);var ward=data.ward(start);ward.market=start;
                    var player=net.neoforged.neoforge.common.util.FakePlayerFactory.get(level,
                            new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(),"FirstSighting"));
                    player.setPos(start.getBottomCenter());player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
                    var resident=com.codex.blacklight.registry.ModEntities.CITY_RESIDENT.get().create(level);
                    var infected=com.codex.blacklight.registry.ModEntities.COMMON_INFECTED.get().create(level);
                    var officer=com.codex.blacklight.registry.ModEntities.MILITARY_SOLDIER.get().create(level);
                    var actors=java.util.List.<net.minecraft.world.entity.Mob>of(resident,infected,officer);
                    try{
                        resident.setPos(start.east().getBottomCenter());infected.setPos(start.south(5).getBottomCenter());
                        officer.setPos(start.west().getBottomCenter());actors.forEach(level::addFreshEntity);
                        ward.street.enroll(resident);officer.getPersistentData().putLong(CrisisDistrict.HOME,start.asLong());
                        officer.getPersistentData().putInt("CrisisDuty",1);ward.street.staff(level,ward,actors,null);
                        h.assertTrue(CrisisDistrict.firstReport(ward,player,actors)&&ward.spokeAtMarket,"local at the market heard");
                        h.assertTrue(!CrisisDistrict.firstReport(ward,player,actors),"episode has not begun");
                        ward.episode=true;player.setYRot(180);
                        h.assertTrue(!CrisisDistrict.firstReport(ward,player,actors),"player looked away");
                        player.setYRot(0);player.setXRot(0);
                        h.assertTrue(CrisisDistrict.firstReport(ward,player,actors)&&infected.blockPosition().equals(ward.sighting),"actual visible infected recorded");
                        var restored=CrisisDistrict.load(data.save(new net.minecraft.nbt.CompoundTag(),level.registryAccess()),level.registryAccess()).known(start);
                        h.assertTrue(restored.spokeAtMarket&&!restored.reported&&restored.sighting.equals(ward.sighting),"resume after sighting");
                        h.assertTrue(!CrisisDistrict.firstReport(restored,player,java.util.List.of(resident)),"civilian cannot file the police report");
                        h.assertTrue(CrisisDistrict.firstReport(restored,player,actors)&&restored.reported
                                &&restored.street.save().getLong("call")==ward.sighting.asLong(),"original officer received last sighting");
                        h.assertTrue(!CrisisDistrict.firstReport(restored,player,actors),"report can only complete once");
                        System.out.println("STORY30 market=true sawTarget=true resumed=true reportedOnce=true location="+ward.sighting);
                    }finally{
                        actors.forEach(net.minecraft.world.entity.Entity::discard);
                        if(ticket)level.setChunkForced(chunk.x,chunk.z,false);
                    }
                }).thenSucceed();
    }
    @GameTest(template="blackwatch_arena",batch="local_crisis28",timeoutTicks=900)
    public static void calmStreetHasItsOwnClockAndIndependentNeighbors(GameTestHelper h){
        var s=h.getLevel().getServer();var l=s.getLevel(CrisisDistrict.STORY);var d=CrisisDistrict.get(l);
        var at=new BlockPos(670,64,820);var quiet=at.east(256);d.start(at,0);
        var a=d.ward(at);var b=d.ward(quiet);var chunks=new java.util.ArrayList<net.minecraft.world.level.ChunkPos>();
        for(var p:java.util.List.of(at,quiet))for(int x=(p.getX()-18)>>4;x<=(p.getX()+18)>>4;x++)for(int z=(p.getZ()-18)>>4;z<=(p.getZ()+18)>>4;z++)if(l.setChunkForced(x,z,true))chunks.add(new net.minecraft.world.level.ChunkPos(x,z));
        h.startSequence().thenWaitUntil(()->h.assertTrue(l.isPositionEntityTicking(at)&&l.isPositionEntityTicking(quiet),"scenario dimensions loaded"))
        .thenExecute(()->{
            for(int i=0;i<16;i++){d.step(l,a);d.step(l,b);}
            h.assertTrue(a.civilians>0&&a.market!=null&&a.stage==0&&a.issued==0,"market and ordinary residents before first call");
            for(int i=0;i<40;i++){d.step(l,a);d.step(l,b);}
            h.assertTrue(a.episode&&a.issued>=1&&b.stage==0&&b.issued==0,"local police; untouched neighboring district");
            var copy=CrisisDistrict.load(d.save(new net.minecraft.nbt.CompoundTag(),l.registryAccess()),l.registryAccess());
            h.assertTrue(copy.ward(at).issued==a.issued&&copy.ward(quiet).score==0,"district records survive reload");
            h.assertTrue(s.getLevel(CrisisDistrict.SANDBOX)!=l&&CrisisDistrict.get(s.getLevel(CrisisDistrict.SANDBOX)).ward(at).preset==-1,"independent sandbox");
            chunks.forEach(c->l.setChunkForced(c.x,c.z,false));System.out.println("CRISIS28 locals="+a.civilians+" responded="+a.issued+" untouched="+b.stage);
        }).thenSucceed();
    }
}
