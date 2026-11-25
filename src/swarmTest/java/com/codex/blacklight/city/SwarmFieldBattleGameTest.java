package com.codex.blacklight.city;

import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.infection.BuildingInfectionData;
import com.codex.blacklight.infection.OutbreakData;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.state.EvolutionMilestones;
import com.codex.blacklight.swarm.SwarmController;
import com.codex.blacklight.swarm.SwarmRoster;
import com.mojang.authlib.GameProfile;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class SwarmFieldBattleGameTest {
    @GameTest(template = "blackwatch_arena", timeoutTicks = 600, batch = "swarm_field_contact")
    public static void observerLoadsBattlefieldAndSeesRealTroops(GameTestHelper h) {
        var level = h.getLevel();
        var home = h.absolutePos(new BlockPos(5, 4, 5));
        var target = new BlockPos(62408, 190, -47608);
        var chunk = new ChunkPos(target);
        var owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "absent-leader"));
        var visitor = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "visiting-player"));
        var data = MilitaryCampaignData.get(level);
        var op = new MilitaryCampaignData.Operation(UUID.randomUUID(), "test:" + UUID.randomUUID(),
                MilitaryCampaignData.Kind.COLONY, target, null, -1);
        var colony = new BuildingInfectionData.Colony(target);
        var soldier = ModEntities.BLACKWATCH_SOLDIER.get().create(level);
        var team = List.of(ModEntities.COMMON_INFECTED.get().create(level), ModEntities.COMMON_INFECTED.get().create(level));
        var roster = SwarmRoster.get(level);
        var before = OutbreakData.get(level.getServer()).save(new CompoundTag(), level.registryAccess());
        h.startSequence().thenExecute(() -> {
            owner.setGameMode(GameType.SURVIVAL);
            owner.setPos(home.getBottomCenter().add(4, 0, 0));
            level.addNewPlayer(owner);
            var state = owner.getData(ModAttachments.PLAYER_STATE);
            state.infect();
            state.setPrototypeMode(true);
            owner.setData(ModAttachments.PLAYER_STATE, state);
            owner.setData(ModAttachments.EVOLUTION_MILESTONES, new EvolutionMilestones(EvolutionMilestones.PERCENT));
            OutbreakData.get(level.getServer()).start(level.getGameTime());
            BuildingInfectionData.get(level).colonies.add(colony);
            data.base(op.base);
            op.expedition = true;
            op.members.add(soldier.getUUID());
            data.operations.put(op.id, op);
            data.survey.noteSite(owner.getUUID(),op.id);
            int index = 0;
            for (var unit : team) {
                unit.setPos(home.getBottomCenter().add(index++, 0, 0));
                unit.setCustomName(Component.literal("Scout " + index));
                unit.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.WOODEN_SHOVEL));
                var order = new CompoundTag();
                order.putUUID("Owner", owner.getUUID());
                order.putInt("Group", 3);
                order.putString("Order", "hold");
                order.putLong("Pos", home.asLong());
                unit.getPersistentData().put("BlacklightSwarm", order);
                h.assertTrue(roster.claim(unit.getUUID(), owner.getUUID(), 24) && level.addFreshEntity(unit),
                        "fixture recruited two original bodies");
            }
            h.assertTrue(SwarmCampaignSystem.dispatch(owner, 3, op.id) == 2, "dispatch to unloaded destination");
            SwarmCampaignSystem.tick(level);
            h.assertTrue(level.getChunkSource().getChunkNow(chunk.x, chunk.z) == null
                    && data.sorties.get(op.id).lastStep != Long.MIN_VALUE, "remote march ran without loading the target");
            // Only this test loads the remote terrain, emulating another player's arrival.
            level.setChunkForced(chunk.x, chunk.z, true);
            level.getChunk(chunk.x, chunk.z);
            level.setBlockAndUpdate(target, com.codex.blacklight.registry.ModBlocks.BUILDING_CORE.get().defaultBlockState());
        }).thenWaitUntil(() -> h.assertTrue(SwarmCampaignSystem.returnPositionLoaded(level, target), "wait for live target chunk"))
          .thenExecute(() -> {
            var savedBlocks = new java.util.LinkedHashMap<BlockPos, net.minecraft.world.level.block.state.BlockState>();
            for (var at : List.of(target, target.below(), target.east(2).below(), target.east(3).below(), target.west(3).below()))
                savedBlocks.put(at, level.getBlockState(at));
            try {
                level.setBlockAndUpdate(target.below(), Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(target, com.codex.blacklight.registry.ModBlocks.BUILDING_CORE.get().defaultBlockState());
                level.setBlockAndUpdate(target.east(3).below(), Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(target.east(2).below(), Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(target.west(3).below(), Blocks.AIR.defaultBlockState());
                soldier.setPos(target.east(2).getBottomCenter());
                h.assertTrue(level.addFreshEntity(soldier), "real expedition soldier loaded at target");
                visitor.setGameMode(GameType.SPECTATOR);
                visitor.setPos(target.north(4).getBottomCenter());
                level.addNewPlayer(visitor);
                var marching = data.sorties.get(op.id);
                h.assertTrue(marching != null && marching.result == SwarmSortie.Result.ACTIVE,
                        "remote order survived loading: " + (marching == null ? "gone" : marching.result)
                                + ", army=" + op.phase + ", colony dead=" + colony.dead);
                marching.remaining = 140;
                marching.lastStep = level.getGameTime() - 20;
                SwarmCampaignSystem.tick(level);
                SwarmCampaignSystem.tick(level);
                h.assertTrue(marching.remaining == 120 && op.fieldSwarm.isEmpty() && marching.bodies.size() == 2,
                        "visible destination must still spend travel time once per world clock");
                // Skip the already-verified march to the first eligible contact second.
                marching.remaining = 100;
                marching.lastStep = level.getGameTime() - 20;
                SwarmCampaignSystem.tick(level);
                h.assertTrue(op.fieldSwarm.size() == 1 && marching.bodies.size() == 1,
                        "expected one safe placement: field=" + op.fieldSwarm.size() + ", pending=" + marching.bodies.size()
                                + ", result=" + marching.result + ", observed=" + SwarmFieldBattle.observed(level,target)
                                + ", army=" + op.phase + ", colony dead=" + colony.dead
                                + ", east ticking=" + SwarmCampaignSystem.returnPositionLoaded(level,target.east(3))
                                + ", visitor distance=" + visitor.distanceToSqr(target.getCenter()));
                var firstId = op.fieldSwarm.iterator().next();
                var first = (BlacklightCommonInfected)level.getEntity(firstId);
                h.assertTrue(first != null && first.getTarget() == soldier && SwarmController.permits(first, soldier)
                        && !SwarmController.permits(first, visitor) && first.distanceToSqr(owner) > 48*48,
                        "visitor sees local fighting despite a distant owner");
                h.assertTrue(first.doHurtTarget(soldier), "the real target accepted a physical hit");
                var saved = MilitaryCampaignData.load(data.save(new CompoundTag(), level.registryAccess()), level.registryAccess());
                level.getDataStorage().set("blacklight_military_campaign", saved);
                h.assertTrue(saved.operations.get(op.id).fieldSwarm.contains(firstId)
                        && !saved.sorties.get(op.id).bodies.containsKey(firstId), "reload keeps field and pending identities disjoint");
                level.setBlockAndUpdate(target.west(3).below(), Blocks.STONE.defaultBlockState());
                SwarmCampaignSystem.tick(level);
                SwarmCampaignSystem.tick(level);
                for (var original : team) {
                    var live = level.getEntity(original.getUUID());
                    h.assertTrue(live instanceof BlacklightCommonInfected mob && mob.blockPosition().distSqr(target) < 100
                            && mob.getMainHandItem().is(Items.WOODEN_SHOVEL)
                            && mob.getCustomName().equals(original.getCustomName()) && SwarmController.groupOf(mob) == 3,
                            "same named and equipped UUID participates at the battlefield");
                }
                h.assertTrue(saved.operations.get(op.id).fieldSwarm.size() == 2 && !saved.sorties.containsKey(op.id)
                        && roster.count(owner.getUUID()) == 2 && SwarmCampaignSystem.recall(owner, 3) == 0,
                        "repeat processing and home recall cannot duplicate fielded members");
                saved.operations.get(op.id).phase = MilitaryCampaignData.Phase.RETURN;
                SwarmController.updateAttack(first);
                h.assertTrue(first.getTarget() == null && "hold".equals(first.getPersistentData().getCompound("BlacklightSwarm").getString("Order")),
                        "military withdrawal ends the field attack in place");
            } finally {
                for (var unit : team) {
                    if (level.getEntity(unit.getUUID()) instanceof BlacklightCommonInfected mob) mob.discard();
                    roster.release(unit.getUUID());
                }
                soldier.discard();
                owner.discard();
                visitor.discard();
                var current = MilitaryCampaignData.get(level);
                current.operations.remove(op.id);
                current.sorties.remove(op.id);
                current.bases.remove(op.base);
                current.setDirty();
                BuildingInfectionData.get(level).colonies.remove(colony);
                var outbreak = OutbreakData.load(before, level.registryAccess());
                level.getServer().overworld().getDataStorage().set("blacklight_outbreak", outbreak);
                outbreak.setDirty();
                savedBlocks.forEach(level::setBlockAndUpdate);
                level.setChunkForced(chunk.x, chunk.z, false);
            }
        }).thenSucceed();
    }
}
