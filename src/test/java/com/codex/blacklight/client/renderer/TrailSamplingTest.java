package com.codex.blacklight.client.renderer;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TrailSamplingTest {
    private static TrailSampling run(int fps,boolean damp,boolean distant) {
        TrailSampling samples=new TrailSampling();
        for(int i=0;i<=fps;i++){
            double t=20.0*i/fps;
            samples.trim(t);
            samples.sample(t,t,1,0,0,1,1,6.4F,damp,distant);
        }
        return samples;
    }

    @Test void fixedCadenceAndTimeSpanAcrossFrameRates(){
        var baseline=run(60,false,false);
        for(int fps:new int[]{20,24,30,60,120,144,240,480}){
            var samples=run(fps,false,false);
            assertEquals(baseline.size(),samples.size());
            assertTrue(samples.size()<=TrailSampling.CAPACITY+1);
            assertTrue(20-samples.get(0).time>=6.39);
            assertTrue(20-samples.get(0).time<=6.61);
            for(int i=0;i<samples.size();i++){
                assertEquals(samples.get(i).time,samples.get(i).x,1.e-7);
                if(i>0)assertEquals(.2,samples.get(i).time-samples.get(i-1).time,1.e-7);
            }
        }
    }

    @Test void shoulderLagIsTimeBasedAndDistantTrailsKeepTheirLength(){
        for(int fps:new int[]{24,60,240}){
            var q=run(fps,true,false);
            var far=run(fps,true,true);
            assertEquals(19.75,q.get(q.size()-1).x,1.e-6);
            assertEquals(19.75,far.get(far.size()-1).x,1.e-6);
            assertTrue(far.size()<q.size()*.6);
            assertTrue(20-far.get(0).time>=6.39);
        }
        assertEquals(1,TrailSampling.detail(20*20));
        assertEquals(.5,TrailSampling.detail(32*32));
        assertEquals(0,TrailSampling.detail(44*44));
    }

    @Test void longWorldClockAndFarCoordinatesKeepSubTickMotion(){
        var q=new TrailSampling();
        double start=TrailSampling.time(95_000_000L,.125F);
        double end=TrailSampling.time(95_000_000L,.1875F);
        assertEquals(.0625,end-start);
        q.sample(start,29_000_000,0,0,1,0,1,6,false,false);
        q.sample(end,29_000_000.03125,0,0,1,0,1,6,false,false);
        assertEquals(2,q.size());
        assertEquals(.03125,q.get(1).x-q.get(0).x);
        q.sample(end,29_000_000.03125,0,0,1,0,1,6,false,false);
        assertEquals(2,q.size());
    }

    @Test void noBridgeAcrossGapsTeleportsOrReversals(){
        var q=run(60,false,false);
        q.sample(20.1,35,0,0,0,1,1,6,false,false);
        assertEquals(1,q.size());
        q.sample(20.5,35.5,0,0,0,1,1,6,false,false);
        assertTrue(q.size()>1);
        q.sample(20.6,35.4,0,0,0,-1,1,6,false,false);
        assertEquals(1,q.size());
        q.sample(23,35,0,0,0,-1,1,6,false,false);
        assertEquals(1,q.size());
        q.trim(29.01);
        assertEquals(0,q.size());
        q.sample(30,0,0,0,0,-1,1,6,false,false);
        q.trim(10);
        assertEquals(0,q.size());
    }
}
