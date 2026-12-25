package com.codex.blacklight.combat;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SkillImpactTest {
    @Test void pinsPopSettleAndStartFallingWithoutOvershooting() {
        assertEquals(0,SkillImpact.pinLift(0,22,1.8));
        assertTrue(SkillImpact.pinLift(1,21,1.8)>.4);
        assertTrue(SkillImpact.pinLift(3,19,1.8)>SkillImpact.pinLift(7,15,1.8));
        assertTrue(SkillImpact.pinLift(3,19,.5)<SkillImpact.pinLift(3,19,1.8));
        assertTrue(SkillImpact.pinLift(21,1,1.8)<SkillImpact.pinLift(18,4,1.8));
        assertEquals(0,SkillImpact.pinLift(22,0,1.8));
        for(int i=0;i<=80;i++)assertTrue(SkillImpact.pinLift(i,80-i,3)<=.67001);
    }
    @Test void anEmptySpikeCannotSendTheSameCameraKickAsAHit() {
        assertEquals(0,SkillImpact.spikeForce(0,0,1));
        assertTrue(SkillImpact.spikeForce(0,1,0)>0);
        assertTrue(SkillImpact.spikeForce(1,0,1)>SkillImpact.spikeForce(1,0,0));
        assertTrue(SkillImpact.spikeForce(128,24,9)<=1.45F);
        assertTrue(Float.isFinite(SkillImpact.spikeForce(1,0,Float.NaN)));
    }
    @Test void remoteDetonationsAndGroupHitsRemainBounded() {
        assertEquals(1,SkillImpact.near(5.9));
        assertTrue(SkillImpact.near(29)<SkillImpact.near(15));
        assertEquals(0,SkillImpact.near(80));
        assertEquals(0,SkillImpact.near(Double.NaN));
        assertEquals(0,SkillImpact.accents(0));
        assertEquals(3,SkillImpact.accents(300));
    }
    @Test void onlyAConfirmedWebSqueezeHasAVisiblePulse() {
        assertEquals(0,BioBombBeat.squeeze(1,-1));
        assertEquals(0,BioBombBeat.squeeze(13.7,14));
        assertEquals(1,BioBombBeat.squeeze(16,14));
        assertTrue(BioBombBeat.squeeze(15.5,14)>BioBombBeat.squeeze(15,14));
        assertTrue(BioBombBeat.squeeze(18,14)<1);
        assertEquals(0,BioBombBeat.squeeze(21,14));
        assertEquals(0,BioBombBeat.squeeze(Double.NaN,14));
    }
}
