package com.codex.blacklight.city;

import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.network.TheaterView.CivilRule;
import com.codex.blacklight.registry.ModEntities;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.*;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class CampServiceGameTest {
    @GameTest(template="blackwatch_arena",batch="camp_provisions",timeoutTicks=500)
    public static void residentMedicSharesOneLoafAndAnEngineerUsesThreeRealSigns(GameTestHelper h){
        var l=h.getLevel();var d=MilitaryCampaignData.get(l);var at=h.absolutePos(new BlockPos(7,24,7));
        var chunks=new ArrayList<net.minecraft.world.level.ChunkPos>();for(int x=(at.getX()-6)>>4;x<=(at.getX()+6)>>4;x++)for(int z=(at.getZ()-6)>>4;z<=(at.getZ()+6)>>4;z++){
            var k=new net.minecraft.world.level.ChunkPos(x,z);if(!l.getForcedChunks().contains(k.toLong())){chunks.add(k);l.setChunkForced(x,z,true);}l.getChunk(x,z);}
        for(var b:BlockPos.betweenClosed(at.offset(-6,-1,-6),at.offset(6,3,6)))l.setBlock(b,b.getY()<at.getY()?Blocks.STONE.defaultBlockState():Blocks.AIR.defaultBlockState(),2);
        var route=new DistrictCampaign(at.east(5),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),at.east(5));
        var post=new DistrictCampaign.Post(UUID.randomUUID(),at,false);route.posts.add(post);d.lines.add(route);var army=new TheaterArmy(false);var previous=d.theaters.put(false,army);var front=army.register(post.id,at);
        l.setBlockAndUpdate(at,Blocks.BARREL.defaultBlockState());var box=DistrictOperations.box(l,at);box.setItem(0,new ItemStack(Items.OAK_SIGN,3));
        var guards=new ArrayList<MilitarySoldier>();
        for(int i=0;i<2;i++){var pos=DistrictEngineers.site(at,i);l.setBlockAndUpdate(pos,Blocks.COBBLESTONE_WALL.defaultBlockState());army.works.add(pos.asLong());
            var s=ModEntities.MILITARY_SOLDIER.get().create(l);s.setPos(at.offset(i,0,i).getBottomCenter().add(-1,0,0));s.setAutomaticUnitJoin(false);l.addFreshEntity(s);post.guards.add(s.getUUID());guards.add(s);}
        front.engineer=guards.getFirst().getUUID();front.built=2;
        var office=new CommandAccess.Office(army,TheaterArmy.Grade.CORPS,front.leaf,false);d.civil.issue(d,office,post,at,CivilRule.CAMP,post.id,l.getGameTime());
        var medic=ModEntities.CITY_RESIDENT.get().create(l);while(medic.job()!=CityResident.Job.CARETAKER)medic.setUUID(UUID.randomUUID());
        var hungry=ModEntities.CITY_RESIDENT.get().create(l);while(hungry.job()!=CityResident.Job.NEIGHBOUR)hungry.setUUID(UUID.randomUUID());for(var r:List.of(medic,hungry)){
            var n=r.saveWithoutId(new CompoundTag());n.putLong("Residence",at.west(3).asLong());n.putUUID("CivilCamp",post.id);n.putLong("SafeHouse",at.asLong());n.putUUID("RationPost",post.id);
            n.putLong("NextMeal",r==medic?l.getGameTime()+2000:0);n.putInt("Pantry",r==medic?1:0);r.load(n);r.setPos(at.south(2).getBottomCenter());l.addFreshEntity(r);post.campBeds.put(r.getUUID(),true);}
        hungry.setHealth(10);var grief=l.getGameRules().getRule(GameRules.RULE_MOBGRIEFING);boolean oldGrief=grief.get();grief.set(true,l.getServer());
        h.onEachTick(()->{DistrictEngineers.step(l,d,route,post);});
        h.startSequence().thenWaitUntil(()->h.assertTrue(box.getItem(0).isEmpty()&&hungry.getHealth()>=12&&medic.provisions()==0&&!hungry.hungry(),"signs="+box.getItem(0)+" hp="+hungry.getHealth()+" engineer="+guards.getFirst().blockPosition()+" work="+front.workState))
            .thenExecute(()->{for(var pos:List.of(at.offset(1,0,-4),at.west(),at.offset(2,0,3)))h.assertTrue(l.getBlockEntity(pos) instanceof net.minecraft.world.level.block.entity.SignBlockEntity sign&&!sign.getFrontText().getMessage(1,false).getString().isBlank(),"readable physical camp station");
                System.out.println("CAMP17 signs=3 consumed=3 medicMeal=1 health=10>12");medic.discard();hungry.discard();guards.forEach(MilitarySoldier::discard);d.civil.retire(post.id);d.lines.remove(route);if(previous==null)d.theaters.remove(false);else d.theaters.put(false,previous);grief.set(oldGrief,l.getServer());chunks.forEach(k->l.setChunkForced(k.x,k.z,false));}).thenSucceed();
    }
}
