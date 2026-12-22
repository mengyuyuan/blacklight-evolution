package com.codex.blacklight.apex;

import com.codex.blacklight.client.SkyTransition;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SkyTransitionTest {
    @Test
    void fiveServerBurstsFollowedBySnapshotsEachAnimateExactlyOnce() {
        SkyTransition sky=new SkyTransition();
        for(int n=1;n<=5;n++) {
            assertTrue(sky.burst(n,n==1));
            sky.sync(n);
            assertEquals(n-1,sky.level(0));
            assertEquals(n==1,sky.activating());
            float last=sky.level(0);
            for(int tick=0;tick<SkyTransition.TICKS;tick++) {
                assertEquals(SkyTransition.TICKS-tick,sky.remaining());
                if (tick%9==0) {
                    assertFalse(sky.burst(n,false));
                    sky.sync(n);
                    assertEquals(SkyTransition.TICKS-tick,sky.remaining());
                }
                assertTrue(Float.isFinite(sky.level(Float.NaN)));
                assertEquals(sky.level(0),sky.level(-1));
                assertEquals(sky.level(1),sky.level(3));
                float half=sky.level(.5F);
                assertTrue(half>=last && half<=n);
                if(tick==26) assertTrue(half>n-1 && half<n);
                last=half;
                sky.tick();
            }
            assertEquals(n,sky.level(0));
            assertEquals(0,sky.remaining());
            assertFalse(sky.activating());
            assertFalse(sky.burst(n,true));
        }
    }

    @Test
    void snapshotsAndDimensionHandoffsNeverStartEffects() {
        SkyTransition sky=new SkyTransition();
        sky.sync(4);
        assertEquals(4,sky.level(.1F));
        assertEquals(0,sky.remaining());
        assertTrue(sky.burst(5,false));
        sky.tick();
        sky.snap(sky.target());
        assertEquals(5,sky.level(0));
        assertEquals(0,sky.remaining());
        assertEquals(0,sky.progress(1));
        assertFalse(sky.burst(2,false));
        assertEquals(2,sky.level(.4F));
        sky.sync(0);
        assertEquals(0,sky.level(1));
        assertFalse(sky.burst(0,true));
    }

    @Test
    void rapidAdvancesAreContinuousAndAResetCancels() {
        SkyTransition sky=new SkyTransition();
        sky.burst(1,true);
        for (int i=0;i<19;i++) sky.tick();
        float before=sky.level(0);
        assertTrue(before>0 && before<1);
        sky.burst(3,false);
        assertEquals(before,sky.level(0));
        assertTrue(sky.level(.5F)>before);
        sky.sync(0);
        assertEquals(0,sky.remaining());
        assertEquals(0,sky.level(1));
    }
}
