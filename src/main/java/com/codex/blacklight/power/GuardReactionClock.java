package com.codex.blacklight.power;

import java.util.WeakHashMap;
import net.minecraft.world.entity.player.Player;

/** Visual time only. The shield and the parry window still run on server ticks.
 * Client world time is periodically corrected. A correction during a catch used
 * to freeze both wrists, skip the catch, or consume the shard event too early. */
public final class GuardReactionClock {
    private GuardReactionClock() {}
    // Render thread only. A value holds no reference to the entity or level.
    private static final WeakHashMap<Player, Stamp> stamps = new WeakHashMap<>();

    // A light ricochet may flash a new plate during an existing counter.
    // Only ParryPulse.interrupted may decide to cut off that counter.
    private static final WeakHashMap<Player, Stamp> counters = new WeakHashMap<>();

    static final class Stamp {
        long at = -1;
        int start, lastTick;
        float yaw;

        float sample(long marker, long offset, int tick, float partial, float facing) {
            // A late visual state must not rewind a newer contact. Leave an
            // already old event at its observed age when first coming into view.
            if (marker < at) return 18F;
            if (marker != at) {
                at = marker;
                start = tick - (offset > 2 ? (int)offset : 0);
                yaw = facing;
            } else if (lastTick == start && tick - start >= 4 && tick - start <= 9) {
                // A single burst of catch-up ticks between the first two frames
                // can swallow the entire loaded pose. Recover once, never replay
                // an old off-screen hit and never delay the server's counter.
                start += Math.min(5, tick - start - 2);
            }
            lastTick = tick;
            return tick < start ? 18F : tick - start + partial;
        }
    }

    public static float age(Player p, long marker, float partial) {
        return sample(stamps, p, marker, partial);
    }

    static float counterAge(Player p, long marker, float partial) {
        return sample(counters, p, marker, partial);
    }

    private static float sample(WeakHashMap<Player, Stamp> clock, Player p, long marker, float partial) {
        if (marker < 0) return 18F;
        long offset = p.level().getGameTime() - marker;
        if (!p.level().isClientSide) return offset + partial;
        if (offset < -8 || offset > 32) return 18F;
        return clock.computeIfAbsent(p, ignored -> new Stamp())
                .sample(marker, offset, p.tickCount, partial, p.getYRot());
    }

    /** Keep the committed shoulder through small aim changes near the rear seam. */
    public static float facing(Player p, long marker) {
        Stamp s = p.level().isClientSide ? stamps.get(p) : null;
        return s != null && s.at == marker ? s.yaw : p.getYRot();
    }

    public static boolean rightCatches(float across) {
        return across >= -.11F;
    }
}
