package com.codex.blacklight.client.renderer;

import com.codex.blacklight.infection.TissueCore;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TissueShadingTest {
    @Test
    void shadeAndEmissiveRespectToggleAlphaAndLineageContrast() {
        boolean prev = TissueShading.enabled;
        try {
            TissueShading.enabled = false;
            assertEquals(0, TissueShading.emissive(0xff000000, 2, 1F, .5F, .8F, .9F, true, TissueCore.BLADE));
            assertEquals(0x80ffffff, TissueShading.shade(0x80123456, 3, -1F, .5F, 1F, .5F, 0F, 0F, TissueCore.CARAPACE));

            TissueShading.enabled = true;
            assertEquals(0, TissueShading.emissive(0x00ffffff, 2, .5F, .5F, 1F, 1F, true, TissueCore.BLADE));

            int restingFlesh = TissueShading.emissive(0xffffffff, 2, 1F, .5F, 0F, 0F, false, TissueCore.MUSCLE);
            int surgedFlesh = TissueShading.emissive(0xffffffff, 2, 1F, .5F, 1F, 1F, false, TissueCore.MUSCLE);
            assertNotEquals(0, restingFlesh);
            assertNotEquals(0, surgedFlesh);
            assertTrue((surgedFlesh >>> 24) > (restingFlesh >>> 24), "heartbeat and combat charge intensify exposed flesh glow");

            int seamGlow = TissueShading.emissive(0xffffffff, 3, .5F, .5F, .5F, 0F, false, TissueCore.CARAPACE);
            assertNotEquals(0, seamGlow, "newly erupting growth seams glow along the rupture border");

            int idleBlade = TissueShading.emissive(0xffffffff, 3, 1F, .5F, 0F, 0F, true, TissueCore.BLADE);
            int attackingBlade = TissueShading.emissive(0xffffffff, 3, 1F, .5F, .5F, .9F, true, TissueCore.BLADE);
            assertEquals(0, idleBlade);
            assertTrue((attackingBlade >>> 24) > 100, "attacking weapon edges flare molten crimson");

            int shadedCarapace = TissueShading.shade(0xc0ffffff, 3, -1F, 0F, 1F, .5F, 0F, 0F, TissueCore.CARAPACE);
            assertEquals(0xc0, shadedCarapace >>> 24);
        } finally {
            TissueShading.enabled = prev;
        }
    }
}
