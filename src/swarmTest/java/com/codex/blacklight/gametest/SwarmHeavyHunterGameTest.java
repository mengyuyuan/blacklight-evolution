package com.codex.blacklight.gametest;

import com.codex.blacklight.combat.CreatureAttack;
import com.codex.blacklight.entity.BlacklightHunter;
import com.codex.blacklight.power.GrowthUpgrade;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.swarm.SwarmController;
import com.codex.blacklight.swarm.SwarmRoster;
import com.codex.blacklight.swarm.SwarmOrderGoal;
import com.mojang.authlib.GameProfile;
import java.util.List;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ClientInformation;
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
public final class SwarmHeavyHunterGameTest {
    private static ServerPlayer player(GameTestHelper h) {
        var level=h.getLevel();
        for(int x=2;x<=17;x++)for(int z=2;z<=14;z++)for(int y=1;y<=6;y++)
            h.setBlock(x,y,z,y==1?Blocks.STONE:Blocks.AIR);
        var profile=new GameProfile(UUID.randomUUID(),"SwarmHunterQA");
        var p=new ServerPlayer(level.getServer(),level,profile,ClientInformation.createDefault());
        p.connection=FakePlayerFactory.get(level,profile).connection;p.setGameMode(GameType.SURVIVAL);
        p.moveTo(h.absoluteVec(new Vec3(5.5,2,6.5)));level.addNewPlayer(p);
        var state=p.getData(ModAttachments.PLAYER_STATE);state.infect();state.setPrototypeMode(true);p.setData(ModAttachments.PLAYER_STATE,state);
        return p;
    }
    private static void unlock(ServerPlayer p) {
        p.setData(ModAttachments.GROWTH,p.getData(ModAttachments.GROWTH).buy(GrowthUpgrade.ASSIMILATION).buy(GrowthUpgrade.ASSIMILATION_II));
    }
    private static BlacklightHunter hunter(GameTestHelper h) {
        var u=h.spawn(ModEntities.BLACKLIGHT_HUNTER.get(),8,2,6);
        u.setNoAi(false);u.setPersistenceRequired();return u;
    }
    private static void recruit(ServerPlayer p,Mob u) {
        SwarmController.handle(p,"recruit",1,u.getId(),u.blockPosition(),List.of());
    }
    private static void order(ServerPlayer p,String action,Mob unit,Mob target) {
        SwarmController.handle(p,action,1,target.getId(),target.blockPosition(),List.of(unit.getId()));
    }

