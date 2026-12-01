package com.codex.blacklight.military;

import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * Wargame / Broken Arrow 15-second shared radio Recon-Fire Network.
 * UAVs, spotters, sniper/officer soldiers, and disguised player officers broadcast high-value
 * target coordinates so nearby tanks, APCs, gunships, and battalion radios converge fire rapidly.
 */
public final class ReconFireNet {
    public static final int DEFAULT_DURATION_TICKS = 300; // 15 seconds
    public static final double SHARE_RADIUS = 96.0;

    public static final int FACTION_REGULAR = 1;
    public static final int FACTION_BLACKWATCH = 2;

    public record ContactMark(
            UUID targetId,
            BlockPos lastPos,
            int priority,
            long expiresAt,
            int factionMask,
            UUID reporterId) {
        public boolean blackwatch() { return (factionMask & FACTION_BLACKWATCH) != 0; }
        public boolean visibleTo(boolean watch) {
            int bit = watch ? FACTION_BLACKWATCH : FACTION_REGULAR;
            return (factionMask & bit) != 0 || priority >= 80;
        }
    }

    private static final Map<ServerLevel, Map<UUID, ContactMark>> LEVELS = new WeakHashMap<>();

    private ReconFireNet() {}

    public static void publish(ServerLevel level, LivingEntity target, boolean blackwatch, UUID reporterId, int priority) {
        if (level == null || target == null || !target.isAlive()) return;
        publish(level, target.getUUID(), target.blockPosition(), blackwatch, reporterId, priority,
                level.getGameTime() + DEFAULT_DURATION_TICKS);
    }

    public static void publish(ServerLevel level, UUID targetId, BlockPos pos, boolean blackwatch,
                               UUID reporterId, int priority, long expiresAt) {
        if (level == null || targetId == null || pos == null) return;
        var map = LEVELS.computeIfAbsent(level, ignored -> new HashMap<>());
        long now = level.getGameTime();
        prune(map, now);
        int bit = blackwatch ? FACTION_BLACKWATCH : FACTION_REGULAR;
        var existing = map.get(targetId);
        if (existing == null) {
            map.put(targetId, new ContactMark(targetId, pos.immutable(), priority, expiresAt, bit, reporterId));
        } else {
            // Never allow a lower-priority or cross-faction update to downgrade priority or hide a higher-priority mark.
            int mergedPriority = Math.max(existing.priority(), priority);
            long mergedExpiry = Math.max(existing.expiresAt(), expiresAt);
            int mergedMask = existing.factionMask() | bit;
            UUID mergedReporter = priority >= existing.priority() ? reporterId : existing.reporterId();
            map.put(targetId, new ContactMark(targetId, pos.immutable(), mergedPriority, mergedExpiry, mergedMask, mergedReporter));
        }
    }

    public static boolean isMarked(ServerLevel level, UUID targetId, boolean blackwatch) {
        if (level == null || targetId == null) return false;
        var map = LEVELS.get(level);
        if (map == null) return false;
        var mark = map.get(targetId);
        if (mark == null || mark.expiresAt() < level.getGameTime()) {
            if (mark != null) map.remove(targetId);
            return false;
        }
        var entity = level.getEntity(targetId);
        if (!(entity instanceof LivingEntity living) || !living.isAlive() || living.isRemoved() || living.level() != level) {
            map.remove(targetId);
            return false;
        }
        return mark.visibleTo(blackwatch);
    }

    public static Optional<ContactMark> highestPriorityNear(ServerLevel level, Vec3 origin, double radius, boolean blackwatch) {
        var all = sortedMarksNear(level, origin, radius, blackwatch);
        return all.isEmpty() ? Optional.empty() : Optional.of(all.getFirst());
    }

    /** Returns all active ReconFireNet marks within {@code radius} sorted by priority, freshness, and proximity (prevents single-mark shadowing). */
    public static java.util.List<ContactMark> sortedMarksNear(ServerLevel level, Vec3 origin, double radius, boolean blackwatch) {
        if (level == null || origin == null) return java.util.List.of();
        var map = LEVELS.get(level);
        if (map == null || map.isEmpty()) return java.util.List.of();
        long now = level.getGameTime();
        double r2 = radius * radius;
        var results = new java.util.ArrayList<ContactMark>();
        var dists = new HashMap<UUID, Double>();
        var it = map.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            var m = entry.getValue();
            if (m.expiresAt() < now) {
                it.remove();
                continue;
            }
            var entity = level.getEntity(m.targetId());
            if (!(entity instanceof LivingEntity living) || !living.isAlive() || living.isRemoved() || living.level() != level) {
                it.remove();
                continue;
            }
            if (!m.visibleTo(blackwatch)) continue;
            double d2 = living.position().distanceToSqr(origin);
            if (d2 > r2) continue;
            var refreshed = new ContactMark(m.targetId(), living.blockPosition(), m.priority(), m.expiresAt(), m.factionMask(), m.reporterId());
            results.add(refreshed);
            dists.put(m.targetId(), d2);
        }
        results.sort(Comparator.comparingInt(ContactMark::priority).reversed()
                .thenComparing(Comparator.comparingLong(ContactMark::expiresAt).reversed())
                .thenComparingDouble(m -> dists.getOrDefault(m.targetId(), Double.POSITIVE_INFINITY)));
        return results;
    }

    public static LivingEntity resolveHighestPriority(ServerLevel level, Vec3 origin, double radius, boolean blackwatch) {
        var mark = highestPriorityNear(level, origin, radius, blackwatch).orElse(null);
        if (mark == null) return null;
        var entity = level.getEntity(mark.targetId());
        return entity instanceof LivingEntity living && living.isAlive() && !living.isRemoved() && living.level() == level ? living : null;
    }

    public static int activeCount(ServerLevel level) {
        var map = LEVELS.get(level);
        if (map == null) return 0;
        prune(map, level.getGameTime());
        return map.size();
    }

    private static void prune(Map<UUID, ContactMark> map, long now) {
        map.entrySet().removeIf(e -> e.getValue().expiresAt() < now);
    }
}
