package com.codex.blacklight.client.camera;

/**
 * A confirmed contact drives a push and a signed lateral accent together.
 * The caller owns the clock (render seconds or accumulated camera time).
 * Sampling twice for a second render pass never advances the envelope.
 */
public final class ImpactEnvelope {
    private double start, rise, hold, recovery;
    private double initial, peak, initialSide, side, initialWeight, weight;

    public void clear() {
        peak = initial = initialSide = side = initialWeight = weight = 0;
    }

    public void hit(double now, double magnitude, double lateral, double emphasis,
                    double attackSeconds, double holdSeconds, double releaseSeconds) {
        if (!(magnitude > 0) || !Double.isFinite(magnitude) || !Double.isFinite(now)) return;
        double age = now - start;
        double current = value(now);
        // Multiple receivers from a single swing must not restart the camera in the same frame.
        if (age >= 0 && age < .040 && magnitude <= peak) return;
        if (magnitude < current * .85) return;
        initialSide = current > 0 ? direction(now) : lateral;
        initialWeight = current > 0 ? weight(now) : emphasis;
        initial = current;
        peak = Math.max(current, magnitude);
        side = lateral;
        weight = emphasis;
        start = now;
        rise = Math.max(.001, attackSeconds);
        hold = Math.max(0, holdSeconds);
        recovery = Math.max(.001, releaseSeconds);
    }

    public double value(double now) {
        if (peak == 0 || now < start) return 0;
        double age = now - start;
        if (age < rise) return initial + (peak - initial) * smooth(age / rise);
        double t = (age - rise - hold) / recovery;
        if (t <= 0) return peak;
        if (t >= 1) return 0;
        // A fast release with a soft stop, zero slope at both ends.
        double tail = 1 - smooth(t);
        return peak * tail * tail;
    }

    public double direction(double now) {
        return initialSide + (side - initialSide) * blend(now);
    }

    public double weight(double now) {
        return initialWeight + (weight - initialWeight) * blend(now);
    }

    private double blend(double now) {
        return peak == 0 ? 0 : smooth(Math.max(0, Math.min(1, (now - start) / rise)));
    }

    private static double smooth(double x) {
        return x * x * (3 - 2 * x);
    }
}
