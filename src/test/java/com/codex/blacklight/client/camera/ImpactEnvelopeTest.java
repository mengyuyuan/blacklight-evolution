package com.codex.blacklight.client.camera;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class ImpactEnvelopeTest {
    private static void hit(ImpactEnvelope pulse,double t,double magnitude,int side) {
        pulse.hit(t,magnitude,side,magnitude>=.6?1:.4,.03,.02,.18);
    }

    @Test void followUpChangesDirectionWithoutDroppingTheOngoingHit() {
        ImpactEnvelope p=new ImpactEnvelope();
        hit(p,5,.4,1);
        double ongoing=p.value(5.086);
        assertTrue(ongoing>0);
        hit(p,5.086,.92,-1);
        assertEquals(ongoing,p.value(5.086),1e-10);
        assertEquals(1,p.direction(5.086),1e-10);
        assertEquals(.4,p.weight(5.086),1e-10);
        assertEquals(0,p.direction(5.101),1e-10);
        assertEquals(-1,p.direction(5.116),1e-10);
        assertEquals(.92,p.value(5.116),1e-10);
        assertEquals(0,p.value(5.4),1e-10);
    }

    @Test void crowdHitsCannotEraseAnIncomingHeavyOrStackUnboundedZoom() {
        ImpactEnvelope p=new ImpactEnvelope();
        hit(p,0,1,0);
        hit(p,.002,.3,1);
        hit(p,.015,1,-1);
        hit(p,.052,.3,1);
        assertEquals(1,p.value(.035),1e-10);
        assertEquals(0,p.direction(.06),1e-10);
        for(int i=0;i<=1200;i++){
            double t=i/120.0;
            hit(p,t,.8,1);
            assertTrue(p.value(t)>=0 && p.value(t)<=1);
        }
        p.clear();
        assertEquals(0,p.value(10.01));
        assertEquals(0,p.direction(10.01));
        assertEquals(0,p.weight(10.01));
    }

    @Test void repeatedRenderPassesAndFrameRateDoNotChangeTheEnvelope() {
        ImpactEnvelope a=new ImpactEnvelope(),b=new ImpactEnvelope();
        hit(a,1000,.82,1);
        hit(b,1000,.82,1);
        for(int i=0;i<12;i++){
            double t=1000+i/30.0;
            for(int j=0;j<4;j++)b.value(t+j/120.0);
            assertEquals(a.value(t),b.value(t),1e-10);
        }
        assertEquals(0,a.value(999));
        assertEquals(0,a.value(1000.23),1e-10);
    }
}
