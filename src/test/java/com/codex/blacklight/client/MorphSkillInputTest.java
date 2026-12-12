package com.codex.blacklight.client;

import com.codex.blacklight.disguise.CapturedSkill;
import java.util.List;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class MorphSkillInputTest {
    private static MorphSkillInput press() {
        var input = new MorphSkillInput();
        input.begin(1, 1, "heavy", "strike");
        return input;
    }

    @Test void mouseReleaseIsSentOnceEvenWhenPollingAlsoDetectsIt() {
        var input = press();
        assertEquals(new MorphSkillInput.Cast(1, 0), input.update(false, 1, "heavy", "strike"));
        assertNull(input.update(false, 1, "heavy", "strike"));
        assertEquals(-1, input.slot());
    }

    @Test void holdPreservesDeadZonePartialReleaseAndFullAutoRelease() {
        var input = press();
        for (int i = 0; i < 4; i++) assertNull(input.update(true, 1, "heavy", "strike"));
        assertEquals(0F, input.progress());
        for (int i = 4; i < 14; i++) assertNull(input.update(true, 1, "heavy", "strike"));
        assertEquals(.5F, input.update(false, 1, "heavy", "strike").charge());
        input.begin(2, 0, "hunter", "spike");
        for (int i = 1; i < 24; i++) assertNull(input.update(true, 2, "hunter", "spike"));
        assertEquals(new MorphSkillInput.Cast(2, 1F), input.update(true, 2, "hunter", "spike"));
        assertNull(input.update(false, 2, "hunter", "spike"));
        assertEquals(0F, input.progress());
    }

    @Test void formChangeRebindOrInterruptedHoldCannotCastWrongSkill() {
        assertNull(press().update(false, 1, "hunter", "strike"));
        assertNull(press().update(false, 1, "heavy", "other"));
        assertNull(press().update(false, 2, "heavy", "strike"));
        var input = press();
        input.cancel();
        assertNull(input.update(false, 1, "heavy", "strike"));
    }

    @Test void rebindingPreservesCooldownButReplacingOrReorderingSlotsDoesNot() {
        var first = new CapturedSkill("bite", "Bite", CapturedSkill.SkillKind.NATIVE_MELEE, 12, -100, "");
        var next = new CapturedSkill("spike", "Spike", CapturedSkill.SkillKind.PRESET_BOSS, 20, -101, "");
        var original = List.of(first, next);
        assertTrue(MorphSkillInput.sameCooldownSlots(original, List.of(first.withKey(82), next.withKey(73))));
        assertFalse(MorphSkillInput.sameCooldownSlots(original, List.of(next, first)));
        assertFalse(MorphSkillInput.sameCooldownSlots(original, List.of(first)));
        assertFalse(MorphSkillInput.sameCooldownSlots(List.of(first), List.of(next)));
    }

    @Test void normalBoundClickWinsAndShiftKeepsVanillaInteraction() {
        for (int button : new int[]{0, 1, 2, 3}) {
            assertFalse(MorphSkillInput.passThrough(button, false, false, true, false));
            assertFalse(MorphSkillInput.passThrough(button, false, true, false, false));
        }
        assertTrue(MorphSkillInput.passThrough(1, true, false, true, false));
        assertTrue(MorphSkillInput.passThrough(1, true, true, false, false));
        assertTrue(MorphSkillInput.passThrough(1, true, false, false, true));
        assertTrue(MorphSkillInput.passThrough(0, true, true, false, false));
        assertFalse(MorphSkillInput.passThrough(0, true, false, true, false));
        assertFalse(MorphSkillInput.passThrough(1, true, false, false, false));
        assertFalse(MorphSkillInput.passThrough(3, true, true, false, false));
    }
}
