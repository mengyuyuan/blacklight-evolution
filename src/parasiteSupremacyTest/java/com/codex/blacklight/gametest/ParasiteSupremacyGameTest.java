package com.codex.blacklight.gametest;

import com.codex.blacklight.apex.ApexWorldData;
import com.codex.blacklight.combat.DevastatorDamage;
import com.codex.blacklight.compat.ParasiteSupremacy;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.infection.BuildingBiomassField;
import com.codex.blacklight.infection.BuildingBiomassPlan;
import com.codex.blacklight.infection.NativeInfection;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.state.BlacklightState;
import com.fake.srparasites.FakeParasiteMod;
import com.mojang.authlib.GameProfile;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class ParasiteSupremacyGameTest {
    private static Vec3 center(GameTestHelper h) {
        return h.absolutePos(new BlockPos(5, 130, 5)).getCenter();
    }

    private static net.minecraft.server.level.ServerPlayer prototypePlayer(ServerLevel level, Vec3 pos) {
        var profile = new GameProfile(UUID.randomUUID(), "ApexProto");
        var p = new net.minecraft.server.level.ServerPlayer(level.getServer(),level,profile);
        p.connection = FakePlayerFactory.get(level,profile).connection;
        p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        p.setPos(pos);
        p.setHealth(p.getMaxHealth());
        BlacklightInfectionSystem.awaken(p);
        BlacklightState state = ModAttachments.getData(p, ModAttachments.PLAYER_STATE);
        state.setPrototypeMode(true);
        ModAttachments.setData(p, ModAttachments.PLAYER_STATE, state);
        return p;
    }

    @GameTest(template = "wall_test", timeoutTicks = 40, batch = "parasite_supremacy")
    public static void bossesAndUnitsRejectCallOfTheHiveNormalAndForced(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Vec3 pos = center(h);
        var supreme = ModEntities.SUPREME_HUNTER.get().create(level);
        var hydra = ModEntities.BLACKLIGHT_HYDRA.get().create(level);
        var hive = ModEntities.BLACKLIGHT_HIVE.get().create(level);
        var hunter = ModEntities.BLACKLIGHT_HUNTER.get().create(level);
        var infected = ModEntities.COMMON_INFECTED.get().create(level);
        var proto = prototypePlayer(level, pos);
        List<LivingEntity> units = List.of(supreme, hydra, hive, hunter, infected, proto);
        for (net.minecraft.world.entity.Mob e : List.of(supreme, hydra, hive, hunter, infected)) {
            e.setNoAi(true);
            e.setPos(pos);
            level.addFreshEntity(e);
        }
        try {
            for (LivingEntity unit : units) {
                boolean accepted = FakeParasiteMod.tryApplyCoth(unit);
                h.assertTrue(!accepted && !unit.hasEffect(FakeParasiteMod.coth()),
                        "Blacklight unit/prototype must reject COTH even via forceAddEffect: " + unit.getType());
            }
            h.succeed();
        } finally {
            for (LivingEntity e : List.of(supreme, hydra, hive, hunter, infected)) {
                e.discard();
            }
        }
    }

    @GameTest(template = "wall_test", timeoutTicks = 40, batch = "parasite_supremacy")
    public static void externalForcedDiscardAndSetHealthZeroBlockedWhileVanillaKillWorks(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Vec3 pos = center(h);
        var supreme = ModEntities.SUPREME_HUNTER.get().create(level);
        var hydra = ModEntities.BLACKLIGHT_HYDRA.get().create(level);
        supreme.setNoAi(true);
        hydra.setNoAi(true);
        supreme.setPos(pos);
        hydra.setPos(pos.add(2, 0, 0));
        level.addFreshEntity(supreme);
        level.addFreshEntity(hydra);
        try {
            FakeParasiteMod.tryForceDiscard(supreme);
            FakeParasiteMod.tryForceSetHealthZero(supreme);
            FakeParasiteMod.tryForceDiscard(hydra);
            FakeParasiteMod.tryForceSetHealthZero(hydra);

            h.assertTrue(!supreme.isRemoved() && supreme.isAlive() && supreme.getHealth() > 0F,
                    "External parasite discard/setHealth(0) must be blocked on Supreme Hunter");
            h.assertTrue(!hydra.isRemoved() && hydra.isAlive() && hydra.getHealth() > 0F,
                    "External parasite discard/setHealth(0) must be blocked on Hydra");

            // Legitimate Blacklight own discard and vanilla genericKill must still work.
            supreme.discard();
            hydra.hurt(level.damageSources().genericKill(), Float.MAX_VALUE);
            h.assertTrue(supreme.isRemoved(), "Own Blacklight discard must still remove entity");
            h.assertTrue(hydra.isDeadOrDying() || hydra.getHealth() <= 0F, "Vanilla /kill must still kill");
            h.succeed();
        } finally {
            if (!supreme.isRemoved()) supreme.discard();
            if (!hydra.isRemoved()) hydra.discard();
        }
    }

    @GameTest(template = "wall_test", timeoutTicks = 40, batch = "parasite_supremacy")
    public static void bossSixTimesDamagePiercesParasiteTenHpCap(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Vec3 pos = center(h);
        var boss = ModEntities.SUPREME_HUNTER.get().create(level);
        var parasite = FakeParasiteMod.adaptedType.create(level);
        boss.setNoAi(true);
        parasite.setNoAi(true);
        boss.setPos(pos);
        parasite.setPos(pos.add(2, 0, 0));
        level.addFreshEntity(boss);
        level.addFreshEntity(parasite);
        try {
            boss.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(20.0D);
            float before = parasite.getHealth();
            boolean hit = boss.doHurtTarget(parasite);
            float after = parasite.getHealth();
            h.assertTrue(hit, "Boss melee attack must be accepted");
            h.assertTrue(before - after >= 119.0F,
                    "Expected 6x melee damage (120 HP) piercing 10 HP cap, but dealt " + (before - after) + " (hp=" + after + ")");

            parasite.invulnerableTime = 0;
            float before2 = parasite.getHealth();
            boolean skillHit = ParasiteSupremacy.hurt(parasite, level.damageSources().mobAttack(boss), 20.0F);
            float after2 = parasite.getHealth();
            h.assertTrue(skillHit, "Boss skill attack must be accepted");
            h.assertTrue(before2 - after2 >= 119.0F,
                    "Expected 6x skill damage (120 HP) piercing 10 HP cap, but dealt " + (before2 - after2) + " (hp=" + after2 + ")");
            h.succeed();
        } finally {
            boss.discard();
            parasite.discard();
        }
    }

    @GameTest(template = "wall_test", timeoutTicks = 40, batch = "parasite_supremacy")
    public static void prototypePlayerSixTimesDamagePiercesParasiteTenHpCap(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Vec3 pos = center(h);
        var proto = prototypePlayer(level, pos);
        var parasite = FakeParasiteMod.adaptedType.create(level);
        parasite.setNoAi(true);
        parasite.setPos(pos.add(2, 0, 0));
        level.addFreshEntity(parasite);
        try {
            float before = parasite.getHealth();
            boolean skillHit = ParasiteSupremacy.hurt(parasite, level.damageSources().playerAttack(proto), 15.0F);
            float after = parasite.getHealth();
            h.assertTrue(skillHit, "Prototype skill attack must be accepted");
            h.assertTrue(before - after >= 89.0F,
                    "Expected 6x player skill damage (90 HP) piercing 10 HP cap, but dealt " + (before - after) + " (hp=" + after + ")");

            parasite.invulnerableTime = 0;
            float before2 = parasite.getHealth();
            boolean devHit = DevastatorDamage.hurt(proto, parasite, 15.0F);
            float after2 = parasite.getHealth();
            h.assertTrue(devHit, "Prototype devastator attack must be accepted");
            h.assertTrue(before2 - after2 >= 89.0F,
                    "Expected 6x player devastator damage (90 HP) piercing 10 HP cap, but dealt " + (before2 - after2) + " (hp=" + after2 + ")");
            h.succeed();
        } finally {
            parasite.discard();
        }
    }

    @GameTest(template = "wall_test", timeoutTicks = 60, batch = "parasite_supremacy")
    public static void blacklightInfectionPenetratesEffectImmuneParasiteAndFlipsAllegiance(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Vec3 pos = center(h);
        var boss = ModEntities.SUPREME_HUNTER.get().create(level);
        var parasiteA = FakeParasiteMod.adaptedType.create(level);
        var parasiteB = FakeParasiteMod.adaptedType.create(level);
        boss.setNoAi(true);
        boss.setPos(pos);
        parasiteA.setPos(pos.add(2, 0, 0));
        parasiteB.setPos(pos.add(4, 0, 0));
        level.addFreshEntity(boss);
        level.addFreshEntity(parasiteA);
        level.addFreshEntity(parasiteB);
        try {
            boolean infected = BlacklightInfectionSystem.infect(parasiteA, boss);
            h.assertTrue(infected, "Blacklight must infect effect-immune parasite");
            h.assertTrue(BlacklightInfectionSystem.isInfected(parasiteA), "ParasiteA must report isInfected == true");
            h.assertTrue(NativeInfection.active(parasiteA), "ParasiteA must activate NativeInfection");

            parasiteA.setTarget(boss);
            h.assertTrue(parasiteA.getTarget() == null, "Infected parasite must refuse targeting Blacklight boss");

            h.runAfterDelay(25, () -> {
                try {
                    h.assertTrue(parasiteA.getTarget() == parasiteB,
                            "Infected parasite must turn against uninfected parasiteB, target=" + parasiteA.getTarget());
                    h.succeed();
                } finally {
                    boss.discard();
                    parasiteA.discard();
                    parasiteB.discard();
                }
            });
        } catch (Throwable failure) {
            boss.discard();
            parasiteA.discard();
            parasiteB.discard();
            throw failure;
        }
    }

    @GameTest(template = "wall_test", timeoutTicks = 40, batch = "parasite_supremacy")
    public static void bossIncomingDefenseProtectsSupremeHunterAgainstParasiteSpike(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Vec3 pos = center(h);
        var boss = ModEntities.SUPREME_HUNTER.get().create(level);
        var parasite = FakeParasiteMod.adaptedType.create(level);
        boss.setNoAi(true);
        parasite.setNoAi(true);
        boss.setPos(pos);
        parasite.setPos(pos.add(2, 0, 0));
        level.addFreshEntity(boss);
        level.addFreshEntity(parasite);
        try {
            float maxHp = boss.getMaxHealth();
            float before = boss.getHealth();
            boss.hurt(level.damageSources().mobAttack(parasite), 1000.0F);
            float dealt = before - boss.getHealth();
            h.assertTrue(boss.isAlive() && dealt <= maxHp * 0.16F,
                    "External 1000 HP spike on Supreme Hunter must be capped (dealt=" + dealt + ", maxHp=" + maxHp + ")");
            h.succeed();
        } finally {
            boss.discard();
            parasite.discard();
        }
    }

    @GameTest(template = "wall_test", timeoutTicks = 40, batch = "parasite_supremacy")
    public static void tallSteppedSkyscraperGrowsAboveSeventyTwoWithMegaButtress(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos origin = h.absolutePos(new BlockPos(5, 2, 5));
        if (origin.getY() + 100 >= level.getMaxBuildHeight()) {
            origin = new BlockPos(origin.getX(), Math.max(level.getMinBuildHeight() + 4, level.getMaxBuildHeight() - 120), origin.getZ());
        }
        java.util.List<BlockPos> placed = new java.util.ArrayList<>();
        ApexWorldData apex = ApexWorldData.get(level);
        try {
            apex.setStage(4, level.getGameTime());
            for (int y = 0; y <= 96; y++) {
                int depth = y >= 45 ? 3 : 1;
                for (int dx = -4; dx <= 4; dx++) {
                    BlockPos p = origin.offset(dx, y, -depth);
                    level.setBlock(p, Blocks.STONE.defaultBlockState(), 2);
                    placed.add(p);
                }
            }
            for (int z = 8; z <= 18; z++) {
                for (int x = -12; x <= 12; x++) {
                    BlockPos pad = origin.offset(x, -1, z);
                    level.setBlock(pad, Blocks.STONE.defaultBlockState(), 2);
                    placed.add(pad);
                }
            }
            BuildingBiomassPlan plan = BuildingBiomassPlan.find(level, origin, Direction.SOUTH, 12345L);
            h.assertTrue(plan != null, "Stepped 96-block skyscraper must produce a valid BuildingBiomassPlan");
            int maxY = plan.cells().stream().mapToInt(BuildingBiomassField.Cell::y).max().orElse(0);
            h.assertTrue(maxY >= 78, "Tall skyscraper vines must climb past old 72-block cap across setbacks, got maxY=" + maxY);
            boolean hasMegaButtress = plan.stems.stream().anyMatch(stem ->
                    stem.radius() >= 2.8 && stem.points().stream().anyMatch(pt -> Math.abs(pt.z()) >= 8.0));
            h.assertTrue(hasMegaButtress, "Late-stage skyscraper must spawn street-anchored mega-buttress support");
            BuildingBiomassPlan reloaded = BuildingBiomassPlan.load(plan.save());
            h.assertTrue(reloaded != null && reloaded.stems.size() == plan.stems.size(),
                    "Upgraded skyscraper biomass plan must survive save/load");
            h.succeed();
        } finally {
            apex.reset();
            for (BlockPos p : placed) {
                level.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
            }
        }
    }

    @GameTest(template = "wall_test", timeoutTicks = 40, batch = "parasite_supremacy")
    public static void apexChoiceActivatesWorldModeAndStageUpdatesSky(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        ApexWorldData data = ApexWorldData.get(level);
        try {
            data.reset();
            h.assertTrue(!data.active() && data.effectiveSkyStage() == 0,
                    "ApexWorldData should start inactive with sky stage 0");
            data.activate(level.getGameTime(), 1);
            h.assertTrue(data.active() && data.stage() == 1 && data.effectiveSkyStage() == 1,
                    "Activating Apex Mode must bring world & sky stage to 1");
            data.setStage(5, level.getGameTime() + 10L);
            h.assertTrue(data.effectiveSkyStage() == 5,
                    "Stage V Apex progression must follow into sky stage 5");
            data.setSkyOverride(2);
            h.assertTrue(data.effectiveSkyStage() == 2 && data.stage() == 5,
                    "Manual sky override must decouple sky stage cleanly without lowering world stage");
            data.setSkyOverride(-1);
            h.assertTrue(data.effectiveSkyStage() == 5,
                    "Auto sky mode must resume tracking world stage 5");
            com.codex.blacklight.apex.ApexService.broadcastWorld(level.getServer(), true, true);
            h.assertTrue(!com.codex.blacklight.registry.ModItems.APEX_GENE_SAMPLE.get().getDefaultInstance().isEmpty(),
                    "Apex Gene Sample item must be registered and instantiable");
            h.assertTrue(com.codex.blacklight.apex.ApexService.detectParasiteMods() != null,
                    "Parasite mod scanner must complete without error");
            h.succeed();
        } finally {
            data.reset();
        }
    }

    @GameTest(template = "wall_test", timeoutTicks = 40, batch = "parasite_supremacy")
    public static void apexStageThreeReverseAdaptationReducesDamage(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Vec3 pos = center(h);
        ApexWorldData data = ApexWorldData.get(level);
        var boss = ModEntities.SUPREME_HUNTER.get().create(level);
        var parasite = FakeParasiteMod.adaptedType.create(level);
        boss.setNoAi(true);
        parasite.setNoAi(true);
        boss.setPos(pos);
        parasite.setPos(pos.add(2, 0, 0));
        level.addFreshEntity(boss);
        level.addFreshEntity(parasite);
        try {
            data.activate(level.getGameTime(), 3);
            boss.invulnerableTime = 0;
            float beforeFirst = boss.getHealth();
            boss.hurt(level.damageSources().mobAttack(parasite), 40.0F);
            float firstDealt = beforeFirst - boss.getHealth();
            for (int i = 0; i < 8; i++) {
                boss.invulnerableTime = 0;
                boss.setHealth(boss.getMaxHealth());
                boss.hurt(level.damageSources().mobAttack(parasite), 40.0F);
            }
            int rank = com.codex.blacklight.apex.ApexVirusEngine.adaptationRank(
                    boss, com.codex.blacklight.apex.ApexVirusEngine.speciesKey(parasite));
            boss.invulnerableTime = 0;
            boss.setHealth(boss.getMaxHealth());
            float beforeFinal = boss.getHealth();
            boss.hurt(level.damageSources().mobAttack(parasite), 40.0F);
            float finalDealt = beforeFinal - boss.getHealth();
            h.assertTrue(rank >= 9 && finalDealt < firstDealt * 0.35F,
                    "Stage III Reverse Adaptation must grow to rank " + rank + " and slash damage (" + firstDealt + " -> " + finalDealt + ")");
            h.succeed();
        } finally {
            data.reset();
            boss.discard();
            parasite.discard();
        }
    }

    @GameTest(template = "wall_test", timeoutTicks = 40, batch = "parasite_supremacy")
    public static void apexStageFourNecrosisBlocksHealShredsMaxHpAndExecutes(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Vec3 pos = center(h);
        ApexWorldData data = ApexWorldData.get(level);
        var boss = ModEntities.SUPREME_HUNTER.get().create(level);
        var parasite = FakeParasiteMod.adaptedType.create(level);
        boss.setNoAi(true);
        parasite.setNoAi(true);
        boss.setPos(pos);
        parasite.setPos(pos.add(2, 0, 0));
        level.addFreshEntity(boss);
        level.addFreshEntity(parasite);
        try {
            data.activate(level.getGameTime(), 4);
            float initialMax = parasite.getMaxHealth();
            com.codex.blacklight.compat.ParasiteSupremacy.hurt(
                    parasite, level.damageSources().mobAttack(boss), 4.0F);
            h.assertTrue(com.codex.blacklight.apex.ApexNecrosisHandler.isNecrotic(parasite),
                    "Stage IV hit must inflict 6s Apex Necrosis");
            h.assertTrue(parasite.getMaxHealth() < initialMax,
                    "Stage IV hit must shred target MAX_HEALTH (" + initialMax + " -> " + parasite.getMaxHealth() + ")");

            float hpAfterHit = parasite.getHealth();
            parasite.heal(50.0F);
            h.assertTrue(parasite.getHealth() <= hpAfterHit + 0.05F,
                    "Necrosis must block LivingHealEvent healing (was " + hpAfterHit + ", now " + parasite.getHealth() + ")");
            parasite.setHealth(hpAfterHit + 25.0F);
            h.assertTrue(parasite.getHealth() <= hpAfterHit + 0.05F,
                    "Necrosis must block direct upward setHealth heal writes");

            parasite.invulnerableTime = 0;
            com.codex.blacklight.compat.ParasiteSupremacy.hurt(
                    parasite, level.damageSources().mobAttack(boss), 500.0F);
            h.assertTrue(!parasite.isAlive() || parasite.isRemoved(),
                    "Stage IV execution threshold must cleanly kill external target");
            h.succeed();
        } finally {
            data.reset();
            boss.discard();
            parasite.discard();
        }
    }

    @GameTest(template = "wall_test", timeoutTicks = 40, batch = "parasite_supremacy")
    public static void apexStageFiveRetaliationPreventsLethalSpikeAndReflects(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Vec3 pos = center(h);
        ApexWorldData data = ApexWorldData.get(level);
        var boss = ModEntities.SUPREME_HUNTER.get().create(level);
        var parasite = FakeParasiteMod.adaptedType.create(level);
        boss.setNoAi(true);
        parasite.setNoAi(true);
        boss.setPos(pos);
        parasite.setPos(pos.add(2, 0, 0));
        level.addFreshEntity(boss);
        level.addFreshEntity(parasite);
        try {
            data.activate(level.getGameTime(), 5);
            boss.setHealth(10.0F);
            float parasiteBefore = parasite.getHealth();
            boss.invulnerableTime = 0;
            boss.hurt(level.damageSources().mobAttack(parasite), 50000.0F);
            h.assertTrue(boss.isAlive() && boss.getHealth() >= boss.getMaxHealth() * 0.24F,
                    "Stage V Lethal Retaliation must save defender at >=25% max HP (hp=" + boss.getHealth() + ")");
            h.assertTrue(!parasite.isAlive() || parasite.getHealth() < parasiteBefore,
                    "Stage V Lethal Retaliation must reflect damage onto external attacker");
            h.succeed();
        } finally {
            data.reset();
            boss.discard();
            parasite.discard();
        }
    }

    @GameTest(template = "wall_test", timeoutTicks = 40, batch = "parasite_supremacy")
    public static void apexStageFiveDomainPulseStripsBuffsDamagesAndHijacksParasite(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Vec3 pos = center(h);
        ApexWorldData data = ApexWorldData.get(level);
        var boss = ModEntities.SUPREME_HUNTER.get().create(level);
        var parasite = FakeParasiteMod.adaptedType.create(level);
        boss.setNoAi(true);
        parasite.setNoAi(true);
        boss.setPos(pos);
        parasite.setPos(pos.add(4, 0, 0));
        level.addFreshEntity(boss);
        level.addFreshEntity(parasite);
        try {
            data.activate(level.getGameTime(), 5);
            parasite.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                    net.minecraft.world.effect.MobEffects.DAMAGE_BOOST, 200, 2));
            parasite.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                    net.minecraft.world.effect.MobEffects.REGENERATION, 200, 1));
            parasite.setHealth(parasite.getMaxHealth() * 0.40F);

            int affected = com.codex.blacklight.apex.ApexDomainPulse.trigger(boss, false);
            h.assertTrue(affected >= 1, "Domain Pulse must affect nearby external parasite");
            h.assertTrue(!parasite.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST)
                            && !parasite.hasEffect(net.minecraft.world.effect.MobEffects.REGENERATION),
                    "Domain Pulse must strip BENEFICIAL buffs from hostile external targets");
            h.assertTrue(!parasite.isAlive()
                            || com.codex.blacklight.infection.BlacklightInfectionSystem.isInfected(parasite),
                    "Weakened <50% HP parasite caught in Stage V Domain Pulse must flip to Blacklight allegiance or perish");
            h.succeed();
        } finally {
            data.reset();
            boss.discard();
            parasite.discard();
        }
    }

    @GameTest(template = "wall_test", timeoutTicks = 40, batch = "parasite_supremacy")
    public static void apexTerrainWavefrontSpreadsFastAndDevoursBlocks(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos origin = h.absolutePos(new BlockPos(5, 2, 5));
        ApexWorldData data = ApexWorldData.get(level);
        java.util.List<BlockPos> placed = new java.util.ArrayList<>();
        try {
            data.activate(level.getGameTime(), 4);
            for (int dx = -4; dx <= 4; dx++) {
                for (int dz = -4; dz <= 4; dz++) {
                    BlockPos p = origin.offset(dx, 0, dz);
                    boolean middle = Math.abs(dx) <= 1 && Math.abs(dz) <= 1;
                    level.setBlock(p, (middle ? Blocks.SCULK : Blocks.STONE).defaultBlockState(), 2);
                    placed.add(p);
                }
            }
            com.codex.blacklight.apex.ApexTerrainSpread.seedWave(level, origin);
            int converted = com.codex.blacklight.apex.ApexTerrainSpread.stepWave(level, 60);
            h.assertTrue(converted >= 20, "Apex wavefront must convert >=20 exposed/rival blocks in one pulse, got " + converted);
            h.assertTrue(com.codex.blacklight.apex.ApexTerrainSpread.isOwnBlacklightBlock(level.getBlockState(origin)),
                    "Rival sculk block at wave origin must be devoured into Blacklight terrain");
            h.succeed();
        } finally {
            data.reset();
            for (BlockPos p : placed) {
                level.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
            }
        }
    }

    @GameTest(template = "wall_test", timeoutTicks = 40, batch = "parasite_supremacy")
    public static void blacklightTerrainBlocksRivalOverwriteAndCounterDevours(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos origin = h.absolutePos(new BlockPos(5, 2, 5));
        BlockPos rivalPos = origin.east();
        try {
            level.setBlock(origin, com.codex.blacklight.registry.ModBlocks.HIVE_FLESH.get().defaultBlockState(), 3);
            level.setBlock(rivalPos, Blocks.SCULK.defaultBlockState(), 3);
            boolean overwritten = level.setBlock(origin, Blocks.SCULK.defaultBlockState(), 3);
            h.assertTrue(!overwritten, "Rival sculk/parasite setBlock overwrite against Blacklight block must be blocked");
            h.assertTrue(level.getBlockState(origin).is(com.codex.blacklight.registry.ModBlocks.HIVE_FLESH.get()),
                    "Blacklight HIVE_FLESH must survive rival overwrite attempt");
            com.codex.blacklight.apex.ApexTerrainSpread.stepWave(level, 30);
            h.assertTrue(com.codex.blacklight.apex.ApexTerrainSpread.isOwnBlacklightBlock(level.getBlockState(rivalPos)),
                    "Intercepted adjacent rival block must be counter-devoured by Blacklight wavefront");
            h.succeed();
        } finally {
            level.setBlock(origin, Blocks.AIR.defaultBlockState(), 2);
            level.setBlock(rivalPos, Blocks.AIR.defaultBlockState(), 2);
        }
    }

    @GameTest(template = "wall_test", timeoutTicks = 40, batch = "parasite_supremacy")
    public static void apexStageTwoEclipsesSunlightAndAcceptsNativeHighHpProgress(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Vec3 pos = center(h);
        ApexWorldData data = ApexWorldData.get(level);
        var proto = prototypePlayer(level, pos);
        var hunter = ModEntities.BLACKLIGHT_HUNTER.get().create(level);
        var zombie = net.minecraft.world.entity.EntityType.ZOMBIE.create(level);
        long prevTime = level.getDayTime();
        try {
            data.activate(level.getGameTime(), 1);
            var evo = ModAttachments.getData(proto, ModAttachments.APEX_EVOLUTION).copy();
            evo.setStage(1);
            ModAttachments.setData(proto, ModAttachments.APEX_EVOLUTION, evo);

            hunter.setNoAi(true);
            hunter.setPos(pos.add(2, 0, 0));
            level.addFreshEntity(hunter);
            com.codex.blacklight.apex.ApexVirusEngine.awardEvolutionProgress(proto, hunter, true);
            h.assertTrue(data.stage() >= 2,
                    "Consuming high-HP native Blacklight boss in Stage 1 must unlock advancement to Stage 2+ (stage=" + data.stage() + ")");

            level.setDayTime(6000L);
            zombie.setNoAi(true);
            zombie.setPos(pos.x + 4, level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, (int) pos.x + 4, (int) pos.z) + 1.0, pos.z);
            level.addFreshEntity(zombie);
            BlacklightInfectionSystem.infect(zombie, null);

            var sunBurnMethod = net.minecraft.world.entity.Mob.class.getDeclaredMethod("isSunBurnTick");
            sunBurnMethod.setAccessible(true);
            boolean sunBurn = (boolean) sunBurnMethod.invoke(zombie);
            h.assertTrue(!sunBurn, "Stage II+ Sun Eclipse must suppress daylight sun burn on Blacklight/infected units");
            h.succeed();
        } catch (ReflectiveOperationException ex) {
            h.fail("Failed invoking isSunBurnTick: " + ex.getMessage());
        } finally {
            level.setDayTime(prevTime);
            data.reset();
            ModAttachments.setData(proto, ModAttachments.APEX_EVOLUTION, new com.codex.blacklight.apex.ApexEvolutionState());
            if (!hunter.isRemoved()) hunter.discard();
            if (!zombie.isRemoved()) zombie.discard();
        }
    }

    @GameTest(template = "wall_test", timeoutTicks = 40, batch = "parasite_supremacy")
    public static void universalMorphSpawnsNoSaveBodyExecutesSkillAndCleansUp(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Vec3 pos = center(h);
        var proto = prototypePlayer(level, pos);
        var hunter = ModEntities.BLACKLIGHT_HUNTER.get().create(level);
        hunter.setNoAi(true);
        hunter.setPos(pos.add(2, 0, 0));
        level.addFreshEntity(hunter);
        try {
            var identity = com.codex.blacklight.disguise.DisguiseIdentity.capture(hunter, true);
            h.assertTrue(identity.valid(), "Must capture non-vanilla boss entity into DisguiseIdentity");
            h.assertTrue(identity.profile().stats().fullCapture() && identity.profile().stats().maxHealth() >= 500F,
                    "Full capture must preserve high-HP stats snapshot");
            h.assertTrue(identity.profile().skills().size() >= 2,
                    "Captured boss must expose extracted skills with keybinds");

            com.codex.blacklight.disguise.DisguiseSystem.captured(proto, identity);
            var lib = ModAttachments.getData(proto, ModAttachments.DISGUISE_LIBRARY);
            int revBefore = lib.revision();
            com.codex.blacklight.disguise.DisguiseSystem.rebindSkill(proto, revBefore, 0, 0, 80);
            var libAfter = ModAttachments.getData(proto, ModAttachments.DISGUISE_LIBRARY);
            h.assertTrue(libAfter.revision() != revBefore && libAfter.identities().get(0).profile().skills().get(0).boundKeyCode() == 80,
                    "Skill key rebinding must persist in DISGUISE_LIBRARY and increment revision");

            var state = ModAttachments.getData(proto, ModAttachments.PLAYER_STATE);
            state.setDisguised(true);
            ModAttachments.setData(proto, ModAttachments.PLAYER_STATE, state);
            com.codex.blacklight.disguise.MorphBodyManager.ensureAndTickBody(proto);

            var body = com.codex.blacklight.disguise.MorphBodyManager.activeBody(proto);
            h.assertTrue(body != null && body.isAlive() && com.codex.blacklight.disguise.MorphBodyManager.isMorphBody(body),
                    "MorphBodyManager must spawn live symbiont body for morphed player");
            h.assertTrue(!body.shouldBeSaved(), "MorphBodyNoSaveMixin must prevent chunk serialization of MorphBody");

            boolean skillRan = com.codex.blacklight.disguise.MorphSkillExecutor.triggerSlot(proto, 0);
            h.assertTrue(skillRan, "Extracted morph skill slot 0 must execute cleanly on live body");

            com.codex.blacklight.disguise.DisguiseSystem.endForModeExit(proto);
            h.assertTrue(com.codex.blacklight.disguise.MorphBodyManager.activeBody(proto) == null && body.isRemoved(),
                    "Exiting morph mode must cleanly discard live symbiont body");
            h.succeed();
        } finally {
            com.codex.blacklight.disguise.DisguiseSystem.endForModeExit(proto);
            if (!hunter.isRemoved()) hunter.discard();
            ModAttachments.setData(proto, ModAttachments.DISGUISE_LIBRARY, com.codex.blacklight.disguise.DisguiseLibrary.EMPTY);
            ModAttachments.setData(proto, ModAttachments.DISGUISE_IDENTITY, com.codex.blacklight.disguise.DisguiseIdentity.EMPTY);
        }
    }
}
