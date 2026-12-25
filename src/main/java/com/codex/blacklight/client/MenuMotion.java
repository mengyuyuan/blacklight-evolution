package com.codex.blacklight.client;

import java.util.Objects;

/**
 * Local presentation clock. Sampling never advances gameplay, purchases, video or input.
 * The frame time is shared by the animated accents of one screen, also in paused GUIs.
 */
public final class MenuMotion {
    private long now, opened, focused, moved, acknowledged;
    private boolean sampled, tracked, hasAcknowledgement;
    private Object selection;
    private float strength, origin, destination;

    public void frame(Object key) {
        frame(key, System.nanoTime(), PresentationSettings.effects());
    }

    void frame(Object key, long nanos, float effects) {
        now = nanos;
        strength = Math.min(1, Math.max(0, effects));
        if (!sampled) {
            sampled = true;
            opened = focused = now;
            selection = key;
        } else if (!Objects.equals(key, selection)) {
            focused = now;
            selection = key;
        }
    }

    private float progress(long since, int millis) {
        if (strength <= 0) return 1;
        return Math.min(1, Math.max(0, (now - since) / (millis * 1_000_000F)));
    }

    private static float ease(float t) {
        float r = 1 - t;
        return 1 - r * r * r;
    }

    /** Travel is reduced with the configured effect strength. Zero is immediate. */
    public float enter() { return 1 - strength * (1 - ease(progress(opened, 250))); }
    public float focus() { return 1 - strength * (1 - ease(progress(focused, 175))); }
    public float sweep() { return progress(focused, 330); }
    public float strength() { return strength; }
    /** Preview rotation starts at the resting angle instead of the wall-clock phase. */
    public float rotation(int periodMillis) {
        if (periodMillis <= 0 || strength == 0) return 0;
        return (float) ((now - focused) * 0.00036D * strength / periodMillis % 360D);
    }

    public void acknowledge() {
        hasAcknowledgement = true;
        acknowledged = now;
    }

    public float flash() {
        return hasAcknowledgement ? strength * (1 - progress(acknowledged, 440)) : 0;
    }

    /** Interruptible: a fast second change departs from the visible position. */
    public float track(float target) {
        if (!tracked || strength == 0) {
            tracked = true;
            origin = destination = target;
            moved = now;
        }
        float visible = origin + (destination - origin) * ease(progress(moved, 165));
        if (target != destination) {
            origin = visible;
            destination = target;
            moved = now;
        }
        return visible;
    }

    /** The last notch belongs to the actual hold threshold, never to interpolation. */
    public static int notches(int elapsed, int required, int count) {
        if (elapsed <= 0 || required <= 0 || count <= 0) return 0;
        return elapsed >= required ? count : (int) ((long) elapsed * count / required);
    }
}
