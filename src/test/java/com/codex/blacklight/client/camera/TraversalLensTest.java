package com.codex.blacklight.client.camera;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TraversalLensTest {
    @Test void zoomAndDistanceEaseWithTimeAndLetGoAtTouchdown() {
        for (int fps : new int[]{20,30,60,120,240}) {
            var rig = new TraversalLens();
            for(int i=0;i<fps;i++) rig.update(1.6,0,true,true,1./fps);
            assertEquals(.63*(1-Math.exp(-5)),rig.update(0,0,true,true,0),.0001);
            for(int i=0;i<fps;i++) rig.update(0,2.2,false,true,1./fps);
            assertTrue(rig.dive() > .99);
            assertTrue(rig.update(0,2.2,false,true,0)>1.21);
            assertTrue(rig.update(0,0,true,true,.18)<.09);
            rig.reset();
            assertEquals(0,rig.update(3,2,false,false,.1));
        }
    }
    @Test void keepsClearCenterAndDiscouragesSideSwitching() {
        assertEquals(0, TraversalLens.shoulder(1,1,1,-1));
        assertEquals(-1,TraversalLens.shoulder(.3,.95,.2,0));
        assertEquals(-1,TraversalLens.shoulder(.5,.89,.97,-1));
        assertEquals(1, TraversalLens.shoulder(.25,.18,1,-1));
    }
}