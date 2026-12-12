package com.codex.blacklight.client.renderer;

import net.minecraft.world.phys.Vec3;

/** Client animation curves. Durations and speeds are expressed in game ticks. */
final class WeaponEffectMotion {
    private WeaponEffectMotion() {}

    static double unit(double t) {
        return Math.max(0, Math.min(1, t));
    }

    static double ease(double t) {
        double x = unit(t);
        return x * x * (3 - 2 * x);
    }

    // Speed, rather than distance travelled per rendered frame, drives the wake.
    static double sweep(double distanceSq, double ticks) {
        if (ticks <= 0 || distanceSq <= 0) return 0;
        double speed = Math.sqrt(distanceSq) / ticks;
        return ease((speed - .025) / .23);
    }

    static double fade(double age, double life) {
        return 1 - ease(age / life);
    }

    // Shape-preserving Hermite interpolation. A direction change or a collision
    // at a sampled endpoint must not send the interpolated edge beyond it.
    static double arc(double a, double b, double c, double d, double t) {
        double ab = b - a, bc = c - b, cd = d - c;
        double v0 = ab * bc <= 0 ? 0 : 2 * ab * bc / (ab + bc);
        double v1 = bc * cd <= 0 ? 0 : 2 * bc * cd / (bc + cd);
        return b + bc * (t * t * (3 - 2 * t)) + t * (1 - t) * ((1 - t) * v0 - t * v1);
    }

    static Vec3 arc(Vec3 a, Vec3 b, Vec3 c, Vec3 d, double t) {
        return new Vec3(arc(a.x, b.x, c.x, d.x, t), arc(a.y, b.y, c.y, d.y, t),
                arc(a.z, b.z, c.z, d.z, t));
    }

    static double heartbeat(double elapsed, int duration, boolean bursting) {
        // Integrate frequency on a local clock. Multiplying a changing frequency
        // by total world age caused strobing in older saves.
        double t = Math.max(0, Math.min(elapsed, duration));
        double phase = bursting ? t * 1.12 : t * (.36 + .30 * t / Math.max(1, duration));
        return .5 - .5 * Math.cos(phase);
    }

    static double reach(double age, boolean heavy) {
        double x = unit(age / (heavy ? 6 : 2.2));
        return 1 - Math.pow(1 - x, 2.5);
    }

    static double tension(double age, int life, boolean heavy) {
        double start = heavy ? 6 : 2.2;
        return 1 - .60 * ease((age - start) / Math.max(1, life * .78 - start));
    }

    // Both the authored mesh and its glow use this same local-space curve.
    record Strand(Vec3 tip, Vec3 control, Vec3 side, Vec3 up, double phase) {
        Vec3 at(double t) {
            return control.scale(2 * t * (1 - t)).add(tip.scale(t * t));
        }
    }

    static Strand strand(Vec3 offset, int index, double age, int life, boolean heavy) {
        Vec3 tip = offset.scale(reach(age, heavy));
        double len = tip.length();
        if (len < .15) return null;
        Vec3 dir = tip.scale(1 / len);
        Vec3 side = dir.cross(Math.abs(dir.y) > .90 ? new Vec3(1,0,0) : new Vec3(0,1,0)).normalize();
        Vec3 up = side.cross(dir);
        double tight = tension(age, life, heavy);
        double phase = index * 1.73 + age * (.24 + .16 * unit(age / Math.max(1, life)));
        double wave = (heavy ? .55 : .42) * tight * ease(len / 1.25);
        double lift = Math.min(1.35, len * .16) * (.35 + .65 * tight) * (offset.y <= .18 ? 1 : .45);
        Vec3 control = tip.scale(.34).add(0, lift, 0)
                .add(side.scale(Math.sin(phase) * wave)).add(up.scale(Math.cos(phase * .8) * wave * .7));
        return new Strand(tip, control, side, up, phase);
    }
}
