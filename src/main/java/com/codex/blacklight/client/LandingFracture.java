package com.codex.blacklight.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Tick-relative crack paths. Only the short contact probe needs a game world. */
final class LandingFracture {
    interface Surface { boolean supported(double x, double z); }
    record Segment(double x, double z, double dx, double dz, double nx, double nz,
                   double start, double end, double width, double tip, boolean ember) {
        double visible(double front) {
            return clamp((front - start) / (end - start));
        }
    }

    private LandingFracture() {}

    static List<Segment> trace(double x, double z, double radius, int rays,
                               double width, boolean detailed, long seed, Surface floor) {
        var result = new ArrayList<Segment>();
        var random = new Random(seed);
        double phase = random.nextDouble() * 2 * Math.PI;
        for (int ray = 0; ray < rays; ray++) {
            // Each ray has its own stream so a ledge never changes the other rays.
            random.setSeed(seed ^ (ray + 1) * 0x9E3779B97F4A7C15L);
            double angle = phase + ray * 2 * Math.PI / rays + (random.nextDouble() - .5) * .24;
            double length = radius * (.75 + random.nextDouble() * .25);
            int steps = Math.max(4, (int)Math.ceil(length / .42));
            double stride = length / steps, cx = x, cz = z;
            double bend = (random.nextDouble() - .5) * .62;
            int sparkAt = 1 + random.nextInt(steps - 1);
            for (int i = 0; i < steps; i++) {
                double heading = angle + bend * i / steps + (random.nextDouble() - .5) * .65;
                double w = width * (1 - .94 * i / steps);
                var part = piece(cx, cz, heading, stride, i * stride, w,
                        w - .94 * width / steps, sparkAt == i);
                double tx = cx + part.dx, tz = cz + part.dz;
                if (!floor.supported(tx, tz)) break;
                result.add(part);
                cx = tx;
                cz = tz;
                if (detailed && i >= 1 && i + 1 < steps && (i + ray) % 4 == 2) {
                    double fork = heading + (((i ^ ray) & 2) == 0 ? .83 : -.83);
                    var offshoot = piece(cx, cz, fork, stride * .95, part.end, w * .62, .001, false);
                    if (floor.supported(cx + offshoot.dx, cz + offshoot.dz)) result.add(offshoot);
                }
            }
        }
        return result;
    }

    private static Segment piece(double x, double z, double angle, double length, double distance,
                                  double width, double tip, boolean ember) {
        double dx = Math.cos(angle), dz = Math.sin(angle);
        return new Segment(x, z, dx * length, dz * length, -dz, dx, distance, distance + length,
                width, tip, ember);
    }

    static double heat(double elapsed) {
        if (elapsed < 0) return 0;
        double h = clamp(1 - elapsed / 4.5);
        return h * h;
    }

    static double fade(double age, double life) {
        double t = clamp((life - age) / (life * .53));
        return t * t * (3 - 2 * t);
    }

    private static double clamp(double v) { return Math.max(0, Math.min(1, v)); }
}
