package com.codex.blacklight.city;

import com.codex.blacklight.infection.BuildingInfectionData;
import com.codex.blacklight.infection.WorldOutbreakSystem;
import com.codex.blacklight.registry.ModEntities;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class AutonomousBlockGameTest {
    @GameTest(template="blackwatch_arena",batch="autonomous_street34",timeoutTicks=48000)
    public static void ordinaryFacadeFeedsAMixedWildSortieAndStopsWhenCut(GameTestHelper h){
        var l=h.getLevel().getServer().getLevel(CrisisDistrict.SANDBOX);
        var at=new BlockPos(926,215,1134);var post=new DistrictCampaign.Post(UUID.randomUUID(),at.west(16),false);
        var data=MilitaryCampaignData.get(l);var colonies=BuildingInfectionData.get(l);
        var tickets=new ArrayList<ChunkPos>();for(int x=-3;x<=3;x++)for(int z=-3;z<=3;z++){var chunk=new ChunkPos(at);if(l.setChunkForced(chunk.x+x,chunk.z+z,true))tickets.add(new ChunkPos(chunk.x+x,chunk.z+z));}
        var spawn=l.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING);boolean before=spawn.get();
        var root=new BuildingInfectionData.Colony[1];var clock=new long[2];var identities=new ArrayList<UUID>();var owner=new UUID[1];var stopped=new int[1];
        var perimeter=new ArrayList<BlockPos>();
        for(int dz=-35;dz<=35;dz++)perimeter.add(at.offset(0,0,dz));
        for(int dz=-35;dz<=35;dz++)perimeter.add(at.offset(-25,0,dz));
        for(int dx=-24;dx<=-1;dx++)perimeter.add(at.offset(dx,0,-35));
        for(int dx=-24;dx<=-1;dx++)perimeter.add(at.offset(dx,0,35));
        h.startSequence().thenWaitUntil(()->h.assertTrue(SwarmCampaignSystem.returnPositionLoaded(l,at)&&SwarmCampaignSystem.returnPositionLoaded(l,post.box)
                &&SwarmCampaignSystem.returnPositionLoaded(l,at.offset(-25,0,-35))&&SwarmCampaignSystem.returnPositionLoaded(l,at.offset(0,0,35)),"street ticking"))
          .thenExecute(()->{
            spawn.set(true,l.getServer());
            for(var p:BlockPos.betweenClosed(at.offset(-26,-1,-36),at.offset(1,-1,36)))l.setBlock(p,Blocks.STONE.defaultBlockState(),2);
            for(var p:perimeter)for(int dy=0;dy<=3;dy++)l.setBlock(p.above(dy),Blocks.AIR.defaultBlockState(),2);
            for(var p:BlockPos.betweenClosed(at.offset(1,0,-36),at.offset(1,14,36)))l.setBlock(p,Blocks.BRICKS.defaultBlockState(),2);
            for(var p:BlockPos.betweenClosed(at.offset(-26,0,-36),at.offset(-26,14,36)))l.setBlock(p,Blocks.BRICKS.defaultBlockState(),2);
            for(var p:BlockPos.betweenClosed(at.offset(-25,0,-36),at.offset(0,14,-36)))l.setBlock(p,Blocks.BRICKS.defaultBlockState(),2);
            for(var p:BlockPos.betweenClosed(at.offset(-25,0,36),at.offset(0,14,36)))l.setBlock(p,Blocks.BRICKS.defaultBlockState(),2);
            h.assertTrue(colonies.colonies.stream().noneMatch(c->c.origin.distSqr(at)<96*96),"no pre-placed core");
            var observer=ModEntities.COMMON_INFECTED.get().create(l);observer.setNoAi(true);observer.setPersistenceRequired();observer.setPos(at.west(3).getBottomCenter());
            var guard=ModEntities.MILITARY_SOLDIER.get().create(l);guard.setNoAi(true);guard.setPersistenceRequired();guard.setPos(post.box.west(2).getBottomCenter());
            h.assertTrue(l.addFreshEntity(observer)&&l.addFreshEntity(guard),"actual scout and garrison");identities.add(observer.getUUID());identities.add(guard.getUUID());
            data.crisisPosts.put(post.id,post);post.guards.add(guard.getUUID());l.setBlockAndUpdate(post.box,Blocks.BARREL.defaultBlockState());clock[0]=l.getGameTime();
          }).thenWaitUntil(()->{
            // The fixture supplies only ordinary buildable ground and field exposure. Placement uses
            // the normal blocked-cell checks and random establishment roll, never register()/give().
            root[0]=colonies.colonies.stream().filter(c->c.autonomous&&!c.dead&&c.origin.distSqr(at)<48*48).findFirst().orElse(null);
            if(root[0]==null&&l.getGameTime()%10==0){
                int step=(int)((l.getGameTime()-clock[0])/10);
                WorldOutbreakSystem.seed(l,perimeter.get(step%perimeter.size()));
            }
            h.assertTrue(root[0]!=null,"normal street exposure has not yet rooted on the facade");
          }).thenExecute(()->System.out.println("WILD34 rooted="+root[0].origin+" reserve="+root[0].supply.reserve()+" stage="+root[0].stage))
          .thenWaitUntil(()->{
            var c=root[0];owner[0]=UUID.nameUUIDFromBytes(("colony/"+l.dimension().location()+"/"+c.origin.asLong()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            var army=data.hordes.get(owner[0]);var wing=army==null?null:army.ordered(post.id);
            h.assertTrue(wing!=null&&wing.brood.count(HordeBrood.Kind.STALKER)>0&&wing.living()>=16&&c.occupationProduced>0,"no paid mixed wild sortie: stage="+c.stage+" surface="+c.surfaces.size()+" earned="+c.occupationProduced+" reserve="+c.supply.reserve()+" ranks="+(army==null?0:army.living()));
          }).thenExecute(()->{
            var c=root[0];var a=data.hordes.get(owner[0]);System.out.println("WILD34 dispatch="+a.ordered(post.id).sortieId+" earned="+c.occupationProduced+" ranks="+a.living()+" paidMixed=true");
            h.assertTrue(l.destroyBlock(c.origin,false)&&c.dead,"cut the actual root");clock[1]=c.occupationProduced;stopped[0]=a.living();
          }).thenExecuteAfter(800,()->{
            h.assertTrue(root[0].occupationProduced==clock[1]&&data.hordes.get(owner[0]).living()<=stopped[0],"destroyed source cannot continue funding ranks");
            System.out.println("WILD34 cut=800 ticks incomeUnchanged="+clock[1]+" ranks="+data.hordes.get(owner[0]).living());
            data.hordes.remove(owner[0]);data.crisisPosts.remove(post.id);for(var id:identities)if(l.getEntity(id)!=null)l.getEntity(id).discard();spawn.set(before,l.getServer());tickets.forEach(c->l.setChunkForced(c.x,c.z,false));
          }).thenSucceed();
    }
}
