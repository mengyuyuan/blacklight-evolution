package com.codex.blacklight.combat;

import org.junit.jupiter.api.Test;
import static com.codex.blacklight.combat.WeaponMove.*;
import static org.junit.jupiter.api.Assertions.*;

class StrikeTimingTest {
    private int stop(WeaponMove move, boolean full) {
        int budget=CombatCadence.actorHold(move.form,ImpactTier.of(move),1,full,false,false);
        return CombatCadence.brake(move,budget,full,false);
    }
    @Test void lightOpenersDontPlantThePlayerAndClosersStillLand() {
        assertEquals(0,stop(CLAW_AUTO1,false));
        assertEquals(1,stop(CLAW_AUTO2,false));
        assertEquals(2,stop(CLAW_AUTO3,false));
        assertEquals(1,stop(HAMMER_JAB,false));
        assertEquals(2,stop(HAMMER_HOOK,false));
        assertEquals(3,stop(HAMMER_HOOK_CHARGED,true));
        assertEquals(1,stop(BLADE_CUT,false));
        assertEquals(2,stop(BLADE_COMBO_D,false));
        assertEquals(1,stop(MUSCLE_JAB,false));
        assertEquals(2,stop(MUSCLE_UPPERCUT,false));
        assertEquals(0,stop(WHIP_LASH,false));
        assertEquals(1,stop(TENDRIL_SLASH_1,false));
        assertEquals(2,stop(TENDRIL_CROSS_TEAR,false));
        assertEquals(0,stop(AIR_AUTO1,false));
        assertEquals(0,stop(AIR_AUTO3,false));
        assertEquals(1,stop(AIR_AUTO4,false));
    }
    @Test void pvpAndEveryLinkStayOnTheOriginalWallTickEvenWhenTheClipResumesEarly() {
        for(var m:values())for(int budget=0;budget<=7;budget++)for(boolean full:new boolean[]{true,false}){
            assertEquals(budget,CombatCadence.brake(m,budget,full,true));
            int lock=CombatCadence.brake(m,budget,full,false);
            assertTrue(lock>=0&&lock<=Math.min(3,budget));
            for(int contact:new int[]{m.start,m.end-1,m.end+1}){
                int prev=contact;
                for(int elapsed=0;elapsed<=m.duration+9;elapsed++){
                    int age=contact+Math.max(0,elapsed-lock);
                    int gate=CombatCadence.inputAge(age,contact,budget-lock);
                    assertEquals(contact+Math.max(0,elapsed-budget),gate);
                    assertTrue(gate>=prev&&gate<=prev+1);
                    prev=gate;
                }
            }
        }
    }
}
