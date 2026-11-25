package com.codex.blacklight.city;

import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.infection.OutbreakData;
import com.codex.blacklight.registry.ModEntities;
import java.util.ArrayList;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Mob;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class EvolvedFieldCommandGameTest {
    @GameTest(template = "blackwatch_arena", batch = "swarm_evolved_command")
    public static void evolvedCommanderDirectsFiniteWildFrontAndYieldsToPlayer(GameTestHelper helper) {
        var level = helper.getLevel();
        var origin = helper.absolutePos(new BlockPos(6, 5, 6));
        var outbreak = OutbreakData.get(level.getServer());
        var before = outbreak.save(new CompoundTag(), level.registryAccess());
        var data = MilitaryCampaignData.get(level);
        var mobs = new ArrayList<Mob>();
        var op = new MilitaryCampaignData.Operation(UUID.randomUUID(), "test-wild:" + UUID.randomUUID(),
                MilitaryCampaignData.Kind.COLONY, origin, null, -1);
        try {
            outbreak.start(level.getGameTime());
            var leader = ModEntities.INFECTED_HOST.get().create(level);
            leader.hostData().putBoolean("Evolved", true);
            leader.setPos(origin.getBottomCenter());
            helper.assertTrue(level.addFreshEntity(leader), "evolved leader joined");
            mobs.add(leader);
            var soldier = ModEntities.MILITARY_SOLDIER.get().create(level);
            soldier.setPos(origin.offset(4, 0, 0).getBottomCenter());
            helper.assertTrue(level.addFreshEntity(soldier), "opposing soldier joined");
            mobs.add(soldier);
            op.members.add(soldier.getUUID());
            data.base(op.base);
            data.operations.put(op.id, op);
            var wild = new ArrayList<BlacklightCommonInfected>();
            for (int i = 0; i < 9; i++) {
                var unit = ModEntities.COMMON_INFECTED.get().create(level);
                unit.setPos(origin.offset(i % 3, 0, 1 + i / 3).getBottomCenter());
                helper.assertTrue(level.addFreshEntity(unit), "original wild member joined");
                mobs.add(unit);
                wild.add(unit);
            }
            var protectedUnit = wild.getLast();
            var playerOrder = new CompoundTag();
            playerOrder.putUUID("Owner", UUID.randomUUID());
            playerOrder.putString("Order", "hold");
            protectedUnit.getPersistentData().put("BlacklightSwarm", playerOrder);
            EvolvedFieldCommand.command(leader);
            helper.assertTrue(wild.stream().filter(u -> u.getTarget() == soldier).count() == EvolvedFieldCommand.FRONTAGE,
                    "a visible military target is relayed to exactly the finite field frontage");
            helper.assertTrue(protectedUnit.getTarget() == null && !op.formation.defenders.contains(protectedUnit.getUUID()),
                    "player orders retain their member");
            helper.assertTrue(op.formation.defenders.size() == 8 && !EvolvedFieldCommand.unobservedContact(level, op),
                    "larger real formation is recorded, while loaded soldiers prevent abstract combat");
            leader.setHealth(leader.getMaxHealth() * .2F);
            EvolvedFieldCommand.command(leader);
            helper.assertTrue(wild.stream().noneMatch(u -> u.getTarget() == soldier),
                    "wounded commander pulls the fighting line back");
            helper.succeed();
        } finally {
            for (var mob : mobs) if (!mob.isRemoved()) mob.discard();
            data.operations.remove(op.id);
            data.bases.remove(op.base);
            data.setDirty();
            var restored = OutbreakData.load(before, level.registryAccess());
            level.getServer().overworld().getDataStorage().set("blacklight_outbreak", restored);
            restored.setDirty();
        }
    }
}
