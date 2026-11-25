package com.codex.blacklight.city;

import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.infection.BuildingInfectionData;
import com.codex.blacklight.infection.OutbreakData;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.state.EvolutionMilestones;
import com.codex.blacklight.swarm.SwarmRoster;
import com.mojang.authlib.GameProfile;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class SwarmCampaignGameTest {
    @GameTest(template = "blackwatch_arena", timeoutTicks = 160, batch = "swarm_remote")
    public static void finiteSortieReturnsTheOriginalBody(GameTestHelper helper) {
        var level = helper.getLevel();
        var home = helper.absolutePos(new BlockPos(5, 4, 5));
        var far = home.offset(100000, 0, -100000);
        var owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "swarm-owner"));
        var other = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "swarm-other"));
        var roster = SwarmRoster.get(level);
        var data = MilitaryCampaignData.get(level);
        var colonies = BuildingInfectionData.get(level);
        var colony = new BuildingInfectionData.Colony(far);
        var unit = ModEntities.COMMON_INFECTED.get().create(level);
        var soldier = ModEntities.BLACKWATCH_SOLDIER.get().create(level);
        var op = new MilitaryCampaignData.Operation(UUID.randomUUID(), "test:" + UUID.randomUUID(),
                MilitaryCampaignData.Kind.COLONY, far, null, -1);
        var outbreak = OutbreakData.get(level.getServer());
        var before = outbreak.save(new CompoundTag(), level.registryAccess());
        try {
            level.setBlockAndUpdate(home.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(home, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(home.above(), Blocks.AIR.defaultBlockState());
            owner.setGameMode(GameType.SURVIVAL);
            owner.setPos(home.getBottomCenter().add(2, 0, 0));
            level.addNewPlayer(owner);
            var state = owner.getData(ModAttachments.PLAYER_STATE);
            state.infect();
            state.setPrototypeMode(true);
            owner.setData(ModAttachments.PLAYER_STATE, state);
            owner.setData(ModAttachments.EVOLUTION_MILESTONES, new EvolutionMilestones(EvolutionMilestones.PERCENT));
            outbreak.start(level.getGameTime());
            colonies.colonies.add(colony);
            op.expedition = true;
            op.members.add(soldier.getUUID());
            data.base(op.base);
            data.operations.put(op.id, op);
            data.survey.noteSite(owner.getUUID(),op.id);
            soldier.setPos(home.getBottomCenter().add(5, 0, 0));
            helper.assertTrue(level.addFreshEntity(soldier), "fixture soldier joined");
            unit.setPos(home.getBottomCenter());
            unit.setCustomName(Component.literal("Scout"));
            unit.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.WOODEN_SHOVEL));
            var order = new CompoundTag();
            order.putUUID("Owner", owner.getUUID());
            order.putInt("Group", 2);
            order.putString("Order", "hold");
            order.putLong("Pos", home.asLong());
            unit.getPersistentData().put("BlacklightSwarm", order);
            helper.assertTrue(roster.claim(unit.getUUID(), owner.getUUID(), 24) && level.addFreshEntity(unit),
                    "one real roster member joined");
            level.getServer().getCommands().performPrefixedCommand(owner.createCommandSourceStack(),
                    "blacklight swarmcampaign dispatch 2 " + op.id);
            helper.assertTrue(data.sorties.containsKey(op.id) && data.sorties.get(op.id).bodies.size() == 1,
                    "the registered dispatch command sent one original body");
            helper.assertTrue(level.getEntity(unit.getUUID()) == null && roster.count(owner.getUUID()) == 1,
                    "away body is absent and still occupies its original slot");
            helper.assertTrue(SwarmCampaignSystem.dispatch(owner, 2, op.id) == 0 && SwarmCampaignSystem.recall(other, 2) == 0,
                    "no duplicate dispatch or foreign recall");
            var sortie = data.sorties.get(op.id);
            sortie.remaining = 20;
            SwarmCampaignSystem.tick(level);
            helper.assertTrue(sortie.remaining == 20, "a loaded enemy pauses the abstract encounter");
            soldier.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            SwarmCampaignSystem.tick(level);
            SwarmCampaignSystem.tick(level);
            helper.assertTrue(sortie.result == SwarmSortie.Result.REPELLED_ARMY && level.getEntity(unit.getUUID()) == null,
                    "victorious expedition holds the unloaded objective without creating a second body");
            SwarmCampaignSystem.recall(owner, 2);
            var returned = level.getEntity(unit.getUUID());
            helper.assertTrue(returned instanceof BlacklightCommonInfected mob && mob.getCustomName() != null
                    && mob.getCustomName().getString().equals("Scout") && mob.getMainHandItem().is(Items.WOODEN_SHOVEL)
                    && mob.getPersistentData().getCompound("BlacklightSwarm").getInt("Group") == 2,
                    "returned body retains UUID, equipment, name and group");
            helper.assertTrue(op.phase == MilitaryCampaignData.Phase.RETURN && op.swarmEngaged
                    && !data.sorties.containsKey(op.id) && roster.count(owner.getUUID()) == 1, "one battle and one return");
            helper.assertTrue(level.getChunkSource().getChunkNow(far.getX() >> 4, far.getZ() >> 4) == null,
                    "the remote target remained unloaded");
            helper.succeed();
        } finally {
            if (level.getEntity(unit.getUUID()) instanceof BlacklightCommonInfected alive) alive.discard();
            roster.release(unit.getUUID());
            if (!soldier.isRemoved()) soldier.discard();
            if (!owner.isRemoved()) owner.discard();
            data.operations.remove(op.id);
            data.sorties.remove(op.id);
            data.bases.remove(op.base);
            data.setDirty();
            colonies.colonies.remove(colony);
            var saved = OutbreakData.load(before, level.registryAccess());
            level.getServer().overworld().getDataStorage().set("blacklight_outbreak", saved);
            saved.setDirty();
        }
    }
}
