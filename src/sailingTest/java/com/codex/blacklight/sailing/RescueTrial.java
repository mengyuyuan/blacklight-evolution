package com.codex.blacklight.sailing;

import com.codex.blacklight.city.DeckMusterFixture;
import com.codex.blacklight.registry.ModEntities;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class RescueTrial {
    @GameTest(template="blackwatch_arena",batch="rescue28",timeoutTicks=1600)
    public static void sailorLeavesFounderingDeckAndBoardsEscort(GameTestHelper h){
        var l=h.getLevel();var mark=new BlockPos(930,80,870);var refuge=mark.east(14);
        for(int x=(mark.getX()-24)>>4;x<=(refuge.getX()+24)>>4;x++)for(int z=(mark.getZ()-24)>>4;z<=(mark.getZ()+24)>>4;z++)l.setChunkForced(x,z,true);
        for(var p:BlockPos.betweenClosed(mark.offset(-16,-5,-15),refuge.offset(15,-1,15)))l.setBlock(p,Blocks.WATER.defaultBlockState(),2);
        SeaTrial.platform(l,mark);SeaTrial.platform(l,refuge);
        var plane=ModEntities.PATROL_FIGHTER.get().create(l);plane.setPos(mark.above().getBottomCenter());l.addFreshEntity(plane);
        var pilot=ModEntities.MILITARY_SOLDIER.get().create(l);pilot.setPos(plane.position());l.addFreshEntity(pilot);pilot.startRiding(plane,true);
        var sailor=ModEntities.MILITARY_SOLDIER.get().create(l);sailor.setPersistenceRequired();sailor.setAutomaticUnitJoin(false);
        var station=UUID.randomUUID();DeckMusterFixture.post(l,mark.west(100),station,sailor);
        var g=new SeaGroup();l.getDataStorage().set("blacklight_sea_group",g);
        h.startSequence().thenWaitUntil(()->h.assertTrue(plane.fleet()&&l.isPositionEntityTicking(refuge),"ports loaded"))
          .thenExecute(()->{
              h.assertTrue(g.assemble(l,station,mark,plane,true)&&g.assemble(l,station,refuge,null,false),"two separated hulls");
              var s=SeaGroup.body(l,g.carrier.id());var slot=g.carrier.slot();
              sailor.setPos(s.logicalPose().transformPosition(slot.east(4).south(5).above().getBottomCenter()));
              l.addFreshEntity(sailor);
              h.assertTrue(g.muster(l,g.carrier,sailor)&&g.survivors()==0,"original aboard and no survivors yet");
              for(var at:BlockPos.betweenClosed(slot.offset(-4,0,-6),slot.offset(-1,0,6)))l.removeBlock(at,false);
          })
          .thenWaitUntil(()->h.assertTrue(g.survivors()==1,"awaiting physical rescue; sailor="+sailor.position()+" wet="+sailor.isInWaterOrBubble()+" deck="+g.surveys.get(g.carrier.id()).state()))
          .thenExecute(()->{
              var escort=SeaGroup.body(l,g.escort.id());var feet=BlockPos.containing(escort.logicalPose().transformPositionInverse(sailor.position()).add(0,-.15,0));
              h.assertTrue(l.getEntity(sailor.getUUID())==sailor&&l.getBlockState(feet).isFaceSturdy(l,feet,net.minecraft.core.Direction.UP),"same surviving sailor stands on the receiving hull");
              h.assertTrue(SeaGroup.load(g.save(new net.minecraft.nbt.CompoundTag(),l.registryAccess()),l.registryAccess()).survivors()==1,"reloaded rescue count");
              System.out.println("RESCUE28 survivor="+sailor.getUUID()+" aboard="+g.escort.id());
              l.getDataStorage().set("blacklight_sea_group",new SeaGroup());
          }).thenSucceed();
    }
}
