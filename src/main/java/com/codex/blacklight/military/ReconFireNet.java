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

    public record ContactMark(
            UUID targetId,
            BlockPos lastPos,
            int priority,
            long expiresAt,
            boolean blackwatch,
            UUID reporterId) {}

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
        var existing = map.get(targetId);
        if (existing == null || priority >= existing.priority() || expiresAt > existing.expiresAt()) {
            map.put(targetId, new ContactMark(targetId, pos.immutable(), priority, expiresAt, blackwatch, reporterId));
        }
    }

    public static boolean isMarked(ServerLevel level, UUID targetId, boolean blackwatch) {
        if (level == null || targetId == null) return false;
        var map = LEVELS.get(level);
        if (map == null) return false;
        var mark = map.get(targetId);
        if (mark == null || mark.expiresAt() < level.getGameTime()) return false;
        return mark.blackwatch() == blackwatch || mark.priority() >= 80;
    }

    public static Optional<ContactMark> highestPriorityNear(ServerLevel level, Vec3 origin, double radius, boolean blackwatch) {
        if (level == null || origin == null) return Optional.empty();
        var map = LEVELS.get(level);
        if (map == null || map.isEmpty()) return Optional.empty();
        long now = level.getGameTime();
        prune(map, now);
        double r2 = radius * radius;
        return map.values().stream()
                .filter(m -> (m.blackwatch() == blackwatch || m.priority() >= 80)
                        && m.lastPos().distToCenterSqr(origin) <= r2)
                .max(Comparator.comparingInt(ContactMark::priority)
                        .thenComparingLong(ContactMark::expiresAt));
    }

    public static LivingEntity resolveHighestPriority(ServerLevel level, Vec3 origin, double radius, boolean blackwatch) {
        var mark = highestPriorityNear(level, origin, radius, blackwatch).orElse(null);
        if (mark == null) return null;
        var entity = level.getEntity(mark.targetId());
        return entity instanceof LivingEntity living && living.isAlive() ? living : null;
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
