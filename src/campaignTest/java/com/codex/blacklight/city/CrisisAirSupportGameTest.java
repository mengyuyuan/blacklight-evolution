package com.codex.blacklight.city;

import com.codex.blacklight.disguise.DisguiseIdentity;
import com.codex.blacklight.disguise.DisguiseSystem;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.network.SwarmCampaignRequestPayload;
import com.codex.blacklight.registry.ModAttachments;
import com.mojang.authlib.GameProfile;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class CrisisAirSupportGameTest {
    @GameTest(template="blackwatch_arena",batch="air_support34",timeoutTicks=1800)
    public static void battalionRequestLaunchesAndRecoversAnActualRegisteredPatrol(GameTestHelper h){
        var l=h.getLevel().getServer().getLevel(CrisisDistrict.SANDBOX);var at=HarborLayout.post(true);
        var added=new ArrayList<ChunkPos>();for(int x=(at.getX()-28)>>4;x<=(at.getX()+18)>>4;x++)for(int z=(at.getZ()-48)>>4;z<=(at.getZ()+48)>>4;z++){
            var c=new ChunkPos(x,z);if(l.setChunkForced(x,z,true))added.add(c);l.getChunk(x,z);}
        var p=FakePlayerFactory.get(l,new GameProfile(UUID.randomUUID(),"AirSupport34"));p.setGameMode(GameType.SURVIVAL);p.setPos(at.south(4).getBottomCenter());
        var before=l.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING);boolean spawn=before.get();
        var stationRef=new DistrictCampaign.Post[1];var savedRef=new MilitaryCampaignData[1];var contactRef=new BlockPos[1];
        h.startSequence().thenWaitUntil(()->h.assertTrue(SwarmCampaignSystem.returnPositionLoaded(l,at)&&l.isPositionEntityTicking(HarborLayout.pad(true,0))&&l.isPositionEntityTicking(HarborLayout.pad(true,1)),"both original carrier berths loaded"))
          .thenExecute(()->{
            before.set(true,l.getServer());l.addNewPlayer(p);var saved=MilitaryCampaignData.get(l);h.assertTrue(WingStation.commission(l,true)==1,"commission one original carrier and local air group");
            savedRef[0]=saved;stationRef[0]=saved.lineAt(at.north(4)).posts.getFirst();
          }).thenWaitUntil(()->{
            var station=stationRef[0];
            var ready=station.aircraft.keySet().stream().map(l::getEntity).filter(com.codex.blacklight.military.aircraft.WingAircraft.class::isInstance)
                    .map(com.codex.blacklight.military.aircraft.WingAircraft.class::cast).filter(v->v.berth()!=null&&v.crewId()!=null&&v.status().equals("berth")&&v.report(l).equals("berth")).count();
            h.assertTrue(ready==2,"commissioned patrols established real berths: "+station.aircraft.keySet().stream().map(l::getEntity).map(v->v==null?"missing":v.getClass().getSimpleName()+":"+v.blockPosition()).toList());
          }).thenExecute(()->{
            var saved=savedRef[0];var station=stationRef[0];var army=saved.theaters.get(false);var front=army.fronts.get(station.id);
            var signer=station.guards.stream().map(l::getEntity).filter(MilitarySoldier.class::isInstance).map(MilitarySoldier.class::cast)
                    .filter(s->s.commandRole()==com.codex.blacklight.military.MilitaryRole.COMMANDER).findFirst().orElseThrow();
            var identity=DisguiseIdentity.capture(signer);h.assertTrue(CommandAccess.fromIdentity(saved,identity)!=null&&army.covers(TheaterArmy.Grade.BATTALION,front.leaf,front.leaf),"same physical battalion posting");
            DisguiseSystem.captured(p,identity);var state=p.getData(ModAttachments.PLAYER_STATE);state.infect();state.setPrototypeMode(true);state.setDisguised(true);state.activate(com.codex.blacklight.power.PowerForm.NONE);p.setData(ModAttachments.PLAYER_STATE,state);
            h.assertTrue(CommandAccess.current(p)!=null,"active unexposed original officer identity");contactRef[0]=station.box;var ward=CrisisDistrict.get(l).ward(p.blockPosition());ward.lastContact=contactRef[0];ward.heardAt=l.getGameTime();
            ward.heardAt-=1201;l.getServer().getCommands().performPrefixedCommand(p.createCommandSourceStack(),"blacklightcity crisis support patrol");
            h.assertTrue(station.aircraft.size()==2&&station.lastAirframe==null,"stale field report cannot dispatch");
            ward.heardAt=l.getGameTime();
            l.getServer().getCommands().performPrefixedCommand(p.createCommandSourceStack(),"blacklightcity crisis support patrol");
            h.assertTrue(!station.automaticAir&&p.getUUID().equals(station.lastAirSigner)&&station.aircraft.containsKey(station.lastAirframe),"real report signed a registered aircraft");
            System.out.println("AIRSUPPORT34 signer="+p.getUUID()+" report="+contactRef[0]+" aircraft="+station.lastAirframe+" stale=denied issued=true");
          }).thenWaitUntil(()->{
            var station=MilitaryCampaignData.get(l).lineAt(at.north(4)).posts.getFirst();
            h.assertTrue(l.getEntity(station.lastAirframe) instanceof com.codex.blacklight.military.aircraft.WingAircraft craft&&craft.status().equals("berth"),"same physical patrol returned to its own berth: "+(l.getEntity(station.lastAirframe) instanceof com.codex.blacklight.military.aircraft.WingAircraft craft?craft.status():"missing"));
          }).thenExecute(()->{
            var station=MilitaryCampaignData.get(l).lineAt(at.north(4)).posts.getFirst();var craft=(com.codex.blacklight.military.aircraft.WingAircraft)l.getEntity(station.lastAirframe);
            h.assertTrue(!station.automaticAir&&p.getUUID().equals(station.lastAirSigner)&&craft.status().equals("berth")&&craft.crewId()!=null,"captain, crew, and serial survived the patrol");
            System.out.println("AIRSUPPORT34 returned="+craft.getUUID()+" pilot="+craft.crewId()+" reportingSourcePreserved=true");
            p.discard();before.set(spawn,l.getServer());added.forEach(c->l.setChunkForced(c.x,c.z,false));
          }).thenSucceed();
    }
}
