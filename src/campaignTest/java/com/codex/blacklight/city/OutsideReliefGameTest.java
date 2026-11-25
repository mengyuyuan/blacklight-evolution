package com.codex.blacklight.city;

import com.codex.blacklight.disguise.*;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.network.SwarmCampaignRequestPayload;
import com.codex.blacklight.network.SwarmCampaignRequestPayload.Action;
import com.codex.blacklight.registry.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class OutsideReliefGameTest {
    private static net.minecraft.server.level.ServerPlayer player(net.minecraft.server.level.ServerLevel l,BlockPos at,String name){
        var p=net.neoforged.neoforge.common.util.FakePlayerFactory.get(l,new com.mojang.authlib.GameProfile(UUID.randomUUID(),name));
        p.setPos(at.getCenter());p.setGameMode(GameType.SURVIVAL);var state=p.getData(ModAttachments.PLAYER_STATE);state.infect();state.setPrototypeMode(true);p.setData(ModAttachments.PLAYER_STATE,state);l.addNewPlayer(p);return p;
    }
    @GameTest(template="blackwatch_arena",batch="external_relief",timeoutTicks=2400)
    public static void originalCarriersEnterFromTheRoadAndOnlySurvivorsSignForSupplies(GameTestHelper h){
        var l=h.getLevel().getServer().getLevel(CityTravel.CITY);var d=MilitaryCampaignData.get(l);var dest=new BlockPos(26,64,304);
        // The adjacent campaign batch starts a global outbreak. This receipt isolates one loss,
        // otherwise a new ambient horde can hold the surviving carriers in combat indefinitely.
        var storage=l.getServer().overworld().getDataStorage();var outbreak=com.codex.blacklight.infection.OutbreakData.get(l.getServer());
        storage.set("blacklight_outbreak",new com.codex.blacklight.infection.OutbreakData());
        // This receipt measures the barrel before any households draw their first rations.
        var city=CityData.get(l);long oldSettled=city.populatedMask;city.populatedMask=-1L;
        var road=ReliefRoads.to(dest);h.assertTrue(!road.isEmpty()&&road.getFirst().getX()<4,"actual western map road connects to reception");
        var chunks=new ArrayList<ChunkPos>();for(int x=-1;x<=3;x++)for(int z=17;z<=20;z++){var cp=new ChunkPos(x,z);if(!l.getForcedChunks().contains(cp.toLong())){l.setChunkForced(x,z,true);chunks.add(cp);}l.getChunk(x,z);}
        for(var pos:BlockPos.betweenClosed(new BlockPos(-10,63,280),new BlockPos(49,84,330)))l.setBlock(pos,pos.getY()==63?Blocks.STONE.defaultBlockState():Blocks.AIR.defaultBlockState(),2);
        var bin=player(l,dest.west(4),"ReliefOfficer");var guest=player(l,dest.west(5),"OtherViewer");
        guest.setGameMode(GameType.CREATIVE);bin.setGameMode(GameType.CREATIVE);
        var c=new DistrictCampaign(dest.south(6),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),dest);var post=new DistrictCampaign.Post(UUID.randomUUID(),dest,false);c.posts.add(post);d.lines.add(c);
        l.setBlockAndUpdate(dest,Blocks.BARREL.defaultBlockState());var army=new TheaterArmy(false);var old=d.theaters.put(false,army);var chief=ModEntities.MILITARY_COMMANDER.get().create(l);
        TheaterCommand.post(chief,army,army.register(post.id,dest),TheaterArmy.Grade.CORPS);DisguiseSystem.captured(bin,DisguiseIdentity.capture(chief));var state=bin.getData(ModAttachments.PLAYER_STATE);state.activate(com.codex.blacklight.power.PowerForm.NONE);state.setDisguised(true);
        var office=CommandAccess.current(bin);var spawning=l.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING);boolean prev=spawning.get();spawning.set(true,l.getServer());
        var alternate=new DistrictCampaign.Post(UUID.randomUUID(),dest.east(10),false);c.posts.add(alternate);army.register(alternate.id,alternate.box);
        l.setBlockAndUpdate(alternate.box,Blocks.BARREL.defaultBlockState());
        var q=new SwarmCampaignRequestPayload(Action.HQ_OUTSIDE,1,post.id);var delivered=new HashSet<UUID>();var fallen=new UUID[1];
        h.startSequence().thenWaitUntil(()->h.assertTrue(l.isPositionEntityTicking(dest)&&l.isPositionEntityTicking(road.getFirst()),"approach ticking"))
            .thenExecute(()->{
                h.assertTrue(SwarmCampaignSystem.control(guest,q).affected()==0&&SwarmCampaignSystem.control(bin,q).affected()==1&&SwarmCampaignSystem.control(bin,q).affected()==0,"authority, finite muster and duplicate rejection");
                var m=d.outside.view(l,d,office);h.assertTrue(m.lots()==2&&m.stage()==1&&post.guards.isEmpty()&&DistrictOperations.box(l,dest).isEmpty(),"no remote delivery on signing");
                var restored=MilitaryCampaignData.load(d.save(new CompoundTag(),l.registryAccess()),l.registryAccess());h.assertTrue(restored.outside.save().equals(d.outside.save()),"paid party IDs and cursors survive load");
            }).thenWaitUntil(()->{
                var soldiers=l.getEntitiesOfClass(MilitarySoldier.class,new net.minecraft.world.phys.AABB(road.getFirst()).inflate(16),s->s.getPersistentData().getBoolean("OutsideCarrier"));
                h.assertTrue(soldiers.size()==4,"four original bodies at road entrance");soldiers.forEach(s->delivered.add(s.getUUID()));
                var lost=soldiers.stream().filter(s->s.getOffhandItem().is(net.minecraft.world.item.Items.COBBLESTONE_WALL)).findFirst().orElseThrow();fallen[0]=lost.getUUID();lost.discard();delivered.remove(fallen[0]);
                c.posts.remove(post);
            }).thenIdle(30).thenExecute(()->{var r=d.outside.view(l,d,office);h.assertTrue(r.lost()==1&&r.arrived()==0&&r.stage()==5&&delivered.stream().allMatch(id->l.getEntity(id) instanceof MilitarySoldier s&&!s.getOffhandItem().isEmpty()),"closed reception retains actual people and cargo");
                var order=new SwarmCampaignRequestPayload(Action.HQ_REROUTE,1,alternate.id);
                int other=SwarmCampaignSystem.control(guest,order).affected(),first=SwarmCampaignSystem.control(bin,order).affected(),duplicate=SwarmCampaignSystem.control(bin,order).affected();
                h.assertTrue(other==0&&first==1&&duplicate==0,"reroute="+other+"/"+first+"/"+duplicate+" office="+CommandAccess.current(bin)+" alert="+bin.getData(ModAttachments.PLAYER_STATE).getAlert()+" altPost="+(DistrictOperations.post(d,alternate.id)!=null)+" retreat="+alternate.retreat);
                var disk=d.outside.save();d.outside.load(disk);h.assertTrue(d.outside.save().equals(disk),"same per-person route after reload");
            }).thenWaitUntil(()->{var m=d.outside.view(l,d,office);h.assertTrue(m.stage()==4,"waiting for same carriers, stage="+m.stage()+" signed="+m.arrived()+" last="+m.last());})
            .thenExecute(()->{var m=d.outside.view(l,d,office);h.assertTrue(m.arrived()==3&&m.lost()==1&&m.food()==8&&m.walls()==2&&alternate.guards.containsAll(delivered)&&!alternate.guards.contains(fallen[0]),"loss cannot supply the camp or reappear");
                h.assertTrue(DistrictOperations.stock(DistrictOperations.box(l,dest))==0&&DistrictOperations.stock(DistrictOperations.box(l,alternate.box))==8&&m.lots()==2,"warehouse and external reserve balance");
                System.out.println("RELIEF18 from="+dest+" rerouted="+alternate.box+" same="+delivered+" signed=3 lost=1 food=8 wall=2 lotsLeft=2");
                var newTrip=new SwarmCampaignRequestPayload(Action.HQ_OUTSIDE,1,alternate.id);h.assertTrue(SwarmCampaignSystem.control(bin,newTrip).affected()==1,"second party must pay");
            }).thenWaitUntil(()->h.assertTrue(l.getEntitiesOfClass(MilitarySoldier.class,new net.minecraft.world.phys.AABB(road.getFirst()).inflate(16),s->s.getPersistentData().getBoolean("OutsideCarrier")).size()==4,"second party embodied"))
            .thenExecute(()->h.assertTrue(SwarmCampaignSystem.control(bin,new SwarmCampaignRequestPayload(Action.HQ_RETURN,1,alternate.id)).affected()==1,"ordered original bodies back"))
            .thenWaitUntil(()->h.assertTrue(d.outside.view(l,d,office).stage()==7,"four original bodies reached the gate"))
            .thenExecute(()->{var record=d.outside.save().getCompound("trip0");var reserve=record.getCompound("returned");
                h.assertTrue(reserve.size()==4&&Arrays.stream(record.getIntArray("state")).allMatch(n->n==4)&&d.outside.view(l,d,office).lots()==1&&DistrictOperations.stock(DistrictOperations.box(l,alternate.box))==8,"original men and inventory returned without refund or second delivery");
                System.out.println("RETURN18 bodies="+reserve.size()+" lotsLeft=1 stockUnchanged=8");d.lines.remove(c);for(var id:delivered)if(l.getEntity(id)!=null)l.getEntity(id).discard();if(old==null)d.theaters.remove(false);else d.theaters.put(false,old);bin.discard();guest.discard();chunks.forEach(cp->l.setChunkForced(cp.x,cp.z,false));spawning.set(prev,l.getServer());storage.set("blacklight_outbreak",outbreak);city.populatedMask=oldSettled;city.setDirty();
            }).thenSucceed();
    }
}
