package com.codex.blacklight.combat;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class LockRequestBufferTest {
    @Test void quickSwitchThenOnlyLastIntentWins() {
        var requests = new LockRequestBuffer<Integer>();
        assertEquals(1, requests.submit(0, 1));
        assertEquals(2, requests.submit(0, 2));
        for (int id = 3; id <= 100; id++) assertNull(requests.submit(0, id));
        assertNull(requests.submit(1, 101));
        assertNull(requests.poll(1));
        assertEquals(101, requests.poll(2));
        assertNull(requests.poll(3));
        assertNull(requests.poll(4));
        assertEquals(102, requests.submit(4, 102));
    }

    @Test void releaseCancelsPendingWithoutResettingRateLimit() {
        var requests = new LockRequestBuffer<String>();
        assertEquals("A", requests.submit(50, "A"));
        assertEquals("B", requests.submit(51, "B"));
        assertNull(requests.submit(51, "C"));
        requests.cancel();
        assertNull(requests.submit(51, "D"));
        requests.cancel();
        assertNull(requests.poll(52));
        assertEquals("E", requests.submit(60, "E"));
        assertEquals("F", requests.submit(60, "F"));
        assertNull(requests.submit(60, "G"));
        assertEquals("H", requests.submit(2, "H"));
    }
}
