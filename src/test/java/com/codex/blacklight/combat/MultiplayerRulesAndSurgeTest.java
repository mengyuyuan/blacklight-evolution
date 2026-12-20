package com.codex.blacklight.combat;

import com.codex.blacklight.power.PlayerAssimilationSurge;
import com.codex.blacklight.state.BlacklightState;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MultiplayerRulesAndSurgeTest {
    @Test void cappedCreditAndDebitBalanceEvenIfTheReceiverChangesDuringDeathHooks() {
        int full = Integer.MAX_VALUE;
        var before = MultiplayerRules.planTransfer(500, full-1, 2000, true);
        assertEquals(1, before.credit());
        assertEquals(1, before.debit());
        assertEquals(0, before.subsidy());
        var after = MultiplayerRules.planTransfer(before.credit(), full, before.debit(), true);
        assertEquals(0, after.credit());
        assertEquals(1, before.debit()-after.debit());
        assertEquals(40, MultiplayerRules.planTransfer(50, 0, 10, true).subsidy());
        assertEquals(50, MultiplayerRules.planTransfer(50, 0, 0, true).subsidy());
        assertEquals(500, MultiplayerRules.planTransfer(500, 0, 2000, false).subsidy());
        for(int balance:new int[]{0,100,full-50,full-1,full}) {
            for(int victim:new int[]{0,10,50,100,2000,full}) {
                var transfer=MultiplayerRules.planTransfer(500,balance,victim,true);
                assertTrue(transfer.credit()<=full-balance);
                assertTrue(transfer.debit()<=victim);
                assertEquals(transfer.credit(),transfer.debit()+transfer.subsidy());
            }
        }
    }

    @Test void cooldownCanStopAllTransfersOrUseTheProportionalRuleWithoutMinimum() {
        assertEquals(0, MultiplayerRules.computeStolenEp(1500,true,.25,50,5000,false));
        assertEquals(375, MultiplayerRules.computeStolenEp(1500,true,.25,50,5000,true));
        assertEquals(0, MultiplayerRules.computeStolenEp(0,true,.25,50,5000,true));
        assertEquals(15, MultiplayerRules.computeStolenEp(1,false,.25,50,15,false));
        assertEquals(500, MultiplayerRules.computeStolenEp(2000,false,.25,50,5000,false));
    }

    @AfterEach
    void cleanup() {
        MultiplayerRules.clearRuntimeState();
    }

    @Test
    void configuredGripThresholdIsInclusiveAndPreservesFractionalPercents() {
        assertEquals("30%", MultiplayerRules.healthPercent(0.30));
        assertEquals("37.5%", MultiplayerRules.healthPercent(0.375));
        assertEquals("100%", MultiplayerRules.healthPercent(1.0));
        assertTrue(MultiplayerRules.pvpHealthReady(15, 40, 0.375));
        assertFalse(MultiplayerRules.pvpHealthReady(Math.nextUp(15F), 40, 0.375));
        assertFalse(MultiplayerRules.pvpHealthReady(15, 40, 0.30));
        assertFalse(MultiplayerRules.pvpHealthReady(15, Float.NaN, 0.30));
    }

    @Test
    void multiplayerMessagesMatchTheArgumentsPassedByTheUi() throws Exception {
        for (String locale : new String[]{"en_us", "zh_cn"}) {
            var path = java.nio.file.Path.of("src/main/resources/assets/blacklight/lang", locale + ".json");
            var lang = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(path)).getAsJsonObject();
            String threshold = lang.get("message.blacklight.pvp_consume_weaken").getAsString()
                    .formatted(MultiplayerRules.healthPercent(0.375));
            assertTrue(threshold.contains("37.5%"));
            assertFalse(lang.get("upgrade.blacklight.bio_bomb.desc").getAsString().contains("%"));
            var bindings = com.codex.blacklight.client.screen.SkillTutorial.forSkill("bio_bomb").bindings();
            org.junit.jupiter.api.Assertions.assertArrayEquals(
                    new String[]{"key.blacklight.grab", "key.blacklight.disguise", "key.attack"}, bindings);
            for (String section : new String[]{"controls", "steps"}) {
                String tutorial = lang.get("tutorial.blacklight.bio_bomb." + section).getAsString()
                        .formatted("GrabKey", "DisguiseKey", "ThrowKey");
                assertTrue(tutorial.contains("GrabKey") && tutorial.contains("DisguiseKey"));
                assertTrue(tutorial.contains("ThrowKey"));
            }
        }
    }

    @Test
    void stolenEpRespectsFractionMinMaxAndCooldown() {
        assertEquals(50, MultiplayerRules.computeStolenEp(0, false, 0.25D, 50, 5000));
        assertEquals(50, MultiplayerRules.computeStolenEp(100, false, 0.25D, 50, 5000));
        assertEquals(500, MultiplayerRules.computeStolenEp(2000, false, 0.25D, 50, 5000));
        assertEquals(5000, MultiplayerRules.computeStolenEp(100_000, false, 0.25D, 50, 5000));

        assertEquals(0, MultiplayerRules.computeStolenEp(0, true, 0.25D, 50, 5000));
        assertEquals(25, MultiplayerRules.computeStolenEp(100, true, 0.25D, 50, 5000));
        assertEquals(500, MultiplayerRules.computeStolenEp(2000, true, 0.25D, 50, 5000));
        assertEquals(100, MultiplayerRules.computeStolenEp(100, true, 1.0D, 50, 5000));
    }

    @Test
    void surgeTierAndTemporaryBonusesExpireCleanly() {
        assertEquals(1, MultiplayerRules.computeSurgeTier(false, 0, 50));
        assertEquals(2, MultiplayerRules.computeSurgeTier(true, 0, 50));
        assertEquals(2, MultiplayerRules.computeSurgeTier(false, 1, 50));
        assertEquals(2, MultiplayerRules.computeSurgeTier(false, 0, 200));
        assertEquals(3, MultiplayerRules.computeSurgeTier(true, 3, 120));
        assertEquals(3, MultiplayerRules.computeSurgeTier(false, 0, 500));

        var surge = new PlayerAssimilationSurge(1000L, 3, 600, "Alex");
        assertTrue(surge.active(900L));
        assertEquals(100, surge.remainingTicks(900L));
        assertEquals(5, surge.remainingSeconds(900L));
        assertFalse(surge.active(1000L));
        assertEquals(0, surge.remainingTicks(1000L));
        assertEquals(0.35D, surge.damageBonus(), 1e-6);
        assertEquals(0.22D, surge.speedBonus(), 1e-6);
        assertEquals(12.0D, surge.baseHealthBonus(), 1e-6);
        assertEquals(6.0D, surge.armorBonus(), 1e-6);
        assertEquals(0.0D, PlayerAssimilationSurge.EMPTY.damageBonus(), 1e-6);
        assertEquals(0, PlayerAssimilationSurge.EMPTY.tier());
        assertEquals(0.0D, PlayerAssimilationSurge.EMPTY.speedBonus(), 1e-6);
        assertEquals(0.0D, PlayerAssimilationSurge.EMPTY.baseHealthBonus(), 1e-6);
        assertEquals(0.0D, PlayerAssimilationSurge.EMPTY.armorBonus(), 1e-6);
    }

    @Test
    void regrabImmunityAndSpendEvolutionPointsWorkDeterministically() {
        UUID victimId = UUID.fromString("11111111-2222-3333-4444-555555555555");
        assertFalse(MultiplayerRules.isRegrabImmune(victimId, 100L));
        MultiplayerRules.recordRegrabImmunity(victimId, 100L);
        assertTrue(MultiplayerRules.isRegrabImmune(victimId, 100L));
        assertTrue(MultiplayerRules.isRegrabImmune(victimId, 299L));
        assertFalse(MultiplayerRules.isRegrabImmune(victimId, 300L));

        var state = new BlacklightState();
        state.addEvolutionPoints(120);
        assertEquals(0, state.spendEvolutionPoints(0));
        assertEquals(0, state.spendEvolutionPoints(-10));
        assertEquals(80, state.spendEvolutionPoints(80));
        assertEquals(40, state.getEvolutionPoints());
        assertEquals(40, state.spendEvolutionPoints(999));
        assertEquals(0, state.getEvolutionPoints());
    }
}
