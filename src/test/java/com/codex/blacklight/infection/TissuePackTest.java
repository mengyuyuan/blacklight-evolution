package com.codex.blacklight.infection;

import org.junit.jupiter.api.Test;
import static com.codex.blacklight.infection.TissuePack.Role.*;
import static org.junit.jupiter.api.Assertions.*;

final class TissuePackTest {
    @Test void oneVisibleSharedHuntThenSplit(){
        double easy=TissuePack.hunt(6,1,0,false,false);
        assertTrue(TissuePack.hunt(9,1,1,false,false)>easy);
        assertTrue(TissuePack.hunt(9,1,2,false,false)<easy);
        assertEquals(Double.NEGATIVE_INFINITY,TissuePack.hunt(1,.1,3,true,true));
        assertEquals(Double.NEGATIVE_INFINITY,TissuePack.hunt(Double.NaN,1,0,false,false));
        assertEquals(Double.NEGATIVE_INFINITY,TissuePack.hunt(1,0,0,true,true));
    }
    @Test void foodAndHomeChangePriority(){
        var nearby=TissuePack.hunt(3,1,0,false,false);
        assertTrue(TissuePack.hunt(9,.4,0,false,false)<nearby);
        assertTrue(TissuePack.hunt(9,.4,0,true,false)>nearby);
        assertTrue(TissuePack.hunt(7,1,0,false,true)>nearby);
    }
    @Test void noImmediateCannibalismOrUnprovokedSymmetricDuel(){
        assertEquals(IDLE,TissuePack.rivalry(true,false,false,false,true,200));
        assertEquals(IDLE,TissuePack.rivalry(true,true,false,false,false,200));
        assertEquals(CHALLENGE,TissuePack.rivalry(true,true,false,false,true,27));
        assertEquals(DUEL,TissuePack.rivalry(true,true,false,false,true,28));
        assertEquals(CHALLENGE,TissuePack.rivalry(true,false,true,false,true,27));
        assertEquals(DUEL,TissuePack.rivalry(true,false,true,false,true,28));
        assertEquals(CHALLENGE,TissuePack.rivalry(false,false,true,false,true,0));
        assertEquals(DUEL,TissuePack.rivalry(false,false,true,false,true,40));
        assertEquals(CHALLENGE,TissuePack.rivalry(true,false,false,true,false,0));
        assertEquals(DUEL,TissuePack.rivalry(false,false,false,true,false,0));
    }
    @Test void repeatedHugeHitsRequireRealContactSettlement(){
        float hp=100;
        for(int i=0;i<8;i++){
            float damage=TissuePack.restrained(100000,hp,100,.15);
            assertTrue(damage>=0&&damage<=32);
            hp-=damage;
        }
        assertEquals(12,hp,.001);
        assertEquals(0,TissuePack.restrained(100000,5,100,.15));
        assertEquals(3,TissuePack.restrained(3,100,100,.15));
        assertEquals(0,TissuePack.restrained(Float.NaN,100,100,.15));
    }
}
