package com.codex.blacklight.gametest;

import com.codex.blacklight.combat.GoddessEncounter;
import com.codex.blacklight.entity.BlacklightHunter;
import com.codex.blacklight.entity.EncounterKind;
import com.codex.blacklight.entity.EncounterMob;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.infection.NaturalInfectionPlacement;
import com.codex.blacklight.integration.lithium.LithiumVehicleCollision;
import com.codex.blacklight.registry.EncounterEntities;
import com.codex.blacklight.registry.ModEntities;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.stats.Stat;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;
import java.util.function.Consumer;

@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class AuditFixesGameTest {
    @GameTest(template = "wall_test", batch = "audit_goddess_kill", timeoutTicks = 120)
    public static void goddessPhaseDiesToGenericKillAndVoidInDownState(GameTestHelper h) {
        var level = h.getLevel();
        BlockPos floor = h.absolutePos(new BlockPos(8, 2, 8));
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                level.setBlockAndUpdate(floor.offset(dx, 0, dz), Blocks.STONE.defaultBlockState());
                for (int dy = 1; dy <= 6; dy++) {
                    level.setBlockAndUpdate(floor.offset(dx, dy, dz), Blocks.AIR.defaultBlockState());
                }
            }
        }
        EncounterMob goddessFlying = EncounterEntities.CREATURES.get(EncounterKind.ELIZABETH_GREENE).get().create(level);
        h.assertTrue(goddessFlying != null, "goddess entity created");
        goddessFlying.moveTo(floor.getX() + 0.5, floor.getY() + 1.0, floor.getZ() + 0.5, 0, 0);
        goddessFlying.setNoAi(true);
        goddessFlying.startGreeneGoddess();
        level.addFreshEntity(goddessFlying);
        h.assertTrue(goddessFlying.hurt(level.damageSources().fellOutOfWorld(), Float.MAX_VALUE) && !goddessFlying.isAlive(),
                "goddess phase must die to void damage");
        goddessFlying.discard();

        EncounterMob goddessDown = EncounterEntities.CREATURES.get(EncounterKind.ELIZABETH_GREENE).get().create(level);
        h.assertTrue(goddessDown != null, "goddess down entity created");
        goddessDown.moveTo(floor.getX() + 0.5, floor.getY() + 1.0, floor.getZ() + 0.5, 0, 0);
        goddessDown.setNoAi(true);
        goddessDown.startGreeneGoddess();
        level.addFreshEntity(goddessDown);
        goddessDown.goddess.paid(60000F);
        h.runAfterDelay(42, () -> {
            h.assertTrue(goddessDown.goddess.action() == GoddessEncounter.Action.DOWN,
                    "expected DOWN action before testing /kill, got " + goddessDown.goddess.action());
            h.assertTrue(goddessDown.hurt(level.damageSources().genericKill(), Float.MAX_VALUE) && !goddessDown.isAlive(),
                    "goddess in Action.DOWN must die cleanly to /kill (genericKill)");
            goddessDown.discard();
            h.succeed();
        });
    }

    @GameTest(template = "wall_test", batch = "audit_hunter_kill", timeoutTicks = 40)
    public static void parasiteLockedHunterDiesToGenericKill(GameTestHelper h) {
        var level = h.getLevel();
        BlacklightHunter hunter = ModEntities.BLACKLIGHT_HUNTER.get().create(level);
        h.assertTrue(hunter != null, "hunter created");
        BlockPos pos = h.absolutePos(new BlockPos(5, 2, 5));
        hunter.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0, 0);
        hunter.setNoAi(true);
        level.addFreshEntity(hunter);
        hunter.infectParasite();
        hunter.invulnerableTime = 0;
        hunter.hurt(level.damageSources().generic(), hunter.getMaxHealth() + 100F);
        h.assertTrue(hunter.parasiteLocked() && hunter.isAlive(), "hunter should enter parasiteLocked state at 1 HP");
        h.assertTrue(hunter.hurt(level.damageSources().genericKill(), Float.MAX_VALUE) && !hunter.isAlive(),
                "parasite-locked hunter must die cleanly to genericKill");
        hunter.discard();
        h.succeed();
    }

    @GameTest(template = "wall_test", batch = "audit_egg_offsets", timeoutTicks = 40)
    public static void greeneSpawnEggUsesExactSlabAndFenceHeightsAndAwardsStats(GameTestHelper h) {
        var level = h.getLevel();
        BlockPos base = h.absolutePos(new BlockPos(8, 2, 8));
        level.setBlockAndUpdate(base, Blocks.SMOOTH_STONE_SLAB.defaultBlockState());
        level.setBlockAndUpdate(base.above(), Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(base.east(2), Blocks.OAK_FENCE.defaultBlockState());
        level.setBlockAndUpdate(base.east(2).above(), Blocks.AIR.defaultBlockState());

        var egg = EncounterEntities.GREENE_SPIDER_EGG.get();
        int[] eggUsed = {0};
        var player = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "egg-offset-tester")) {
            @Override
            public void awardStat(Stat stat, int amount) {
                if (stat.equals(Stats.ITEM_USED.get(egg))) {
                    eggUsed[0] += amount;
                }
            }
        };
        player.setGameMode(GameType.CREATIVE);
        player.moveTo(base.getX() + 0.5, base.getY() + 1.0, base.getZ() + 4.0, 180.0F, 0.0F);

        var slabStack = new ItemStack(egg);
        player.setItemInHand(InteractionHand.MAIN_HAND, slabStack);
        var slabHit = new BlockHitResult(Vec3.atCenterOf(base), Direction.UP, base, false);
        h.assertTrue(slabStack.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, slabHit)) == InteractionResult.CONSUME,
                "slab useOn should consume");
        var slabBosses = level.getEntitiesOfClass(EncounterMob.class,
                AABB.ofSize(Vec3.atCenterOf(base), 3, 4, 3), m -> m.kind() == EncounterKind.ELIZABETH_GREENE);
        h.assertTrue(slabBosses.size() == 1, "expected 1 boss on slab");
        h.assertTrue(Math.abs(slabBosses.get(0).getY() - (base.getY() + 0.5)) < 1e-4,
                "boss Y on bottom slab must be slabY + 0.5, got " + slabBosses.get(0).getY());
        slabBosses.get(0).discard();

        var fencePos = base.east(2);
        var fenceStack = new ItemStack(egg);
        player.setItemInHand(InteractionHand.MAIN_HAND, fenceStack);
        var fenceHit = new BlockHitResult(Vec3.atCenterOf(fencePos).add(0, 0.5, 0), Direction.UP, fencePos, false);
        h.assertTrue(fenceStack.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, fenceHit)) == InteractionResult.CONSUME,
                "fence useOn should consume");
        var fenceBosses = level.getEntitiesOfClass(EncounterMob.class,
                AABB.ofSize(Vec3.atCenterOf(fencePos.above()), 3, 4, 3), m -> m.kind() == EncounterKind.ELIZABETH_GREENE);
        h.assertTrue(fenceBosses.size() == 1, "expected 1 boss on fence");
        h.assertTrue(Math.abs(fenceBosses.get(0).getY() - (fencePos.getY() + 1.5)) < 1e-4,
                "boss Y on fence must be fenceY + 1.5, got " + fenceBosses.get(0).getY());
        fenceBosses.get(0).discard();

        h.assertTrue(eggUsed[0] == 2, "spawn egg useOn must increment Stats.ITEM_USED twice, got " + eggUsed[0]);
        h.succeed();
    }

    @GameTest(template = "wall_test", batch = "audit_goddess_void_recover", timeoutTicks = 240)
    public static void goddessDownOverVoidRecoversToRising(GameTestHelper h) {
        var level = h.getLevel();
        BlockPos high = h.absolutePos(new BlockPos(8, 235, 8));
        EncounterMob goddess = EncounterEntities.CREATURES.get(EncounterKind.ELIZABETH_GREENE).get().create(level);
        h.assertTrue(goddess != null, "goddess created");
        goddess.moveTo(high.getX() + 0.5, high.getY(), high.getZ() + 0.5, 0, 0);
        goddess.setNoAi(true);
        goddess.setNoGravity(true);
        goddess.startGreeneGoddess();
        level.addFreshEntity(goddess);
        goddess.goddess.paid(60000F);

        h.runAfterDelay(42, () -> {
            h.assertTrue(goddess.goddess.action() == GoddessEncounter.Action.DOWN
                            && goddess.goddess.approach() == null,
                    "goddess over open void should enter DOWN with null approach; action="
                            + goddess.goddess.action() + ", approach=" + goddess.goddess.approach() + ", at=" + high);
        });
        h.runAfterDelay(215, () -> {
            var action = goddess.goddess.action();
            h.assertTrue(action == GoddessEncounter.Action.RISING || action == GoddessEncounter.Action.FLYING,
                    "goddess with null approach in DOWN must recover to RISING/FLYING, stuck in " + action);
            goddess.discard();
            h.succeed();
        });
    }

    @GameTest(template = "wall_test", batch = "audit_protection_chest", timeoutTicks = 40)
    public static void naturalInfectionPlacementVetoPreservesExistingChest(GameTestHelper h) {
        var level = h.getLevel();
        BlockPos pos = h.absolutePos(new BlockPos(5, 2, 5));
        var oldState = level.getBlockState(pos);
        level.setBlockAndUpdate(pos, Blocks.CHEST.defaultBlockState());
        ChestBlockEntity chest = (ChestBlockEntity) level.getBlockEntity(pos);
        h.assertTrue(chest != null, "chest placed");
        chest.setItem(0, new ItemStack(Items.DIAMOND, 3));

        Consumer<BlockEvent.EntityPlaceEvent> veto = e -> {
            if (e.getPos().equals(pos)) e.setCanceled(true);
        };
        MinecraftForge.EVENT_BUS.addListener(veto);
        try {
            h.assertTrue(!NaturalInfectionPlacement.place(level, pos, Blocks.STONE.defaultBlockState()),
                    "vetoed natural placement must return false");
            h.assertTrue(level.getBlockState(pos).is(Blocks.CHEST), "chest block must not be overwritten");
            ChestBlockEntity after = (ChestBlockEntity) level.getBlockEntity(pos);
            h.assertTrue(after == chest && after.getItem(0).is(Items.DIAMOND) && after.getItem(0).getCount() == 3,
                    "chest contents must survive veto untouched");
        } finally {
            MinecraftForge.EVENT_BUS.unregister(veto);
            level.removeBlockEntity(pos);
            level.setBlockAndUpdate(pos, oldState);
        }
        h.succeed();
    }

    @GameTest(template = "wall_test", batch = "audit_vehicle_boarding", timeoutTicks = 40)
    public static void militaryVehicleRefusesCasualBoardingWhenCrewedBySoldiers(GameTestHelper h) {
        var level = h.getLevel();
        BlockPos pos = h.absolutePos(new BlockPos(8, 2, 8));
        MilitaryVehicle truck = ModEntities.MILITARY_TRUCK.get().create(level);
        h.assertTrue(truck != null, "truck created");
        truck.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        level.addFreshEntity(truck);

        MilitarySoldier soldier = ModEntities.MILITARY_SOLDIER.get().create(level);
        h.assertTrue(soldier != null, "soldier created");
        soldier.setNoAi(true);
        soldier.setAutomaticUnitJoin(false);
        soldier.setPos(truck.position());
        level.addFreshEntity(soldier);
        h.assertTrue(soldier.startRiding(truck, true), "soldier boards truck");

        var player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "board-tester"));
        player.setPos(pos.getX() + 2.0, pos.getY(), pos.getZ() + 0.5);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
        var result = truck.interact(player, InteractionHand.MAIN_HAND);
        h.assertTrue(result == InteractionResult.FAIL && player.getVehicle() == null,
                "player must not casually board a soldier-crewed vehicle without hijack");

        var copter = ModEntities.BLACKWATCH_HELICOPTER.get().create(level);
        h.assertTrue(copter != null, "helicopter created");
        h.assertTrue(LithiumVehicleCollision.isNarrowedEntity(truck)
                        && LithiumVehicleCollision.isNarrowedEntity(copter)
                        && !LithiumVehicleCollision.isNarrowedEntity(soldier),
                "LithiumVehicleCollision.isNarrowedEntity must match vehicles and helicopters only");

        copter.discard();
        soldier.discard();
        truck.discard();
        h.succeed();
    }

    @GameTest(template = "wall_test", batch = "audit_command_perm", timeoutTicks = 40)
    public static void blacklightFormCommandRequiresPermissionLevel2(GameTestHelper h) {
        var level = h.getLevel();
        var player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "low-perm-tester"));
        var source = player.createCommandSourceStack().withPermission(0);
        boolean rejected = false;
        try {
            level.getServer().getCommands().getDispatcher().execute("blacklight form blade", source);
        } catch (CommandSyntaxException expected) {
            rejected = true;
        }
        h.assertTrue(rejected, "/blacklight form must reject non-op callers with permission 0");
        h.succeed();
    }
}
