package com.codex.blacklight.infection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import org.junit.jupiter.api.Test;

class ContactExposureTest {
    @Test
    void parasiteSettingsOverrideTheOrdinaryHostileFloor() {
        assertEquals(.08D, InfectionRules.contactChance(.08D, .35D, 1D, false, false, 1D));
        assertEquals(.35D, InfectionRules.contactChance(.08D, .35D, 1D, true, false, 1D));
        assertEquals(.50D, InfectionRules.contactChance(.50D, .35D, 1D, true, false, 1D));
        assertEquals(1D, InfectionRules.contactChance(.08D, .35D, 1D, true, true, 1D));
        assertEquals(.10D, InfectionRules.contactChance(.08D, .35D, .10D, true, true, 1D));
        assertEquals(.08D, InfectionRules.contactChance(.08D, 0D, .10D, true, false, 1D));
    }

    @Test
    void zeroAndWorldMultiplierApplyEvenToNormallyGuaranteedContacts() {
        for (boolean enemy : new boolean[]{true, false}) {
            for (boolean parasite : new boolean[]{true, false}) {
                assertEquals(0D, InfectionRules.contactChance(0D, .35D, 1D, enemy, parasite, 2D));
                assertEquals(0D, InfectionRules.contactChance(.08D, .35D, 1D, enemy, parasite, 0D));
            }
        }
        assertEquals(0D, InfectionRules.contactChance(.08D, .35D, 0D, true, true, 5D));
        assertEquals(.5D, InfectionRules.contactChance(.08D, .35D, 1D, false, true, .5D));
        assertEquals(1D, InfectionRules.contactChance(.08D, .35D, .6D, false, true, 2D));
        assertEquals(.7D, InfectionRules.contactChance(.08D, .35D, .6D, true, false, 2D));
    }
}
