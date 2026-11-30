package com.codex.blacklight.registry;

import com.codex.blacklight.combat.WeaponMove;
import com.codex.blacklight.power.PowerForm;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WeaponSoundRoutingTest {
    @Test
    void bladeFormOnlySoundsForBladeMovesNotSharedKicksOrDevastators() {
        assertEquals(PowerForm.BLADE, WeaponMove.soundForm(PowerForm.BLADE, WeaponMove.BLADE_CUT));
        assertEquals(PowerForm.BLADE, WeaponMove.soundForm(PowerForm.BLADE, WeaponMove.BLADE_DIVE));
        assertEquals(PowerForm.BLADE, WeaponMove.soundForm(PowerForm.BLADE, WeaponMove.BLADE_COMBO_D));

        assertEquals(PowerForm.NONE, WeaponMove.soundForm(PowerForm.BLADE, WeaponMove.AIR_KICK));
        assertEquals(PowerForm.NONE, WeaponMove.soundForm(PowerForm.BLADE, WeaponMove.AIR_AUTO1));
        assertEquals(PowerForm.NONE, WeaponMove.soundForm(PowerForm.BLADE, WeaponMove.COMBO_KICK1));
        assertEquals(PowerForm.NONE, WeaponMove.soundForm(PowerForm.BLADE, WeaponMove.COMBO_KNEE));
        assertEquals(PowerForm.NONE, WeaponMove.soundForm(PowerForm.BLADE, WeaponMove.COMBO_GROUND_POUND));
        assertEquals(PowerForm.NONE, WeaponMove.soundForm(PowerForm.BLADE, WeaponMove.GROUND_STOMP));
        assertEquals(PowerForm.NONE, WeaponMove.soundForm(PowerForm.BLADE, WeaponMove.DEV_GROUNDSPIKE));
        assertEquals(PowerForm.NONE, WeaponMove.soundForm(PowerForm.BLADE, WeaponMove.BULLETDIVE_DROP));
        assertEquals(PowerForm.NONE, WeaponMove.soundForm(PowerForm.BLADE, null));
    }

    @Test
    void otherFormsAndMuscleMassUseTheirExpectedSoundBanks() {
        assertEquals(PowerForm.MUSCLE_MASS, WeaponMove.soundForm(PowerForm.MUSCLE_MASS, WeaponMove.AIR_KICK));
        assertEquals(PowerForm.MUSCLE_MASS, WeaponMove.soundForm(PowerForm.MUSCLE_MASS, WeaponMove.MUSCLE_JAB));
        assertEquals(PowerForm.NONE, WeaponMove.soundForm(PowerForm.NONE, WeaponMove.MUSCLE_JAB));

        assertEquals(PowerForm.CLAWS, WeaponMove.soundForm(PowerForm.CLAWS, WeaponMove.CLAW_AUTO1));
        assertEquals(PowerForm.NONE, WeaponMove.soundForm(PowerForm.CLAWS, WeaponMove.AIR_KICK));

        assertEquals(PowerForm.HAMMERFISTS, WeaponMove.soundForm(PowerForm.HAMMERFISTS, WeaponMove.HAMMER_QUAKE));
        assertEquals(PowerForm.NONE, WeaponMove.soundForm(PowerForm.HAMMERFISTS, WeaponMove.AIR_KICK));

        assertEquals(PowerForm.WHIPFIST, WeaponMove.soundForm(PowerForm.WHIPFIST, WeaponMove.WHIP_LASH));
        assertEquals(PowerForm.NONE, WeaponMove.soundForm(PowerForm.WHIPFIST, WeaponMove.AIR_KICK));
    }
}
