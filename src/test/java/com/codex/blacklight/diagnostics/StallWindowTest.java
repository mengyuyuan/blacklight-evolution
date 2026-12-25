package com.codex.blacklight.diagnostics;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StallWindowTest {
    @Test void thresholdEscalationRateLimitAndDisconnect() {
        var w = new StallWindow(3);
        assertFalse(w.record(5, 500_000_000L, 0));
        assertFalse(w.record(100, 50_000_000L, 50));
        assertTrue(w.record(200, 51_000_000L, 50));
        assertTrue(w.report(200).contains("recentN=2 p99Us=51000"));
        assertFalse(w.record(300, 52_000_000L, 50));
        assertTrue(w.record(400, 500_000_000L, 50));
        assertTrue(w.report(400).contains("recentN=3 p99Us=500000 peakUs=500000 suppressed=1"));
        assertFalse(w.record(500, 500_000_000L, 50));
        assertTrue(w.record(6_000_000_000L, 55_000_000L, 50));
        assertTrue(w.report(6_000_000_000L).contains("recentN=1 p99Us=55000"));
        w.reset();
        assertTrue(w.record(6_000_000_001L, 51_000_000L, 50));
    }
    @Test void percentileUsesNearestRankAcrossWrappedStorage() {
        var w = new StallWindow(100);
        for (int i=1;i<=110;i++) w.record(i, i*1_000_000L, 200);
        assertTrue(w.report(110).contains("recentN=100 p99Us=109000 peakUs=110000"));
    }
    @Test void menuDoesNotCountPausedTimeOrRearmLogging(){
        var w = new StallWindow(16);
        assertTrue(w.record(100, 80_000_000L, 50));
        w.pause();
        assertFalse(w.record(2_000_000_000L, 90_000_000L, 50));
        assertTrue(w.report(2_000_000_000L).contains("recentN=1 p99Us=90000 peakUs=90000 suppressed=1"));
        assertTrue(w.record(2_500_000_000L, 400_000_000L, 50));
    }
    @Test void recentTerrainSpikeCannotHideASlowLockOrFloodTheLog(){
        var w=new StallWindow(64);
        assertTrue(w.record(1,350_000_000L,50));
        assertFalse(w.record(2,10_000_000L,50,true));
        assertTrue(w.record(3,85_000_000L,50,true));
        for(int i=4;i<64;i++)assertFalse(w.record(i,350_000_000L,50,true));
        assertTrue(w.record(5_000_000_005L,120_000_000L,50,true));
        assertTrue(w.record(5_000_000_009L,320_000_000L,50,false));
        w.reset();
        assertTrue(w.record(5_000_000_010L,90_000_000L,50,true));
    }
}
