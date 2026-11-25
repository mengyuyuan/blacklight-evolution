package com.codex.blacklight.swarm;

import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.state.EvolutionMilestones;
import com.mojang.authlib.GameProfile;
import java.util.ArrayList;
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
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class SwarmHierarchyGameTest {
    @GameTest(template = "blackwatch_arena", batch = "swarm_company_move")
    public static void oneGroupOrderSpreadsCompaniesWhileASingleHostKeepsTheExactRally(GameTestHelper h) {
        var owner = player(h);
        var level = owner.serverLevel();
        unlock(owner);
        var first = leader(h, 4);
        var second = leader(h, 5);
        var a = h.spawn(ModEntities.COMMON_INFECTED.get(), 4, 2, 3);
        a.setNoAi(false);
        order(owner, "recruit", first);
        SwarmHierarchy.update(first);
        var b = h.spawn(ModEntities.COMMON_INFECTED.get(), 5, 2, 3);
        b.setNoAi(false);
        try {
            order(owner, "recruit", second);
            SwarmHierarchy.update(second);
            h.assertTrue(SwarmHierarchy.subordinates(level, first.getUUID()) == 1
                    && SwarmHierarchy.subordinates(level, second.getUUID()) == 1, "both commanders lead a company");
            h.setBlock(1, 1, 5, Blocks.STONE);
            h.setBlock(1, 2, 5, Blocks.AIR);
            h.setBlock(1, 3, 5, Blocks.AIR);
            var center = h.absolutePos(new BlockPos(8, 2, 5));
            var selected = List.of(first.getId(), second.getId());
            SwarmController.handle(owner, "move", 1, -1, center, selected);
            long left = SwarmController.order(first).getLong("Pos"), right = SwarmController.order(second).getLong("Pos");
            h.assertTrue(left != right && (left == center.asLong() || right == center.asLong()), "two companies share one order and different centers");
            SwarmController.setStance(owner, "stance_advance", 1, center, selected);
            h.assertTrue(!SwarmController.stanceAnchor(first).equals(SwarmController.stanceAnchor(second)), "standing orders also spread the companies");
            SwarmController.handle(owner, "move", 1, -1, center, List.of(first.getId()));
            h.assertTrue(SwarmController.order(first).getLong("Pos") == center.asLong(), "single commander keeps precision");
            h.succeed();
        } finally {
            for (var mob : List.of(first, second, a, b)) mob.discard();
            level.removePlayerImmediately(owner, Entity.RemovalReason.DISCARDED);
        }
    }

    @GameTest(template = "blackwatch_arena", batch = "swarm_hierarchy_orders")
    public static void evolvedHostRecruitsAndRelaysDirectOrders(GameTestHelper h) {
        var level = h.getLevel();
        var owner = player(h);
        var host = leader(h, 4);
        var scout = h.spawn(ModEntities.COMMON_INFECTED.get(), 5, 2, 3);
        scout.setNoAi(false);
        var trooper = h.spawn(ModEntities.MILITARY_SOLDIER.get(), 7, 2, 5);
        var rival = leader(h, 5);
        var roster = SwarmRoster.get(level);
        try {
            host.setHealth(1);
            order(owner, "recruit", host);
            h.assertTrue(!SwarmController.bound(host), "an early prototype cannot recruit an evolved commander");
            host.setHealth(host.getMaxHealth());
            unlock(owner);
            order(owner, "recruit", host);
            SwarmHierarchy.update(host);
            h.assertTrue(roster.members(owner.getUUID()).equals(Set.of(host.getUUID()))
                    && host.getUUID().equals(roster.owner(scout.getUUID()))
                    && SwarmHierarchy.subordinates(level, host.getUUID()) == 1, "one commander slot directs a separate real subordinate");
            var snapshot = SwarmController.snapshot(owner);
            h.assertTrue(snapshot.ownedCount() == 1 && snapshot.members().size() == 1
                    && snapshot.members().getFirst().entityId() == host.getId()
                    && snapshot.members().getFirst().subordinates() == 1, "HUD counts the commander and its followers separately");
            order(owner, "recruit", rival);
            SwarmHierarchy.update(rival);
            order(owner, "recruit", scout);
            h.assertTrue(host.getUUID().equals(roster.owner(scout.getUUID()))
                    && SwarmHierarchy.subordinates(level, rival.getUUID()) == 0, "rival and direct recruitment cannot steal the scout");
            var destination = h.absolutePos(new BlockPos(7, 2, 7));
            SwarmController.handle(owner, "move", 1, -1, destination, List.of(host.getId()));
            SwarmHierarchy.sync(scout);
            h.assertTrue(takesPosition(scout, destination), "movement relayed around the commanded destination");
            order(owner, "hold", host);
            SwarmHierarchy.sync(scout);
            h.assertTrue(takesPosition(scout, host.blockPosition()), "hold relayed around the commander");
            SwarmController.handle(owner, "attack", 1, trooper.getId(), null, List.of(host.getId()));
            SwarmHierarchy.sync(scout);
            h.assertTrue(scout.getTarget() == trooper && SwarmController.permits(scout, trooper),
                    "the subordinate receives the actual military opponent");
            order(owner, "release", host);
            h.assertTrue(roster.owner(scout.getUUID()) == null && !SwarmController.bound(scout)
                    && SwarmHierarchy.subordinates(level, host.getUUID()) == 0, "release disbands the field group");
            SwarmHierarchy.update(rival);
            h.assertTrue(rival.getUUID().equals(roster.owner(scout.getUUID())), "released member can join another host");
            h.succeed();
        } finally {
            for (Mob mob : List.of(host, rival, scout, trooper)) if (!mob.isRemoved()) mob.discard();
            level.removePlayerImmediately(owner, Entity.RemovalReason.DISCARDED);
        }
    }

    @GameTest(template = "blackwatch_arena", batch = "swarm_hierarchy_reload")
    public static void membershipSurvivesUnloadingAndEndsOnCommanderDeath(GameTestHelper h) {
        var level = h.getLevel();
        var owner = player(h);
        unlock(owner);
        var host = leader(h, 4);
        var scout = h.spawn(ModEntities.COMMON_INFECTED.get(), 5, 2, 4);
        scout.setNoAi(false);
        var roster = SwarmRoster.get(level);
        try {
            order(owner, "recruit", host);
            SwarmHierarchy.update(host);
            var leaderId = host.getUUID();
            var scoutId = scout.getUUID();
            var leaderTag = new CompoundTag();
            var scoutTag = new CompoundTag();
            h.assertTrue(host.save(leaderTag) && scout.save(scoutTag), "both real entities serialized");
            var restoredRoster = SwarmRoster.load(roster.save(new CompoundTag(), level.registryAccess()), level.registryAccess());
            h.assertTrue(leaderId.equals(restoredRoster.owner(scoutId)) && owner.getUUID().equals(restoredRoster.owner(leaderId)),
                    "both command links round-trip through saved data");
            scout.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            host.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            h.assertTrue(SwarmHierarchy.subordinates(level, leaderId) == 1, "unloading both units retains the formation");
            host = (BlacklightInfectedHost) EntityType.loadEntityRecursive(leaderTag, level, e -> e);
            scout = (BlacklightCommonInfected) EntityType.loadEntityRecursive(scoutTag, level, e -> e);
            h.assertTrue(host != null && scout != null && level.addFreshEntity(scout) && level.addFreshEntity(host),
                    "original subordinate and leader rejoin in reverse order");
            h.assertTrue(host.getUUID().equals(leaderId) && scout.getUUID().equals(scoutId)
                    && leaderId.equals(roster.owner(scoutId)), "reloaded entities retain their original identities");
            scout.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            host.remove(Entity.RemovalReason.KILLED);
            h.assertTrue(roster.owner(scoutId) == null && roster.owner(leaderId) == null, "commander death frees unloaded members");
            scout = (BlacklightCommonInfected) EntityType.loadEntityRecursive(scoutTag, level, e -> e);
            h.assertTrue(scout != null && level.addFreshEntity(scout), "field survivor reloads from its previous chunk NBT");
            SwarmHierarchy.sync(scout);
            h.assertTrue(!SwarmController.bound(scout) && roster.owner(scoutId) == null, "old chunk data cannot resurrect the hierarchy");
            h.succeed();
        } finally {
            if (scout != null && !scout.isRemoved()) scout.discard();
            if (host != null && !host.isRemoved()) host.discard();
            level.removePlayerImmediately(owner, Entity.RemovalReason.DISCARDED);
        }
    }

    @GameTest(template = "blackwatch_arena", batch = "swarm_hierarchy_capacity")
    public static void commandersSplitFortyNineFieldUnitsWithoutUsingExtraPlayerSlots(GameTestHelper h) {
        var firstPlayer = player(h);
        var secondPlayer = player(h);
        unlock(firstPlayer);
        unlock(secondPlayer);
        var firstHost = leader(h, 4);
        var secondHost = leader(h, 6);
        var field = new ArrayList<BlacklightCommonInfected>();
        var level = h.getLevel();
        var roster = SwarmRoster.get(level);
        try {
            order(firstPlayer, "recruit", firstHost);
            order(secondPlayer, "recruit", secondHost);
            for (int i = 0; i < 49; i++) {
                var member = h.spawn(ModEntities.COMMON_INFECTED.get(), 2 + i % 7, 2, 2 + i / 7);
                member.setNoAi(false);
                field.add(member);
            }
            SwarmHierarchy.update(firstHost);
            h.assertTrue(SwarmHierarchy.subordinates(level, firstHost.getUUID()) == 4, "first recruitment pass takes four field units");
            for (int pass = 0; pass < 12; pass++) SwarmHierarchy.update(firstHost);
            SwarmHierarchy.update(secondHost);
            var firstIds = roster.members(firstHost.getUUID());
            var secondIds = roster.members(secondHost.getUUID());
            h.assertTrue(firstIds.size() == 48 && secondIds.size() == 1
                    && field.stream().allMatch(member -> firstIds.contains(member.getUUID()) != secondIds.contains(member.getUUID())),
                    "all 49 real units have exactly one commander and overflow joins the other player");
            var center = h.absolutePos(new BlockPos(5, 2, 5));
            SwarmController.handle(firstPlayer, "move", 1, -1, center, List.of(firstHost.getId()));
            var occupied = new java.util.HashSet<BlockPos>();
            for (var member : field) {
                if (!firstIds.contains(member.getUUID())) continue;
                SwarmHierarchy.sync(member);
                var order = SwarmController.order(member);
                var destination = BlockPos.of(order.getLong("Pos"));
                h.assertTrue("move".equals(order.getString("Order")) && occupied.add(destination)
                        && !destination.equals(center) && destination.distSqr(center) <= 18,
                        "every subordinate receives a distinct formation position around its commander");
            }
            var claimedByFirst = field.stream().filter(member -> firstIds.contains(member.getUUID())).findFirst().orElseThrow();
            order(secondPlayer, "recruit", claimedByFirst);
            order(secondPlayer, "release", firstHost);
            h.assertTrue(firstHost.getUUID().equals(roster.owner(claimedByFirst.getUUID()))
                    && firstPlayer.getUUID().equals(roster.owner(firstHost.getUUID())), "another player cannot take or disband this group");
            var firstView = SwarmController.snapshot(firstPlayer);
            var secondView = SwarmController.snapshot(secondPlayer);
            h.assertTrue(firstView.ownedCount() == 1 && firstView.members().size() == 1
                    && firstView.members().getFirst().entityId() == firstHost.getId()
                    && firstView.members().getFirst().subordinates() == 48, "first player's HUD reports one direct commander and 48 followers");
            h.assertTrue(secondView.ownedCount() == 1 && secondView.members().size() == 1
                    && secondView.members().getFirst().entityId() == secondHost.getId()
                    && secondView.members().getFirst().subordinates() == 1, "second player's HUD reports only their own group");
            h.succeed();
        } finally {
            firstHost.discard();
            secondHost.discard();
            field.forEach(Entity::discard);
            level.removePlayerImmediately(firstPlayer, Entity.RemovalReason.DISCARDED);
            level.removePlayerImmediately(secondPlayer, Entity.RemovalReason.DISCARDED);
        }
    }

    private static boolean takesPosition(Mob mob, BlockPos destination) {
        var tag = SwarmController.order(mob);
        return tag.contains("Pos", 4) && (tag.getString("Order").equals("move") || tag.getString("Order").equals("hold"))
                && BlockPos.of(tag.getLong("Pos")).distSqr(destination) <= 64;
    }

    private static ServerPlayer player(GameTestHelper helper) {
        for (var pos : BlockPos.betweenClosed(new BlockPos(2, 1, 2), new BlockPos(8, 5, 8)))
            helper.setBlock(pos, pos.getY() == 1 ? Blocks.STONE : Blocks.AIR);
        var level = helper.getLevel();
        var player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "SwarmGeneral"));
        player.setGameMode(GameType.SURVIVAL);
        player.moveTo(helper.absolutePos(new BlockPos(3, 2, 3)).getBottomCenter());
        level.addNewPlayer(player);
        var state = player.getData(ModAttachments.PLAYER_STATE);
        state.infect();
        state.setPrototypeMode(true);
        player.setData(ModAttachments.PLAYER_STATE, state);
        return player;
    }

    private static void unlock(ServerPlayer player) {
        player.setData(ModAttachments.EVOLUTION_MILESTONES, new EvolutionMilestones(EvolutionMilestones.PERCENT));
    }

    private static BlacklightInfectedHost leader(GameTestHelper h, int x) {
        var host = ModEntities.INFECTED_HOST.get().create(h.getLevel());
        host.hostData().putString("Type", "minecraft:cow");
        host.hostData().putBoolean("Evolved", true);
        host.moveTo(h.absolutePos(new BlockPos(x, 2, 4)).getBottomCenter());
        h.assertTrue(h.getLevel().addFreshEntity(host), "evolved host joined the world");
        return host;
    }

    private static void order(ServerPlayer owner, String name, Mob recipient) {
        SwarmController.handle(owner, name, 1, recipient.getId(), recipient.blockPosition(), List.of(recipient.getId()));
    }
}
