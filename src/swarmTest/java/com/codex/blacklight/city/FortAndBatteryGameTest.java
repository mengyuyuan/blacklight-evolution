package com.codex.blacklight.city;

import com.codex.blacklight.entity.*;
import com.codex.blacklight.military.MilitaryFaction;
import com.codex.blacklight.military.vehicle.*;
import com.codex.blacklight.registry.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class FortAndBatteryGameTest {
    @GameTest(template="blackwatch_arena",batch="fort_duty25",timeoutTicks=14000)
    public static void originalEngineerBuildsAndRepairsTheGateSheltersWithoutNewMaterials(GameTestHelper h){var l=h.getLevel();var at=h.absolutePos(new BlockPos(8,45,8));var chunks=new ArrayList<ChunkPos>();
        for(int x=(at.getX()-14)>>4;x<=(at.getX()+14)>>4;x++)for(int z=(at.getZ()-12)>>4;z<=(at.getZ()+10)>>4;z++){if(l.setChunkForced(x,z,true))chunks.add(new ChunkPos(x,z));l.getChunk(x,z);}for(var p:BlockPos.betweenClosed(at.offset(-12,-1,-10),at.offset(12,4,7)))l.setBlock(p,p.getY()<at.getY()?Blocks.STONE.defaultBlockState():Blocks.AIR.defaultBlockState(),2);
        var d=MilitaryCampaignData.get(l);var c=new DistrictCampaign(at.east(10),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),at.east(10));var post=new DistrictCampaign.Post(UUID.randomUUID(),at,false);c.posts.add(post);d.lines.add(c);var a=d.theaters.computeIfAbsent(false,TheaterArmy::new);var f=a.register(post.id,at);f.worksPlan=3;
        var soldier=ModEntities.MILITARY_SOLDIER.get().create(l);soldier.setPersistenceRequired();soldier.setAutomaticUnitJoin(false);soldier.setPos(at.south().getBottomCenter());l.addFreshEntity(soldier);post.guards.add(soldier.getUUID());l.setBlockAndUpdate(at,Blocks.BARREL.defaultBlockState());var bin=DistrictOperations.box(l,at);bin.setItem(0,new ItemStack(Items.COBBLESTONE_WALL,8));bin.setItem(1,new ItemStack(Items.STONE_BRICKS,28));bin.setItem(2,new ItemStack(Items.STONE_BRICK_SLAB,18));var hole=at.offset(FortWorks.PLAN.getFirst().offset());
        boolean grief=l.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING);l.getGameRules().getRule(GameRules.RULE_MOBGRIEFING).set(true,l.getServer());h.onEachTick(()->{if(h.getTick()%5==0)DistrictEngineers.step(l,d,c,post);});
        h.startSequence().thenWaitUntil(()->h.assertTrue(f.fortBuilt==46&&f.built==8,"fort="+f.fortBuilt+" wall="+f.built+" work="+f.workState+" engineer="+soldier.blockPosition()+" hand="+soldier.getOffhandItem()+" first="+bin.getItem(1)))
          .thenExecute(()->{h.assertTrue(bin.isEmpty()&&soldier.getUUID().equals(f.engineer)&&l.isEmptyBlock(at.north(4)),"paid gate, original engineer, clear passage");l.setBlockAndUpdate(hole,Blocks.AIR.defaultBlockState());})
          .thenWaitUntil(()->h.assertTrue(f.fortBuilt==45&&f.workState==DistrictEngineers.EMPTY,"unpaid breach stays open"))
          .thenExecute(()->{soldier.setNoAi(true);bin.setItem(0,new ItemStack(Items.STONE_BRICKS));})
          .thenExecuteAfter(50,()->{h.assertTrue(l.isEmptyBlock(hole)&&bin.getItem(0).getCount()==1,"absent work stops construction");soldier.setNoAi(false);})
          .thenWaitUntil(()->h.assertTrue(l.getBlockState(hole).is(Blocks.STONE_BRICKS)&&f.fortBuilt==46&&bin.isEmpty(),"one spare repairs a single breach"))
          .thenExecute(()->{h.assertTrue(TheaterArmy.load(a.save()).fronts.get(post.id).fortBuilt==46,"saved works");System.out.println("FORT25 walls=8 bricks=28 slabs=18 breach=1 repaired=1 original="+soldier.getUUID());soldier.discard();d.lines.remove(c);a.fronts.remove(post.id);chunks.forEach(k->l.setChunkForced(k.x,k.z,false));l.getGameRules().getRule(GameRules.RULE_MOBGRIEFING).set(grief,l.getServer());}).thenSucceed();}

    @GameTest(template="blackwatch_arena",batch="gun_duty25",timeoutTicks=700)
    public static void fixedAndMobileCrewsSpendOnlyTheirOwnRounds(GameTestHelper h){var l=h.getLevel();var at=h.absolutePos(new BlockPos(5,40,5));var kits=List.of("field_gun","howitzer","flak_post","air_defence");var guns=new ArrayList<MilitaryVehicle>();var teams=new ArrayList<MilitarySoldier>();var enemies=new ArrayList<Mob>();var chunks=new ArrayList<ChunkPos>();
        for(int x=(at.getX()-9)>>4;x<=(at.getX()+142)>>4;x++)for(int z=(at.getZ()-7)>>4;z<=(at.getZ()+35)>>4;z++){if(l.setChunkForced(x,z,true))chunks.add(new ChunkPos(x,z));l.getChunk(x,z);}
        for(int i=0;i<4;i++){var base=at.east(i*42);for(var b:BlockPos.betweenClosed(base.offset(-5,-1,-5),base.offset(5,-1,24)))l.setBlockAndUpdate(b,Blocks.STONE.defaultBlockState());var gun=VehicleRegistry.type(MilitaryFaction.MILITARY,kits.get(i)).create(l);gun.setPos(base.getBottomCenter());l.addFreshEntity(gun);gun.getPersistentData().putUUID("BlacklightBatteryPost",UUID.randomUUID());guns.add(gun);var soldier=ModEntities.MILITARY_SOLDIER.get().create(l);soldier.setPos(base.east(3).getBottomCenter());l.addFreshEntity(soldier);teams.add(soldier);
            Mob target=i<2?ModEntities.COMMON_INFECTED.get().create(l):EncounterEntities.CREATURES.get(EncounterKind.FLYER).get().create(l);target.setPos(base.south(20).above(i<2?0:3).getBottomCenter());target.setPersistenceRequired();target.setNoAi(true);target.setNoGravity(true);l.addFreshEntity(target);enemies.add(target);gun.inventory().addAmmunition(i<2?"tank_he_shell":"autocannon_round",1);h.assertTrue(!VehicleThreatBridge.engage(gun,target)&&gun.serviceStock()==1,"uncrewed, no spending");}
        h.startSequence().thenExecuteAfter(5,()->{for(int i=0;i<4;i++){var gun=guns.get(i);var here=gun.position();gun.moveVehicle(.2,0);h.assertTrue(gun.position().equals(here)==(i%2==0),"fixed versus mobile "+kits.get(i));h.assertTrue(teams.get(i).startRiding(gun),"original crew boards");h.assertTrue(!VehicleThreatBridge.legalTarget(gun,enemies.get((i+2)%4)),"wrong class/range rejected");}})
          .thenWaitUntil(()->h.assertTrue(guns.stream().allMatch(v->v.primaryShot()>=0&&v.serviceStock()==0),"shots="+guns.stream().map(v->v.lastPrimaryWeapon()+":"+v.serviceStock()+":"+v.weaponOperator()).toList()))
          .thenExecute(()->{for(int i=0;i<4;i++){h.assertTrue(!VehicleThreatBridge.engage(guns.get(i),enemies.get(i)),"empty inventory cannot shoot");teams.get(i).discard();guns.get(i).discard();enemies.get(i).discard();}System.out.println("BATTERY25 originalCrews=4 fixedGround=1 mobileGround=1 fixedAA=1 mobileAA=1 spent=4");chunks.forEach(k->l.setChunkForced(k.x,k.z,false));}).thenSucceed();}
}
