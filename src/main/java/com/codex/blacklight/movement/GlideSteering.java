package com.codex.blacklight.movement;

import net.minecraft.world.phys.Vec3;

/** Camera-relative horizontal control shared by the server motor and local prediction. */
public final class GlideSteering {
    private GlideSteering() {}

    public static Vec3 horizontal(Vec3 velocity, Vec3 forward, double retained, double cruise,
                                  int throttle, int lateral, boolean entering) {
        double speed = velocity.horizontalDistance();
        boolean braking = throttle < 0;
        double target = cruise * (braking ? .32 : 1);
        double previous = entering ? Math.max(speed, cruise * (braking ? .45 : .85))
                : Math.max(speed, retained);
        double next = previous > target ? Math.max(target, previous * (braking ? .79 : .987))
                : Math.min(target, previous + cruise * (throttle > 0 ? .105 : .065));

        // Strafe banks relative to the camera. Back brakes while preserving the
        // nose heading, allowing a tight S+A/D turn without reversing the body.
        double bank = Integer.signum(lateral) * Math.toRadians(throttle > 0 ? 35 : braking ? 68 : 55);
        double c = Math.cos(bank), s = Math.sin(bank);
        double fx = forward.x * c - forward.z * s, fz = forward.x * s + forward.z * c;
        if (speed < .04) return new Vec3(fx * next, 0, fz * next);
        double dx = velocity.x / speed, dz = velocity.z / speed;
        double error = Math.atan2(dx * fz - dz * fx, dx * fx + dz * fz);
        double cap = Math.toRadians(braking ? 22 : lateral != 0 ? 18 : 14);
        double turn = Math.max(-cap, Math.min(cap, error * .55));
        if (Math.abs(error) < .015) turn = error;
        double ct = Math.cos(turn), st = Math.sin(turn);
        return new Vec3((dx * ct - dz * st) * next, 0, (dx * st + dz * ct) * next);
    }
}
