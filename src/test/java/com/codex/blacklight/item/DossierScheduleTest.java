package com.codex.blacklight.item;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DossierScheduleTest {
    private static LinkedHashMap<UUID, Integer> jobs(int players) {
        var jobs = new LinkedHashMap<UUID, Integer>();
        for (int i = 0; i < players; i++) jobs.put(new UUID(0, i), i);
        return jobs;
    }

    @Test void eachPlayerHasAtMostOneTurnAndLargeQueuesRotate() {
        var jobs = jobs(7);
        var reads = new ArrayList<Integer>();
        for (int i = 0; i < 2; i++)
            DossierSchedule.tick(jobs, id -> { reads.add(id); return false; }, () -> 0L);
        assertEquals(List.of(0,1,2,3,4,5,6,0), reads);
        assertEquals(8, DossierSchedule.PLAYERS_PER_TICK * DossierSchedule.CANDIDATES_PER_PLAYER);
        reads.clear();
        DossierSchedule.tick(jobs(1), id -> { reads.add(id); return false; }, () -> 0L);
        assertEquals(List.of(0), reads);
    }

    @Test void expensiveGeneratorYieldsToTheNextPlayerOnTheFollowingTick() {
        var jobs = jobs(3);
        var clock = new AtomicLong(Long.MAX_VALUE - 1);
        var reads = new ArrayList<Integer>();
        for (int i = 0; i < 6; i++) DossierSchedule.tick(jobs, id -> {
            reads.add(id);
            clock.addAndGet(DossierSchedule.SLICE_NANOS);
            return reads.size() > 3;
        }, clock::get);
        assertEquals(List.of(0,1,2,0,1,2), reads);
        assertTrue(jobs.isEmpty());
    }

    @Test void aCanceledJobIsNotRequeuedAndCannotEraseItsReplacement() {
        var jobs = jobs(1);
        var id = new UUID(0,0);
        DossierSchedule.tick(jobs, current -> { jobs.put(id, 2); return false; }, () -> 0L);
        assertEquals(2, jobs.get(id));
        DossierSchedule.tick(jobs, current -> { jobs.clear(); return false; }, () -> 0L);
        assertTrue(jobs.isEmpty());
    }
}
