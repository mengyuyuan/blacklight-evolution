package com.codex.blacklight.diagnostics;

import java.util.Arrays;

/** Single producer. The normal path updates bounded primitive arrays only. */
public final class StallWindow {
    private static final long HISTORY = 3_000_000_000L;
    private static final long COOLDOWN = 5_000_000_000L;
    private final long[] ends, costs;
    private int next, size, suppressed;
    private long lastReport, lastInput;
    private boolean reported, severe, inputReported;
    public StallWindow(int capacity) {
        if (capacity < 1) throw new IllegalArgumentException("capacity");
        ends = new long[capacity];
        costs = new long[capacity];
    }

    /** A menu interrupts sampling, but rapid open/close cycles must not reset the log limiter. */
    public void pause() { next = size = 0; }

    public void reset() {
        next = size = suppressed = 0;
        reported = severe = inputReported = false;
    }

    public boolean record(long end, long ns, int thresholdMs) {
        return record(end,ns,thresholdMs,false);
    }

    /** Do not lose a slow key press just because loading terrain produced a report first. */
    public boolean record(long end, long ns, int thresholdMs, boolean input) {
        if (thresholdMs <= 0 || ns <= 0) return false;
        ends[next] = end;
        costs[next] = ns;
        next = (next+1) % ends.length;
        if (size < ends.length) size++;
        if (ns <= thresholdMs * 1_000_000L) return false;
        boolean critical = ns >= 250_000_000L;
        boolean cooling = reported && end-lastReport < COOLDOWN;
        boolean firstInput = input && (!inputReported || end-lastInput >= COOLDOWN);
        if (cooling && (!critical || severe) && !firstInput) {
            suppressed++;
            return false;
        }
        reported = true;
        severe = critical || cooling && severe;
        if (input) { inputReported=true; lastInput=end; }
        lastReport = end;
        return true;
    }

    public String report(long now) {
        long[] values = new long[size];
        int count = 0;
        for (int i=0; i<size; i++) {
            int slot = (next+ends.length-1-i) % ends.length;
            if (now-ends[slot] > HISTORY) break;
            values[count++] = costs[slot];
        }
        Arrays.sort(values,0,count);
        int skipped = suppressed;
        suppressed = 0;
        return " recentN="+count+" p99Us="+(count==0?0:values[count-1-count/100]/1000)
                +" peakUs="+(count==0?0:values[count-1]/1000)+" suppressed="+skipped;
    }
}
