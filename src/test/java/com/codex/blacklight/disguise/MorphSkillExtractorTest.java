package com.codex.blacklight.disguise;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class MorphSkillExtractorTest {
    @Test
    void keyPoolAssignsDistinctSafeNonConflictingKeys() {
        List<CapturedSkill> sample = List.of(
                new CapturedSkill("s1", "Skill 1", CapturedSkill.SkillKind.PRESET_BOSS, 40, 0, "a"),
                new CapturedSkill("s2", "Skill 2", CapturedSkill.SkillKind.RANGED_MOB, 40, 0, "b"),
                new CapturedSkill("s3", "Skill 3", CapturedSkill.SkillKind.AI_GOAL, 60, 0, "c"),
                new CapturedSkill("s4", "Skill 4", CapturedSkill.SkillKind.NATIVE_MELEE, 20, 0, "d"),
                new CapturedSkill("s5", "Skill 5", CapturedSkill.SkillKind.SPECIES_TRAIT, 30, 0, "e"),
                new CapturedSkill("s6", "Skill 6", CapturedSkill.SkillKind.ANIM_ACTION, 50, 0, "f")
        );

        List<CapturedSkill> assigned = MorphKeyPool.assignRandomKeys(sample, 987654321L);
        assertEquals(6, assigned.size());
        assertEquals(MorphKeyPool.MOUSE_RIGHT, assigned.get(0).boundKeyCode());
        assertEquals(MorphKeyPool.MOUSE_LEFT, assigned.get(3).boundKeyCode());

        Set<Integer> keys = new HashSet<>();
        for (CapturedSkill sk : assigned) {
            assertTrue(MorphKeyPool.isPoolKey(sk.boundKeyCode()), "Key must come from safe pool: " + sk.boundKeyCode());
            assertTrue(keys.add(sk.boundKeyCode()), "Each skill slot must receive a distinct key");
            // Never collide with Vanilla or Blacklight default keys:
            // W(87), A(65), S(83), D(68), Space(32), X(88), K(75), E(69), Q(81),
            // B(66), V(86), Z(90), G(71), H(72), C(67), T(84), F(70), J(74), U(85), M(77), N(78)
            assertFalse(Set.of(
                    87, 65, 83, 68, 32, 88, 75, 69, 81,
                    66, 86, 90, 71, 72, 67, 84, 70, 74, 85, 77, 78
            ).contains(sk.boundKeyCode()), "Key collides with reserved Vanilla/Blacklight bind: " + sk.boundKeyCode());
        }
    }

    @Test
    void passiveAiGoalsAreFilteredCleanly() {
        assertTrue(MorphSkillExtractor.isIgnoredGoal("net.minecraft.world.entity.ai.goal.FloatGoal", "FloatGoal"));
        assertTrue(MorphSkillExtractor.isIgnoredGoal("net.minecraft.world.entity.ai.goal.RandomStrollGoal", "RandomStrollGoal"));
        assertTrue(MorphSkillExtractor.isIgnoredGoal("net.minecraft.world.entity.ai.goal.LookAtPlayerGoal", "LookAtPlayerGoal"));
        assertTrue(MorphSkillExtractor.isIgnoredGoal("net.minecraft.world.entity.ai.goal.MeleeAttackGoal", "MeleeAttackGoal"));
        assertTrue(MorphSkillExtractor.isIgnoredGoal("net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal", "NearestAttackableTargetGoal"));
        assertFalse(MorphSkillExtractor.isIgnoredGoal("com.example.BossLaserAttackGoal", "BossLaserAttackGoal"));
        assertFalse(MorphSkillExtractor.isIgnoredGoal("com.Harbinger.Spore.Sentities.AI.AOEMeleeAttackGoal", "AOEMeleeAttackGoal"));
        assertFalse(MorphSkillExtractor.isIgnoredGoal("com.github.sculkhorde.common.entity.SculkMiteEntity$MiteLeapAtTargetGoal", "MiteLeapAtTargetGoal"));
        assertFalse(MorphSkillExtractor.isIgnoredGoal("com.asestefan.mutationcraft.entity.HazmatFlamethrowerEntity$SprayGoal", "SprayGoal"));
        assertFalse(MorphSkillExtractor.isIgnoredGoal("cn.blockforge.generated.lingcagealaya.entity.MaraOverrider$OverriderRangeGoal", "OverriderRangeGoal"));
    }

    @Test
    void anonymousAndOuterGoalNamesDoNotCollapseToNumbers() {
        assertEquals("Assimilated Sheep", MorphSkillExtractor.formatGoalName("EntityAssimilatedSheep$1"));
        assertEquals("Outer", MorphSkillExtractor.formatGoalName("Outer$2"));
        assertEquals("模组招式", MorphSkillExtractor.formatGoalName("1"));
    }
}
