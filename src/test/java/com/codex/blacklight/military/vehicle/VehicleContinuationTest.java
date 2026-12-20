package com.codex.blacklight.military.vehicle;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VehicleContinuationTest {
    @Test void resumedSlicesShareGlobalSlotsWithoutOvertakingWaitingVehicles() {
        var work = new VehicleWorkBudget();
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID();
        for (var id : List.of(a,b,c)) work.enqueue(id, 10);
        assertEquals(List.of(a,b), work.drain(10));
        work.enqueue(a, 11, true);
        work.enqueue(b, 11, true);
        assertEquals(List.of(c,a), work.drain(11));
        assertTrue(work.drain(11).isEmpty());
        assertEquals(2, work.plansThisTick());
        assertEquals(List.of(b), work.drain(12));
        assertEquals(3, work.totalPlans());
        work.enqueue(a, 13, true);
        work.cancel(a);
        work.enqueue(a, 13);
        assertTrue(work.drain(13).isEmpty());
        assertEquals(List.of(a), work.drain(30));
    }
}
