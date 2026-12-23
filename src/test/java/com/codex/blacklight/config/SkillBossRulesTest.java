package com.codex.blacklight.config;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SkillBossRulesTest {
    @Test void validNamesAreExplicit() {
        for (String rule : new String[]{"goety:apostle","mod:*","#blacklight:player_skill_bosses"})
            assertTrue(CrossModCombatConfig.validBossRule(rule), rule);
        for (String rule : new String[]{"", "*", "goety:", "Bad id", "#foo:*", ":a", "entity"})
            assertFalse(CrossModCombatConfig.validBossRule(rule), rule);
    }
}
