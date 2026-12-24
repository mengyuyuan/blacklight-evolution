package com.codex.blacklight.combat;

import net.minecraft.world.phys.Vec3;

/** Body flight uses the same discrete low-arc solution as a thrown block.
 * The first collision still sweeps the full creature, including on the release tick. */
public final class BodyThrowMotion {
    public static final int RANGE = 88;
    static final int LIFE = 68;
    private BodyThrowMotion() {}

    static double speed(boolean muscle, float charge) {
        return muscle ? 2.55 + 1.25 * charge : 1.95 + 1.27 * charge;
    }

    static Vec3 next(Vec3 velocity) {
        return BlockThrowBallistics.nextVelocity(velocity, false);
    }

    static Vec3 free(Vec3 look, Vec3 carry, double speed, float charge, boolean grounded) {
        // Retain grazing-aim forgiveness and intentional downward shots. Limit
        // inherited sprint speed so a sideways run cannot swamp the reticle.
        if (carry.lengthSqr() > .36 * .36) carry = carry.normalize().scale(.36);
        Vec3 launch = ConsumeSystem.freeThrowVelocity(look, carry, speed, charge, grounded);
        double level = Math.max(0, 1 - 2 * Math.abs(look.y));
        return launch.add(0, level * (.015 + .085 * charge), 0);
    }

    static Vec3 lead(Vec3 from, Vec3 aim, Vec3 motion, double speed, Vec3 fallback) {
        var shot = BlockThrowBallistics.solve(from, aim, motion, speed);
        return shot != null && shot.ticks() <= LIFE ? shot.velocity() : fallback;
    }
}
