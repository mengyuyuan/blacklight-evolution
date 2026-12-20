package com.codex.blacklight.apex;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class ApexVirusEngineTest {
    @Test
    void automaticBreakthroughsFollowOutbreakDaysFromActivation() {
        var world = new ApexWorldData();
        long start = 454L;
        assertFalse(ApexVirusEngine.canAdvance(world, Long.MAX_VALUE, 24000));
        world.activate(start, 1);
        world.addEcosystemGeneMass(25_000);
        assertFalse(ApexVirusEngine.canAdvance(world, 24_415L, 24000));
        assertFalse(ApexVirusEngine.canAdvance(world, start - 1, 24000));
        int[] days = {5, 15, 35, 70};
        for (int i = 0; i < days.length; i++) {
            long gate = start + days[i] * 24_000L;
            assertFalse(ApexVirusEngine.canAdvance(world, gate - 1, 24000));
            assertTrue(ApexVirusEngine.canAdvance(world, gate, 24000));
            assertTrue(world.promoteStage(i + 2, gate));
            assertFalse(ApexVirusEngine.canAdvance(world, gate, 24000));
        }
        assertFalse(ApexVirusEngine.canAdvance(world, start + 200L * 24_000, 24000));
    }

    @Test
    void customDayLengthAndExistingStagesArePreserved() {
        var world = new ApexWorldData();
        world.activate(1_000_000L, 1);
        assertFalse(ApexVirusEngine.canAdvance(world, 1_000_999L, 200));
        assertTrue(ApexVirusEngine.canAdvance(world, 1_001_000L, 200));
        world.setStage(3, 1_001_002L);
        assertFalse(ApexVirusEngine.canAdvance(world, 1_006_999L, 200));
        assertEquals(3, world.effectiveSkyStage());
        assertTrue(ApexVirusEngine.canAdvance(world, 1_007_000L, 200));
        assertEquals(3, ApexVirusEngine.evaluateStage(3, 0, 0, 0, 0, 0, 600L));
    }

    @Test
    void offenseScalesMonotonicallyAndAdaptationIsCapped() {
        assertEquals(2.5D, ApexVirusEngine.stageOffenseBase(1));
        assertEquals(3.5D, ApexVirusEngine.stageOffenseBase(2));
        assertEquals(4.8D, ApexVirusEngine.stageOffenseBase(3));
        assertEquals(6.0D, ApexVirusEngine.stageOffenseBase(4));
        assertEquals(7.5D, ApexVirusEngine.stageOffenseBase(5));

        assertEquals(0.45F, ApexVirusEngine.adaptationReduction(5, false), 1e-4F);
        assertEquals(0.90F, ApexVirusEngine.adaptationReduction(10, false), 1e-4F);
        assertEquals(0.90F, ApexVirusEngine.adaptationReduction(99, false), 1e-4F);
        assertEquals(0.95F, ApexVirusEngine.adaptationReduction(10, true), 1e-4F);
        assertEquals(0.95F, ApexVirusEngine.adaptationReduction(50, true), 1e-4F);
    }

    @Test
    void autoStageThresholdsAdvancePredictably() {
        assertEquals(1, ApexVirusEngine.stageForTotals(0, 0, 0, 0));
        assertEquals(2, ApexVirusEngine.stageForTotals(5, 0, 0, 0));
        assertEquals(2, ApexVirusEngine.stageForTotals(0, 400, 0, 0));
        assertEquals(3, ApexVirusEngine.stageForTotals(15, 0, 0, 0));
        assertEquals(3, ApexVirusEngine.stageForTotals(0, 0, 3, 0));
        assertEquals(4, ApexVirusEngine.stageForTotals(30, 0, 0, 0));
        assertEquals(4, ApexVirusEngine.stageForTotals(0, 0, 0, 2));
        assertEquals(5, ApexVirusEngine.stageForTotals(50, 0, 0, 0));
        assertEquals(5, ApexVirusEngine.stageForTotals(0, 0, 0, 3));
    }

    @Test
    void nativeScalingIsRestrainedAndRealHpEvolutionTiersWork() {
        assertEquals(1.15D, ApexVirusEngine.nativeOffenseBase(1));
        assertEquals(1.80D, ApexVirusEngine.nativeOffenseBase(5));

        // 4 real HP tiers + 2x Consume bonus
        assertEquals(10, ApexVirusEngine.evolutionMassForMaxHp(20.0F, false, false, false));
        assertEquals(20, ApexVirusEngine.evolutionMassForMaxHp(20.0F, false, false, true));
        assertEquals(120, ApexVirusEngine.evolutionMassForMaxHp(500.0F, false, false, false));
        assertEquals(450, ApexVirusEngine.evolutionMassForMaxHp(2500.0F, false, false, false));
        assertEquals(1200, ApexVirusEngine.evolutionMassForMaxHp(12000.0F, false, false, false));
        assertEquals(2400, ApexVirusEngine.evolutionMassForMaxHp(100000.0F, false, false, true));

        // Ordinary mobs cannot surpass stage 2 alone; elites/bosses unlock stage 3..5
        assertEquals(2, ApexVirusEngine.stageForGeneMass(9500, false));
        assertEquals(5, ApexVirusEngine.stageForGeneMass(9500, true));

        var s1 = ApexMorphLimits.forStage(1, true);
        var s5 = ApexMorphLimits.forStage(5, true);
        assertEquals(1000.0F, s1.maxHealth());
        assertEquals(2, s1.maxSkillSlots());
        assertTrue(s5.unrestricted());
        assertEquals(6, s5.maxSkillSlots());
    }

    @Test
    void openingDefaultsKeepHumanStartAndApexAutoStartsOutbreak() {
        assertFalse(com.codex.blacklight.client.screen.OpeningChoiceScreen.DEFAULT_AWAKEN_PROTOTYPE);
        assertTrue(ApexService.shouldAutoStartOutbreak(true));
        assertFalse(ApexService.shouldAutoStartOutbreak(false));

        var hiveBuff = net.minecraft.resources.ResourceLocation.tryParse("mod:hive_regeneration");
        assertFalse(com.codex.blacklight.compat.ParasiteSupremacy.isBlockedEffectId(
                hiveBuff, "effect.mod.hive_regeneration",
                net.minecraft.world.effect.MobEffectCategory.BENEFICIAL, false));
        assertTrue(com.codex.blacklight.compat.ParasiteSupremacy.isBlockedEffectId(
                hiveBuff, "effect.mod.hive_regeneration",
                net.minecraft.world.effect.MobEffectCategory.HARMFUL, false));
        assertFalse(ApexNecrosisHandler.blockNecrosisHealWrite(null, 10.0F));
    }

    @Test
    void worldDataMultipliersAndDualTrackPacingWork() {
        var world = new ApexWorldData();
        assertEquals(1.0D, world.tissueGrowthMultiplier());
        world.activate(100L, 1);
        assertEquals(1.5D, world.tissueGrowthMultiplier());
        world.setStage(2, 700L);
        assertEquals(2.5D, world.tissueGrowthMultiplier());
        world.setStage(3, 1300L);
        assertEquals(4.0D, world.tissueGrowthMultiplier());
        world.setStage(4, 1900L);
        assertEquals(6.0D, world.tissueGrowthMultiplier());
        world.setStage(5, 2500L);
        assertEquals(8.0D, world.tissueGrowthMultiplier());

        assertEquals(450, world.addEcosystemGeneMass(450));
        assertEquals(ApexWorldData.MAX_ECOSYSTEM_GENE_MASS, world.addEcosystemGeneMass(2_000_000));
        var reloaded = ApexWorldData.fromTag(world.toTag());
        assertEquals(5, reloaded.stage());
        assertEquals(ApexWorldData.MAX_ECOSYSTEM_GENE_MASS, reloaded.ecosystemGeneMass());
        assertTrue(reloaded.reset());
        assertEquals(0, reloaded.ecosystemGeneMass());
        assertEquals(1.0D, reloaded.tissueGrowthMultiplier());

        assertEquals(0, ApexVirusEngine.classifyVictimTier(20.0F, true, false));
        assertEquals(1, ApexVirusEngine.classifyVictimTier(200.0F, true, false));
        assertEquals(2, ApexVirusEngine.classifyVictimTier(1000.0F, true, false));
        assertEquals(2, ApexVirusEngine.classifyVictimTier(20.0F, false, true));

        // 1 stage per step + 600-tick cooldown floor
        assertEquals(2, ApexVirusEngine.evaluateStage(1, 100, 20000, 10, 5, 20000, 600L));
        assertEquals(2, ApexVirusEngine.evaluateStage(2, 40, 6000, 6, 1, 8000, 599L));
        assertEquals(3, ApexVirusEngine.evaluateStage(2, 40, 6000, 6, 1, 8000, 600L));
        // Ecosystem evolution track unlocks III -> IV -> V without external boss kills
        assertEquals(3, ApexVirusEngine.evaluateStage(2, 0, 0, 0, 0, 3000, 600L));
        assertEquals(4, ApexVirusEngine.evaluateStage(3, 0, 0, 0, 0, 7500, 600L));
        assertEquals(5, ApexVirusEngine.evaluateStage(4, 0, 0, 0, 0, 15000, 600L));
    }
}
