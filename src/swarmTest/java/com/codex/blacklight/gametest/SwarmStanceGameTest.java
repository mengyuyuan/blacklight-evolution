package com.codex.blacklight.gametest;

import com.codex.blacklight.entity.BlacklightCommonInfected;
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
public final class SwarmStanceGameTest {
    @GameTest(template = "blackwatch_arena", timeoutTicks = 360, batch = "swarm_stance_defend")
    public static void defendEngagesThreatAndWoundedMemberReturnsToPost(GameTestHelper h) {
        var owner = commander(h);
        var unit = member(h, owner);
        var post = h.absolutePos(new BlockPos(9, 2, 6));
        command(owner, unit, "stance_defend", post);
        h.assertTrue("defend".equals(SwarmController.stanceOf(unit)) && post.equals(SwarmController.stanceAnchor(unit)),
                "Defend must accept an anchor separate from the commander's position");
        var threat = h.spawn(EntityType.HUSK, 12, 2, 8);
        threat.setNoAi(true);
        var civilian = h.spawn(EntityType.COW, 8, 2, 5);
        civilian.setNoAi(true);
        var ally = h.spawn(EntityType.WOLF, 8, 2, 8);
        ally.setNoAi(true);
        ally.setTame(true, true);
        ally.setOwnerUUID(owner.getUUID());
        ally.setTarget(unit);
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue(post.closerToCenterThan(unit.position(), 2), "Guard did not reach the post"))
                .thenExecuteFor(45, () -> h.assertTrue(unit.getTarget() == null && civilian.getHealth() == civilian.getMaxHealth()
                                && ally.getHealth() == ally.getMaxHealth(),
                        "Guard attacked a civilian, a player-owned wolf, or an unengaged mob"))
                .thenExecute(() -> threat.setTarget(owner))
                .thenWaitUntil(() -> h.assertTrue(unit.getTarget() == threat, "Guard did not acquire the mob threatening the owner"))
                .thenExecute(() -> {
                    unit.moveTo(h.absolutePos(new BlockPos(14, 2, 7)).getBottomCenter());
                    unit.setHealth(unit.getMaxHealth() * .2F);
                    h.assertTrue(!post.closerToCenterThan(unit.position(), 4), "Retreat fixture started too close to the post");
                })
                .thenWaitUntil(() -> h.assertTrue(unit.getTarget() == null && post.closerToCenterThan(unit.position(), 2),
                        "Wounded guard did not break contact and walk back to the original post"))
                .thenExecute(() -> {
                    h.assertTrue(threat.isAlive() && threat.getTarget() == owner && "defend".equals(SwarmController.stanceOf(unit)),
                            "The threat and standing intent must still exist when the wounded guard retreats");
                    finish(h, owner, unit, threat, civilian, ally);
                }).thenSucceed();
    }

    @GameTest(template = "blackwatch_arena", timeoutTicks = 210, batch = "swarm_stance_manual")
    public static void manualHoldSurvivesReloadUntilResumed(GameTestHelper h) {
        var owner = commander(h);
        var original = member(h, owner);
        var post = h.absolutePos(new BlockPos(8, 2, 6));
        command(owner, original, "stance_defend", post);
        command(owner, original, "hold", null);
        h.assertTrue(SwarmController.stancePaused(original), "Manual hold did not suspend the standing intent");
        var id = original.getUUID();
        var saved = new CompoundTag();
        h.assertTrue(original.save(saved), "Bound member failed to serialize");
        original.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
        var reloaded = EntityType.loadEntityRecursive(saved, h.getLevel(), entity -> entity);
        h.assertTrue(reloaded instanceof BlacklightCommonInfected && id.equals(reloaded.getUUID())
                        && h.getLevel().addFreshEntity(reloaded), "Saved member must return with its original UUID");
        var restored = (BlacklightCommonInfected) reloaded;
        h.assertTrue("defend".equals(SwarmController.stanceOf(restored)) && SwarmController.stancePaused(restored)
                        && post.equals(SwarmController.stanceAnchor(restored)) && SwarmRoster.get(h.getLevel()).count(owner.getUUID()) == 1,
                "Reload must retain the paused defend policy, original anchor and one roster slot");
        var threat = h.spawn(EntityType.HUSK, 10, 2, 7);
        threat.setNoAi(true);
        threat.setTarget(owner);
        h.startSequence()
                .thenExecuteFor(65, () -> h.assertTrue(restored.getTarget() == null && SwarmController.stancePaused(restored)
                                && SwarmController.snapshot(owner).members().stream()
                                        .anyMatch(m -> m.entityId() == restored.getId() && "hold".equals(m.order())),
                        "Autonomy replaced a player's manual hold while an eligible threat was present"))
                .thenExecute(() -> command(owner, restored, "stance_resume", null))
                .thenWaitUntil(() -> h.assertTrue(!SwarmController.stancePaused(restored) && restored.getTarget() == threat,
                        "Resume must reactivate the original defend policy on the reloaded mob"))
                .thenExecute(() -> finish(h, owner, restored, threat)).thenSucceed();
    }

    @GameTest(template = "blackwatch_arena", timeoutTicks = 260, batch = "swarm_stance_advance")
    public static void guardProtectsOwnerAndAdvanceAcquiresAnUnengagedEnemy(GameTestHelper h) {
        var owner = commander(h);
        var unit = member(h, owner);
        var attacker = h.spawn(EntityType.HUSK, 10, 2, 6);
        attacker.setNoAi(true);
        var neutral = h.spawn(EntityType.COW, 7, 2, 5);
        neutral.setNoAi(true);
        var enemy = h.spawn(EntityType.HUSK, 12, 2, 6);
        enemy.setNoAi(true);
        command(owner, unit, "stance_guard", null);
        attacker.setTarget(owner);
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue("guard".equals(SwarmController.stanceOf(unit)) && unit.getTarget() == attacker,
                        "Guard did not acquire the commander's attacker"))
                .thenExecute(() -> {
                    attacker.discard();
                    command(owner, unit, "stance_advance", h.absolutePos(new BlockPos(11, 2, 6)));
                })
                .thenWaitUntil(() -> h.assertTrue("advance".equals(SwarmController.stanceOf(unit))
                                && enemy.getTarget() == null && unit.getTarget() == enemy,
                        "Advancing squad did not select an unengaged enemy of its own accord"))
                .thenExecute(() -> {
                    h.assertTrue(neutral.getHealth() == neutral.getMaxHealth(), "Advancing unit attacked a civilian");
                    command(owner, unit, "stance_off", null);
                    h.assertTrue("off".equals(SwarmController.stanceOf(unit)), "Commander could not disable autonomy");
                    finish(h, owner, unit, enemy, neutral);
                }).thenSucceed();
    }

    private static ServerPlayer commander(GameTestHelper h) {
        for (var pos : BlockPos.betweenClosed(new BlockPos(2, 1, 2), new BlockPos(16, 5, 12))) {
            h.setBlock(pos, pos.getY() == 1 ? Blocks.STONE : Blocks.AIR);
        }
        var level = h.getLevel();
        var owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "SwarmStanceQA"));
        owner.setGameMode(GameType.SURVIVAL);
        owner.moveTo(h.absolutePos(new BlockPos(4, 2, 5)).getBottomCenter());
        level.addNewPlayer(owner);
        h.assertTrue(level.getPlayerByUUID(owner.getUUID()) == owner, "Commander must be registered in the server level");
        var state = owner.getData(ModAttachments.PLAYER_STATE);
        state.infect();
        state.setPrototypeMode(true);
        owner.setData(ModAttachments.PLAYER_STATE, state);
        owner.setData(ModAttachments.EVOLUTION_MILESTONES,
                owner.getData(ModAttachments.EVOLUTION_MILESTONES).grant(EvolutionMilestones.INFINITE));
        return owner;
    }

    private static BlacklightCommonInfected member(GameTestHelper h, ServerPlayer owner) {
        var unit = h.spawn(ModEntities.COMMON_INFECTED.get(), 5, 2, 6);
        unit.setNoAi(false);
        SwarmController.handle(owner, "recruit", 1, unit.getId(), unit.blockPosition(), List.of());
        h.assertTrue(SwarmController.bound(unit), "Fixture unit was not recruited");
        return unit;
    }

    private static void command(ServerPlayer owner, Mob unit, String action, BlockPos position) {
        SwarmController.handle(owner, action, 1, -1, position, List.of(unit.getId()));
    }

    private static void finish(GameTestHelper h, ServerPlayer owner, Mob... mobs) {
        for (var mob : mobs) mob.discard();
        h.getLevel().removePlayerImmediately(owner, Entity.RemovalReason.DISCARDED);
    }
}
