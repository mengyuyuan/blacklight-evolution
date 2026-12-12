package com.codex.blacklight.disguise;

import com.codex.blacklight.disguise.CapturedSkill.SkillKind;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MorphIntrinsicSkillsTest {
    @Test void soldiersKeepMeleeOnLeftAndReceiveAnExecutableRightClick() {
        var left = new CapturedSkill("native_melee", "原生重击", SkillKind.NATIVE_MELEE, 10, 0, "doHurtTarget");
        for (String faction : List.of("blackwatch", "military")) {
            for (String role : List.of("soldier", "heavy", "team_leader", "officer", "commander")) {
                var right = MorphIntrinsicSkills.skillFor("blacklight:" + faction + "_" + role);
                assertNotNull(right);
                assertEquals(role.equals("heavy") ? "preset:heavy_strike" : "preset:trooper_strike", right.skillId());
                assertTrue(MorphIntrinsicSkills.handles(right.skillId()));
                assertEquals(MorphSkillExtractor.SkillFamily.RANGED_GENERIC, MorphSkillExtractor.classifyFamily(right));
                var bound = MorphKeyPool.assignDefaultKeys(List.of(right, left));
                assertEquals(MorphKeyPool.MOUSE_RIGHT, bound.get(0).boundKeyCode());
                assertEquals(MorphKeyPool.MOUSE_LEFT, bound.get(1).boundKeyCode());
                assertFalse(MorphSkillExtractor.needsSkillRefresh(bound));
            }
        }
    }

    @Test void reconIsAMarkAndCannotBeRequestedByLookalikeTypes() {
        var scan = MorphIntrinsicSkills.skillFor("blacklight:recon_uav");
        assertEquals("preset:recon_mark", scan.skillId());
        assertTrue(MorphIntrinsicSkills.handles(scan.skillId()));
        assertNull(MorphIntrinsicSkills.skillFor("other:recon_uav"));
        assertNull(MorphIntrinsicSkills.skillFor("other:blackwatch_heavy"));
        assertNull(MorphIntrinsicSkills.skillFor("blacklight:infected_host"));
        assertFalse(MorphIntrinsicSkills.handles("preset:heavy_strike_extra"));
        assertFalse(MorphIntrinsicSkills.handles(null));
    }

    @Test void obsoleteAiSlotsRefreshWithoutBlockingExternalMobs() {
        for (String name : List.of("MilitarySoldier$FireTeamGoal", "MilitarySoldier$PatrolGoal",
                "BlacklightSupremeHunter$BossGoal", "EncounterMob$FightGoal", "BlacklightMutant$AssaultGoal")) {
            String meta = "com.codex.blacklight.entity." + name;
            var legacy = new CapturedSkill("goal:" + name, name, SkillKind.AI_GOAL, 60, 0, meta + ";gecko");
            assertTrue(MorphSkillExtractor.needsSkillRefresh(List.of(legacy)), meta);
        }
        assertFalse(MorphSkillExtractor.isIgnoredGoal("examplemod.beast$BossGoal", "BossGoal"));
        assertFalse(MorphSkillExtractor.isIgnoredGoal("examplemod.SpikeVolleyGoal", "SpikeVolleyGoal"));
    }

    @Test void blockedContactOrAnimationAloneIsNotAConfirmedHit() {
        assertTrue(MorphIntrinsicSkills.confirmedHit(10, 0, 8, 0));
        assertTrue(MorphIntrinsicSkills.confirmedHit(10, 4, 10, 2));
        assertTrue(MorphIntrinsicSkills.confirmedHit(1, 0, 0, 0));
        assertFalse(MorphIntrinsicSkills.confirmedHit(10, 0, 10, 0));
        assertFalse(MorphIntrinsicSkills.confirmedHit(10, 0, 12, 0));
    }
}
