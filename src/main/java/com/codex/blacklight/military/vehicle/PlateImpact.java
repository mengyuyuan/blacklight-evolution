package com.codex.blacklight.military.vehicle;

import com.codex.blacklight.combat.HullImpact;
import com.codex.blacklight.military.vehicle.VehicleDeformation.Dent;
import net.minecraft.world.phys.Vec3;

import java.util.Objects;

/** Plastic imprint and its short elastic response. All lengths are in blocks
 * in the receiving part's rest frame. The token binds the same stroke to the
 * hit receipt. It does not encode a clock, so reloading never replays a hit. */
public record PlateImpact(HullImpact tool, long token, float force) {
    public PlateImpact {
        Objects.requireNonNull(tool);
        if (!Float.isFinite(force) || force <= 0 || force > 2.5F) throw new IllegalArgumentException("Bad plate impulse");
    }

    public Dent press(Dent surface) {
        if (surface == null) return null;
        double energy = Math.max(.35, Math.min(2.1, force));
        double footprint = switch (tool) {
            case FIST -> .56;
            case CLAWS -> .85;
            case BLADE -> 1.12;
            case WHIP -> 1.29;
            case TENDRILS -> .86;
            case MUSCLE -> .88;
            case HAMMER -> 1.0;
            case BLAST -> 1.15;
            case THROWN_BODY -> .88;
            case THROWN_BLOCK -> .74;
            case SPIKE -> .62;
        };
        double penetration = switch (tool) {
            case FIST -> .105;
            case WHIP -> .134;
            case CLAWS -> .171;
            case BLADE -> .235;
            case TENDRILS -> .198;
            case MUSCLE -> .217;
            case HAMMER -> .258;
            case BLAST -> .24;
            case THROWN_BODY -> .126;
            case THROWN_BLOCK -> .227;
            case SPIKE -> .294;
        };
        double radius = Math.min(1.5, footprint * Math.sqrt(energy));
        double depth = Math.min(Math.min(.5, radius * .46), penetration * energy + .17 * surface.depth());
        return new Dent(surface.bone(), surface.point(), surface.inward(), radius, depth, this);
    }

    public static boolean sameCut(PlateImpact a, PlateImpact b) {
        if (a == null || b == null) return a == b;
        return a.tool == b.tool && (a.slope() == 0 || Math.abs(Math.cos(a.angle()-b.angle())) > .956);
    }

    /** Bits 63..32 identify the striker for the receipt. Bits 31..24
     * carry the measured tangent in the exposed face's basis. Zero means
     * no usable tangent (a thrust straight into the surface, for example).
     * Keep the remaining 24 bits for the debris seed and hit identity. */
    public static long token(int striker, int seed, Vec3 travel, Vec3 normal) {
        int encoded = 0;
        if (travel != null && Double.isFinite(travel.lengthSqr()) && travel.lengthSqr()>1e-9) {
            var side=side(normal);
            double x=side.dot(travel), y=normal.cross(side).dot(travel);
            if (x*x+y*y > travel.lengthSqr()*.0025) {
                double a=Math.atan2(y,x)/(Math.PI*2);
                encoded=1+Math.floorMod((int)Math.round(a*255),255);
            }
        }
        return ((long)striker << 32) | ((long)encoded << 24) | (seed & 0xffffffL);
    }

    private static Vec3 side(Vec3 n) {
        Vec3 reference = Math.abs(n.y) > .94 ? new Vec3(1,0,0) : new Vec3(0,1,0);
        return reference.cross(n).normalize();
    }

    private double angle() {
        int encoded=(int)(token >>> 24)&255;
        if (encoded==0 || slope()==0) return Math.atan(slope());
        return (encoded-1)*(Math.PI*2/255);
    }

    private double slope() {
        double magnitude = switch (tool) {
            case WHIP -> .19;
            case BLADE -> .67;
            case CLAWS -> 1.38;
            default -> 0;
        };
        return (token & 1) == 0 ? -magnitude : magnitude;
    }

    /** Plastic floor plus a damped spring. Compression reaches its first
     * maximum about one tick after contact. The rim lags behind the centre. */
    static double spring(double age) {
        if (age < 0 || age >= 12 || !Double.isFinite(age)) return 0;
        double fade = 1 - age / 12;
        return Math.sin(age * 1.52) * Math.exp(-age * .38) * fade * fade;
    }

