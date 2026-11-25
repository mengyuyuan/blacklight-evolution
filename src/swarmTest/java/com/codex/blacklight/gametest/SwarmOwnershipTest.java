package com.codex.blacklight.gametest;

import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.network.SwarmStatePayload.Member;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.state.EvolutionMilestones;
import com.codex.blacklight.swarm.SwarmController;
import com.codex.blacklight.swarm.SwarmRoster;
import com.mojang.authlib.GameProfile;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class SwarmOwnershipTest {
    @GameTest(template = "blackwatch_arena", timeoutTicks = 40, batch = "swarm_ownership")
    public static void twoCommandersKeepSeparateSquadsAcrossReload(GameTestHelper helper) {
        var level = helper.getLevel();
        for (var pos : BlockPos.betweenClosed(new BlockPos(2, 1, 2), new BlockPos(8, 5, 6))) {
            helper.setBlock(pos, pos.getY() == 1 ? Blocks.STONE : Blocks.AIR);
        }
        var first = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "SwarmOwnerA"));
        var second = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "SwarmOwnerB"));
        var roster = SwarmRoster.get(level);
        try {
            join(helper, first, 3);
            join(helper, second, 7);
            var scout = spawn(helper, 4);
            var guard = spawn(helper, 5);
            var rival = spawn(helper, 6);
            var scoutId = scout.getUUID();

            command(first, "recruit", 1, scout, List.of());
            command(first, "recruit", 1, guard, List.of());
            command(second, "recruit", 1, rival, List.of());
            command(second, "recruit", 1, scout, List.of());
            command(first, "recruit", 1, rival, List.of());
            helper.assertTrue(roster.members(first.getUUID()).equals(Set.of(scoutId, guard.getUUID()))
                            && roster.members(second.getUUID()).equals(Set.of(rival.getUUID())),
                    "Cross-recruit must keep both owners' original rosters");
            command(second, "hold", 1, scout, List.of(scout.getId()));
            command(first, "release", 2, rival, List.of(rival.getId()));
            expect(helper, first, new Member(scout.getId(), 1, "follow"), new Member(guard.getId(), 1, "follow"));
            expect(helper, second, new Member(rival.getId(), 1, "follow"));

            command(first, "group", 2, scout, List.of(scout.getId(), rival.getId()));
            expect(helper, second, new Member(rival.getId(), 1, "follow"));
            command(second, "group", 2, rival, List.of(rival.getId()));
            command(first, "hold", 2, scout, List.of());
            expect(helper, first, new Member(scout.getId(), 2, "hold", scout.blockPosition(), -1), new Member(guard.getId(), 1, "follow"));
            expect(helper, second, new Member(rival.getId(), 2, "follow"));
            command(second, "move", 2, guard, List.of());
            expect(helper, second, new Member(rival.getId(), 2, "move", guard.blockPosition(), -1));
            expect(helper, first, new Member(scout.getId(), 2, "hold", scout.blockPosition(), -1), new Member(guard.getId(), 1, "follow"));

            var saved = new CompoundTag();
            helper.assertTrue(scout.save(saved), "Bound scout must serialize before unload");
            scout.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            helper.assertTrue(level.getEntity(scoutId) == null && roster.count(first.getUUID()) == 2
                            && first.getUUID().equals(roster.owner(scoutId)),
                    "Unloaded scout must still occupy its original slot");
            expect(helper, first, new Member(guard.getId(), 1, "follow"));
            var loaded = EntityType.loadEntityRecursive(saved, level, entity -> entity);
            helper.assertTrue(loaded instanceof BlacklightCommonInfected && scoutId.equals(loaded.getUUID())
                            && loaded.getId() != scout.getId() && level.addFreshEntity(loaded),
                    "The saved scout must return as a new server entity with its original UUID");
            var restored = (BlacklightCommonInfected) loaded;
            command(second, "recruit", 2, restored, List.of());
            command(second, "release", 2, restored, List.of(restored.getId()));
            expect(helper, first, new Member(restored.getId(), 2, "hold", scout.blockPosition(), -1), new Member(guard.getId(), 1, "follow"));
            expect(helper, second, new Member(rival.getId(), 2, "move", guard.blockPosition(), -1));
            command(first, "follow", 2, restored, List.of());
            expect(helper, first, new Member(restored.getId(), 2, "follow"), new Member(guard.getId(), 1, "follow"));
            helper.assertTrue(first.getUUID().equals(roster.owner(scoutId)) && roster.count(first.getUUID()) == 2
                            && roster.count(second.getUUID()) == 1,
                    "Reload must preserve the original owner and both commanders' slot counts");
        } finally {
            for (var player : List.of(first, second)) {
                for (var id : roster.members(player.getUUID())) {
                    if (level.getEntity(id) instanceof BlacklightCommonInfected mob) mob.discard();
                    roster.release(id);
                }
                level.removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
            }
        }
        helper.succeed();
    }

    private static void join(GameTestHelper helper, ServerPlayer player, int x) {
        player.setGameMode(GameType.SURVIVAL);
        player.moveTo(helper.absolutePos(new BlockPos(x, 2, 3)).getBottomCenter());
        helper.getLevel().addNewPlayer(player);
        var state = player.getData(ModAttachments.PLAYER_STATE);
        state.infect();
        state.setPrototypeMode(true);
        player.setData(ModAttachments.PLAYER_STATE, state);
        player.setData(ModAttachments.EVOLUTION_MILESTONES,
                player.getData(ModAttachments.EVOLUTION_MILESTONES).grant(EvolutionMilestones.INFINITE));
        helper.assertTrue(helper.getLevel().getPlayerByUUID(player.getUUID()) == player,
                "Commander must be registered in the server level");
    }

    private static BlacklightCommonInfected spawn(GameTestHelper helper, int x) {
        var mob = helper.spawn(ModEntities.COMMON_INFECTED.get(), x, 2, 4);
        mob.setNoAi(false);
        return mob;
    }

    private static void command(ServerPlayer player, String action, int group, Entity target, List<Integer> selected) {
        SwarmController.handle(player, action, group, target.getId(), target.blockPosition(), selected);
    }

    private static void expect(GameTestHelper helper, ServerPlayer owner, Member... expected) {
        var members = SwarmController.snapshot(owner).members();
        helper.assertTrue(members.size() == expected.length && members.containsAll(List.of(expected)),
                owner.getGameProfile().getName() + " expected " + List.of(expected) + ", saw " + members);
    }
}
