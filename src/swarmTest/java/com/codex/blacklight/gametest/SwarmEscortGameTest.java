package com.codex.blacklight.gametest;

import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.power.GrowthUpgrade;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.state.EvolutionMilestones;
import com.codex.blacklight.swarm.SwarmController;
import com.codex.blacklight.swarm.SwarmRoster;
import com.mojang.authlib.GameProfile;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class SwarmEscortGameTest {
    private static ServerPlayer commander(GameTestHelper h) {
        for(int x=2;x<=12;x++) for(int z=2;z<=8;z++) for(int y=1;y<=5;y++)
            h.setBlock(x,y,z,y==1?Blocks.STONE:Blocks.AIR);
        var p=FakePlayerFactory.get(h.getLevel(),new GameProfile(UUID.randomUUID(),"SwarmEscortQA"));
        p.setGameMode(GameType.SURVIVAL);p.moveTo(Vec3.atBottomCenterOf(h.absolutePos(new BlockPos(5,2,4))));
        h.getLevel().addNewPlayer(p);
        var state=p.getData(ModAttachments.PLAYER_STATE);
        state.infect();state.setPrototypeMode(true);p.setData(ModAttachments.PLAYER_STATE,state);
        return p;
    }
    private static BlacklightCommonInfected unit(GameTestHelper h,int x,int z) {
        var mob=h.spawn(ModEntities.COMMON_INFECTED.get(),x,2,z);
        mob.setNoAi(false);return mob;
    }
    private static void command(ServerPlayer p,String action,int group,Mob target,List<Integer> selected) {
        SwarmController.handle(p,action,group,target.getId(),target.blockPosition(),selected);
    }
    private static void leave(GameTestHelper h,ServerPlayer p) {
        h.getLevel().removePlayerImmediately(p,Entity.RemovalReason.DISCARDED);
    }

    @GameTest(template="blackwatch_arena",timeoutTicks=140,batch="swarm_escort")
    public static void initialThreeEscortDefendAndResume(GameTestHelper h) {
        var p=commander(h);var roster=SwarmRoster.get(h.getLevel());
        var a=unit(h,4,5);var b=unit(h,5,6);var c=unit(h,6,5);var fourth=unit(h,7,5);
        for (var escort : List.of(a, b, c, fourth)) escort.setHealth(escort.getMaxHealth() * .15F);
        var selected=List.of(a.getId());
        command(p,"recruit",2,a,List.of());
        h.assertTrue(!SwarmController.bound(a),"Initial commander recruited into an extra group");
        for(var u:List.of(a,b,c,fourth))command(p,"recruit",1,u,List.of());
        h.assertTrue(roster.count(p.getUUID())==3&&!SwarmController.bound(fourth),"Initial cap did not reject fourth escort");
        fourth.discard();
        var state=SwarmController.snapshot(p);
        h.assertTrue(state.active()&&SwarmController.tier(p)==0&&state.capacity()==3&&state.members().size()==3,"Wrong initial roster snapshot");
        var threat=h.spawn(EntityType.HUSK,10,2,5);threat.setNoAi(true);
        for(var action:List.of("hold","move","attack","group")){
            command(p,action,action.equals("group")?2:1,threat,selected);
            h.assertTrue(state.members().equals(SwarmController.snapshot(p).members())&&a.getTarget()==null,
                    "Early tactical command changed escort: "+action);
        }
        threat.setTarget(p);
        h.assertTrue(threat.getTarget()==p,"Threat fixture did not target the commander");
        float initialHealth=threat.getHealth();
        h.startSequence().thenWaitUntil(()->h.assertTrue(a.getTarget()==threat,"Escort did not target the mob threatening its owner"))
            .thenWaitUntil(()->h.assertTrue(threat.getHealth()<initialHealth && List.of(a,b,c).contains(threat.getLastHurtByMob()),
                    "Escort did not land a normal combat hit on the threat"))
            .thenExecute(threat::discard)
            .thenWaitUntil(()->h.assertTrue(a.getTarget()==null&&state.members().equals(SwarmController.snapshot(p).members()),
                    "Guard did not resume its original escort order after threat disappeared"))
            .thenExecute(()->{
                command(p,"release",1,a,selected);
                h.assertTrue(!SwarmController.bound(a)&&a.getTarget()==null&&roster.count(p.getUUID())==2,
                        "Initial commander could not release one escort cleanly");
                leave(h,p);
            }).thenSucceed();
    }

    @GameTest(template = "blackwatch_arena", timeoutTicks = 40, batch = "swarm_escort_health")
    public static void earlyRecruitmentUsesLiveConsumeThreshold(GameTestHelper h) {
        var player = commander(h);
        var target = unit(h, 4, 5);
        try {
            float maximum = target.getMaxHealth();
            h.assertTrue(maximum * 3 > player.getMaxHealth(), "Target must require weakening");
            target.setHealth(maximum);
            expectRecruitment(h, player, target, false, "full health");
            target.setHealth(Math.nextUp(maximum * .15F));
            expectRecruitment(h, player, target, false, "just above the initial threshold");
            target.setHealth(maximum * .15F);
            expectRecruitment(h, player, target, true, "at the initial threshold");
            target.setHealth(maximum * .20F);
            expectRecruitment(h, player, target, false, "before Efficient Assimilation I");
            player.setData(ModAttachments.GROWTH, player.getData(ModAttachments.GROWTH).buy(GrowthUpgrade.ASSIMILATION));
            expectRecruitment(h, player, target, true, "at the upgraded threshold");
            target.setHealth(Math.nextUp(maximum * .20F));
            expectRecruitment(h, player, target, false, "just above the upgraded threshold");
        } finally {
            target.discard();
            leave(h, player);
        }
        h.succeed();
    }

    @GameTest(template = "blackwatch_arena", timeoutTicks = 40, batch = "swarm_escort_health")
    public static void muchWeakerTargetsUseBothMaximumHealthValues(GameTestHelper h) {
        var player = commander(h);
        var target = unit(h, 4, 5);
        try {
            float triple = target.getMaxHealth() * 3;
            var vitality = player.getAttribute(Attributes.MAX_HEALTH);
            target.setHealth(target.getMaxHealth());
            player.setHealth(1);
            vitality.setBaseValue(triple - 1);
            expectRecruitment(h, player, target, false, "above one third of commander maximum health");
            vitality.setBaseValue(triple);
            h.assertTrue(triple == player.getMaxHealth(), "Fixture must hit the one-third boundary exactly");
            expectRecruitment(h, player, target, true, "at one third despite the wounded commander");
            vitality.setBaseValue(triple + 1);
            expectRecruitment(h, player, target, true, "below one third with the target at full health");
            target.setNoAi(true);
            expectRecruitment(h, player, target, false, "ineligible target below one third");
        } finally {
            target.discard();
            leave(h, player);
        }
        h.succeed();
    }

    private static void expectRecruitment(GameTestHelper h, ServerPlayer player, Mob target, boolean accepted, String condition) {
        var roster = SwarmRoster.get(h.getLevel());
        float before = target.getHealth();
        command(player, "recruit", 1, target, List.of());
        h.assertTrue(SwarmController.bound(target) == accepted && roster.usedPoints(player.getUUID()) == (accepted ? 1 : 0)
                && target.getHealth() == before, "Wrong recruitment result: " + condition);
        if (accepted) command(player, "release", 1, target, List.of(target.getId()));
    }

    @GameTest(template="blackwatch_arena",timeoutTicks=40,batch="swarm_escort_tiers")
    public static void assimilationTwoCommandsTen(GameTestHelper h) { tacticalCapacity(h,false,10); }

    @GameTest(template="blackwatch_arena",timeoutTicks=40,batch="swarm_escort_tiers")
    public static void infiniteEvolutionCommandsSeventyTwoCommon(GameTestHelper h) { tacticalCapacity(h,true,72); }

    private static void tacticalCapacity(GameTestHelper h,boolean infinite,int capacity) {
        var p=commander(h);
        var units=new ArrayList<BlacklightCommonInfected>();
        try{
            if(infinite)p.setData(ModAttachments.EVOLUTION_MILESTONES,
                    p.getData(ModAttachments.EVOLUTION_MILESTONES).grant(EvolutionMilestones.INFINITE));
            else p.setData(ModAttachments.GROWTH,p.getData(ModAttachments.GROWTH)
                    .buy(GrowthUpgrade.ASSIMILATION).buy(GrowthUpgrade.ASSIMILATION_II));
            for(int i=0;i<=capacity;i++){
                var u=unit(h,4+i%4,5+i/4%3);units.add(u);command(p,"recruit",1,u,List.of());
                h.assertTrue(SwarmController.bound(u)==(i<capacity),"Server cap not enforced on recruit "+(i+1)+"/"+capacity);
            }
            var state=SwarmController.snapshot(p);
            h.assertTrue(state.active()&&SwarmController.tier(p)==(infinite?2:1)&&state.capacity()==capacity&&state.members().size()==capacity,
                    "Wrong tactical capacity: "+state.capacity());
        }finally{units.forEach(Entity::discard);leave(h,p);}
        h.succeed();
    }
}
