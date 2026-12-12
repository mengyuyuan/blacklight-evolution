package com.codex.blacklight.disguise;

import com.codex.blacklight.disguise.CapturedSkill.SkillKind;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MorphSkillUpgradeTest {
    private static final CapturedSkill LEFT = new CapturedSkill("native_melee", "hit", SkillKind.NATIVE_MELEE,
            10, MorphKeyPool.MOUSE_LEFT, "doHurtTarget");
    private static CapturedSkill oldGoal(String name, int key) {
        return new CapturedSkill("goal:" + name, name, SkillKind.AI_GOAL, 45, key,
                "com.codex.blacklight.entity.MilitarySoldier$" + name);
    }

    @Test void upgradesInPlaceAndRetainsRebindingFavoriteAndStats() {
        var stats = new MorphStatsSnapshot(75, 9, 6, 1, .2F, 0, 0, .8F, 2, 1.7F, true, true);
        for (int key : List.of(82, 0, MorphKeyPool.MOUSE_RIGHT)) {
            var old = new MorphProfile(stats, List.of(LEFT, oldGoal("FireTeamGoal", key),
                    oldGoal("GuardPostGoal", 89)), true);
            var profile = MorphSkillUpgrade.profile("blacklight:blackwatch_heavy", old);
            assertSame(stats, profile.stats());
            assertTrue(profile.favorite());
            assertEquals(2, profile.skills().size());
            assertSame(LEFT, profile.skills().get(0));
            assertEquals("preset:heavy_strike", profile.skills().get(1).skillId());
            assertEquals(key, profile.skills().get(1).boundKeyCode());
            assertSame(profile, MorphSkillUpgrade.profile("blacklight:blackwatch_heavy", profile));
        }
    }

    @Test void replacesMistakenSwoopOnlyForRecon() {
        var swoop = new CapturedSkill("preset:phantom_swoop", "swoop", SkillKind.PRESET_BOSS, 45, 82, "phantom_swoop");
        var old = new MorphProfile(null, List.of(LEFT, swoop), false);
        var scan = MorphSkillUpgrade.profile("blacklight:recon_uav", old).skills().get(1);
        assertEquals("preset:recon_mark", scan.skillId());
        assertEquals(82, scan.boundKeyCode());
        assertSame(old, MorphSkillUpgrade.profile("minecraft:phantom", old));
        assertSame(old, MorphSkillUpgrade.profile("other:recon_uav", old));
    }

    @Test void removesPassiveBossGoalWithoutChangingNamedSkills() {
        var spike = new CapturedSkill("preset:supreme_spike", "spike", SkillKind.PRESET_BOSS, 60, 82, "supreme_spike");
        var old = new MorphProfile(null, List.of(LEFT, spike, oldGoal("BossGoal", 89)), false);
        var next = MorphSkillUpgrade.profile("blacklight:supreme_hunter", old);
        assertEquals(List.of(LEFT, spike), next.skills());
    }

    @Test void noDuplicateRightBindingOrOverrideOfExplicitlyEmptyKeys() {
        for (int key : List.of(MorphKeyPool.MOUSE_RIGHT, 0)) {
            var old = new MorphProfile(null, List.of(LEFT.withKey(key)), false);
            var profile = MorphSkillUpgrade.profile("blacklight:military_soldier", old);
            assertEquals(key, profile.skills().get(0).boundKeyCode());
            assertEquals(0, profile.skills().get(1).boundKeyCode());
        }
    }
}
