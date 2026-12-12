package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.animation.BiomassSurface;
import com.codex.blacklight.power.PowerForm;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MorphGripTest {
    private static WeaponMorphTracker.Sample sample(PowerForm form, float growth) {
        var part = new WeaponMorphTracker.Part(form, BiomassSurface.Frame.stable(growth));
        return new WeaponMorphTracker.Sample(PowerForm.NONE, form, 1, 0, false, false, List.of(part), 0, 11);
    }

    @Test void onlyOccupiedWristsStowTheirProps() {
        for (var form : List.of(PowerForm.BLADE, PowerForm.WHIPFIST)) {
            assertTrue(sample(form, 1).coversGrip(false, false));
            assertFalse(sample(form, 1).coversGrip(true, false));
        }
        for (var form : List.of(PowerForm.CLAWS, PowerForm.HAMMERFISTS)) {
            assertTrue(sample(form, 1).coversGrip(true, false));
            assertTrue(sample(form, 1).coversGrip(false, false));
        }
    }

    @Test void earlyGrowthAndActiveItemUseRetainTheOriginalGrip() {
        assertFalse(sample(PowerForm.CLAWS, .16F).coversGrip(false, false));
        assertFalse(sample(PowerForm.CLAWS, 1).coversGrip(false, true));
        assertFalse(sample(PowerForm.BACKSPINES, 1).coversGrip(true, false));
    }
}
