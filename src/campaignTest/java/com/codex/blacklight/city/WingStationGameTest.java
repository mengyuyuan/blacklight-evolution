package com.codex.blacklight.city;

import com.codex.blacklight.disguise.*;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.military.aircraft.WingAircraft;
import com.codex.blacklight.network.SwarmCampaignRequestPayload;
import com.codex.blacklight.registry.ModAttachments;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class WingStationGameTest {
    @GameTest(template="blackwatch_arena",batch="flight_station",timeoutTicks=1550)
    public static void originalWingReturnsToItsOwnDeckAndACapturedStationCannotLaunch(GameTestHelper h){
        int longest=0,beam=0,waterline=0;for(int z=0;z<337;z++){int deck=0,wet=0;for(int x=0;x<78;x++){
            var a=HarborLayout.block(HarborLayout.WEST+x,HarborLayout.DECK,HarborLayout.NORTH+z);var b=HarborLayout.block(HarborLayout.WEST+x,HarborLayout.SEA,HarborLayout.NORTH+z);
            if(a!=null&&a!=net.minecraft.world.level.block.Blocks.AIR)deck++;if(b==net.minecraft.world.level.block.Blocks.BLACK_CONCRETE)wet++;}if(deck>0)longest++;beam=Math.max(beam,deck);waterline=Math.max(waterline,wet);}
        h.assertTrue(longest==337&&beam==78&&waterline==41,"Ford exterior in generated block columns: "+longest+" x "+beam+", waterline="+waterline);
        int stencilMatched=0;
        for(int col=0;col<8;col++)for(int row=0;row<7;row++){
            var portFace=HarborLayout.block(HarborLayout.WEST+61,HarborLayout.DECK+8-row,HarborLayout.NORTH+253+col);
            var starFace=HarborLayout.block(HarborLayout.WEST+71,HarborLayout.DECK+8-row,HarborLayout.NORTH+260-col);
            h.assertTrue(portFace!=null&&portFace==starFace,"78 reads in the same direction from both shores");
            if(portFace==Blocks.WHITE_CONCRETE)stencilMatched++;
        }
        h.assertTrue(stencilMatched>=20,"78 stencil must render visible white digits on both island sides: "+stencilMatched);
        var l=h.getLevel().getServer().getLevel(CityTravel.CITY);var d=MilitaryCampaignData.get(l);var at=HarborLayout.post(true);
        // The sortie requires the original relief party. Random new outbreak spawns otherwise
        // sometimes wipe out the carrier before the test can exercise the recapture contract.
        var spawning=l.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING);boolean previousSpawn=spawning.get();spawning.set(false,l.getServer());
        var chunks=new ArrayList<ChunkPos>();for(int x=(at.getX()-22)>>4;x<=(at.getX()+12)>>4;x++)for(int z=(at.getZ()-55)>>4;z<=(at.getZ()+40)>>4;z++)if(l.setChunkForced(x,z,true))chunks.add(new ChunkPos(x,z));
        var pilot=net.neoforged.neoforge.common.util.FakePlayerFactory.get(l,new com.mojang.authlib.GameProfile(UUID.randomUUID(),"WingHQ"));pilot.setGameMode(GameType.CREATIVE);pilot.setPos(at.west(5).above().getBottomCenter());l.addNewPlayer(pilot);
        var aircraft=new WingAircraft[1];var base=new DistrictCampaign.Post[1];UUID[] ids=new UUID[2];var relief=new ArrayList<UUID>();var donor=new DistrictCampaign.Post(UUID.randomUUID(),at.west(14).north(37),false);
        pilot.setNoGravity(true);h.startSequence().thenWaitUntil(()->h.assertTrue(l.isPositionEntityTicking(HarborLayout.pad(true,0))&&l.isPositionEntityTicking(HarborLayout.pad(true,1)),"both authored berths loaded"))
          .thenExecute(()->{pilot.setPos(at.west(5).above().getBottomCenter());WingStation.commission(l,true);var line=d.lineAt(at.north(4));h.assertTrue(line!=null&&WingStation.commission(l,true)==0,"one issue at natural carrier, pad="+l.getBlockState(HarborLayout.pad(true,0)));base[0]=line.posts.getFirst();
            var chief=base[0].guards.stream().map(l::getEntity).filter(e->e instanceof MilitarySoldier s&&s.commandRole()==com.codex.blacklight.military.MilitaryRole.COMMANDER).map(MilitarySoldier.class::cast).findFirst().orElseThrow();
            var st=pilot.getData(ModAttachments.PLAYER_STATE);st.infect();st.setPrototypeMode(true);pilot.setData(ModAttachments.PLAYER_STATE,st);DisguiseSystem.captured(pilot,DisguiseIdentity.capture(chief));st.activate(com.codex.blacklight.power.PowerForm.NONE);st.setDisguised(true);
          }).thenWaitUntil(()->{var air=l.getEntitiesOfClass(WingAircraft.class,new AABB(at).inflate(60),v->v.berth()!=null&&v.fleet()&&v.belongs(false));h.assertTrue(air.size()==2,"crewed carrier air group");aircraft[0]=air.stream().filter(WingAircraft::fighter).findFirst().orElseThrow();})
          .thenExecute(()->{var v=aircraft[0];ids[0]=v.getUUID();ids[1]=v.getFirstPassenger().getUUID();var o=CommandAccess.current(pilot);var b=base[0];
            h.assertTrue(o!=null&&TheaterCommand.view(l,d,pilot,o).wings().stream().anyMatch(a->a.id().equals(ids[0])&&a.fleet())&&TheaterCommand.view(l,d,pilot,null).wings().isEmpty(),"two lenses, same deck");
            var line=d.lineFor(b.id);line.posts.add(donor);l.setBlockAndUpdate(donor.box,Blocks.BARREL.defaultBlockState());DistrictOperations.box(l,donor.box).setItem(0,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BREAD,8));donor.stock=8;
            for(int i=0;i<4;i++){var s=com.codex.blacklight.registry.ModEntities.MILITARY_SOLDIER.get().create(l);s.setPos(donor.box.offset(i-1,0,2).getBottomCenter());s.setPersistenceRequired();s.setAutomaticUnitJoin(false);l.addFreshEntity(s);donor.guards.add(s.getUUID());}
            var key=DistrictTerritory.cell(b.box);DistrictTerritory.capture(l,d,b,2,0);var t=d.territories.get(key);var q=new SwarmCampaignRequestPayload(SwarmCampaignRequestPayload.Action.HQ_COVER,1,b.id,null,v.getUUID());
            h.assertTrue(SwarmCampaignSystem.control(pilot,q).affected()==0,"occupied station cannot dispatch");
            var saved=MilitaryCampaignData.load(d.save(new net.minecraft.nbt.CompoundTag(),l.registryAccess()),l.registryAccess());h.assertTrue(saved.occupied(b.box)&&saved.lineFor(b.id).post(b.id).aircraft.containsKey(v.getUUID()),"occupation does not dispose of original wing");t.nextAttempt=l.getGameTime();DistrictTerritory.attempt(l,d,t,b,l.getGameTime());relief.addAll(t.party);h.assertTrue(relief.size()==2&&donor.id.equals(t.source)&&DistrictOperations.stock(DistrictOperations.box(l,donor.box))==4,"paid real relief from adjacent sector");
           }).thenWaitUntil(()->h.assertTrue(!d.occupied(at),"original relief must physically arrive: "+relief.stream().map(id->l.getEntity(id)==null?"absent":l.getEntity(id).position().toString()).toList()))
            .thenExecute(()->{var v=aircraft[0];var b=base[0];var q=new SwarmCampaignRequestPayload(SwarmCampaignRequestPayload.Action.HQ_COVER,1,b.id,null,v.getUUID());h.assertTrue(b.guards.containsAll(relief)&&Objects.equals(v.crewId(),ids[1])&&DistrictOperations.box(l,v.berth().east()).getItem(0).getCount()+(v.store()?1:0)==4,"physical recapture restores original stores and crew including any pre-loaded store");System.out.println("HARBOR21 relief="+relief+" originalPlane="+v.getUUID()+" capturedThenReopened=true");
            var wrong=new SwarmCampaignRequestPayload(SwarmCampaignRequestPayload.Action.HQ_COVER,1,b.id,null,UUID.randomUUID());h.assertTrue(SwarmCampaignSystem.control(pilot,wrong).affected()==0,"unknown serial must not dispatch another airframe");
            h.assertTrue(SwarmCampaignSystem.control(pilot,q).affected()==1&&SwarmCampaignSystem.control(pilot,q).affected()==0&&v.getUUID().equals(b.lastAirframe)&&!b.automaticAir,"one actual sortie by player, no duplicate");
           }).thenWaitUntil(()->{var v=aircraft[0];var up=v.getBoundingBox().move(0,.72,0);
             h.assertTrue(v.position().distanceToSqr(v.berth().getCenter())>12*12,"sortie actually left the berth: leg="+v.status()+" report="+v.report(l)+" pos="+v.position()+" pilot="+v.crewId()+" ticking="+l.isPositionEntityTicking(v.blockPosition())+" blocks="+l.getBlockCollisions(v,up).iterator().hasNext()+" entities="+l.getEntityCollisions(v,up).size());})
          .thenWaitUntil(()->h.assertTrue(aircraft[0].status().equals("berth"),"returning aircraft leg="+aircraft[0].status()+" alive="+aircraft[0].isAlive()+" reason="+aircraft[0].getRemovalReason()+" pos="+aircraft[0].position()+" crew="+aircraft[0].crewId()))
          .thenExecute(()->{var v=aircraft[0];h.assertTrue(v.getUUID().equals(ids[0])&&v.getFirstPassenger().getUUID().equals(ids[1])&&v.berth().closerToCenterThan(v.position(),2)&&DistrictOperations.box(l,v.berth().east()).getItem(0).getCount()==3,"airframe, pilot and original berth stores balance");
            var b=base[0];var chief=b.guards.stream().map(l::getEntity).filter(e->e instanceof MilitarySoldier s&&s.commandRole()==com.codex.blacklight.military.MilitaryRole.COMMANDER).map(MilitarySoldier.class::cast).findFirst().orElseThrow();b.airOrderAt=-1;
            TheaterCommand.callWing(l,d,b,chief,false);h.assertTrue(b.automaticAir&&chief.getUUID().equals(b.lastAirSigner)&&!v.getUUID().equals(b.lastAirframe),"observing game officer uses same dispatch with other aircraft");
            var disk=MilitaryCampaignData.load(d.save(new net.minecraft.nbt.CompoundTag(),l.registryAccess()),l.registryAccess());h.assertTrue(disk.lineFor(b.id).post(b.id).aircraft.equals(b.aircraft)&&disk.lineFor(b.id).post(b.id).lastAirSigner.equals(chief.getUUID()),"original flight roster and signature survive reload");
             System.out.println("WING19 carrier=true aircraft="+ids[0]+" pilot="+ids[1]+" originalBerth="+v.berth()+" returned=true npcSigner="+b.lastAirSigner+" npcPlane="+b.lastAirframe);pilot.discard();chunks.forEach(k->l.setChunkForced(k.x,k.z,false));spawning.set(previousSpawn,l.getServer());}).thenSucceed();
    }
}
