package com.codex.blacklight.city;

import com.codex.blacklight.entity.*;
import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.swarm.SwarmController;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class ChorusSpacingGameTest {
    @GameTest(template="blackwatch_arena",batch="chorus_side_spacing",timeoutTicks=350)
    public static void independentRanksTakeTurnsAndWalkToTheOpenSide(GameTestHelper h){
        var l=h.getLevel();var at=h.absolutePos(new BlockPos(7,36,7));
        var chunks=new ArrayList<net.minecraft.world.level.ChunkPos>();for(int x=(at.getX()-12)>>4;x<=(at.getX()+12)>>4;x++)for(int z=(at.getZ()-9)>>4;z<=(at.getZ()+16)>>4;z++){if(l.setChunkForced(x,z,true))chunks.add(new net.minecraft.world.level.ChunkPos(x,z));l.getChunk(x,z);}
        for(int x=-10;x<=10;x++)for(int z=-7;z<=14;z++){l.setBlockAndUpdate(at.offset(x,-1,z),Blocks.STONE.defaultBlockState());for(int y=0;y<4;y++)l.setBlockAndUpdate(at.offset(x,y,z),Blocks.AIR.defaultBlockState());}
        var p=CityCampaignNetworkGameTest.player(l,at,"FlankObserver",true);p.setPos(at.getBottomCenter());
        p.getAttribute(Attributes.MAX_HEALTH).setBaseValue(300);p.setHealth(p.getMaxHealth());p.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
        var chief=ModEntities.CHOIR_ARBITER.get().create(l);chief.setPos(at.south(8).getBottomCenter());chief.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0);l.addFreshEntity(chief);chief.setTarget(p);
        var ranks=new ArrayList<BlacklightCommonInfected>();for(int x:new int[]{-2,0,2}){var r=ModEntities.COMMON_INFECTED.get().create(l);r.setPos(at.offset(x,0,11).getBottomCenter());l.addFreshEntity(r);ranks.add(r);}
        var leads=new HashSet<UUID>();boolean[] reached={false};
        h.startSequence().thenWaitUntil(()->{
            for(var r:ranks)if(chief.getUUID().equals(r.chorusLeader())){
                var mark=r.chorusSideMark();
                if(mark==null){if(r.getTarget()==p)leads.add(r.getUUID());continue;}
                if(mark.getZ()>=at.getZ()&&Math.abs(mark.getX()-at.getX())>=3&&r.distanceToSqr(mark.getBottomCenter())<2.25&&r.attackStarted()<0)reached[0]=true;
            }
            h.assertTrue(reached[0]&&leads.size()>=2,"physical side arrival and different front ranks: reached="+reached[0]+" leads="+leads+" marks="+ranks.stream().map(r->r.chorusSideMark()+"@"+r.blockPosition()).toList());
        }).thenExecute(()->{
            var rank=ranks.stream().filter(r->r.chorusSideMark()!=null).min(Comparator.comparingDouble(p::distanceToSqr)).orElseThrow();SwarmController.handle(p,"recruit",1,rank.getId(),null,List.of());
            h.assertTrue(SwarmController.bound(rank)&&rank.chorusSideMark()==null,"real recruitment immediately ends rival lane duty");
            System.out.println("CHOIR23 actualWalk=true distinctFront="+leads.size()+" recruitedLaneClear=true");
            ranks.forEach(Entity::discard);chief.discard();p.discard();chunks.forEach(k->l.setChunkForced(k.x,k.z,false));
        }).thenSucceed();
    }
}
