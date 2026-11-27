package com.codex.blacklight.city;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class FordCarrierR9Test {
    @Test
    void ford3dCarrierHasFarAftStealthIslandAndOpenMidshipDeck() {
        int north = HarborLayout.NORTH;

        // Far-aft stealth pyramidal island sits at local z=236..278, x~66 (70%-82% aft)
        assertTrue(HarborLayout.isIslandFootprint(66, 255, 5), "Far-aft Ford lower island must exist");
        assertTrue(HarborLayout.isIslandFootprint(66, 255, 18), "Far-aft Ford upper stealth pyramid must exist");
        assertTrue(HarborLayout.isIslandFootprint(66, 255, 28), "Far-aft Ford enclosed topmast must exist");
        assertTrue(HarborLayout.isIslandFootprint(62, 246, 12), "AN/SPY Dual Band Radar facet sits cleanly inside stealth pyramid");

        // Inward taper check: upper pyramid must be strictly narrower than base (zero mushroom overhang!)
        assertTrue(HarborLayout.isIslandFootprint(61, 255, 5));
        assertFalse(HarborLayout.isIslandFootprint(61, 255, 18), "Upper island must taper inward");

        // Old midship island footprint (z=195..232) must now be open flight deck air
        assertFalse(HarborLayout.isIslandFootprint(66, 210, 12), "Midship flight deck must be clear above deck");
        assertFalse(HarborLayout.isIslandFootprint(66, 205, 5), "Midship flight deck must be open for aircraft");

        // Far-aft island fits cleanly inside starboard flight-deck rail across z=238..276
        for (int z = 238; z <= 276; z++) {
            int star = HarborLayout.rail(z, 2);
            assertTrue(star >= 71, "Starboard flight deck rail at z=" + z + " must support aft island: " + star);
        }

        // HQ post and aircraft pads remain completely forward of the far-aft island
        assertTrue(HarborLayout.post(true).getZ() - north < 236);
        assertTrue(HarborLayout.pad(true, 0).getZ() - north < 236);
        assertTrue(HarborLayout.pad(true, 1).getZ() - north < 236);

        // P0-1 regression: tapered interior opens doorway at z=238..241 (h=1..3), connects ladder h=1..18,
        // and NEVER erases any exterior stealth pyramid wall, bevel corner, Pri-Fly glass, or radar face!
        for (int h = 1; h <= 3; h++) {
            for (int z = 238; z <= 241; z++) {
                assertTrue(HarborInteriors.isFordIslandInteriorCell(66, h, z), "Island doorway must be walkable at z=" + z + " h=" + h);
            }
        }
        for (int h = 1; h <= 18; h++) {
            assertTrue(HarborInteriors.isFordIslandInteriorCell(66, h, 248), "Island ladder shaft must stay open at h=" + h);
        }
        for (int h = 4; h <= 24; h++) {
            int half = h <= 9 ? 5 : h <= 14 ? 4 : h <= 20 ? 3 : 2;
            int fore = h <= 9 ? 238 : h <= 14 ? 241 : h <= 20 ? 245 : 249;
            int aft = h <= 9 ? 276 : h <= 14 ? 272 : h <= 20 ? 267 : 263;
            for (int z = fore; z <= aft; z++) {
                int bevel = Math.max(0, 2 - Math.min(z - fore, aft - z));
                int radius = half - bevel;
                if (radius < 0) continue;
                assertFalse(HarborInteriors.isFordIslandInteriorCell(66 - radius, h, z), "Interior must NOT erase port wall at h=" + h + " z=" + z);
                assertFalse(HarborInteriors.isFordIslandInteriorCell(66 + radius, h, z), "Interior must NOT erase star wall at h=" + h + " z=" + z);
                if (z == fore || z == aft) {
                    assertFalse(HarborInteriors.isFordIslandInteriorCell(66, h, z), "Interior must NOT erase fore/aft wall at h=" + h + " z=" + z);
                }
            }
        }
    }
}
