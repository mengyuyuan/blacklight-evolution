package com.codex.blacklight.city;

import com.codex.blacklight.disguise.DisguiseIdentity;
import com.codex.blacklight.disguise.DisguiseSystem;
import com.codex.blacklight.network.CensusAtlas;
import com.codex.blacklight.network.CityFrontView;
import com.codex.blacklight.network.SwarmCampaignRequestPayload.Action;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.registry.ModEntities;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class FieldIntelligenceGameTest {
    @GameTest(template="blackwatch_arena",batch="trace_scout",timeoutTicks=360)
    public static void onlyTheReaderCanSendAnIdleScoutAndItMustReachTheRememberedPlace(GameTestHelper test){
        var l=test.getLevel();var at=test.absolutePos(new BlockPos(5,24,5));var goal=at.east(9);
        var cp=new net.minecraft.world.level.ChunkPos(goal);boolean forced=l.getForcedChunks().contains(cp.toLong());if(!forced)l.setChunkForced(cp.x,cp.z,true);l.getChunk(cp.x,cp.z);
        for(var b:BlockPos.betweenClosed(at.offset(-3,-1,-4),goal.offset(4,2,4)))l.setBlock(b,b.getY()<at.getY()?net.minecraft.world.level.block.Blocks.STONE.defaultBlockState():net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),2);
        var p=CityCampaignNetworkGameTest.player(l,at,"TraceReader",true);var peer=CityCampaignNetworkGameTest.player(l,at,"TracePeer",true);
        var scout=ModEntities.LURKER.get().create(l);scout.setPos(at.south().getBottomCenter());l.addFreshEntity(scout);
        com.codex.blacklight.swarm.SwarmController.handle(p,"recruit",1,scout.getId(),null,java.util.List.of());
        var d=MilitaryCampaignData.get(l);d.trails.plan(p.getUUID(),UUID.randomUUID(),at,goal,l.getGameTime()-1300);
        var q=new com.codex.blacklight.network.SwarmCampaignRequestPayload(Action.TRACE_SCOUT,1,null,goal);
        test.startSequence().thenWaitUntil(()->test.assertTrue(l.isPositionEntityTicking(goal)&&scout.onGround(),"local scout ready"))
                .thenExecute(()->{test.assertTrue(SwarmCampaignSystem.control(peer,q).affected()==0&&SwarmCampaignSystem.control(p,q).affected()==1,"original reader's stale file: bound="+com.codex.blacklight.swarm.SwarmController.bound(scout)+" order="+com.codex.blacklight.swarm.SwarmController.order(scout)+" pos="+scout.position()+" goal="+goal+" grade="+com.codex.blacklight.swarm.SwarmController.tier(p));
                    test.assertTrue(d.trails.view(p,null).stream().noneMatch(t->t.source()==com.codex.blacklight.network.TheaterView.Source.EYES),"ordering a scout did not confirm a contact");})
                .thenWaitUntil(()->test.assertTrue(d.trails.view(p,null).stream().anyMatch(t->t.source()==com.codex.blacklight.network.TheaterView.Source.EYES),"waiting for on-site scout report: "+scout.blockPosition()))
                .thenExecute(()->{test.assertTrue(goal.closerToCenterThan(scout.position(),4)&&com.codex.blacklight.swarm.SwarmController.order(scout).getString("Order").equals("hold")&&d.trails.view(peer,null).isEmpty(),"original scout holds the site and does not publish to peers");
                    System.out.println("SCOUT17 ownerOnly=true arrived="+scout.blockPosition()+" privateReceipt=true");scout.discard();p.discard();peer.discard();if(!forced)l.setChunkForced(cp.x,cp.z,false);}).thenSucceed();
    }
    private static CityFrontView map(ServerPlayer player,Action action){
        return CityCampaignNetworkGameTest.act(player,action,null).city();
    }
    @GameTest(template="blackwatch_arena",batch="officer_morph")
    public static void consumingInCivilianDisguiseRequiresChoosingAndFinishingTheOfficerMorph(GameTestHelper test){
        var level=test.getLevel();var at=test.absolutePos(new BlockPos(4,55,4));var data=MilitaryCampaignData.get(level);
        var viewer=CityCampaignNetworkGameTest.player(level,at,"WornIdentity",true);
        var line=new DistrictCampaign(at,UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),at);
        var post=new DistrictCampaign.Post(UUID.randomUUID(),at,false);line.posts.add(post);data.lines.add(line);
        var army=new TheaterArmy(false);var old=data.theaters.put(false,army);
        var officer=ModEntities.MILITARY_OFFICER.get().create(level);TheaterCommand.post(officer,army,army.register(post.id,at),TheaterArmy.Grade.PLATOON);
        var civilian=DisguiseIdentity.capture(net.minecraft.world.entity.EntityType.VILLAGER.create(level));
        DisguiseSystem.captured(viewer,civilian);
        viewer.getData(ModAttachments.PLAYER_STATE).setDisguised(true);
        var acquired=DisguiseIdentity.capture(officer).compact();DisguiseSystem.captured(viewer,acquired);
        test.assertTrue(viewer.getData(ModAttachments.DISGUISE_IDENTITY).equals(civilian.compact())&&map(viewer,Action.ARMY_DESK).equals(CityFrontView.EMPTY),"civilian keeps their current face");
        var library=viewer.getData(ModAttachments.DISGUISE_LIBRARY);
        DisguiseSystem.select(viewer,library.revision(),library.identities().indexOf(acquired));
        test.assertTrue(DisguiseSystem.morphing(viewer)&&map(viewer,Action.ARMY_DESK).equals(CityFrontView.EMPTY),"morph started with HQ locked");
        test.runAfterDelay(18,()->{try{
            DisguiseSystem.tick(new net.neoforged.neoforge.event.tick.PlayerTickEvent.Post(viewer));
            test.assertTrue(map(viewer,Action.ARMY_DESK).theater().posts().stream().anyMatch(p->p.id().equals(post.id)),"completed unwitnessed officer morph unlocks the post");
            DisguiseSystem.request(viewer);
            test.assertTrue(DisguiseSystem.morphing(viewer)&&map(viewer,Action.MILITARY_ATLAS).equals(CityFrontView.EMPTY),"starting the exit morph locks the desk immediately");
            System.out.println("MORPH16 civilianAfterCapture=locked entering=locked completed=ownPost exiting=locked");test.succeed();
        }finally{data.lines.remove(line);if(old==null)data.theaters.remove(false);else data.theaters.put(false,old);viewer.discard();}});
    }
    @GameTest(template="blackwatch_arena",batch="owned_field_intelligence")
    public static void patrolReportBelongsToItsFactionAndCopiedMemoryToItsReader(GameTestHelper test){
        var level=test.getLevel();
        var at=test.absolutePos(new BlockPos(9,24,9));
        var data=MilitaryCampaignData.get(level);
        var office=CityCampaignNetworkGameTest.player(level,at.east(540),"IntelArmy",true);
        var neighbour=CityCampaignNetworkGameTest.player(level,at.west(540),"IntelPeer",true);
        var witness=CityCampaignNetworkGameTest.player(level,at,"IntelWitness",true);
        var line=new DistrictCampaign(at,UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),at);
        var post=new DistrictCampaign.Post(UUID.randomUUID(),at,false);line.posts.add(post);data.lines.add(line);
        var army=new TheaterArmy(false);var previous=data.theaters.put(false,army);
        var front=army.register(post.id,at);
        var officer=ModEntities.MILITARY_OFFICER.get().create(level);
        var red=ModEntities.COMMON_INFECTED.get().create(level);
        var x=Math.floorDiv(at.getX(),256);var z=Math.floorDiv(at.getZ(),256);
        try{
            // The assertion reads the witness's 256-block cell. At a cell edge the subjects
            // must stand on its inward side or their sightings correctly belong to the next cell.
            officer.setPos((Math.floorMod(at.getX(),256)>253?at.west(2):at.east(2)).getBottomCenter());level.addFreshEntity(officer);post.guards.add(officer.getUUID());
            TheaterCommand.post(officer,army,front,TheaterArmy.Grade.BATTALION);
            red.setNoAi(true);red.setPos((Math.floorMod(at.getZ(),256)>253?at.north(2):at.south(2)).getBottomCenter());level.addFreshEntity(red);
            data.survey.observe(level,data);
            var personal=map(witness,Action.PERSONAL_ATLAS).theater().atlas().at(x,z);
            test.assertTrue(personal!=null&&personal.infected()>0&&(personal.sources()&1)!=0,"local player witnessed an actual infected");
            test.assertTrue(map(neighbour,Action.PERSONAL_ATLAS).theater().atlas().at(x,z)==null,"neighbour did not inherit another player's survey");
            var identity=DisguiseIdentity.capture(officer);
            DisguiseSystem.captured(office,identity);
            var memory=map(office,Action.PERSONAL_ATLAS).theater().atlas().at(x,z);
            test.assertTrue(memory!=null&&memory.infected()<0&&map(office,Action.ARMY_DESK).equals(CityFrontView.EMPTY),"captured civic memory, no enemy count and no active office");
            var state=office.getData(ModAttachments.PLAYER_STATE);state.setDisguised(true);office.setData(ModAttachments.PLAYER_STATE,state);
            UrbanSurvey.reportRecon(level,at,at,1,true);
            var civic=map(office,Action.MILITARY_ATLAS).theater().atlas().at(x,z);
            test.assertTrue(civic!=null&&civic.infected()<0&&civic.contact().time()<0&&civic.zone()<0,"other faction's patrol cannot confirm enemy activity");
            UrbanSurvey.reportRecon(level,at,at,1,false);
            var staff=map(office,Action.MILITARY_ATLAS);
            var reported=staff.theater().atlas().at(x,z);
            test.assertTrue(staff.theater().atlas().lens()==CensusAtlas.Lens.ARMY&&reported.infected()>0
                    &&reported.reconAt()==level.getGameTime()&&reported.contact().covered()>0,"own scout confirmed actual bodies and time");
            test.assertTrue(staff.reports().stream().noneMatch(r->r.side()==2),"no Blackwatch radio reports");
            state.setDisguised(false);office.setData(ModAttachments.PLAYER_STATE,state);
            test.assertTrue(map(office,Action.MILITARY_ATLAS).equals(CityFrontView.EMPTY),"disguise exit revoked military map");
            red.discard();UrbanSurvey.reportRecon(level,at,at,1,false);
            var notebook=map(office,Action.PERSONAL_ATLAS);
            test.assertTrue(notebook.theater().posts().isEmpty()&&notebook.theater().atlas().at(x,z).infected()==reported.infected()
                    &&(notebook.theater().atlas().at(x,z).sources()&16)!=0,"stored copy stays frozen after authority ends");
            var restored=MilitaryCampaignData.load(data.save(new CompoundTag(),level.registryAccess()),level.registryAccess());
            test.assertTrue(restored.survey.view(level,office,null).at(x,z).equals(notebook.theater().atlas().at(x,z))
                    &&restored.survey.view(level,neighbour,null).at(x,z)==null,"reports and their owners survive disk");
            var legacy=restored.survey.save();for(var item:legacy)((CompoundTag)item).remove("feed");
            var preUpgrade=new UrbanSurvey();preUpgrade.load(legacy);
            test.assertTrue(preUpgrade.view(level,office,null).cells().isEmpty()&&!preUpgrade.save().isEmpty(),"untagged old archive preserved without assigning it to a reader");
            System.out.println("INTEL16 sector="+x+","+z+" eyewitness="+personal.infected()+" peer=unknown civic=unknown watchScout=unknown armyScout="+reported.infected()
                    +" copied="+notebook.theater().atlas().at(x,z).infected()+" revoked=true reloaded=true legacy=unassigned");
            test.succeed();
        }finally{
            data.lines.remove(line);if(previous==null)data.theaters.remove(false);else data.theaters.put(false,previous);
            office.discard();neighbour.discard();witness.discard();officer.discard();if(!red.isRemoved())red.discard();
        }
    }
}
