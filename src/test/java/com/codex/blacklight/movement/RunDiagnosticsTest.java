package com.codex.blacklight.movement;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RunDiagnosticsTest {
    @Test void stopsAtFiveSecondsAndKeepsExternalViewSeparateFromLostInput() {
        var probe = new RunDiagnostics();
        for (int i=0; i<100; i++) {
            assertEquals(i==99, probe.sample(i<80, i!=0, i>1, true, i>=80, i>9, i<10 ? 0 : 1));
        }
        assertTrue(probe.sample(true, false, false, true, true, false, 5));
        assertEquals(80, probe.requested());
        assertEquals(1, probe.blockedInput());
        assertEquals(2, probe.lostFlag());
        assertEquals(10, probe.stalled());
        assertEquals(20, probe.external());
        assertEquals(70, probe.bobSuppressed());
        assertEquals(.875, probe.meanSpeed());
        assertEquals(1, probe.maxSpeed());
    }
}
