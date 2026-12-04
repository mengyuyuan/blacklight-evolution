package com.codex.blacklight.infection;

import com.codex.blacklight.apex.ApexWorldData;
import com.codex.blacklight.infection.BuildingBiomassField.Point;
import com.codex.blacklight.infection.BuildingBiomassField.Stem;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BuildingBiomassMegaButtressTest {
    @Test
    void tallPlanWithTwelveStemsAndMegaButtressSurvivesNbtRoundTrip() {
        List<Stem> stems = new ArrayList<>();
        List<BlockPos> supports = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            double h = 148.0 - i * 8.0;
            stems.add(new Stem(List.of(
                    new Point(0.5, 0.0, 0.5),
                    new Point(0.5, 42.0, 2.0),
                    new Point(0.5, 92.0, 1.5),
                    new Point(0.5, h, 0.5)
            ), 3.4, 1.6, 700 + i * 200, 9000, -1));
            supports.add(new BlockPos(i, (int) h, -2));
        }
        for (int i = 0; i < 8; i++) {
            double r = i < 4 ? 4.6 : 2.8;
            stems.add(new Stem(List.of(
                    new Point(12.0 + i, 0.0, 4.0),
                    new Point(6.0, 28.0, 2.0),
                    new Point(0.5, 68.0 + i * 5.0, 0.5)
            ), r, r * 0.58, 1800 + i * 500, 8200, -1));
            supports.add(new BlockPos(12 + i, 0, 4));
        }
        BuildingBiomassPlan plan = new BuildingBiomassPlan(stems, supports);
        BuildingBiomassPlan reloaded = BuildingBiomassPlan.load(plan.save());
        assertNotNull(reloaded);
        assertEquals(12, reloaded.stems.size());
        assertEquals(4.6, reloaded.stems.get(4).radius(), 1e-6);
        assertTrue(reloaded.cells().stream().mapToInt(BuildingBiomassField.Cell::y).max().orElse(0) >= 140);
    }

    @Test
    void apexWorldDataTransitionsAndSkyOverrideRoundTrip() {
        ApexWorldData data = new ApexWorldData();
        assertFalse(data.active());
        assertEquals(0, data.stage());
        assertEquals(0, data.effectiveSkyStage());

        assertTrue(data.activate(100L, 1));
        assertTrue(data.active());
        assertEquals(1, data.stage());
        assertEquals(1, data.effectiveSkyStage());

        assertTrue(data.promoteStage(4, 500L));
        assertFalse(data.promoteStage(2, 600L));
        assertEquals(4, data.effectiveSkyStage());

        assertTrue(data.setSkyOverride(5));
        assertEquals(5, data.effectiveSkyStage());
        assertTrue(data.setSkyOverride(-1));
        assertEquals(4, data.effectiveSkyStage());
        assertEquals(8, data.effectiveGrowthSpeed());
        assertTrue(data.setGrowthSpeedOverride(15));
        assertEquals(15, data.effectiveGrowthSpeed());
        assertTrue(data.setGrowthSpeedOverride(0));
        assertEquals(8, data.effectiveGrowthSpeed());

        ApexWorldData restored = ApexWorldData.fromTag(data.toTag());
        assertTrue(restored.active());
        assertEquals(4, restored.stage());
        assertEquals(100L, restored.activatedAt());
        assertEquals(500L, restored.lastStageUpAt());

        assertTrue(restored.reset());
        assertFalse(restored.active());
        assertEquals(0, restored.effectiveSkyStage());
    }
}
