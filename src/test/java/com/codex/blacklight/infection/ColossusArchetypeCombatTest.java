package com.codex.blacklight.infection;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ColossusArchetypeCombatTest {
    @Test void eachArchetypeSelectsDistinctExclusiveMoveset() {
        assertEquals(ColossusArchetypeCombat.Move.SERAPH_LANCE_VOLLEY,
                ColossusArchetypeCombat.selectMove(TissueChimera.ARCHETYPE_SERAPH, 20.0, 4.0, true, true));
        assertEquals(ColossusArchetypeCombat.Move.SERAPH_DIVE_SLASH,
                ColossusArchetypeCombat.selectMove(TissueChimera.ARCHETYPE_SERAPH, 15.0, 4.0, false, true));

        assertEquals(ColossusArchetypeCombat.Move.KAIJU_TAIL_QUAKE,
                ColossusArchetypeCombat.selectMove(TissueChimera.ARCHETYPE_KAIJU, 5.0, 8.0, true, true));
        assertEquals(ColossusArchetypeCombat.Move.KAIJU_ATOMIC_BREATH,
                ColossusArchetypeCombat.selectMove(TissueChimera.ARCHETYPE_KAIJU, 24.0, 8.0, true, true));

        assertEquals(ColossusArchetypeCombat.Move.ABYSSAL_TENDRIL_PULL,
                ColossusArchetypeCombat.selectMove(TissueChimera.ARCHETYPE_ABYSSAL, 18.0, 5.0, true, true));
        assertEquals(ColossusArchetypeCombat.Move.ABYSSAL_SPORE_FIELD,
                ColossusArchetypeCombat.selectMove(TissueChimera.ARCHETYPE_ABYSSAL, 4.0, 5.0, false, true));
    }

    @Test void scaledDamageGrowsSmoothlyAndStaysBounded() {
        float base = ColossusArchetypeCombat.scaledDamage(10.0, 1.0F, 1.0F);
        float giant = ColossusArchetypeCombat.scaledDamage(10.0, 17.4F, 1.0F);
        float capped = ColossusArchetypeCombat.scaledDamage(500.0, 200.0F, 2.0F);
        assertEquals(10.0F, base, 0.01F);
        assertTrue(giant > base && giant < 40.0F);
        assertEquals(180.0F, capped, 0.01F);
    }
}
