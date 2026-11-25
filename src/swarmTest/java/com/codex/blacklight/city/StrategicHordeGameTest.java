package com.codex.blacklight.city;

import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.infection.BuildingInfectionData;
import com.codex.blacklight.infection.ColonySupply;
import com.codex.blacklight.infection.OutbreakData;
import com.codex.blacklight.infection.OutbreakRules;
import com.codex.blacklight.network.SwarmCampaignRequestPayload;
import com.codex.blacklight.network.SwarmCampaignRequestPayload.Action;
import com.codex.blacklight.network.SwarmCampaignStatePayload;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.registry.ModBlocks;
import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.state.EvolutionMilestones;
import com.codex.blacklight.swarm.SwarmUnits;
import com.mojang.authlib.GameProfile;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;

@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class StrategicHordeGameTest {
    @GameTest(template="blackwatch_arena",batch="mixed_field_chain",timeoutTicks=350)
    public static void strategicArbiterLeadsAnActualSpecialistOnTheSameMission(GameTestHelper test){
        var level=test.getLevel();var at=test.absolutePos(new BlockPos(5,18,5));
        var data=MilitaryCampaignData.get(level);var id=UUID.randomUUID();var army=new StrategicHorde();
        data.hordes.put(id,army);army.ready=2;army.brood.ready[HordeBrood.Kind.ARBITER.ordinal()]=1;army.brood.ready[HordeBrood.Kind.SPINE.ordinal()]=1;
        army.dispatch(UUID.randomUUID(),2,0);army.rally=at;
        for(var pos:BlockPos.betweenClosed(at.offset(-12,-1,-12),at.offset(12,2,12)))level.setBlockAndUpdate(pos,pos.getY()<at.getY()?Blocks.STONE.defaultBlockState():Blocks.AIR.defaultBlockState());
        test.startSequence().thenWaitUntil(()->{
            army.lastStep=level.getGameTime();
            StrategicHordeSystem.deploy(level,data,id,army,at);
            test.assertTrue(army.field.size()==2,"actual field slots available for mixed wing");
        }).thenExecute(()->{
            var arbiter=(com.codex.blacklight.entity.ChoirMind)level.getEntity(army.brood.field.entrySet().stream().filter(e->e.getValue()==HordeBrood.Kind.ARBITER).findFirst().orElseThrow().getKey());
            var spine=(com.codex.blacklight.entity.SpineBeast)level.getEntity(army.brood.field.entrySet().stream().filter(e->e.getValue()==HordeBrood.Kind.SPINE).findFirst().orElseThrow().getKey());
            var soldier=ModEntities.MILITARY_SOLDIER.get().create(level);soldier.setPos(at.south(6).getBottomCenter());level.addFreshEntity(soldier);
            try{
                test.assertTrue(id.equals(StrategicHordeSystem.fieldLeader(arbiter))&&arbiter.getUUID().equals(StrategicHordeSystem.fieldLeader(spine)),"owner to arbiter to specialist");
                test.assertTrue(!SwarmUnits.isEligible(spine)&&spine.validTarget(soldier),"mission body remains unavailable for double recruitment");
                arbiter.setTarget(soldier);arbiter.tickCount=20;StrategicHordeSystem.direct(arbiter);
                test.assertTrue(spine.getTarget()==soldier,"field officer transferred its observed target");
                arbiter.discard();
                test.assertTrue(army.losses==1&&army.brood.count(HordeBrood.Kind.ARBITER)==0&&id.equals(StrategicHordeSystem.fieldLeader(spine)),"lost commander is debited once; surviving member returns to wing orders");
                var disk=StrategicHorde.load(army.save());test.assertTrue(disk.brood.field.get(spine.getUUID())==HordeBrood.Kind.SPINE&&disk.living()==1,"saved original survivor and role");
                System.out.println("BROOD32 owner="+id+" fieldCaptain="+arbiter.getUUID()+" member="+spine.getUUID()+" commandTransferred=true");
            }finally{if(!arbiter.isRemoved())arbiter.discard();spine.discard();soldier.discard();data.hordes.remove(id);}
        }).thenSucceed();
    }
    private static SwarmCampaignStatePayload control(ServerPlayer player, Action action, UUID operation) {
        return SwarmCampaignSystem.control(player, new SwarmCampaignRequestPayload(action, 1, operation));
    }

    @GameTest(template="blackwatch_arena",batch="two_local_signals34",timeoutTicks=360)
    public static void blockingOneWingKeepsTheOtherWingAndItsFinalReportIntact(GameTestHelper t){
        var l=t.getLevel();var at=t.absolutePos(new BlockPos(6,52,6));var d=MilitaryCampaignData.get(l);
        var p=FakePlayerFactory.get(l,new GameProfile(UUID.randomUUID(),"Signal34"));p.setGameMode(GameType.SPECTATOR);p.setPos(at.above(7).getBottomCenter());l.addNewPlayer(p);
        for(var pos:BlockPos.betweenClosed(at.offset(-11,-1,-11),at.offset(11,4,11)))l.setBlock(pos,pos.getY()<at.getY()?Blocks.STONE.defaultBlockState():Blocks.AIR.defaultBlockState(),2);
        var a=new StrategicHorde();d.hordes.put(p.getUUID(),a);a.ready=4;a.brood.ready[HordeBrood.Kind.ARBITER.ordinal()]=a.brood.ready[HordeBrood.Kind.SPINE.ordinal()]=2;
        var first=a.send(UUID.randomUUID(),2,0);var second=a.send(UUID.randomUUID(),2,0);first.rally=first.orderedAt=at.north(4);second.rally=second.orderedAt=at.south(4);
        t.startSequence().thenWaitUntil(()->{
            for(var w:a.wings()){w.lastStep=l.getGameTime();StrategicHordeSystem.deploy(l,d,p.getUUID(),w,w.rally);}
            t.assertTrue(first.field.size()==2&&second.field.size()==2,"four distinct physical bodies");
          }).thenExecute(()->{
            var groups=List.of(first,second);var captains=new java.util.ArrayList<com.codex.blacklight.entity.ChoirMind>();var spines=new java.util.ArrayList<com.codex.blacklight.entity.SpineBeast>();
            for(int i=0;i<2;i++){var w=groups.get(i);var c=(com.codex.blacklight.entity.ChoirMind)l.getEntity(w.captain);
                var s=(com.codex.blacklight.entity.SpineBeast)l.getEntity(w.brood.field.entrySet().stream().filter(e->e.getValue()==HordeBrood.Kind.SPINE).findFirst().orElseThrow().getKey());
                c.setPos(w.rally.west(3).getBottomCenter());s.setPos(w.rally.east(3).getBottomCenter());captains.add(c);spines.add(s);
                t.assertTrue(c.getUUID().equals(StrategicHordeSystem.fieldLeader(s)),"each member assigned to its own captain");}
            var screen=first.rally;for(var block:BlockPos.betweenClosed(screen.north().below(),screen.south().above(4)))l.setBlockAndUpdate(block,Blocks.BRICKS.defaultBlockState());
            t.assertTrue(StrategicHordeSystem.fieldLeader(spines.get(0))==null&&captains.get(1).getUUID().equals(StrategicHordeSystem.fieldLeader(spines.get(1))),"one brick wall cuts exactly one wing");
            var disk=StrategicHorde.load(a.save());t.assertTrue(disk.ordered(first.operation).squads.get(spines.get(0).getUUID()).equals(captains.get(0).getUUID())&&disk.ordered(second.operation).sortieId.equals(second.sortieId),"reload retains the two assignments while the link is cut");
            for(var block:BlockPos.betweenClosed(screen.north(),screen.south().above(4)))l.setBlockAndUpdate(block,Blocks.AIR.defaultBlockState());
            t.assertTrue(captains.get(0).getUUID().equals(StrategicHordeSystem.fieldLeader(spines.get(0))),"reconnects to the same captain");
            second.withdraw();spines.get(1).discard();a.collect();t.assertTrue(a.archive.isEmpty()&&second.returningRoll!=null,"no final report until last body returns");
            var last=captains.get(1);t.assertTrue(second.returnField(last.getUUID(),false),"last living body returned");last.remove(Entity.RemovalReason.UNLOADED_WITH_PLAYER);a.collect();
            var report=a.archive.getFirst();t.assertTrue(a.archive.size()==1&&report.assignment().equals(second.sortieId)&&report.ranks()==1&&report.lost()==1&&report.fallen().get(HordeBrood.Kind.SPINE.ordinal())==1&&a.living()+a.losses==4&&first.field.size()==2,"one final report for original sortie and casualty");
            System.out.println("SIGNAL34 blocked="+first.sortieId+" uninterrupted="+second.sortieId+" recovered="+captains.get(0).getUUID()+" archive=1 survivor=1 spineLost=1");
            captains.get(0).discard();spines.get(0).discard();d.hordes.remove(p.getUUID());p.discard();
          }).thenSucceed();
    }

    @GameTest(template = "blackwatch_arena", batch = "strategic_horde_remote")
    public static void offscreenArmyWithdrawsOnceAndReportsBothSides(GameTestHelper test) {
        var level = test.getLevel();
        var server = level.getServer();
        var data = MilitaryCampaignData.get(level);
        var staging = test.absolutePos(new BlockPos(5, 3, 5));
        var target = staging.offset(100_000, 0, -100_000);
        var colony = new BuildingInfectionData.Colony(target);
        var op = new MilitaryCampaignData.Operation(UUID.randomUUID(), "horde-remote:" + UUID.randomUUID(),
                MilitaryCampaignData.Kind.COLONY, target, null, -1);
        var owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "HordeRemote"));
        var army = new StrategicHorde();
        var stock = new ColonySupply();
        stock.receive(2400);
        army.provision(stock, 12);
        var spawnRule = level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING);
        var before = OutbreakData.get(server).save(new CompoundTag(), level.registryAccess());
        boolean spawning = spawnRule.get();
        try {
            spawnRule.set(true, server);
            OutbreakData.get(server).start(level.getGameTime());
            owner.setGameMode(GameType.SURVIVAL);
            owner.setPos(staging.getBottomCenter());
            level.addNewPlayer(owner);
            var state = owner.getData(ModAttachments.PLAYER_STATE);
            state.infect();
            state.setPrototypeMode(true);
            owner.setData(ModAttachments.PLAYER_STATE, state);
            owner.setData(ModAttachments.EVOLUTION_MILESTONES, new EvolutionMilestones(EvolutionMilestones.INFINITE));
            BuildingInfectionData.get(level).colonies.add(colony);
            data.base(op.base);
            op.expedition = true;
            data.operations.put(op.id, op);
            data.survey.noteSite(owner.getUUID(),op.id);
            data.hordes.put(owner.getUUID(), army);
            for (int i = 0; i < 8; i++) {
                var soldier = ModEntities.BLACKWATCH_SOLDIER.get().create(level);
                soldier.setPos(staging.getBottomCenter().add(i, 0, 0));
                test.assertTrue(level.addFreshEntity(soldier), "operation's soldier exists");
                if (i < 4) op.members.add(soldier.getUUID()); else op.formation.addReserve(op, soldier.getUUID());
                soldier.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            }
            test.assertTrue(control(owner, Action.HORDE_MARCH, op.id).affected() == 200 && army.travel == 1200,
                    "player chose a distant real operation");
            for (int step = 0; step < 70; step++) {
                army.lastStep = Long.MIN_VALUE;
                StrategicHordeSystem.step(level, data);
                int marching = army.marching;
                StrategicHordeSystem.step(level, data);
                test.assertTrue(army.marching == marching, "same game time cannot resolve casualties twice");
            }
            var summary = control(owner, Action.REFRESH, null).horde();
            test.assertTrue(op.phase == MilitaryCampaignData.Phase.RETURN && op.result.equals("STRATEGIC_HORDE_REPELLED")
                    && op.lost.isEmpty() && summary.lastRetreat() == 8 && summary.lastBattleLoss() == 20,
                    "eight actual soldiers disengage; their bodies are not killed offscreen");
            test.assertTrue(summary.ready() == 180 && summary.marching() == 0 && summary.losses() == 20 && summary.field() == 0
                    && level.getChunkSource().getChunkNow(target.getX() >> 4, target.getZ() >> 4) == null,
                    "remote survivors return, no combatants or chunks were created at the target");
            test.succeed();
        } finally {
            data.hordes.remove(owner.getUUID());
            data.operations.remove(op.id);
            data.bases.remove(op.base);
            data.setDirty();
            BuildingInfectionData.get(level).colonies.remove(colony);
            owner.discard();
            spawnRule.set(spawning, server);
            var restored = OutbreakData.load(before, level.registryAccess());
            server.overworld().getDataStorage().set("blacklight_outbreak", restored);
            restored.setDirty();
        }
    }

    @GameTest(template = "blackwatch_arena", batch = "strategic_horde",timeoutTicks=240)
    public static void paidHatcheryAndMillionScenarioShareThePlayableField(GameTestHelper test) {
        var level = test.getLevel();
        var server = level.getServer();
        var data = MilitaryCampaignData.get(level);
        var at = test.absolutePos(new BlockPos(6, 3, 6));
        var core = at.offset(1, 0, 2);
        var operation = new MilitaryCampaignData.Operation(UUID.randomUUID(), "horde-test:" + UUID.randomUUID(),
                MilitaryCampaignData.Kind.COLONY, core, null, -1);
        var owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "HordeScenario"));
        var survivor = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "HordeSurvivor"));
        var soldier = ModEntities.BLACKWATCH_SOLDIER.get().create(level);
        var spawnRule = level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING);
        boolean previouslySpawning = spawnRule.get(), claimed = data.strategicScenarioUsed;
        var before = OutbreakData.get(server).save(new CompoundTag(), level.registryAccess());
        Runnable close=()->{
            for(var person:List.of(owner,survivor)){var h=data.hordes.remove(person.getUUID());if(h!=null)
                for(var id:List.copyOf(h.field))if(level.getEntity(id)!=null)level.getEntity(id).discard();}
            data.operations.remove(operation.id);data.bases.remove(operation.base);data.strategicScenarioUsed=claimed;data.setDirty();
            BuildingInfectionData.get(level).colonies.removeIf(c->c.origin.equals(core));soldier.discard();owner.discard();survivor.discard();
            spawnRule.set(previouslySpawning,server);var restored=OutbreakData.load(before,level.registryAccess());
            server.overworld().getDataStorage().set("blacklight_outbreak",restored);restored.setDirty();
        };
        try {
            spawnRule.set(true, server);
            data.strategicScenarioUsed = false;
            level.setBlockAndUpdate(core, ModBlocks.BUILDING_CORE.get().defaultBlockState());
            var colony = BuildingInfectionData.get(level).colonies.stream().filter(c -> core.equals(c.origin) && !c.dead)
                    .findFirst().orElseThrow();
            owner.setGameMode(GameType.CREATIVE);
            survivor.setGameMode(GameType.SURVIVAL);
            owner.setPos(at.getBottomCenter());
            survivor.setPos(at.getBottomCenter().add(1,0,0));
            level.addNewPlayer(owner);
            level.addNewPlayer(survivor);
            test.assertTrue(StrategicHordeSystem.startScenario(survivor) == 0, "survival cannot claim the scenario");
            server.getCommands().performPrefixedCommand(owner.createCommandSourceStack().withPermission(2),
                    "blacklight swarmcampaign scenario_million");
            var army = data.hordes.get(owner.getUUID());
            test.assertTrue(army != null && army.ready == 1_000_000 && army.field.isEmpty(), "one real strategic million, zero physical entities");
            test.assertTrue(StrategicHordeSystem.startScenario(owner) == 0, "no repeat grant");
            var playerState = survivor.getData(ModAttachments.PLAYER_STATE);
            playerState.infect();
            playerState.setPrototypeMode(true);
            survivor.setData(ModAttachments.PLAYER_STATE, playerState);
            survivor.setData(ModAttachments.EVOLUTION_MILESTONES, new EvolutionMilestones(EvolutionMilestones.INFINITE));
            int cost = ColonySupply.broodCost(OutbreakRules.Tier.FRESH);
            colony.supply.receive(2 * cost);
            var linked = control(survivor, Action.HORDE_LINK, null);
            test.assertTrue(linked.affected() == 1 && linked.horde().ready() == 2 && linked.horde().hatch().equals(core)
                    && colony.supply.reserve() == 0, "survival hatch debit: action=" + linked.affected() + " snapshot=" + linked.horde()
                    + " remaining=" + colony.supply.reserve() + " unlocked=" + linked.unlocked() + " enabled=" + linked.battleEnabled()
                    + " core=" + level.getBlockState(core) + " ticking=" + level.isPositionEntityTicking(core)
                    + " mouth=" + com.codex.blacklight.infection.ColonyNutrients.resolve(level, core) + " player=" + survivor.blockPosition());
            test.assertTrue(control(survivor, Action.HORDE_LINK, null).horde().ready() == 2, "empty source cannot duplicate births");
            control(survivor, Action.HORDE_UNLINK, null);
            var march = control(owner, Action.HORDE_RALLY, null);
            test.assertTrue(march.affected() == 1_000_000 && march.horde().marching() == 1_000_000, "same panel musters the entire army");
            for (int x = -5; x <= 5; x++) for (int z = -5; z <= 5; z++) {
                var pos = at.offset(x, 0, z);
                if (pos.equals(core)) continue;
                level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(pos.above(), Blocks.AIR.defaultBlockState());
            }
            test.assertTrue(SwarmFieldBattle.observed(level, at), "players observe the loaded assembly point");
            StrategicHordeSystem.step(level, data);
            int fieldLimit = MilitaryCampaignConfig.STRATEGIC_BATTLEFIELD_LIMIT.get();
            try {
                MilitaryCampaignConfig.STRATEGIC_BATTLEFIELD_LIMIT.set(0);
                test.assertTrue(StrategicHordeSystem.deploy(level, data, owner.getUUID(), army, at) == 0
                        && army.field.isEmpty() && army.marching == 1_000_000, "disabled field budget consumes no ranks");
            } finally { MilitaryCampaignConfig.STRATEGIC_BATTLEFIELD_LIMIT.set(fieldLimit); }
            test.startSequence().thenWaitUntil(()->{
                if(army.field.size()<2)StrategicHordeSystem.deploy(level,data,owner.getUUID(),army,at);
                test.assertTrue(army.field.size()>=2,"wait for a genuinely available admission tick");
            }).thenExecute(()->{
            int joined=army.field.size();
            test.assertTrue(joined >= 2 && joined <= StrategicHorde.BATCH && army.living() == 1_000_000,
                    "one bounded batch physically joins without multiplying the army");
            var ids = List.copyOf(army.field);
            var injured = (BlacklightCommonInfected)level.getEntity(ids.get(0));
            var casualty = (BlacklightCommonInfected)level.getEntity(ids.get(1));
            soldier.setPos(at.getBottomCenter().add(4,0,4));
            test.assertTrue(level.addFreshEntity(soldier) && injured.validTarget(soldier)
                    && !injured.validTarget(survivor) && !SwarmUnits.isEligible(injured), "ranks engage military and cannot enter personal reserve");
            test.assertTrue(injured.strategicOrder() != null && injured.strategicOrder() == casualty.strategicOrder(),
                    "squadmates share one resolved order");
            var box = injured.getBoundingBox().inflate(32, 4, 32);
            int livingCandidates = level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, box).size();
            int militaryCandidates = level.getEntitiesOfClass(com.codex.blacklight.entity.MilitarySoldier.class, box).size();
            test.assertTrue(militaryCandidates > 0 && militaryCandidates < livingCandidates,
                    "military-only target search preserves eligible soldiers and skips other living entities");
            System.out.println("[strategic-horde] Real target candidates at equal bounds: living=" + livingCandidates
                    + " military=" + militaryCandidates + " sharedFieldOrder=true");
            test.assertTrue(NeoForge.EVENT_BUS.post(new EntityTravelToDimensionEvent(injured, net.minecraft.world.level.Level.NETHER)).isCanceled(),
                    "cross-dimension travel cannot orphan a strategic field body");
            injured.setHealth(injured.getMaxHealth() / 2);
            var chunkBody = new CompoundTag();
            test.assertTrue(injured.save(chunkBody), "chunk owns the injured body and persists its mission identity");
            injured.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            casualty.kill();
            for (int i = 0; i < 24 && !casualty.isRemoved(); i++) casualty.tick();
            test.assertTrue(army.losses == 1 && army.living() == 999_999, "physical death charged once");
            test.assertTrue(control(survivor, Action.HORDE_RECALL, march.horde().mission()).affected() == 0, "cannot recall another owner's ranks");
            var withdrawn = control(owner, Action.HORDE_RECALL, march.horde().mission());
            test.assertTrue(withdrawn.affected() == 1 && withdrawn.horde().marching() == 0 && withdrawn.horde().field() == joined - 1,
                    "recall transfers only the ranks still in the strategic ledger");
            // A second distinct strategy step must reclaim active, physically present survivors.
            army.lastStep = Long.MIN_VALUE;
            StrategicHordeSystem.step(level, data);
            test.assertTrue(army.field.equals(java.util.Set.of(injured.getUUID())) && army.wounded == 0,
                    "an unloaded survivor stays charged to the field until its chunk actually returns");
            var restoredUnit = EntityType.create(chunkBody, level).orElseThrow();
            test.assertTrue(level.addFreshEntity(restoredUnit) && restoredUnit.getUUID().equals(injured.getUUID()),
                    "the original chunk-owned identity rejoins after withdrawal");
            army.lastStep = Long.MIN_VALUE;
            StrategicHordeSystem.step(level, data);
            var disk = MilitaryCampaignData.load(data.save(new CompoundTag(), level.registryAccess()), level.registryAccess());
            var after = disk.hordes.get(owner.getUUID());
            test.assertTrue(disk.strategicScenarioUsed && after.living() == 999_999 && after.ready == 999_998 && after.wounded == 1
                    && after.losses == 1 && after.field.isEmpty() && level.getEntity(injured.getUUID()) == null,
                    "world roundtrip preserves receipt, wounded, dead and all remaining ranks");
            operation.expedition = true;
            operation.members.add(soldier.getUUID());
            data.base(operation.base);
            data.operations.put(operation.id, operation);
            var deployment = control(survivor, Action.HORDE_VANGUARD, operation.id);
            test.assertTrue(deployment.affected() == 2 && !SwarmCampaignSystem.available(data, operation),
                    "ordinary player commits two paid births to an existing military operation");
            var reinforcements = data.hordes.get(survivor.getUUID());
            for (int i = 0; i < 10; i++) {
                reinforcements.lastStep = Long.MIN_VALUE;
                StrategicHordeSystem.step(level, data);
            }
            }).thenWaitUntil(()->{
                var reinforcements=data.hordes.get(survivor.getUUID());
                if(reinforcements.field.size()<2)StrategicHordeSystem.deploy(level,data,survivor.getUUID(),reinforcements,core);
                test.assertTrue(reinforcements.field.size()==2,"paid vanguard arrives physically at the operation's actual objective");
            }).thenExecute(()->{
            var reinforcements=data.hordes.get(survivor.getUUID());
            test.assertTrue(reinforcements.field.stream().map(level::getEntity).map(BlacklightCommonInfected.class::cast)
                    .anyMatch(m -> m.getTarget() == soldier), "vanguard acquires the operation's physical military soldier");
            close.run();test.succeed();});
        }catch(RuntimeException|AssertionError ex){close.run();throw ex;}
    }
}
