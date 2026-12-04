package com.codex.blacklight.apex;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class ApexVirusEngineTest {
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
}
