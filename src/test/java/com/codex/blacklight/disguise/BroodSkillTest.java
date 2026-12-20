package com.codex.blacklight.disguise;

import com.codex.blacklight.disguise.CapturedSkill.SkillKind;
import com.codex.blacklight.disguise.MorphSkillExtractor.SkillFamily;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BroodSkillTest {
    @Test void speciesNameDoesNotCollapseTheTwoCastsIntoASingleSummon() {
        var melee = new CapturedSkill("native_melee", "原生重击", SkillKind.NATIVE_MELEE, 10, 0, "doHurtTarget;gecko");
        var burst = new CapturedSkill("preset:broodmother_spore_burst", "腐化孢子爆",
                SkillKind.PRESET_BOSS, 65, 0, "broodmother_spore_burst;gecko");
        var pod = new CapturedSkill("preset:broodmother_cocoon_toss", "活体孢囊投射",
                SkillKind.PRESET_BOSS, 55, 0, "broodmother_cocoon_toss;gecko");
        var summon = new CapturedSkill("preset:greene_brood_call", "召集", SkillKind.PRESET_BOSS, 60, 0, "greene_brood_call");
        assertEquals(SkillFamily.SPELL_SUMMON, MorphSkillExtractor.classifyFamily(summon));
        assertEquals(SkillFamily.AOE_SLAM, MorphSkillExtractor.classifyFamily(burst));
        assertEquals(SkillFamily.RANGED_GENERIC, MorphSkillExtractor.classifyFamily(pod));
        var skills = MorphSkillExtractor.deduplicateSkills(List.of(burst, pod, melee, pod, burst));
        assertEquals(List.of(burst, pod, melee), skills);
        var bound = MorphKeyPool.assignDefaultKeys(skills);
        assertEquals(MorphKeyPool.MOUSE_LEFT, bound.get(2).boundKeyCode());
        assertEquals(MorphKeyPool.MOUSE_RIGHT, bound.get(0).boundKeyCode());
        assertTrue(bound.get(1).boundKeyCode() > 0);
    }
}
