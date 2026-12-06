package com.codex.blacklight.combat;

import com.codex.blacklight.power.*;
import com.codex.blacklight.state.BlacklightState;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class QuillHarvestTest {
    @org.junit.jupiter.api.BeforeAll static void bootstrapMinecraft(){
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @Test void capacityLifetimeAndVolleyRoundIndependently(){
        assertEquals(6,QuillFormation.capacity(0));
        assertEquals(70,QuillFormation.capacity(64));
        assertEquals(Long.MAX_VALUE,QuillFormation.capacity(Long.MAX_VALUE));
        assertEquals(240,QuillFormation.extendLife(240,0));
        assertEquals(300,QuillFormation.extendLife(240,3));
        assertEquals(Long.MAX_VALUE,QuillFormation.extendLife(240,Long.MAX_VALUE));
        assertEquals(5,QuillFormation.volleySize(11,40));
        assertEquals(11,QuillFormation.volleySize(11,100));
        assertEquals(Integer.MAX_VALUE,QuillFormation.volleySize(Integer.MAX_VALUE,100));
    }

    @Test void highRanksAddUprightAndCrossedOrbits(){
        var flat=QuillFormation.offset(0,5,0,2);
        assertEquals(2,flat.x,1e-8);
        var upright=QuillFormation.offset(2,24,0,2);
        assertTrue(Math.abs(upright.y)>.8);
        var crossed=QuillFormation.offset(3,24,0,2);
        assertTrue(Math.abs(crossed.x)>.8 && Math.abs(crossed.z)>.7);
        for(int i=0;i<48;i++){
            var offset=QuillFormation.offset(i,48,50,2);
            assertTrue(offset.y>=-1 && offset.y<=1);
            for(int j=0;j<i;j++)assertTrue(offset.distanceToSqr(QuillFormation.offset(j,48,50,2))>1e-8);
        }
    }
    @Test void eachMarkDrainsOneHundredthOfOnePercentPerSecond() {
        assertEquals(.002,QuillHarvest.drainFraction(10,.01,1,2),1e-12);
        assertEquals(.012,QuillHarvest.drainFraction(10,.01,1,12),1e-12);
        assertEquals(.0001, QuillHarvest.drainFraction(1,.01,.25,1),1e-12);
        assertEquals(2, 2000*QuillHarvest.drainFraction(10,.01,.25,1),1e-12);
        assertEquals(.00125, QuillHarvest.drainFraction(10,.01,.25,2),1e-12);
        assertTrue(QuillHarvest.drainFraction(10,.01,.25,100)> .02);
    }
    @Test void harvestUpgradesSpendEpOnceAndRequireTheOrgan(){
        var s=new BlacklightState();s.infect();s.addEvolutionPoints(1000);
        assertFalse(s.buyCombatSkill(CombatSkill.QUILL_HARVEST));
        s.unlock(PowerForm.BACKSPINES);
        assertTrue(s.buyCombatSkill(CombatSkill.QUILL_HARVEST));
        int after=s.getEvolutionPoints();
        assertFalse(s.buyCombatSkill(CombatSkill.QUILL_HARVEST));
        assertEquals(after,s.getEvolutionPoints());
        assertEquals(350,CombatSkill.QUILL_HARVEST.epCost());
    }

    @Test void harvestFailureCooldownAndGiveUpCapStopLoops() {
        assertFalse(QuillHarvest.isRetryBlocked(false, 200L, 150L));
        assertTrue(QuillHarvest.isRetryBlocked(true, 200L, 150L));
        assertTrue(QuillHarvest.isRetryBlocked(false, 100L, 150L));
        assertFalse(QuillHarvest.shouldGiveUpAfterFailure(1));
        assertTrue(QuillHarvest.shouldGiveUpAfterFailure(2));
    }

    @Test void hydraConsumeContactAndMountStayWithinFootReach() {
        double contactH = ConsumeSequence.hydraContactHeight(10.0F);
        double mountR = ConsumeSequence.hydraMountRadius(4.8F);
        assertTrue(contactH > 0.0D && contactH <= 2.25D, "Hydra contact height must be reachable: " + contactH);
        assertTrue(mountR > 0.0D && mountR <= 2.0D, "Hydra mount radius must stay compact: " + mountR);
    }

    @Test void finisherHealthScopeDefaultsInactiveAndNullHealWritesAreNotBlocked() {
        assertFalse(ConsumeLastChance.isSettingFinisherHealth());
        assertFalse(QuillHarvest.blockHarvestHealWrite(null, 1.0F));
        assertFalse(com.codex.blacklight.apex.ApexNecrosisHandler.blockNecrosisHealWrite(null, 1.0F));
        assertFalse(QuillHarvest.isExtracting(null));
    }

    @Test void bossAutoHarvestDecisionsAndRetryGatesWorkConsistently() {
        assertTrue(QuillHarvest.allowsBossImpactHarvest(false, false, false));
        assertFalse(QuillHarvest.allowsBossImpactHarvest(true, false, false));
        assertTrue(QuillHarvest.allowsBossImpactHarvest(true, true, false));
        assertTrue(QuillHarvest.allowsBossImpactHarvest(true, false, true));

        assertTrue(QuillHarvest.shouldAutoHarvest(true, true, false));
        assertFalse(QuillHarvest.shouldAutoHarvest(false, true, false));
        assertFalse(QuillHarvest.shouldAutoHarvest(true, false, false));
        assertFalse(QuillHarvest.shouldAutoHarvest(true, true, true));

        assertFalse(QuillHarvest.isDefeatedTarget(null));
    }
}
