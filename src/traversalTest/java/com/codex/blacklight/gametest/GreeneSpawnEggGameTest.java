package com.codex.blacklight.gametest;

import com.codex.blacklight.entity.EncounterKind;
import com.codex.blacklight.entity.EncounterMob;
import com.codex.blacklight.registry.EncounterEntities;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class GreeneSpawnEggGameTest {
    @GameTest(template = "wall_test", batch = "greene_spawn_eggs", timeoutTicks = 80)
    public static void spawnsSpiderAndGoddessPhasesIndependently(GameTestHelper h) {
        var level = h.getLevel();
        var eggs = EncounterEntities.allSpawnEggs();
        var baseEgg = BuiltInRegistries.ITEM.get(new ResourceLocation("blacklight", "elizabeth_greene_spawn_egg"));
        h.assertTrue(eggs.contains(baseEgg), "elizabeth_greene_spawn_egg missing from creative tab");
        h.assertTrue(eggs.contains(EncounterEntities.GREENE_SPIDER_EGG.get()), "greene_spider_spawn_egg missing from creative tab");
        h.assertTrue(eggs.contains(EncounterEntities.GREENE_GODDESS_EGG.get()), "greene_goddess_spawn_egg missing from creative tab");
        for (var egg : eggs) {
            h.assertTrue(egg.isEnabled(level.enabledFeatures()),
                    "spawn egg must be enabled for creative tab: " + BuiltInRegistries.ITEM.getKey(egg));
        }
        h.assertTrue(net.minecraftforge.common.ForgeSpawnEggItem.fromEntityType(EncounterEntities.CREATURES.get(EncounterKind.ELIZABETH_GREENE).get()) == baseEgg,
                "base Elizabeth Greene spawn egg lookup must remain unchanged");

        BlockPos floor = h.absolutePos(new BlockPos(8, 2, 8));
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                level.setBlockAndUpdate(floor.offset(dx, 0, dz), Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(floor.offset(dx, 1, dz), Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(floor.offset(dx, 2, dz), Blocks.AIR.defaultBlockState());
            }
        }
        var player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "greene-egg-tester"));
        player.setGameMode(GameType.CREATIVE);
        player.moveTo(floor.getX() + 0.5, floor.getY() + 1.0, floor.getZ() + 4.5, 180.0F, 0.0F);
        var hit = new BlockHitResult(Vec3.atCenterOf(floor).add(0, 0.5, 0), Direction.UP, floor, false);
        var searchBox = AABB.ofSize(Vec3.atCenterOf(floor.above()), 6, 6, 6);

        // Phase 1: Hive Spider
        var spiderStack = new ItemStack(EncounterEntities.GREENE_SPIDER_EGG.get());
        player.setItemInHand(InteractionHand.MAIN_HAND, spiderStack);
        var spiderUse = spiderStack.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit));
        h.assertTrue(spiderUse == InteractionResult.CONSUME, "spider spawn egg useOn must consume");
        var spiders = level.getEntitiesOfClass(EncounterMob.class, searchBox, m -> m.kind() == EncounterKind.ELIZABETH_GREENE);
        h.assertTrue(spiders.size() == 1, "expected 1 spider phase Greene");
        var spider = spiders.get(0);
        h.assertTrue(spider.greeneOutbreak(), "spider phase must set greeneOutbreak");
        h.assertTrue(spider.spider.first() && spider.spider.live(), "spider phase must enter live SpiderPhase");
        h.assertTrue(!spider.goddess.active(), "spider phase must not enter GoddessEncounter immediately");
        h.assertTrue(Math.abs(spider.getHealth() - spider.getMaxHealth()) < 1.0F, "spider must spawn at full health");
        h.assertTrue(spider.getPickResult().is(EncounterEntities.GREENE_SPIDER_EGG.get()), "pick result must match spider egg");
        spider.discard();

        // Phase 2: Airborne Goddess
        var goddessStack = new ItemStack(EncounterEntities.GREENE_GODDESS_EGG.get());
        player.setItemInHand(InteractionHand.MAIN_HAND, goddessStack);
        var goddessUse = goddessStack.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit));
        h.assertTrue(goddessUse == InteractionResult.CONSUME, "goddess spawn egg useOn must consume");
        var goddesses = level.getEntitiesOfClass(EncounterMob.class, searchBox, m -> m.kind() == EncounterKind.ELIZABETH_GREENE);
        h.assertTrue(goddesses.size() == 1, "expected 1 goddess phase Greene");
        var goddess = goddesses.get(0);
        h.assertTrue(goddess.greeneOutbreak(), "goddess phase must set greeneOutbreak");
        h.assertTrue(!goddess.spider.first(), "goddess phase must bypass spider phase");
        h.assertTrue(goddess.goddess.active() && goddess.goddess.damageable(), "goddess phase must be active and damageable");
        h.assertTrue(Math.abs(goddess.getHealth() - goddess.getMaxHealth()) < 1.0F, "goddess must spawn at full health");
        h.assertTrue(goddess.getPickResult().is(EncounterEntities.GREENE_GODDESS_EGG.get()), "pick result must match goddess egg");

        var saved = new CompoundTag();
        goddess.saveWithoutId(saved);
        goddess.discard();
        var reloaded = EncounterEntities.CREATURES.get(EncounterKind.ELIZABETH_GREENE).get().create(level);
        h.assertTrue(reloaded != null, "reloaded instance must exist");
        reloaded.load(saved);
        level.addFreshEntity(reloaded);
        h.assertTrue(reloaded.greeneOutbreak() && reloaded.goddess.active() && reloaded.goddess.damageable(),
                "goddess phase must persist across save/load");
        reloaded.discard();
        h.succeed();
    }
}
