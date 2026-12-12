package com.codex.blacklight.client.renderer;

import java.util.ArrayList;

/** Client-only limits for incidental layers. Time is the displayed game tick, never the frame count. */
final class ContactMix {
    enum Priority { DISTANT, NEAR, ACCENT }
    private record Cue(Object id, double x, double y, double z, long tick, Priority priority) {
        boolean overlaps(double x, double y, double z, double radius) {
            double dx = this.x - x, dy = this.y - y, dz = this.z - z;
            return dx*dx + dy*dy + dz*dz < radius * radius;
        }
    }

    private final ArrayList<Cue> sounds = new ArrayList<>(32);
    private final ArrayList<Cue> waves = new ArrayList<>(6);
    private int voices, particles, fragments;
    private long tick = Long.MIN_VALUE;

    void clear() {
        tick = Long.MIN_VALUE;
        sounds.clear();
        waves.clear();
        voices = particles = fragments = 0;
    }

    void begin(long now) {
        if (now == tick) return;
        if (now < tick) sounds.clear();
        sounds.removeIf(c -> now - c.tick > 1);
        waves.clear();
        tick = now;
        voices = particles = fragments = 0;
    }

    // Leave room for nearby impacts, then for parries, weak points and breaks.
    float gain(Object id, double x, double y, double z, Priority priority) {
        int limit = switch (priority) { case DISTANT -> 5; case NEAR -> 12; case ACCENT -> 16; };
        if (voices >= limit) return 0;
        for (var cue : sounds) {
            if (cue.id.equals(id) && cue.priority.compareTo(priority) >= 0 && cue.overlaps(x,y,z,2.4)) return 0;
        }
        sounds.add(new Cue(id, x, y, z, tick, priority));
        voices++;
        int stacked = Math.max(0, voices - (priority == Priority.ACCENT ? 10 : 4));
        return (float)(1 / Math.sqrt(1 + stacked * .32));
    }

    boolean wave(double x, double y, double z, Priority priority) {
        int limit = switch (priority) { case DISTANT -> 2; case NEAR -> 4; case ACCENT -> 6; };
        if (waves.size() >= limit) return false;
        for (var c : waves) {
            if (c.priority.compareTo(priority) >= 0 && c.overlaps(x,y,z,.96)) return false;
        }
        waves.add(new Cue(null, x, y, z, tick, priority));
        return true;
    }

    // quality = 0 minimal, 1 decreased, 2 all
    int take(int requested, int quality, Priority priority) {
        int limit = switch (priority) { case DISTANT -> 32; case NEAR -> 120; case ACCENT -> 156; };
        if (quality == 1) limit /= 2;
        if (quality == 0) limit = priority == Priority.ACCENT ? 8 : 0;
        int count = Math.max(0, Math.min(requested, limit - particles));
        particles += count;
        return count;
    }

    boolean fragment(int quality, Priority priority) {
        int limit = (priority == Priority.ACCENT ? 8 : 6) * quality;
        if (fragments >= limit || priority == Priority.DISTANT) return false;
        fragments++;
        return true;
    }

    static int stride(double distanceSq, int quality) {
        if (distanceSq > 36*36 || quality == 0) return 0;
        int step = distanceSq > 24*24 ? 4 : distanceSq > 14*14 ? 2 : 1;
        return quality == 1 ? step * 2 : step;
    }
}
