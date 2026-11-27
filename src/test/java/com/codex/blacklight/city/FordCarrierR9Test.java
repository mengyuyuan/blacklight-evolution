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
    }
}
