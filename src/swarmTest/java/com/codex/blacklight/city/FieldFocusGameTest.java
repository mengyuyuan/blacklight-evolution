package com.codex.blacklight.city;

import com.codex.blacklight.combat.CombatTargeting;
import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.swarm.SwarmController;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class FieldFocusGameTest {
    @GameTest(template="blackwatch_arena",batch="action_focus")
    public static void losingSightBreaksFocusWithoutGivingOrdersToAnotherPlayersEscort(GameTestHelper h){
        var l=h.getLevel();var at=h.absolutePos(new BlockPos(6,25,6));
        var owner=CityCampaignNetworkGameTest.player(l,at,"FieldFocusQA",true);
        var peer=CityCampaignNetworkGameTest.player(l,at.east(3),"SecondFocusQA",true);
        var ours=ModEntities.COMMON_INFECTED.get().create(l);var theirs=ModEntities.COMMON_INFECTED.get().create(l);var hostile=ModEntities.MILITARY_SOLDIER.get().create(l);
        ours.setPos(at.south(2).getBottomCenter());theirs.setPos(at.south(2).east(3).getBottomCenter());hostile.setPos(at.south(9).getBottomCenter());
        for(var m:List.of(ours,theirs,hostile))l.addFreshEntity(m);
        try{
            SwarmController.handle(owner,"recruit",1,ours.getId(),null,List.of());SwarmController.handle(peer,"recruit",1,theirs.getId(),null,List.of());
            h.assertTrue(SwarmController.bound(theirs)&&SwarmController.bound(ours),"both physical escorts claimed");
            SwarmController.handle(owner,"focus",1,hostile.getId(),null,List.of());
            h.assertTrue(ours.getTarget()==hostile&&theirs.getTarget()!=hostile,"current owner's response only");
            SwarmController.handle(peer,"focus",1,hostile.getId(),null,List.of());
            SwarmController.handle(owner,"follow",1,-1,null,List.of());
            h.assertTrue(ours.getTarget()==null&&"follow".equals(SwarmController.order(ours).getString("Order"))
                    &&theirs.getTarget()==hostile,"recall releases our target while the other escort keeps its order");
            SwarmController.handle(owner,"focus",1,hostile.getId(),null,List.of());
            float hp=ours.getHealth();h.assertTrue(!CombatTargeting.damageable(owner,ours)&&!ours.hurt(owner.damageSources().playerAttack(owner),8)&&ours.getHealth()==hp,"weapon sweep and attributed hits spare own escort");
            for(int x=-3;x<=3;x++)for(int y=0;y<=3;y++)l.setBlockAndUpdate(at.offset(x,y,5),Blocks.STONE.defaultBlockState());
            SwarmController.updateAttack(ours);SwarmController.handle(owner,"focus",1,hostile.getId(),null,List.of());
            h.assertTrue(ours.getTarget()==null&&"follow".equals(SwarmController.order(ours).getString("Order")),"hidden target cannot be reissued or tracked; mobile unit returns");
            h.succeed();
        }finally{for(var m:List.of(ours,theirs,hostile))m.discard();owner.discard();peer.discard();}
    }
}
