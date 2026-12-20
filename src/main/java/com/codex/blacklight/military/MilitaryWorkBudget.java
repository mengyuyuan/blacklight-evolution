package com.codex.blacklight.military;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** One per loaded level. FIFO work grants, coalescing repeated requests and enforcing tick budgets. */
public final class MilitaryWorkBudget {
    public enum Kind {
        NAVIGATION(8, 10), DISCOVERY(4, 20);
        final int limit, interval;
        Kind(int limit, int interval) { this.limit = limit; this.interval = interval; }
    }
    private static final class Queue {
        final LinkedHashMap<UUID, Long> pending = new LinkedHashMap<>();
        final Map<UUID, Long> granted = new HashMap<>();
        int used;
        long nextCheck=Long.MIN_VALUE;
    }
    private final EnumMap<Kind, Queue> queues = new EnumMap<>(Kind.class);
    private long clock = Long.MIN_VALUE;
    private long lastSweep = Long.MIN_VALUE;
    public MilitaryWorkBudget() { for (var kind : Kind.values()) queues.put(kind, new Queue()); }

    private void advance(long now) {
        if (now == clock) return;
        boolean rewind=now<clock;
        // The longest grant is 20 ticks. Prune expired UUIDs periodically instead
        // of walking the last 200 ticks of both maps on every active server tick.
        boolean sweep=lastSweep==Long.MIN_VALUE||rewind||now-lastSweep>=32;
        for (var queue : queues.values()) {
            queue.used = 0;
            if (rewind) {
                queue.nextCheck=Long.MIN_VALUE;
                queue.granted.clear();
                queue.pending.replaceAll((id, since) -> now);
            } else if (sweep) {
                queue.granted.entrySet().removeIf(entry -> now-entry.getValue()>=32);
            }
        }
        if(sweep)lastSweep=now;
        clock = now;
    }
    public void enqueue(Kind kind, UUID id, long now) {
        if (kind == null || id == null) return;
        advance(now);
        var q=queues.get(kind);
        if(q.pending.put(id,now)==null){
            Long last=q.granted.get(id);
            q.nextCheck=Math.min(q.nextCheck,last==null?now:last+kind.interval);
        }
    }
    public List<UUID> drain(Kind kind, long now) {
        advance(now);
        var queue=queues.get(kind);
        // The queue is drained by many actors in a tick. A new eligible ID can wake it immediately.
        if(queue.pending.isEmpty()||queue.used>=kind.limit||now<queue.nextCheck)return List.of();
        queue.nextCheck=Long.MAX_VALUE;
        var result=new ArrayList<UUID>();
        var iterator = queue.pending.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            if (now - entry.getValue() > 100) { iterator.remove(); continue; }
            if (queue.used >= kind.limit) { queue.nextCheck=now+1; break; }
            var previous = queue.granted.get(entry.getKey());
            if (previous != null && now - previous < kind.interval) {
                queue.nextCheck=Math.min(queue.nextCheck,previous+kind.interval);
                continue;
            }
            result.add(entry.getKey()); queue.granted.put(entry.getKey(), now); queue.used++; iterator.remove();
        }
        return List.copyOf(result);
    }
    // Re-registering the same member must not erase a permit already spent.
    public void remove(UUID id) {
        for (var queue : queues.values()) queue.pending.remove(id);
    }
}
