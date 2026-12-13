package com.codex.blacklight.gametest;

import com.codex.blacklight.config.GameplayBalanceConfig;
import com.codex.blacklight.config.InfectionEcologyConfig;
import com.codex.blacklight.disguise.MorphBodyManager;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.infection.NativeInfection;
import com.codex.blacklight.infection.OutbreakBalance;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.registry.ModEntities;
import com.mojang.authlib.GameProfile;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Test real entity identities without joining them to the world or advancing the outbreak. */
@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class OutbreakBalance27GameTest {
    private static final float DAMAGE = 20F;

    private static void check(GameTestHelper test, LivingEntity actor, LivingEntity target, int stage, double factor) {
        float actual = OutbreakBalance.scale(actor, target, DAMAGE, stage);
        double expected = DAMAGE * factor;
        test.assertTrue(Float.isFinite(actual) && Math.abs(actual - expected) < .0001,
                actor.getType() + " to " + target.getType() + " at stage " + stage
                        + " expected " + expected + " got " + actual);
    }

    @GameTest(template = "wall_test", batch = "outbreak_balance_27")
    public static void onlyBlackwatchAgainstOrdinaryInfectedUsesStageDamage(GameTestHelper test) {
        var level = test.getLevel();
        var watch = ModEntities.BLACKWATCH_SOLDIER.get().create(level);
        var heavy = ModEntities.BLACKWATCH_HEAVY.get().create(level);
        var army = ModEntities.MILITARY_SOLDIER.get().create(level);
        var common = ModEntities.COMMON_INFECTED.get().create(level);
        var host = ModEntities.INFECTED_HOST.get().create(level);
        var healthy = EntityType.COW.create(level);
        var preserved = EntityType.COW.create(level);
        var golem = EntityType.IRON_GOLEM.create(level);
        var multipart = ModEntities.INFECTED_HOST.get().create(level);
        var profile = new GameProfile(UUID.randomUUID(), "OutbreakQA");
        var player = new ServerPlayer(level.getServer(), level, profile, net.minecraft.server.level.ClientInformation.createDefault());
        player.connection = FakePlayerFactory.get(level, profile).connection;
        var old = InfectionEcologyConfig.PRESERVE.get();
        try {
            host.inherit(healthy, false);
            multipart.inherit(golem, false);
            test.assertTrue(multipart.hasMultipartBody(), "the golem remains a separate encounter type");
            test.assertTrue(!host.hasMultipartBody() && !host.isEvolved() && !BlacklightInfectionSystem.isInfected(healthy),
                    "ordinary converted host and healthy donor remain distinct entities");
            if (!NativeInfection.preserve(preserved)) {
                var rules = new ArrayList<String>(old);
                rules.add("minecraft:cow");
                InfectionEcologyConfig.PRESERVE.set(rules);
            }
            test.assertTrue(BlacklightInfectionSystem.infect(preserved, null) && NativeInfection.active(preserved),
                    "the preserved cow carries the real native infection");
            check(test, watch, player, 0, 1);
            player.getData(ModAttachments.PLAYER_STATE).infect();
            test.assertTrue(BlacklightInfectionSystem.isInfected(player), "the player exemption also covers infected players");

            for (int stage = 0; stage <= 4; stage++) {
                double factor = GameplayBalanceConfig.blackwatchDamage(stage);
                for (Mob target : List.of(common, host, preserved)) {
                    check(test, watch, target, stage, factor);
                    check(test, heavy, target, stage, factor);
                    check(test, army, target, stage, 1);
                    check(test, player, target, stage, 1);
                    check(test, target, watch, stage, 1);
                }
                check(test, watch, healthy, stage, 1);
                check(test, watch, multipart, stage, 1);
                check(test, watch, player, stage, 1);
            }
            // A player's proxy may have the same registered type as a wild body.
            watch.getPersistentData().putBoolean(MorphBodyManager.BODY_TAG, true);
            check(test, watch, host, 0, 1);
            common.getPersistentData().putUUID(MorphBodyManager.OWNER_TAG, player.getUUID());
            check(test, heavy, common, 0, 1);
        } finally {
            if (!InfectionEcologyConfig.PRESERVE.get().equals(old)) InfectionEcologyConfig.PRESERVE.set(old);
            watch.getPersistentData().remove(MorphBodyManager.BODY_TAG);
            common.getPersistentData().remove(MorphBodyManager.OWNER_TAG);
            for (Mob mob : List.of(watch, heavy, army, common, host, healthy, preserved, golem, multipart)) mob.discard();
            player.discard();
        }
        test.succeed();
    }
}
