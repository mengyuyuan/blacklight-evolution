package com.codex.blacklight.power;
import com.codex.blacklight.state.GrowthProgress;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class ConsumeProgressionTest {
    @Test void upgradesIncreaseThresholdAndMobilityWithoutLosingExistingSaveBits(){
        var before=GrowthProgress.EMPTY.buy(GrowthUpgrade.SLIME_DECAY_III).buy(GrowthUpgrade.VITALITY_IV);
        var first=before.buy(GrowthUpgrade.ASSIMILATION);
        var second=first.buy(GrowthUpgrade.ASSIMILATION_II).buy(GrowthUpgrade.SLIME_MOBILITY_III);
        assertEquals(.15F,ConsumeProgression.healthLimit(before));
        assertEquals(.20F,ConsumeProgression.healthLimit(first));
        assertEquals(.25F,ConsumeProgression.healthLimit(second));
        assertEquals(60,ConsumeProgression.absorbTicks(before));
        assertEquals(48,ConsumeProgression.absorbTicks(first));
        assertEquals(36,ConsumeProgression.absorbTicks(second));
        assertTrue(second.owns(GrowthUpgrade.SLIME_DECAY_III));
        assertTrue(second.owns(GrowthUpgrade.VITALITY_IV));
        assertEquals(second, new GrowthProgress(second.upgrades() | 524288, second.absorbed()));
        assertEquals(.20F,ConsumeProgression.crawlSpeed(second));
        assertEquals(GrowthUpgrade.ASSIMILATION,GrowthUpgrade.ASSIMILATION_II.requires());
        int bits=0;for(var upgrade:GrowthUpgrade.values()){assertEquals(0,bits&upgrade.bit);bits|=upgrade.bit;}
        assertEquals(bits,GrowthUpgrade.knownMask());
    }

    @Test
    void humanAssimilationLinksBiomassRankWithoutBypassingBosses() {
        assertFalse(ConsumeProgression.withinHumanAssimilation(19, 100, 0, false));
        assertTrue(ConsumeProgression.withinHumanAssimilation(24, 100, 2, false));
        assertFalse(ConsumeProgression.withinHumanAssimilation(25, 100, 2, false));
        assertTrue(ConsumeProgression.withinHumanAssimilation(1300, 1300, 640, false));
        assertFalse(ConsumeProgression.withinHumanAssimilation(1301, 1301, 640, false));
        assertFalse(ConsumeProgression.withinHumanAssimilation(20, 100, 640, true));
        assertFalse(ConsumeProgression.withinHumanAssimilation(Float.NaN, 100, 640, false));
        assertFalse(ConsumeProgression.withinHumanAssimilation(0, 100, 640, false));
    }
}
