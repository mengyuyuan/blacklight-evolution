package com.codex.blacklight.client.renderer;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GroundPulseTest {
    @Test void crackIsContinuousBetweenSamplesAndHeatFollowsTheWave() {
        for(double strength : new double[]{0, .35, 1}) {
            double speed = GroundPulse.speed(strength);
            for(int frame=0;frame<90;frame++){
                double time=frame/6.0, front=time*speed;
                double length=0;
                for(int i=0;i<4;i++){
                    length+=GroundPulse.reveal(front, i*2, i*2+2)*2;
                    if(i*2>front) assertEquals(0, GroundPulse.heat(time-i*2/speed));
                }
                assertEquals(Math.min(8,front),length,1e-9);
            }
        }
        assertEquals(1, GroundPulse.heat(0));
        assertEquals(0, GroundPulse.heat(5));
        assertEquals(1.15, GroundPulse.speed(8),1e-9);
    }
    @Test void anImpactLeavesTheContactVisibleAndPushesTheOuterRing() {
        assertEquals(.10,GroundPulse.liftScale(0,5),1e-9);
        assertTrue(GroundPulse.liftScale(.2,5)<.15);
        assertEquals(.95,GroundPulse.liftScale(1.6,5),1e-9);
        assertEquals(.95,GroundPulse.liftScale(.6,1),1e-9);
    }

    @Test void sparseRipplesKeepBothContactAndOuterEdge() {
        int last=0;
        for(int budget:new int[]{40,100,220}){
            int count=0,rim=0;
            for(int x=-12;x<=12;x++)for(int z=-12;z<=12;z++){
                double d=Math.hypot(x,z);
                if(d>12)continue;
                boolean selected=GroundPulse.sample(x,z,d,12,budget);
                if(d<=1.5)assertTrue(selected);
                if(selected){count++;if(d>10)rim++;}
            }
            assertTrue(count>last && count<budget*1.3);
            assertTrue(rim>=2);
            last=count;
        }
    }
}