    /** Precompute one orthonormal basis and two spring samples per imprint.
     * Renderers use the signed field for the displaced surface and hot edges. */
    public static final class Field {
        public final Dent dent;
        public final Vec3 side, up;
        public final HullImpact tool;
        public final double cosine, sine, reach, thickness, step;
        private final double core, rim, invRadius;

        public Field(Dent dent, double age) {
            this.dent = dent;
            var imprint = dent.imprint();
            tool = imprint == null ? null : imprint.tool;
            Vec3 n = dent.inward().scale(-1);
            side = PlateImpact.side(n);
            up = n.cross(side);
            double angle = imprint == null ? 0 : imprint.angle();
            cosine = Math.cos(angle);
            sine = Math.sin(angle);
            invRadius = 1 / dent.radius();
            thickness = dent.radius() * .8 + .12;
            reach = Math.hypot(thickness, dent.radius());
            step = tool == HullImpact.CLAWS || tool == HullImpact.WHIP ? .052
                    : tool == HullImpact.BLADE || tool == HullImpact.TENDRILS ? .072 : .115;
            core = dent.depth() * (1 + (imprint == null ? 0 : spring(age) * .91));
            rim = dent.depth() * (1 + (imprint == null ? 0 : spring(age - .62) * 1.45));
        }

        private static double square(double x) { return x * x; }
        private static double bell(double x) {
            return Math.abs(x) < 1 ? square(1 - x * x) : 0;
        }

        /** Positive is into the armour, negative is metal displaced at the lip. */
        public double surface(double sideDistance, double upDistance) {
            double x = sideDistance * invRadius, y = upDistance * invRadius;
            double r2 = x * x + y * y;
            if (r2 >= 1) return 0;
            if (tool == null) return core * square(1 - r2);
            if (tool == HullImpact.CLAWS || tool == HullImpact.BLADE || tool == HullImpact.WHIP) {
                double along = x * cosine + y * sine, across = Math.abs(y * cosine - x * sine);
                boolean triple = tool == HullImpact.CLAWS;
                double line = triple && across > .154 ? .308 : 0;
                double d = Math.abs(across - line) / (triple ? .129 : tool == HullImpact.WHIP ? .103 : .181);
                double edge = bell((d - .99) / .51);
                double tip = bell(along / (line == 0 ? 1 : .82));
                return (core * bell(d) - rim * .245 * edge) * tip * Math.min(1, (1 - r2) * 5);
            }
            if (tool == HullImpact.TENDRILS) {
                // Two anchor pits pull a raised fold up between them.
                double jaw = Math.abs(x - y * .24);
                return (core * bell((jaw - .34) / .27) - rim * .51 * bell(jaw / .28))
                        * bell(y / .82) * Math.min(1, (1 - r2) * 6);
            }
            if (tool == HullImpact.MUSCLE) r2 = x * x + y * y * 1.65;
            if (tool == HullImpact.THROWN_BODY) r2 = 1.75 * x * x + y * y;
            if (tool == HullImpact.THROWN_BLOCK) r2 += .48 * Math.abs(x*x-y*y);
            if (tool == HullImpact.SPIKE) r2 *= 1.48;
            if (r2 >= 1) return 0;
            double r = Math.sqrt(r2);
            double bowl = tool == HullImpact.HAMMER ? bell(r2 / .52) : bell(r / .77);
            return core * bowl - rim * (tool == HullImpact.BLAST ? .31 : .217) * bell((r - .756) / .244);
        }

        public double displacement(double x, double y, double z) {
            var p = dent.point();
            x -= p.x;
            y -= p.y;
            z -= p.z;
            if (x*x + y*y + z*z >= reach*reach) return 0;
            var n = dent.inward();
            double axial = Math.abs(n.x*x + n.y*y + n.z*z) / thickness;
            if (axial >= 1) return 0;
            // Move thin plates and their trim together, then isolate the opposite wall.
            double weight = bell(tool == null ? axial : Math.max(0, (axial - .27) / .73));
            return surface(side.x*x + side.y*y + side.z*z, up.x*x + up.y*y + up.z*z) * weight;
        }
    }
}
