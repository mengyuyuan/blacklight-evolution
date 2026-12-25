package com.codex.blacklight.diagnostics;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.RejectedExecutionException;
import com.codex.blacklight.BlacklightNeoMod;

/** Use the game's existing log. No private files, world contents or network telemetry. */
public final class StallSink {
    private final AtomicBoolean pending = new AtomicBoolean();

    public void submit(String summary) {
        if (!pending.compareAndSet(false,true)) return;
        long captured=System.currentTimeMillis();
        try {
            net.minecraft.Util.backgroundExecutor().execute(() -> {
                try {
                    long gc=0;
                    try {
                        for(var collector:java.lang.management.ManagementFactory.getGarbageCollectorMXBeans())
                            gc+=Math.max(0,collector.getCollectionTime());
                    } catch (RuntimeException | LinkageError unavailable) { gc=-1; }
                    var jvm=Runtime.getRuntime();
                    BlacklightNeoMod.LOGGER.info("[BL-Stall] atMs={} {} heapMiB={} gcTotalMs={}",captured,summary,
                            (jvm.totalMemory()-jvm.freeMemory())>>20,gc);
                } finally { pending.set(false); }
            });
        } catch (RejectedExecutionException stopping) {
            pending.set(false);
        }
    }
}
