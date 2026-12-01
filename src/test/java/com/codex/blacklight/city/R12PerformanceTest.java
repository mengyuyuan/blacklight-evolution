package com.codex.blacklight.city;

import static org.junit.jupiter.api.Assertions.*;

import com.codex.blacklight.client.CityMassingRenderer;
import com.codex.blacklight.client.renderer.ConsumeAnatomy;
import com.codex.blacklight.config.BattlefieldVisualConfig;
import com.codex.blacklight.config.InfectionEcologyConfig;
import com.codex.blacklight.infection.InfectedPathBudget;
import java.util.List;
import org.junit.jupiter.api.Test;

final class R12PerformanceTest {

    @Test
    void infectedPathBudgetScalesWithDistanceAndStaggersByEntityId() {
        assertEquals(6, InfectedPathBudget.repathInterval(4.0 * 4.0));
        assertEquals(14, InfectedPathBudget.repathInterval(15.0 * 15.0));
        assertEquals(24, InfectedPathBudget.repathInterval(30.0 * 30.0));
        assertEquals(36, InfectedPathBudget.repathInterval(60.0 * 60.0));

        long t0 = InfectedPathBudget.nextRepathTick(100L, 0, 15.0 * 15.0);
        long t1 = InfectedPathBudget.nextRepathTick(100L, 1, 15.0 * 15.0);
        long t2 = InfectedPathBudget.nextRepathTick(100L, 2, 15.0 * 15.0);
        long t3 = InfectedPathBudget.nextRepathTick(100L, 3, 15.0 * 15.0);
        assertEquals(114L, t0);
        assertEquals(115L, t1);
        assertEquals(116L, t2);
        assertEquals(117L, t3);
        assertTrue(InfectedPathBudget.PRIORITY_PATHS_PER_TICK > InfectedPathBudget.STANDARD_PATHS_PER_TICK);
        assertTrue(InfectedPathBudget.consumeSlot(null, 100L, 10));
    }

    @Test
    void balancedPresetReducesGpuLoadAndDisablesDefaultPostChain() {
        var bal = BattlefieldVisualConfig.valuesFor(BattlefieldVisualConfig.QualityPreset.BALANCED);
        assertEquals(960, bal.massingDistance());
        assertEquals(240, bal.crowdCap());
        assertFalse(bal.postGrade());
        assertEquals(0.0, bal.postStrength(), 1e-6);

        var high = BattlefieldVisualConfig.valuesFor(BattlefieldVisualConfig.QualityPreset.HIGH);
        assertEquals(1440, high.massingDistance());
        assertTrue(high.postGrade());
    }

    @Test
    void emptyEcologyRulesAndNullConsumeAnatomyFastPath() {
        assertFalse(InfectionEcologyConfig.matches(null, List.of()));
        assertFalse(InfectionEcologyConfig.matches(null, null));
        assertTrue(ConsumeAnatomy.model(null).isEmpty());
        ConsumeAnatomy.clearCache();
    }

    @Test
    void cityMassingFogKeyQuantizesCoarselyToAvoidRebuildThrash() {
        int a = CityMassingRenderer.quantizeFogColor(0.56F, 0.56F, 0.56F);
        int b = CityMassingRenderer.quantizeFogColor(0.59F, 0.55F, 0.58F);
        int night = CityMassingRenderer.quantizeFogColor(0.06F, 0.09F, 0.14F);
        assertEquals(a, b, "Tiny sky fog drift should quantize to the same bucket");
        assertNotEquals(a, night, "Day vs night fog should quantize to distinct buckets");
    }
}