    @GameTest(template="blackwatch_arena",timeoutTicks=460,batch="swarm_hunter_native")
    public static void heavyHunterFollowsHoldsStrikesAndReturnsToHunting(GameTestHelper h) {
        var p=player(h);var u=hunter(h);var roster=SwarmRoster.get(h.getLevel());
        u.setHealth(1);
        recruit(p,u);h.assertTrue(!SwarmController.bound(u)&&roster.count(p.getUUID())==0,"Early commander recruited heavy hunter");
        u.setHealth(u.getMaxHealth());
        unlock(p);recruit(p,u);h.assertTrue(SwarmController.bound(u)&&roster.count(p.getUUID())==1,"Assimilation II cannot recruit ordinary hunter");
        var origin=u.position();p.moveTo(h.absoluteVec(new Vec3(14.5,2,6.5)));
        var cow=h.spawn(EntityType.COW,15,2,12);cow.setNoAi(true);
        cow.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000);cow.setHealth(1000);
        cow.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
        h.startSequence().thenWaitUntil(()->h.assertTrue(u.distanceToSqr(origin)>4&&u.distanceToSqr(p)<16,
                    "Native hunter did not walk towards commander"))
            .thenExecute(()->{
                cow.setPos(u.position().add(0,0,1.65));order(p,"attack",u,cow);
                h.assertTrue(u.getTarget()==cow,"Attack order failed to reach hunter");
            })
            .thenWaitUntil(()->h.assertTrue(u.committedAttack(),"Native attack AI never started creature animation"))
            .thenExecute(()->{
                h.assertTrue(cow.getHealth()==1000,"Hunter dealt damage before first telegraph could be interrupted");
                order(p,"hold",u,cow);
                h.assertTrue(!u.committedAttack()&&u.getTarget()==null,"Hold left a committed attack active");
            })
            .thenIdle(44).thenExecute(()->{
                h.assertTrue(cow.getHealth()==1000,"Interrupted attack dealt deferred damage");
                cow.setPos(u.position().add(0,0,1.65));order(p,"attack",u,cow);
                float before=p.getHealth();
                h.assertTrue(!u.doHurtTarget(p)&&p.getHealth()==before,"Commanded hunter could hit its own survival commander");
            })
            .thenWaitUntil(()->h.assertTrue(u.committedAttack()&&u.attackMove()!=CreatureAttack.NONE,"Renewed order did not start native attack"))
            .thenWaitUntil(()->h.assertTrue(cow.getHealth()<1000&&cow.getLastHurtByMob()==u,
                    "Real native attack did not damage its designated victim"))
            .thenExecute(()->{
                h.assertTrue(p.getLastHurtByMob()!=u,"Hunter wounded its owner");
                order(p,"release",u,cow);
                h.assertTrue(!SwarmController.bound(u)&&!u.committedAttack()&&u.getTarget()==null&&roster.count(p.getUUID())==0
                        &&u.goalSelector.getAvailableGoals().stream().noneMatch(g->g.getGoal() instanceof SwarmOrderGoal),
                        "Release did not clear the order, target, attack and slot");
                // A successful bite can naturally infect this fixture, which native hunters avoid.
                cow.removeEffect(com.codex.blacklight.registry.ModEffects.BLACKLIGHT_INFECTION);
                p.setGameMode(GameType.SPECTATOR);
            })
            .thenWaitUntil(()->h.assertTrue(u.getTarget()==cow,"Released hunter did not reacquire prey using native target AI"))
            .thenExecute(()->{cow.discard();u.discard();h.getLevel().removePlayerImmediately(p,Entity.RemovalReason.DISCARDED);})
            .thenSucceed();
    }

    private static void denied(GameTestHelper h,ServerPlayer p,Mob mob,String reason) {
        recruit(p,mob);
        h.assertTrue(!SwarmController.bound(mob)&&SwarmRoster.get(h.getLevel()).count(p.getUUID())==0,"Recruitment stole "+reason);
        mob.discard();
    }
    @GameTest(template="blackwatch_arena",timeoutTicks=60,batch="mixed_species_roster")
    public static void establishedAndNewSpeciesShareTheSameRosterWithRootedSources(GameTestHelper h){
        var p=player(h);unlock(p);p.setData(ModAttachments.EVOLUTION_MILESTONES,p.getData(ModAttachments.EVOLUTION_MILESTONES).grant(com.codex.blacklight.state.EvolutionMilestones.INFINITE));
        var types=new java.util.ArrayList<EntityType<?>>();types.addAll(List.of(ModEntities.COMMON_INFECTED.get(),ModEntities.BLACKLIGHT_HUNTER.get(),ModEntities.BLACKLIGHT_STALKER.get(),ModEntities.BLACKLIGHT_BRUTE.get(),ModEntities.BLACKLIGHT_SPITTER.get(),ModEntities.SUPREME_HUNTER.get(),ModEntities.BLACKLIGHT_HIVE.get(),ModEntities.BLACKLIGHT_HYDRA.get(),ModEntities.INFECTED_HOST.get(),ModEntities.SPINE_BEAST.get(),ModEntities.RECLAIMER.get(),ModEntities.LURKER.get(),ModEntities.RELAY_HOST.get(),ModEntities.CHOIR_ARBITER.get(),ModEntities.TRAIL_SEER.get()));
        for(var kind:com.codex.blacklight.entity.EncounterKind.values())if(kind.enabled()&&!kind.military)types.add(com.codex.blacklight.registry.EncounterEntities.CREATURES.get(kind).get());
        p.setPos(p.position().add(0,24,0));var roster=SwarmRoster.get(h.getLevel());try{for(var type:types){var m=(Mob)type.create(h.getLevel());m.setPos(p.position().add(3,0,0));m.setHealth(1);try{h.assertTrue(h.getLevel().addFreshEntity(m),"fixture could not place "+type);
            var seen=com.codex.blacklight.city.InfectedIntelligence.listen(p);h.assertTrue(seen.nodes().stream().anyMatch(n->n.id().equals(m.getUUID())),"missing observed "+type+" los="+p.hasLineOfSight(m)+" infected="+com.codex.blacklight.infection.BlacklightInfectionSystem.isInfected(m)+" alive="+m.isAlive()+" box="+m.getBoundingBox());
            recruit(p,m);h.assertTrue(p.getUUID().equals(roster.owner(m.getUUID())),"original "+type+" not recruited");
            SwarmController.handle(p,"hold",1,-1,null,List.of(m.getId()));h.assertTrue(SwarmController.order(m).getString("Order").equals("hold"),"hold original "+type);
            SwarmController.handle(p,"release",1,-1,null,List.of(m.getId()));h.assertTrue(roster.count(p.getUUID())==0,"release once");}finally{m.discard();}}}finally{p.discard();}
        System.out.println("SPECIES19 distinctActiveTypes="+types.size()+" observed=true originalClaimHoldRelease=true");h.succeed();
    }
    @GameTest(template="blackwatch_arena",timeoutTicks=40,batch="swarm_hunter_exclusions")
    public static void reservedHuntersAndSupremeAreNeverRecruitable(GameTestHelper h) {
        var p=player(h);unlock(p);
        try{
            var parasite=hunter(h);parasite.infectParasite();denied(h,p,parasite,"parasite hunter");
            var consumed=hunter(h);h.assertTrue(consumed.claim(p),"Cannot set up consumed hunter");denied(h,p,consumed,"hunter under consumption");
            var remains=hunter(h);remains.beginConsumeRemains();denied(h,p,remains,"consumed remains");
            for(String key:List.of("BlacklightGreeneOwner","EncounterOwner","BlacklightHiveGuard")){
                var scripted=hunter(h);scripted.getPersistentData().putUUID(key,UUID.randomUUID());denied(h,p,scripted,key);
            }
            var supreme=h.spawn(ModEntities.SUPREME_HUNTER.get(),8,2,6);supreme.setNoAi(false);denied(h,p,supreme,"supreme hunter");
        }finally{h.getLevel().removePlayerImmediately(p,Entity.RemovalReason.DISCARDED);}
        h.succeed();
    }
}
