package com.codex.blacklight.client.audio;

import com.codex.blacklight.network.CombatImpactPayload;
import net.minecraft.world.level.Level;
import java.lang.ref.WeakReference;

/** Contact sounds from optional simulated debris only. The local mix never intercepts
 * vanilla mining, ordinary block sounds or the server's actual touchdown. */
public final class DiveDebrisAudio {
    private DiveDebrisAudio() {}
    private static final Window[] NONE = new Window[0];
    private static volatile Window[] recent = NONE;

    static final class Window {
        final WeakReference<Level> scene;
        final double x, y, z, radius;
        final long opened;
        private long next;

        Window(Level level, long now, double x, double y, double z, float radius) {
            scene = new WeakReference<>(level);
            opened = next = now;
            this.x = x;
            this.y = y;
            this.z = z;
            this.radius = Math.min(64, Math.max(4.5, radius)) + 2;
        }

        boolean contains(long tick, double px, double py, double pz) {
            long age = tick - opened;
            if (age < -2 || age >= 100 || py > y + 9 || py < y - 2 * radius - 6) return false;
            double dx = px - x, dz = pz - z;
            return dx * dx + dz * dz <= radius * radius;
        }

        // PhysX may dispatch contact pairs on a simulation thread. No queued sounds,
        // entity queries, global sound hooks or allocation per piece of rubble.
        synchronized boolean admit(long tick, float gain) {
            if (tick < next || !(gain >= .07F)) return false;
            next = tick + (tick - opened < 20 ? 2 : 4);
            return true;
        }
    }

    public static void clear() { recent = NONE; }

    public static void landed(Level level, CombatImpactPayload pulse) {
        if (!pulse.diveWave()) return;
        Window[] old = recent;
        Window[] next = new Window[Math.min(4, old.length + 1)];
        next[0] = new Window(level, level.getGameTime(), pulse.x(), pulse.y(), pulse.z(), pulse.radius());
        System.arraycopy(old, 0, next, 1, next.length - 1);
        recent = next;
    }

    public static boolean allow(Level level, double x, double y, double z, float gain) {
        Window[] windows = recent;
        if (windows.length == 0) return true;
        long tick = level.getGameTime();
        for (Window area : windows)
            if (area.scene.get() == level && area.contains(tick, x, y, z))
                return area.admit(tick, gain);
        return true;
    }
}
