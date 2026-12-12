package com.codex.blacklight.combat;

import net.minecraft.world.phys.Vec3;

/** A secondary contact is a change in momentum. Its motion ID travels on existing hit packets. */
public final class GroundReaction {
    public static final int WALL = 19, SLIDE = 20, ROLL = 21;
    private GroundReaction() {}

    static int landing(double speed, double down, boolean walled) {
        if (!Double.isFinite(speed + down) || speed < .17) return ImpactProfile.DOWN;
        return !walled && speed >= .44 && down >= .15 ? ROLL : SLIDE;
    }

    static double horizontalRetention(int motion, long age) {
        if (age < 0 || age >= 6) return .45;
        double carry = motion == ROLL ? .96 : motion == SLIDE ? .87 : .45;
        return .45 + (carry - .45) * (1 - age / 6D);
    }

    /** Retain only momentum that survived the vanilla collision solver. Never push into a wall. */
    static Vec3 settle(Vec3 velocity, int motion) {
        double retain = motion == ROLL ? .94 : motion == SLIDE ? .79 : .30;
        double factor = Math.min(retain, .56 / Math.max(.001, velocity.horizontalDistance()));
        return velocity.multiply(factor, 1, factor);
    }

    static Vec3 groundImpulse(Vec3 incoming, int motion) {
        double speed = incoming.horizontalDistance();
        if (speed < .001) return Vec3.ZERO;
        double amount = Math.min(motion == ROLL ? .84 : .36, speed);
        return new Vec3(incoming.x * amount / speed, Math.min(.14, Math.max(0, -incoming.y) * .24),
                incoming.z * amount / speed);
    }

    /** Angular impulse around the horizontal axis perpendicular to the measured travel. */
    public static double spin(int motion) {
        return motion == ROLL ? .64 : motion == WALL ? .28 : 0;
    }

    public static Vec3 angularVelocity(int motion, Vec3 impulse) {
        if (spin(motion) == 0) return Vec3.ZERO;
        return new Vec3(impulse.z, 0, -impulse.x).normalize().scale(spin(motion) * Math.min(1, impulse.length()));
    }

    public static float fallbackAngle(int motion, float age) {
        if (motion != ROLL || age <= 0) return 0;
        float t = Math.min(1, age / 13F);
        return (float)(Math.PI * 2 * t * (2 - t));
    }
}
