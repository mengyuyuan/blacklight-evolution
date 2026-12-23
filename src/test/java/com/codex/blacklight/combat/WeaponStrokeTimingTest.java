package com.codex.blacklight.combat;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WeaponStrokeTimingTest {
    @Test void everyAuthoredStrokeGetsOneAirCueWithNoDamageWindowChanges() {
        for(var move:WeaponMove.values()) {
            var windows=new java.util.LinkedHashSet<Integer>();
            var cues=new java.util.ArrayList<Integer>();
            int last=-1;
            for(int tick=0;tick<=move.duration+2;tick++){
                if(move.cutIndex(tick)>=0)windows.add(move.cutIndex(tick));
                int cue=CombatImpactEffects.audibleStroke(move,tick);
                if(cue>last){last=cue;cues.add(cue);}
                if(cue>=0){
                    assertTrue(move.cutIndex(tick)==cue||move.cutIndex(tick+1)==cue
                            ||move.cutIndex(tick+2)==cue,move.id);
                    assertTrue(tick<move.end,move.id);
                }
            }
            assertEquals(new java.util.ArrayList<>(windows),cues,move.id);
        }
    }

    @Test void bladeAirLeadsContactButNeverOpensTheHitWindow() {
        var move=WeaponMove.BLADE_CUT;
        int first=0;
        while(first<move.end && move.cutIndex(first)<0)first++;
        assertTrue(first>=2 && first<move.end);
        assertEquals(-1,CombatImpactEffects.audibleStroke(move,first-3));
        assertEquals(0,CombatImpactEffects.audibleStroke(move,first-2));
        assertEquals(-1,move.contactIndex(first-2));
        assertEquals(-1,move.contactIndex(first-1));
        assertEquals(0,move.contactIndex(first));
    }

    @Test void bladeRushKeepsThreeCuttingArcsButOneDamageLedger(){
        var move=WeaponMove.BLADE_RUSH;
        assertEquals(0,move.cutIndex(4));assertEquals(1,move.cutIndex(7));assertEquals(2,move.cutIndex(12));
        assertEquals(0,move.contactIndex(4));assertEquals(0,move.contactIndex(7));assertEquals(0,move.contactIndex(12));
        assertEquals(-1,move.cutIndex(5));assertEquals(-1,move.cutIndex(10));
        assertEquals(-1,move.cutIndex(move.end));
    }
    @Test void ordinaryClawSwingDoesNotAcquireAnotherArcInRecovery(){
        var move=WeaponMove.CLAW_AUTO1;
        for(int t=move.start;t<move.end;t++)assertEquals(0,move.cutIndex(t));
        assertEquals(-1,move.cutIndex(move.end));assertEquals(-1,move.cutIndex(move.start-1));
    }
}
