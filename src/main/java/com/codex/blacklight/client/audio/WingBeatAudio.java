package com.codex.blacklight.client.audio;

/** One audio clock per observed flyer. Never driven by render passes or wall-clock time. */
public final class WingBeatAudio {
    private long last = Long.MIN_VALUE, next;
    private double phase;

    public void accent(long tick) {
        last = tick;
        next = tick + 10;
    }

    public boolean beat(long tick, boolean airborne, double posePhase, double rise) {
        if (!airborne || tick < last || last == Long.MIN_VALUE || tick - last > 4) {
            phase = Double.isFinite(posePhase) ? posePhase : 0;
            last = tick;
            next = tick + 6;
            return false;
        }
        if (tick == last) return false;
        double before = phase;
        // Use the same rate as the bat animation when the camera omits the player model.
        double up = Double.isFinite(rise) ? Math.max(0, Math.min(1, rise / .52)) : 0;
        phase = Double.isFinite(posePhase) ? posePhase : (phase + (tick - last) * (.82 + .08 * up) / 20) % 1;
        last = tick;
        // The downstroke peaks near 0.25. Leave room for the air transient of the recording.
        if (before < .18 && phase >= .18 && phase - before < .22 && tick >= next) {
            next = tick + 15;
            return true;
        }
        return false;
    }
}
