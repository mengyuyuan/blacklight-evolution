package com.codex.blacklight.infection;

import java.util.WeakHashMap;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;

/**
 * Global per-tick A* pathfinding budget & distance-scaled staggered repath throttle for infected hordes.
 * Prevents 50-150 engaged infected from running full A* node budgets at 20 Hz simultaneously during sieges.
 */
public final class InfectedPathBudget {
    public static final int STANDARD_PATHS_PER_TICK = 10;
    public static final int PRIORITY_PATHS_PER_TICK = 16;

    private static final class LevelCounter {
        long tick = Long.MIN_VALUE;
        int used;
    }

    private static final WeakHashMap<Level, LevelCounter> COUNTERS = new WeakHashMap<>();

    private InfectedPathBudget() {}

    /** Pure distance-scaled repath cadence in ticks: tight in melee, staggered at mid/far range. */
    public static int repathInterval(double distSq) {
        if (distSq <= 8.0 * 8.0) return 6;
        if (distSq <= 20.0 * 20.0) return 14;
        if (distSq <= 40.0 * 40.0) return 24;
        return 36;
    }

    /** Returns true when this mob should submit a fresh A* path solve on the current tick, consuming 1 budget slot. */
    public static boolean allowRepath(Mob mob, LivingEntity target, long nextAllowedTick,
                                      double lastGoalX, double lastGoalZ, double goalX, double goalZ) {
        if (mob == null || target == null) return false;
        Level level = mob.level();
        if (level.isClientSide) return false;
        long now = level.getGameTime();
        double distSq = mob.distanceToSqr(target);
        boolean navDone = mob.getNavigation().isDone();
        double goalShiftSq = Double.isNaN(lastGoalX)
                ? Double.POSITIVE_INFINITY
                : (goalX - lastGoalX) * (goalX - lastGoalX) + (goalZ - lastGoalZ) * (goalZ - lastGoalZ);
        boolean urgent = navDone || goalShiftSq > 3.5 * 3.5;
        if (!urgent && now < nextAllowedTick) return false;

        int limit = (distSq <= 8.0 * 8.0 || navDone) ? PRIORITY_PATHS_PER_TICK : STANDARD_PATHS_PER_TICK;
        return consumeSlot(level, now, limit);
    }

    /** Pure budget slot consumer (package/test-accessible). */
    public static synchronized boolean consumeSlot(Level level, long now, int limit) {
        if (level == null) return true;
        var c = COUNTERS.computeIfAbsent(level, k -> new LevelCounter());
        if (c.tick != now) {
            c.tick = now;
            c.used = 0;
        }
        if (c.used >= limit) return false;
        c.used++;
        return true;
    }

    /** Compute next allowed repath tick staggered by entity ID to avoid synchronized frame spikes. */
    public static long nextRepathTick(long now, int entityId, double distSq) {
        int interval = repathInterval(distSq);
        return now + interval + Math.floorMod(entityId, 4);
    }
}
