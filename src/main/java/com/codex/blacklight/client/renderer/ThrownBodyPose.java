package com.codex.blacklight.client.renderer;

import com.codex.blacklight.combat.BodyThrowMotion;
import net.minecraft.world.phys.Vec3;

/** The tracked mob owns translation. The puppet owns rotation and relative motion only. */
final class ThrownBodyPose {
    // Leave room for the root offset and landing at the edge of the supported aiming range.
    static final int RANGE = BodyThrowMotion.RANGE + 4;
    // The terminal metadata may arrive one tracker interval ahead of the last interpolation.
    // Allow a short catch-up window even if the receiver is stationary in between.
    private static final int LANDING_UPDATES = 10;
    private final Vec3 rootOffset;
    private Vec3 previous;
    private int landing;

    ThrownBodyPose(Vec3 feet, Vec3 rootOffset) {
        this.previous = feet;
        this.rootOffset = rootOffset;
    }

    Vec3 anchor(Vec3 feet) {
        previous = feet;
        landing = LANDING_UPDATES;
        return feet.add(rootOffset);
    }

    /** Release metadata can precede the last vanilla position update by several interpolation
     * ticks. Apply only that delta, so the local landing impulse and joint motion survive. */
    Vec3 landingStep(Vec3 feet) {
        if (landing == 0) return Vec3.ZERO;
        landing--;
        var delta = feet.subtract(previous);
        previous = feet;
        // Only follow a late ordinary motion packet, never an unrelated long-range teleport.
        double limit = landing < LANDING_UPDATES - 4 ? 12 : RANGE;
        if (!Double.isFinite(delta.lengthSqr()) || delta.lengthSqr() > limit * limit) {
            landing = 0;
            return Vec3.ZERO;
        }
        return delta;
    }

    static Vec3 roll(Vec3 velocity) {
        var axis = new Vec3(velocity.z, 0, -velocity.x);
        if (axis.lengthSqr() < 1e-6) return Vec3.ZERO;
        return axis.normalize().scale(Math.min(.42, velocity.length() * .125));
    }
}
