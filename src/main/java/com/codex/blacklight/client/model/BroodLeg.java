package com.codex.blacklight.client.model;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Geometry in the baked rig's pixel coordinates (Gecko mirrors the JSON X).
 * Endpoints are the centres of the distal faces of the last angled tibia
 * cubes. Aiming the knee pivot at the ground leaves the actual tip floating.
 */
final class BroodLeg {
    static final float TORSO_Y = 15, TORSO_Z = -5;
    static final BroodLeg[] LEGS = {
        new BroodLeg("fl", 7.8f, 14.5f, -10, 18.5f, 25, -17.5f, 27.051f, -.7375f, -25.127f),
        new BroodLeg("fr", -7.8f, 14.5f, -10, -18.5f, 25, -17.5f, -27.051f, -.7375f, -25.127f),
        new BroodLeg("ml", 9, 14.5f, -2.5f, 21, 26.5f, -2.5f, 30.550f, -.748f, -2.5f),
        new BroodLeg("mr", -9, 14.5f, -2.5f, -21, 26.5f, -2.5f, -30.550f, -.748f, -2.5f),
        new BroodLeg("bl", 8.4f, 14.2f, 5.5f, 19.5f, 24.5f, 13.5f, 28.053f, -.737f, 22.132f),
        new BroodLeg("br", -8.4f, 14.2f, 5.5f, -19.5f, 24.5f, 13.5f, -28.053f, -.737f, 22.132f)
    };

    final String leg, shin;
    final float x, z;
    private final float kneeX, kneeZ;
    final float thighLength, shinLength;
    private final Vector3f hip, thigh, tibia;

    private BroodLeg(String name, float hx, float hy, float hz, float kx, float ky, float kz,
                     float x, float y, float z) {
        leg = "leg_" + name;
        shin = "tibia_" + name;
        hip = new Vector3f(hx, hy, hz);
        thigh = new Vector3f(kx - hx, ky - hy, kz - hz);
        tibia = new Vector3f(x - kx, y - ky, z - kz);
        thighLength = thigh.length();
        shinLength = tibia.length();
        this.x = x;
        this.z = z;
        float radius = (float)Math.hypot(kx, kz);
        kneeX = kx / radius;
        kneeZ = kz / radius;
    }

    /** Swing only the knee facing the grab. The foot remains on its support. */
    float clearGrip(float x, float z, float weight) {
        float toward = kneeX * x + kneeZ * z;
        // The adjacent hind knee has a lateral cosine of 0.822.
        // Keep it planted for a perpendicular grab on the middle leg.
        final float edge = .84F;
        if (toward <= edge) return 0;
        float sign = (kneeX < 0 ? -1 : 1) * (kneeZ > 0 ? 1 : -1);
        return sign * .85F * weight * BroodMotion.ease(toward, edge, .985F);
    }

    /** Scratch space shared by the six solves in one draw. All rotations are local. */
    static final class Solver {
        private final Vector3f axis = new Vector3f(), knee = new Vector3f(), calf = new Vector3f();
        private final Quaternionf upper = new Quaternionf(), lower = new Quaternionf();
        final Vector3f thighAngles = new Vector3f(), shinAngles = new Vector3f();

        void solve(BroodLeg leg, Vector3f target, Quaternionf torsoInverse, Vector3f offset) {
            solve(leg, target, torsoInverse, offset, 0);
        }

        void solve(BroodLeg leg, Vector3f target, Quaternionf torsoInverse, Vector3f offset, float pole) {
            axis.set(target).sub(offset).sub(0, TORSO_Y, TORSO_Z).rotate(torsoInverse)
                    .add(0, TORSO_Y, TORSO_Z).sub(leg.hip);
            float d = axis.length();
            if (d < .0001f) axis.set(0, -1, 0);
            else axis.div(d);
            float a = leg.thighLength, b = leg.shinLength;
            d = Math.max(b - a + .02f, Math.min(a + b - .02f, d));

            // Intersect the reach spheres and pick the solution closest to
            // the authored outward knee. Never stretch or rescale the meshes.
            float along = (a*a - b*b + d*d) / (2*d);
            float height = (float)Math.sqrt(Math.max(0, a*a - along*along));
            knee.set(leg.thigh).fma(-leg.thigh.dot(axis), axis);
            if (knee.lengthSquared() < .0001f) {
                if (Math.abs(axis.y) < .9f) knee.set(0, 1, 0).fma(-axis.y, axis);
                else knee.set(1, 0, 0).fma(-axis.x, axis);
            }
            // Turning the pole around the hip-to-toe axis preserves both lengths.
            if (pole != 0) knee.rotateAxis(pole, axis.x, axis.y, axis.z);
            knee.normalize(height).fma(along, axis);
            euler(upper.rotationTo(leg.thigh, knee).normalize(), thighAngles);
            calf.set(axis).mul(d).sub(knee).rotate(upper.conjugate());
            euler(lower.rotationTo(leg.tibia, calf).normalize(), shinAngles);
        }

        // Invert Gecko's Rz Ry Rx explicitly. Round-trip against the baked
        // geometry even on JOML builds with an inaccurate ZYX extraction.
        private static void euler(Quaternionf q, Vector3f out) {
            float y = q.w*q.y - q.x*q.z;
            out.set((float)Math.atan2(q.w*q.x + q.y*q.z, .5f - q.x*q.x - q.y*q.y),
                    (float)Math.asin(Math.max(-1, Math.min(1, 2*y))),
                    (float)Math.atan2(q.w*q.z + q.x*q.y, .5f - q.y*q.y - q.z*q.z));
        }
    }
}
