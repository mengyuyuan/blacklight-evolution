package com.codex.blacklight.disguise;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class MorphMovementProfileTest {
    @Test
    void equineStepHeightSpeedAndJumpAdaptCleanly() {
        double horseStep = MorphMovementProfile.targetStepHeight("minecraft:horse", 1.0F, 1.3965F, 1.6F);
        assertTrue(horseStep >= 1.0D, "Horse must climb 1-block steps: " + horseStep);

        double camelStep = MorphMovementProfile.targetStepHeight("minecraft:camel", 1.5F, 1.7F, 2.375F);
        assertTrue(camelStep >= 1.5D, "Camel must climb 1.5-block steps: " + camelStep);

        double golemStep = MorphMovementProfile.targetStepHeight("minecraft:iron_golem", 1.0F, 1.4F, 2.7F);
        assertTrue(golemStep >= 1.5D, "Tall mob must get 1.5 step height: " + golemStep);

        double chickenStep = MorphMovementProfile.targetStepHeight("minecraft:chicken", 0.6F, 0.4F, 0.7F);
        assertEquals(0.6D, chickenStep, 1e-4D);

        double horseSpeed = MorphMovementProfile.speedModifier("minecraft:horse", 0.225F);
        assertTrue(horseSpeed >= 0.35D, "Horse must receive gallop speed boost: " + horseSpeed);

        assertTrue(MorphMovementProfile.jumpStrength(null, null, "minecraft:horse") >= 0.62D);
        assertTrue(MorphMovementProfile.jumpStrength(null, null, "minecraft:rabbit") >= 0.60D);
        assertEquals(0.42D, MorphMovementProfile.jumpStrength(null, null, "minecraft:chicken"), 1e-4D);
    }

    @Test
    void keyPoolRejectsMovementKeysAndAssignsErgonomicDefaults() {
        for (int key : new int[]{87, 65, 83, 68, 32, 340, 341, 256, 258, 257, 88, 290, 294}) {
            assertTrue(MorphKeyPool.isForbiddenBind(key), "Expected forbidden bind: " + key);
            assertFalse(MorphKeyPool.isValidBind(key), "Forbidden bind accepted: " + key);
        }
        assertTrue(MorphKeyPool.isValidBind(82)); // R
        assertTrue(MorphKeyPool.isValidBind(89)); // Y
        assertTrue(MorphKeyPool.isValidBind(MorphKeyPool.MOUSE_LEFT));
        assertTrue(MorphKeyPool.isValidBind(MorphKeyPool.MOUSE_RIGHT));
        assertTrue(MorphKeyPool.isValidBind(0));

        List<CapturedSkill> sample = List.of(
                new CapturedSkill("p", "Right", CapturedSkill.SkillKind.PRESET_BOSS, 40, 0, "a"),
                new CapturedSkill("m", "Left", CapturedSkill.SkillKind.ANIM_ACTION, 12, 0, "b"),
                new CapturedSkill("g", "Extra1", CapturedSkill.SkillKind.AI_GOAL, 60, 0, "c"),
                new CapturedSkill("t", "Extra2", CapturedSkill.SkillKind.SPECIES_TRAIT, 30, 0, "d")
        );
        List<CapturedSkill> assigned = MorphKeyPool.assignDefaultKeys(sample);
        assertEquals(MorphKeyPool.MOUSE_RIGHT, assigned.get(0).boundKeyCode());
        assertEquals(MorphKeyPool.MOUSE_LEFT, assigned.get(1).boundKeyCode());
        assertEquals(82, assigned.get(2).boundKeyCode()); // R
        assertEquals(73, assigned.get(3).boundKeyCode()); // I (avoids Y=89 species ability default)

        Set<Integer> distinct = new HashSet<>();
        for (CapturedSkill sk : assigned) {
            assertTrue(MorphKeyPool.isValidBind(sk.boundKeyCode()));
            assertTrue(distinct.add(sk.boundKeyCode()));
        }
    }
}
