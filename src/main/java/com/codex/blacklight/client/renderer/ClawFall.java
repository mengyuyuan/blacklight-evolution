package com.codex.blacklight.client.renderer;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Finite angular impulse on the connected torso after a rake takes away its support. */
record ClawFall(Vec3 axis, double rate) {
    static ClawFall from(Vec3 sweep, Vec3 release, double relativeHeight, double width, double height) {
        // A foot dragged out from under the hips tips the upper body the other way.
        var lever = sweep.multiply(1,0,1).normalize().scale(relativeHeight < -.18 ? -1 : 1);
        var push = release.multiply(1,0,1).normalize();
        var direction = lever.add(push.scale(.55)).normalize();
        if (direction.lengthSqr() < .5) return null;
        double inertia = Mth.clamp(Math.sqrt(1.8 / Math.max(.5,height)),.48,1.1);
        double stance = Mth.clamp(height / Math.max(.1,1.6*width),.64,1);
        double rate = (.28 + .075 * Math.min(1,sweep.length())) * inertia * stance;
        return new ClawFall(new Vec3(direction.z,0,-direction.x),rate);
    }

    double speed(int tick, double upright) {
        if (tick < 0 || tick >= 9 || upright <= .38) return 0;
        return rate * Math.min(1,(9-tick)/3.0) * Math.min(1,(upright-.38)/.34);
    }
}
