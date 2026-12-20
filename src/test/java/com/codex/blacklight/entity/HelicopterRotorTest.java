package com.codex.blacklight.entity;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HelicopterRotorTest {
    @Test void ticksAccumulateBelowTheReplicationThreshold(){
        var rotor=new HelicopterRotor();
        float sent=0;
        int packets=0;
        for(int tick=1;tick<=80;tick++){
            rotor.tick(true);
            assertEquals(tick/80F,rotor.speed(),1e-6F);
            if(rotor.shouldSync(sent)){sent=rotor.speed();packets++;}
            assertEquals(rotor.speed(),sent,.03001F);
        }
        assertEquals(1F,sent);
        assertEquals(27,packets);
        assertFalse(rotor.shouldSync(sent));
        for(int tick=1;tick<=56;tick++){
            rotor.tick(false);
            if(rotor.shouldSync(sent))sent=rotor.speed();
            if(tick<56)assertTrue(rotor.speed()>0F);
        }
        assertEquals(0F,sent);
        assertFalse(rotor.shouldSync(0F));
    }

    @Test void midStartReloadAndMidStopReversalKeepFractionalSpeed(){
        var a=new HelicopterRotor();
        for(int i=0;i<41;i++)a.tick(true);
        var b=new HelicopterRotor();
        b.restore(a.speed(),true);
        assertEquals(.5125F,b.speed(),1e-6F);
        b.tick(false);b.tick(true);
        assertEquals(.507F,b.speed(),1e-6F);
        b.restore(Float.NaN,true);assertEquals(1F,b.speed());
        b.restore(Float.NaN,false);assertEquals(0F,b.speed());
        b.restore(3F,false);assertEquals(1F,b.speed());
        b.restore(-1F,true);assertEquals(0F,b.speed());
    }
}
