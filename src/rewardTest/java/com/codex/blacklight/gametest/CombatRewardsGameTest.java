package com.codex.blacklight.gametest;

import com.codex.blacklight.config.GameplayBalanceConfig;
import com.codex.blacklight.power.*;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.state.BlacklightState;
import com.mojang.authlib.GameProfile;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.*;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.*;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class CombatRewardsGameTest {
    private static ServerPlayer player(GameTestHelper h,boolean infected,boolean mode){
        h.getLevel().getServer().setDifficulty(net.minecraft.world.Difficulty.NORMAL,true);
        var p=FakePlayerFactory.get(h.getLevel(),new GameProfile(UUID.randomUUID(),"RewardQA"));
        p.moveTo(h.absolutePos(new BlockPos(5,30,5)).getCenter());
        var state=state(p);if(infected)state.infect();state.setPrototypeMode(mode);
        state.addBiomass(-BlacklightState.MAX_BIOMASS);state.addEvolutionPoints(-Integer.MAX_VALUE);
        return p;
    }
    private static BlacklightState state(ServerPlayer p){return ModAttachments.getData(p,ModAttachments.PLAYER_STATE);}
    private static Zombie mob(GameTestHelper h){var m=EntityType.ZOMBIE.create(h.getLevel());m.setNoAi(true);m.setPersistenceRequired();m.moveTo(h.absolutePos(new BlockPos(7,30,5)).getCenter());h.getLevel().addFreshEntity(m);return m;}
    private static void kill(ServerPlayer p,Mob m){m.invulnerableTime=0;m.hurt(p.damageSources().playerAttack(p),1000000);}
    private static int bio(AssimilationSystem.Yield q){return CombatRewards.fraction(q.biomass(),.5);}
    private static int ep(AssimilationSystem.Yield q){return CombatRewards.fraction(q.ep(),.5);}
    private static void expect(GameTestHelper h,ServerPlayer p,int biomass,int points){h.assertTrue(state(p).getBiomass()==biomass&&state(p).getEvolutionPoints()==points,"bank mismatch: bio="+state(p).getBiomass()+" EP="+state(p).getEvolutionPoints()+" expected="+biomass+"/"+points);}
    @GameTest(template="wall_test",timeoutTicks=40,batch="pvp_assimilation")
    public static void actualPvpBalancesIncludeOnlyOneGrantAndNoCooldownDebit(GameTestHelper h) {
        // Defaults: 25%, minimum 50, maximum 5,000. A grant is not victim debt.
        for (int[] row : new int[][]{{0,50,0},{10,50,10},{2_000,500,500},{40_000,5_000,5_000}}) {
            var consumer=player(h,true,true);
            var victim=player(h,true,true);
            state(victim).addEvolutionPoints(row[0]);
            var pending=PlayerAssimilationSurgeSystem.preDeductVictimEp(consumer,victim);
            var paid=PlayerAssimilationSurgeSystem.settlePlayerConsume(consumer,victim,pending);
            h.assertTrue(paid.stolenEp()==row[1] && paid.victimLostEp()==row[2]
                    && paid.grantedEp()==row[1]-row[2] && !paid.sameTargetCooldown(),
                    "reported transfer must distinguish stolen and granted EP for balance "+row[0]);
            var duplicate=PlayerAssimilationSurgeSystem.settlePlayerConsume(consumer,victim,pending);
            PlayerAssimilationSurgeSystem.cancelPlayerConsume(consumer,victim,pending);
            var repeat=PlayerAssimilationSurgeSystem.settlePlayerConsume(consumer,victim);
            h.assertTrue(duplicate.stolenEp()==0 && repeat.sameTargetCooldown()
                    && repeat.stolenEp()==0 && repeat.victimLostEp()==0 && repeat.biomass()==0
                    && repeat.durationTicks()==0 && state(consumer).getEvolutionPoints()==row[1]
                    && state(victim).getEvolutionPoints()==row[0]-row[2],
                    "a second callback or immediate repeat must not alter either balance");
        }
        h.succeed();
    }

    @GameTest(template="wall_test",timeoutTicks=40,batch="pvp_assimilation")
    public static void cancelledAndMisdirectedReservationsCannotSpendOrRepayTwice(GameTestHelper h) {
        var consumer=player(h,true,true);
        var victim=player(h,true,true);
        var other=player(h,true,true);
        state(victim).addEvolutionPoints(2_000);
        var pending=PlayerAssimilationSurgeSystem.preDeductVictimEp(consumer,victim);
        var rejected=PlayerAssimilationSurgeSystem.settlePlayerConsume(other,victim,pending);
        PlayerAssimilationSurgeSystem.cancelPlayerConsume(consumer,other,pending);
        h.assertTrue(rejected.stolenEp()==0 && state(other).getEvolutionPoints()==0
                && state(victim).getEvolutionPoints()==1_500,"reservation belongs to the original pair");
        PlayerAssimilationSurgeSystem.cancelPlayerConsume(consumer,victim,pending);
        PlayerAssimilationSurgeSystem.cancelPlayerConsume(consumer,victim,pending);
        PlayerAssimilationSurgeSystem.settlePlayerConsume(consumer,victim,pending);
        h.assertTrue(state(consumer).getEvolutionPoints()==0 && state(victim).getEvolutionPoints()==2_000,
                "cancel must restore the exact debit once, even if settlement arrives late");
        h.succeed();
    }

    @GameTest(template="wall_test",timeoutTicks=40,batch="pvp_assimilation")
    public static void anotherRewardDuringVictimDeathRefundsUncreditableEp(GameTestHelper h) {
        var consumer=player(h,true,true);
        var victim=player(h,true,true);
        state(victim).addEvolutionPoints(2_000);
        var pending=PlayerAssimilationSurgeSystem.preDeductVictimEp(consumer,victim);
        h.assertTrue(state(victim).getEvolutionPoints()==1_500,"pre-death reservation is real");
        state(consumer).addEvolutionPoints(Integer.MAX_VALUE-1);
        var paid=PlayerAssimilationSurgeSystem.settlePlayerConsume(consumer,victim,pending);
        h.assertTrue(paid.stolenEp()==1 && paid.victimLostEp()==1 && paid.grantedEp()==0
                && state(consumer).getEvolutionPoints()==Integer.MAX_VALUE
                && state(victim).getEvolutionPoints()==1_999,"only the one credited point may leave the victim");
        h.succeed();
    }

    @GameTest(template="wall_test",timeoutTicks=40,batch="hunter_max_health_rewards")
    public static void actualHunterMaximumDeterminesBothCurrencies(GameTestHelper h) {
        var p = player(h, true, true);
        var hunter = h.spawn(com.codex.blacklight.registry.ModEntities.BLACKLIGHT_HUNTER.get(),3,2,5);
        hunter.setNoAi(true);
        try {
            hunter.setHealth(1);
            var normal = AssimilationSystem.quote(p,hunter);
            h.assertTrue(hunter.getMaxHealth()==2500 && normal.ep()==625 && normal.biomass()==625,"wounded hunter still pays a quarter of combat maximum");
            h.assertTrue(CombatRewards.fraction(normal.ep(),.5)==313,"kill rounds half of the consume award");
            hunter.infectParasite();
            var parasite = AssimilationSystem.quote(p,hunter);
            h.assertTrue(hunter.getMaxHealth()==3750 && parasite.ep()==938 && parasite.biomass()==938,"parasite variant uses its own actual health");
        } finally { hunter.discard();p.discard(); }
        h.succeed();
    }

    @GameTest(template="wall_test",timeoutTicks=40,batch="rewards_melee")
    public static void normalModeMeleePaysHalfWithoutConsumeProgress(GameTestHelper h){
        var p=player(h,true,false);var m=mob(h);var q=AssimilationSystem.quote(p,m);var growth=ModAttachments.getData(p,ModAttachments.GROWTH);var research=ModAttachments.getData(p,ModAttachments.ORGAN_RESEARCH);
        p.setHealth(p.getMaxHealth()*.5F);float health=p.getHealth();kill(p,m);
        h.runAfterDelay(3,()->{try{expect(h,p,bio(q),ep(q));h.assertTrue(p.getHealth()==health&&growth.equals(ModAttachments.getData(p,ModAttachments.GROWTH))&&research.equals(ModAttachments.getData(p,ModAttachments.ORGAN_RESEARCH)),"kills cannot heal, count as consumption or discover organs");h.succeed();}finally{m.discard();p.discard();}});
    }
    @GameTest(template="wall_test",timeoutTicks=40,batch="rewards_owned")
    public static void ownedProjectilesAndTntCreditTheirPlayer(GameTestHelper h){
        var p=player(h,true,true);var arrow=new Arrow(EntityType.ARROW,h.getLevel());arrow.setOwner(p);var a=mob(h);var b=mob(h);var q=AssimilationSystem.quote(p,a);
        a.hurt(p.damageSources().arrow(arrow,p),1000000);
        var tnt=new net.minecraft.world.entity.item.PrimedTnt(h.getLevel(),0,30,0,p);b.hurt(p.damageSources().explosion(tnt,p),1000000);
        h.runAfterDelay(3,()->{try{expect(h,p,2*bio(q),2*ep(q));h.succeed();}finally{a.discard();b.discard();arrow.discard();tnt.discard();p.discard();}});
    }
    @GameTest(template="wall_test",timeoutTicks=50,batch="rewards_cancel")
    public static void laterDeathVetoDoesNotPayOrPoisonFutureKill(GameTestHelper h){
        var p=player(h,true,true);var m=mob(h);var q=AssimilationSystem.quote(p,m);
        var veto=new Object(){@SubscribeEvent(priority=EventPriority.LOWEST) public void stop(LivingDeathEvent e){if(e.getEntity()==m){e.setCanceled(true);m.setHealth(1);}}};
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.register(veto);kill(p,m);
        h.runAfterDelay(3,()->{expect(h,p,0,0);net.minecraftforge.common.MinecraftForge.EVENT_BUS.unregister(veto);h.assertTrue(!m.isRemoved()&&m.isAlive(),"death veto must leave a living target: "+m.getRemovalReason());
            m.setHealth(m.getMaxHealth());kill(p,m);
            h.assertTrue(!m.isAlive(),"second real death after veto; health="+m.getHealth()+" removed="+m.getRemovalReason());});
        h.runAfterDelay(6,()->{try{expect(h,p,bio(q),ep(q));h.succeed();}finally{net.minecraftforge.common.MinecraftForge.EVENT_BUS.unregister(veto);m.discard();p.discard();}});
    }
    @GameTest(template="wall_test",timeoutTicks=40,batch="rewards_consume")
    public static void completedAbsorptionWinsDeathCallbackWithoutDoublePayment(GameTestHelper h){
        var p=player(h,true,true);var m=mob(h);var q=AssimilationSystem.quote(p,m);kill(p,m);
        h.assertTrue(AssimilationSystem.settle(p,m,q,false),"successful consumption still settles in full");
        h.runAfterDelay(3,()->{try{expect(h,p,q.biomass(),q.ep());h.assertTrue(!AssimilationSystem.settle(p,m,q,false)&&!AssimilationSystem.settleKill(p,m,bio(q),ep(q)),"all callbacks share one victim settlement");h.succeed();}finally{m.discard();p.discard();}});
    }
    @GameTest(template="wall_test",timeoutTicks=40,batch="rewards_ineligible")
    public static void environmentalAdministrativeAndUninfectedKillsPayNothing(GameTestHelper h){
        var p=player(h,true,true);var ordinary=player(h,false,false);var a=mob(h);var b=mob(h);var c=mob(h);
        a.hurt(a.damageSources().generic(),1000000);kill(ordinary,b);c.hurt(p.damageSources().playerAttack(p),1);c.invulnerableTime=0;c.hurt(c.damageSources().genericKill(),1000000);
        h.runAfterDelay(3,()->{try{expect(h,p,0,0);expect(h,ordinary,0,0);h.succeed();}finally{a.discard();b.discard();c.discard();p.discard();ordinary.discard();}});
    }
    @GameTest(template="wall_test",timeoutTicks=40,batch="rewards_players")
    public static void multiplayerRewardsOnlyTheActualKiller(GameTestHelper h){
        var a=player(h,true,true);var b=player(h,true,true);var m=mob(h);var q=AssimilationSystem.quote(b,m);
        m.hurt(a.damageSources().playerAttack(a),1);kill(b,m);
        h.runAfterDelay(3,()->{try{expect(h,a,0,0);expect(h,b,bio(q),ep(q));h.succeed();}finally{m.discard();a.discard();b.discard();}});
    }
    @GameTest(template="wall_test",timeoutTicks=40,batch="rewards_burst")
    public static void areaKillsAndRepeatedDeathCallbacksSettleEachVictimOnce(GameTestHelper h){
        var p=player(h,true,true);var mobs=new ArrayList<Zombie>();for(int i=0;i<32;i++)mobs.add(mob(h));var q=AssimilationSystem.quote(p,mobs.get(0));for(var m:mobs)kill(p,m);
        h.runAfterDelay(3,()->{expect(h,p,Math.min(BlacklightState.MAX_BIOMASS,32*bio(q)),32*ep(q));for(var m:mobs)net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(new LivingDeathEvent(m,p.damageSources().playerAttack(p)));});
        h.runAfterDelay(6,()->{try{expect(h,p,Math.min(BlacklightState.MAX_BIOMASS,32*bio(q)),32*ep(q));h.succeed();}finally{mobs.forEach(Entity::discard);p.discard();}});
    }
    @GameTest(template="wall_test",timeoutTicks=40,batch="rewards_settings")
    public static void switchAndIndependentFractionsAreServerControlled(GameTestHelper h){
        var p=player(h,true,true);var a=mob(h);var b=mob(h);var q=AssimilationSystem.quote(p,b);
        boolean enabled=GameplayBalanceConfig.KILL_REWARDS.get();double biomass=GameplayBalanceConfig.KILL_BIOMASS.get(),points=GameplayBalanceConfig.KILL_EP.get();
        GameplayBalanceConfig.KILL_REWARDS.set(false);kill(p,a);
        h.runAfterDelay(3,()->{expect(h,p,0,0);GameplayBalanceConfig.KILL_REWARDS.set(true);GameplayBalanceConfig.KILL_BIOMASS.set(.25);GameplayBalanceConfig.KILL_EP.set(0D);
            h.assertTrue(!b.isRemoved()&&b.isAlive(),"second target must still be attackable: "+b.getRemovalReason());
            kill(p,b);
            h.assertTrue(!b.isAlive(),"second target dies with updated settings; health="+b.getHealth());});
        h.runAfterDelay(6,()->{try{expect(h,p,CombatRewards.fraction(q.biomass(),.25),0);h.succeed();}finally{GameplayBalanceConfig.KILL_REWARDS.set(enabled);GameplayBalanceConfig.KILL_BIOMASS.set(biomass);GameplayBalanceConfig.KILL_EP.set(points);a.discard();b.discard();p.discard();}});
    }
}
