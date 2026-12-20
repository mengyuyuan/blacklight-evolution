package com.codex.blacklight.item;

import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

/** A bounded, round-robin slice shared by all non-city survey requests. */
final class DossierSchedule {
    static final int PLAYERS_PER_TICK = 4;
    static final int CANDIDATES_PER_PLAYER = 2;
    static final long SLICE_NANOS = 2_000_000L;

    private DossierSchedule() {}

    static <T> void tick(LinkedHashMap<UUID, T> jobs, Predicate<T> finished, LongSupplier clock) {
        if (jobs.isEmpty()) return;
        int turns = Math.min(PLAYERS_PER_TICK, jobs.size());
        long start = clock.getAsLong();
        for (int n = 0; n < turns && !jobs.isEmpty(); n++) {
            // A generator call is indivisible. Always make progress on the
            // first player, then yield once the shared allowance is spent.
            if (n > 0 && clock.getAsLong() - start >= SLICE_NANOS) break;
            var id = jobs.keySet().iterator().next();
            var job = jobs.get(id);
            boolean done = finished.test(job);
            if (jobs.remove(id, job) && !done) jobs.put(id, job);
        }
    }
}
