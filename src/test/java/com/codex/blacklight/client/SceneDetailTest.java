package com.codex.blacklight.client;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SceneDetailTest {
    @Test void keepPrimaryMotionAndCaptures(){
        assertEquals(7,SceneDetail.iterations(7,20,1000,true));
        assertEquals(7,SceneDetail.iterations(7,20,10,false));
        assertEquals(6,SceneDetail.iterations(6,1,1000,false));
        assertEquals(3,SceneDetail.iterations(7,20,1000,false));
    }
    @Test void shedSecondaryParticlesOnlyUnderLoad(){
        assertEquals(1,SceneDetail.spray(5,7,false,1));
        assertEquals(0,SceneDetail.spray(5,7,true,0));
        assertTrue(SceneDetail.spray(80,80,true,1)>SceneDetail.spray(80,80,false,1));
        assertTrue(SceneDetail.spray(80,80,false,1)>SceneDetail.spray(80,800,false,1));
    }
}
