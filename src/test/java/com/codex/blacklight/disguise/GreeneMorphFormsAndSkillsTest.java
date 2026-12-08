package com.codex.blacklight.disguise;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class GreeneMorphFormsAndSkillsTest {
    private static DisguiseIdentity greene(int form) {
        CompoundTag tag = new CompoundTag();
        if (form > 0) tag.putInt("BlacklightGreeneForm", form);
        return new DisguiseIdentity("blacklight:elizabeth_greene", "blacklight", tag);
    }

    @Test
    void distinctGreeneFormsDoNotCollideInLibraryAndExposeLocomotionTraits() {
        DisguiseIdentity phase1 = greene(0);
        DisguiseIdentity spider = greene(1);
        DisguiseIdentity goddess = greene(2);

        assertEquals(0, phase1.greeneForm());
        assertEquals(1, spider.greeneForm());
        assertEquals(2, goddess.greeneForm());

        assertFalse(phase1.matchesAppearance(spider));
        assertFalse(spider.matchesAppearance(goddess));
        assertFalse(phase1.matchesAppearance(goddess));

        assertTrue(phase1.displayName().getString().contains("elizabeth_greene") || !phase1.displayName().getString().isBlank());
        assertNotEquals(phase1.displayName().getString(), spider.displayName().getString());
        assertNotEquals(spider.displayName().getString(), goddess.displayName().getString());

        assertFalse(MorphMovementProfile.isWallClimber(null, phase1));
        assertTrue(MorphMovementProfile.isWallClimber(null, spider));
        assertFalse(MorphMovementProfile.isFullFlier(null, spider));
        assertTrue(MorphMovementProfile.isFullFlier(null, goddess));
    }

    @Test
    void allThreeGreeneFormsExtractSixNonCollidingSkillsWithLmbAndRmbBound() {
        for (int form = 0; form <= 2; form++) {
            List<CapturedSkill> presets = MorphSkillExtractor.greenePhasePresets(form, "");
            assertEquals(MorphProfile.MAX_SKILLS, presets.size(), "form " + form + " skill count");

            List<CapturedSkill> deduped = MorphSkillExtractor.deduplicateSkills(presets);
            assertEquals(MorphProfile.MAX_SKILLS, deduped.size(), "form " + form + " deduped size");

            List<CapturedSkill> assigned = MorphKeyPool.assignDefaultKeys(deduped);
            assertEquals(MorphProfile.MAX_SKILLS, assigned.size());
            assertEquals(MorphKeyPool.MOUSE_LEFT, assigned.get(0).boundKeyCode(), "form " + form + " slot 0 LMB");
            assertEquals(MorphKeyPool.MOUSE_RIGHT, assigned.get(1).boundKeyCode(), "form " + form + " slot 1 RMB");

            Set<Integer> keys = new HashSet<>();
            Set<String> ids = new HashSet<>();
            for (CapturedSkill s : assigned) {
                assertTrue(s.skillId().startsWith("preset:"), "expected preset skill " + s.skillId());
                assertTrue(keys.add(s.boundKeyCode()), "duplicate keybind for " + s.skillId());
                assertTrue(ids.add(s.skillId()), "duplicate skill id " + s.skillId());
            }
        }
    }
}
