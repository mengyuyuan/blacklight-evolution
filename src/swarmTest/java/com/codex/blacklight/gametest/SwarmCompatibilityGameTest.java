package com.codex.blacklight.gametest;

import com.codex.blacklight.config.InfectionEcologyConfig;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.infection.NativeInfection;
import com.codex.blacklight.config.GameplayBalanceConfig;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.registry.ModEffects;
import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.state.EvolutionMilestones;
import com.codex.blacklight.swarm.*;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class SwarmCompatibilityGameTest {
    private static void command(ServerPlayer p,String action,Mob target,List<Integer> selected) {
        SwarmController.handle(p,action,1,target.getId(),target.blockPosition(),selected);
    }
    private static boolean attached(Mob u) {
        return u.goalSelector.getAvailableGoals().stream().anyMatch(g->g.getGoal() instanceof SwarmOrderGoal);
    }
    @GameTest(template="blackwatch_arena",timeoutTicks=80,batch="swarm_compatibility")
    public static void preservedMobObeysAndReturnsToNativeAI(GameTestHelper h) {
        var level=h.getLevel(); var previous=InfectionEcologyConfig.PRESERVE.get();
        var p=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"SwarmCompatQA"));
        Runnable cleanup=()->{InfectionEcologyConfig.PRESERVE.set(previous);level.removePlayerImmediately(p,Entity.RemovalReason.DISCARDED);};
        try {
            var preserve=new ArrayList<String>(previous);preserve.addAll(List.of("minecraft:husk","minecraft:wolf","minecraft:iron_golem"));
            InfectionEcologyConfig.PRESERVE.set(preserve);
            for(int x=1;x<=10;x++)for(int z=1;z<=6;z++)for(int y=1;y<=5;y++)h.setBlock(x,y,z,y==1?Blocks.STONE:Blocks.AIR);
            p.setGameMode(GameType.SURVIVAL);p.moveTo(net.minecraft.world.phys.Vec3.atBottomCenterOf(h.absolutePos(new BlockPos(3,2,3))));level.addNewPlayer(p);
            var state=p.getData(ModAttachments.PLAYER_STATE);state.infect();state.setPrototypeMode(true);p.setData(ModAttachments.PLAYER_STATE,state);
            p.setData(ModAttachments.EVOLUTION_MILESTONES,p.getData(ModAttachments.EVOLUTION_MILESTONES).grant(EvolutionMilestones.INFINITE));
            var species=ModList.get().isLoaded("choccos_mobs")?"choccos_mobs:lion":"minecraft:husk";
            var type=BuiltInRegistries.ENTITY_TYPE.getOptional(ResourceLocation.parse(species)).orElseThrow();
            var u=(Mob)h.spawn(type,5,2,3);u.setNoAi(false);var id=u.getUUID();var brain=u.getBrain();var navigation=u.getNavigation();
            LogUtils.getLogger().info("Swarm compatibility fixture: {} ({})",species,u.getClass().getName());
            var goals=u.goalSelector.getAvailableGoals().stream().map(g->g.getGoal()).toList();
            var roster=SwarmRoster.get(level);var selected=List.of(u.getId());
            command(p,"recruit",u,List.of());h.assertTrue(!SwarmController.bound(u)&&!attached(u),"Healthy native mob must retain its own AI");
            h.assertTrue(BlacklightInfectionSystem.infect(u,null)&&NativeInfection.active(u),"Native infection failed: "+species);
            var pet=h.spawn(EntityType.WOLF,4,2,4);pet.setNoAi(false);pet.setOwnerUUID(p.getUUID());pet.setTame(true,true);
            var boss=h.spawn(EntityType.IRON_GOLEM,4,2,5);boss.setNoAi(false);
            for(Mob denied:List.of(pet,boss)){
                h.assertTrue(BlacklightInfectionSystem.infect(denied,null),"Negative fixture must really be infected: "+denied.getType());
                command(p,"recruit",denied,List.of());h.assertTrue(!SwarmController.bound(denied)&&roster.count(p.getUUID())==0,"Protected unit took a slot");
                // The rejection check is complete. A live golem can knock the pathfinding fixture out of the arena.
                denied.discard();
            }
            command(p,"recruit",u,List.of());h.assertTrue(SwarmController.bound(u)&&attached(u)&&roster.count(p.getUUID())==1,"Preserved mob not recruited");
            u.setTarget(p);h.assertTrue(u.getTarget()!=p,"Follower targeted its owner");
            var enemy=h.spawn(EntityType.COW,7,2,3);command(p,"attack",enemy,selected);h.assertTrue(u.getTarget()==enemy,"Attack did not reach original mob");
            command(p,"hold",u,selected);h.assertTrue(u.getTarget()==null,"Hold retained attack target");
            command(p,"release",u,selected);
            h.assertTrue(!SwarmController.bound(u)&&!attached(u)&&roster.count(p.getUUID())==0,"Release left order goal or occupied slot");
            h.assertTrue(level.getEntity(id)==u&&brain==u.getBrain()&&navigation==u.getNavigation()&&u.goalSelector.getAvailableGoals().stream().map(g->g.getGoal()).toList().containsAll(goals),"Release replaced original entity, brain, navigation or goals");
            u.setTarget(enemy);h.assertTrue(u.getTarget()==enemy,"Native targeting remained restricted after release");u.setTarget(null);
            command(p,"recruit",u,List.of());h.assertTrue(SwarmController.bound(u),"Re-recruit failed");
            var ground=h.absolutePos(new BlockPos(8,2,2));
            double startingDistance=u.distanceToSqr(net.minecraft.world.phys.Vec3.atBottomCenterOf(ground));
            SwarmController.handle(p,"move",1,-1,ground,selected);
            h.runAfterDelay(40,()->{
                try {
                    h.assertTrue(u.distanceToSqr(net.minecraft.world.phys.Vec3.atBottomCenterOf(ground))<startingDistance-2,
                            "Original mob failed to walk towards its movement order: "+species+" "+u.position());
                    u.removeEffect(ModEffects.BLACKLIGHT_INFECTION);
                    h.runAfterDelay(3,()->{try{h.assertTrue(!SwarmController.bound(u)&&!attached(u)&&roster.count(p.getUUID())==0,"Cured native mob retained slot or control");h.succeed();}finally{cleanup.run();}});
                } catch(RuntimeException|Error e){cleanup.run();throw e;}
            });
        } catch(RuntimeException|Error e){cleanup.run();throw e;}
    }

    @GameTest(template="blackwatch_arena",timeoutTicks=100,batch="swarm_ecology_bridge")
    public static void recruitedInfectionKeepsItsBodyUntilCommandRelease(GameTestHelper h){
        var level=h.getLevel();var previousPreserve=InfectionEcologyConfig.PRESERVE.get();
        boolean previousConversion=GameplayBalanceConfig.CONVERSION_ENABLED.get();
        var p=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"SwarmEcologyQA"));
        var roster=SwarmRoster.get(level);var tile=h.absolutePos(new BlockPos(5,1,5));
        var replacementId=new UUID[1];var original=new UUID[1];
        Runnable cleanup=()->{
            if(original[0]!=null){if(level.getEntity(original[0]) instanceof Mob body)body.discard();roster.release(original[0]);}
            if(replacementId[0]!=null&&level.getEntity(replacementId[0]) instanceof Mob body)body.discard();
            level.removePlayerImmediately(p,Entity.RemovalReason.DISCARDED);
            InfectionEcologyConfig.PRESERVE.set(previousPreserve);GameplayBalanceConfig.CONVERSION_ENABLED.set(previousConversion);
        };
        try{
            var preserved=new ArrayList<>(previousPreserve);preserved.remove("minecraft:pig");
            InfectionEcologyConfig.PRESERVE.set(preserved);GameplayBalanceConfig.CONVERSION_ENABLED.set(true);
            for(var at:BlockPos.betweenClosed(tile.offset(-5,0,-3),tile.offset(6,0,5)))level.setBlock(at,Blocks.STONE.defaultBlockState(),2);
            p.setGameMode(GameType.SURVIVAL);p.setPos(tile.above().getBottomCenter().add(-1,0,0));level.addNewPlayer(p);
            var state=p.getData(ModAttachments.PLAYER_STATE);state.infect();state.setPrototypeMode(true);p.setData(ModAttachments.PLAYER_STATE,state);
            p.setData(ModAttachments.EVOLUTION_MILESTONES,p.getData(ModAttachments.EVOLUTION_MILESTONES).grant(EvolutionMilestones.INFINITE));
            var pig=EntityType.PIG.create(level);pig.setPos(tile.above().getBottomCenter().add(2,0,0));pig.setHealth(1);
            h.assertTrue(level.addFreshEntity(pig)&&BlacklightInfectionSystem.infect(pig,null),"infected vanilla source setup");
            original[0]=pig.getUUID();pig.setData(ModAttachments.INFECTION_START,level.getGameTime()-200);
            pig.getPersistentData().putBoolean(com.codex.blacklight.infection.PopulationGuard.AMBIENT,true);
            SwarmController.handle(p,"recruit",1,pig.getId(),null,List.of());
            h.assertTrue(SwarmController.bound(pig)&&p.getUUID().equals(roster.owner(original[0])),"source claimed before conversion tick");
            pig.setNoAi(true);
            h.runAfterDelay(3,()->{
                try{
                    h.assertTrue(level.getEntity(original[0])==pig&&pig.isAlive()&&SwarmController.bound(pig)
                            &&p.getUUID().equals(roster.owner(original[0])),"ecology conversion must not orphan an actively commanded source UUID");
                    h.assertTrue(level.getEntitiesOfClass(com.codex.blacklight.entity.BlacklightInfectedHost.class,
                            new AABB(pig.blockPosition()).inflate(6)).isEmpty(),"no unregistered replacement body");
                    pig.setNoAi(false);SwarmController.handle(p,"release",1,pig.getId(),null,List.of(pig.getId()));
                    h.runAfterDelay(4,()->{
                        try{
                            var replacement=level.getEntitiesOfClass(com.codex.blacklight.entity.BlacklightInfectedHost.class,
                                    new AABB(tile).inflate(8),mob->mob.isAlive()&&mob.speciesId().equals("minecraft:pig"));
                            h.assertTrue(replacement.size()==1&&!SwarmController.bound(replacement.getFirst())
                                    &&roster.owner(original[0])==null,"ordinary ecology conversion resumes after release without retaining a dead roster slot");
                            replacementId[0]=replacement.getFirst().getUUID();
                            System.out.println("SWARM_ECOLOGY source="+original[0]+" releasedConversion=true");
                            h.succeed();
                        }finally{cleanup.run();}
                    });
                }catch(RuntimeException|Error failure){cleanup.run();throw failure;}
            });
        }catch(RuntimeException|Error failure){cleanup.run();throw failure;}
    }

    @GameTest(template="blackwatch_arena",timeoutTicks=80,batch="swarm_ecology_trim")
    public static void outbreakTrimmingPreservesOwnedAmbientBodies(GameTestHelper h){
        var level=h.getLevel();int previousTrim=com.codex.blacklight.infection.OutbreakConfig.TRIM_DISTANCE.get();
        long previousTime=level.getGameTime();var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"SwarmTrimQA"));
        var roster=SwarmRoster.get(level);var origin=h.absolutePos(new BlockPos(5,2,5));
        var controlled=ModEntities.COMMON_INFECTED.get().create(level);
        var ambient=ModEntities.COMMON_INFECTED.get().create(level);
        Runnable cleanup=()->{
            for(var mob:List.of(controlled,ambient)){if(!mob.isRemoved())mob.discard();roster.release(mob.getUUID());}
            level.removePlayerImmediately(owner,Entity.RemovalReason.DISCARDED);
            com.codex.blacklight.infection.OutbreakConfig.TRIM_DISTANCE.set(previousTrim);
            ((net.minecraft.world.level.storage.ServerLevelData)level.getLevelData()).setGameTime(previousTime);
        };
        try{
            com.codex.blacklight.infection.OutbreakConfig.TRIM_DISTANCE.set(64);
            owner.setGameMode(GameType.SURVIVAL);owner.setPos(origin.getBottomCenter());level.addNewPlayer(owner);
            var playerState=owner.getData(ModAttachments.PLAYER_STATE);playerState.infect();playerState.setPrototypeMode(true);owner.setData(ModAttachments.PLAYER_STATE,playerState);
            owner.setData(ModAttachments.EVOLUTION_MILESTONES,owner.getData(ModAttachments.EVOLUTION_MILESTONES).grant(EvolutionMilestones.INFINITE));
            controlled.setPos(origin.east().getBottomCenter());controlled.getPersistentData().putBoolean(
                    com.codex.blacklight.infection.PopulationGuard.AMBIENT,true);level.addFreshEntity(controlled);
            SwarmController.handle(owner,"recruit",1,controlled.getId(),null,List.of());
            h.assertTrue(SwarmController.bound(controlled),"real outbreak-body recruited");
            ambient.setPos(origin.east(4).getBottomCenter());ambient.getPersistentData().putBoolean(
                    com.codex.blacklight.infection.PopulationGuard.AMBIENT,true);ambient.setNoAi(true);level.addFreshEntity(ambient);
            owner.setPos(origin.east(160).getBottomCenter());
            ((net.minecraft.world.level.storage.ServerLevelData)level.getLevelData()).setGameTime(200);
            com.codex.blacklight.infection.PopulationGuard.trim(level);
            h.assertTrue(controlled.isAlive()&&SwarmController.bound(controlled)&&roster.owner(controlled.getUUID())!=null,
                    "ambient trimming keeps the original commanded UUID and roster slot");
            h.assertTrue(ambient.isRemoved(),"uncontrolled distant ambient birth still obeys the trim budget");
            System.out.println("SWARM_ECOLOGY trimOwned="+controlled.getUUID()+" ambientRemoved=true");
        }finally{cleanup.run();}
        h.succeed();
    }
}
