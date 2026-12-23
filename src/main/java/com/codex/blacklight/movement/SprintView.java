package com.codex.blacklight.movement;

/** First-person gait follows the same held intent as traversal, including
 * double-tap. A single missing ground sample on a step must not toggle bob. */
public final class SprintView {
    private SprintView() {}

    public static boolean groundedRun(boolean forwardHeld, boolean sprinting, int offGroundTicks, boolean onWall) {
        return forwardHeld && sprinting && !onWall && offGroundTicks <= 2;
    }

    /** Apply one bounded, smoothed speed cue on top of the user's vanilla FOV. */
    public static double extraDegrees(float smoothedRun, double boost) {
        if (!Float.isFinite(smoothedRun) || !Double.isFinite(boost)) return 0;
        return Math.min(1, Math.max(0, smoothedRun)) * Math.min(6, Math.max(0, boost * 24));
    }
}
