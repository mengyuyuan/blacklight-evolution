package com.codex.blacklight.client.renderer;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Pure 3D celestial orbital tracking and tapered tubular spine math for the Blacklight flesh sky.
 * Free of GL/Minecraft client singletons so geometry invariants run cleanly in headless unit tests.
 */
public final class ApexSkyGeometry {
    private ApexSkyGeometry() {}

    public static final float CELESTIAL_ORB_ANGULAR_RADIUS = 0.115F;

    public record TubeRing(Vec3 center, Vec3 right, Vec3 up, float radius, float vCoord) {}

    public record CoilStrand(Vec3[] points, double[] widths, Vec3 initialSide, boolean primary) {}

    /** Unit direction toward Minecraft's real Sun for a given celestial timeOfDay [0..1]. */
    public static Vec3 sunDirection(float timeOfDay) {
        double angle = timeOfDay * Mth.TWO_PI;
        return new Vec3(-Math.sin(angle), Math.cos(angle), 0.0).normalize();
    }

    /** Unit direction toward Minecraft's real Moon (opposite the Sun). */
    public static Vec3 moonDirection(float timeOfDay) {
        return sunDirection(timeOfDay).scale(-1.0);
    }

    /** Dominant sky celestial body currently above or near the horizon. */
    public static Vec3 dominantCelestial(float timeOfDay) {
        Vec3 sun = sunDirection(timeOfDay);
        return sun.y >= -0.05 ? sun : moonDirection(timeOfDay);
    }

    /**
     * Smooth [0..1] visibility factor based on elevation above the horizon so sunrise/sunset
     * celestial devouring tendrils dissolve smoothly into horizon fog instead of cutting the street.
     */
    public static float celestialVisibility(float timeOfDay) {
        float y = (float) dominantCelestial(timeOfDay).y;
        float t = Mth.clamp((y - 0.04F) / 0.20F, 0.0F, 1.0F);
        return t * t * (3.0F - 2.0F * t);
    }

    /**
     * Builds a gimbal-lock-free orthonormal tangent basis {right, up} perpendicular to {@code dir}.
     * Switches reference axis near poles (|y| >= 0.96) so exact noon/midnight never degenerates.
     */
    public static Vec3[] basisAround(Vec3 dir) {
        Vec3 norm = (dir != null && dir.lengthSqr() > 1.0e-8) ? dir.normalize() : new Vec3(0.0, 1.0, 0.0);
        Vec3 ref = Math.abs(norm.y) < 0.96 ? new Vec3(0.0, 1.0, 0.0) : new Vec3(1.0, 0.0, 0.0);
        Vec3 right = ref.cross(norm).normalize();
        Vec3 up = norm.cross(right).normalize();
        return new Vec3[] { right, up };
    }

    /** Computes a shader-safe far-sky dome radius behind tall skyscrapers while staying inside border fog. */
    public static float computeSkyRadius(int renderDistanceChunks) {
        float rdBlocks = Math.max(6, renderDistanceChunks) * 16.0F;
        return Mth.clamp(rdBlocks * 0.90F, 132.0F, 224.0F);
    }

    /** Projects spherical offset (phi from pole, theta around tangent plane) onto a sphere of {@code radius}. */
    public static Vec3 pointOnDome(float radius, Vec3 pole, Vec3 right, Vec3 up, float phi, float theta) {
        double sinPhi = Math.sin(phi);
        double cosPhi = Math.cos(phi);
        double cosTh = Math.cos(theta);
        double sinTh = Math.sin(theta);
        return pole.scale(cosPhi)
                .add(right.scale(sinPhi * cosTh))
                .add(up.scale(sinPhi * sinTh))
                .scale(radius);
    }

    public static List<TubeRing> buildTentacleRings(Vec3[] spine, float rootRadius, float tipRadius, float uvScroll) {
        return buildTentacleRings(spine, rootRadius, tipRadius, uvScroll, false);
    }

    /**
     * Generates smooth parallel-transport tubular cross-sections along a 3D spine curve.
     * When {@code taperRoot} is true, the root smoothly swells out from near-zero so ends never look chopped.
     */
    public static List<TubeRing> buildTentacleRings(Vec3[] spine, float rootRadius, float tipRadius,
                                                    float uvScroll, boolean taperRoot) {
        if (spine == null || spine.length < 2) return List.of();
        int n = spine.length;
        List<TubeRing> rings = new ArrayList<>(n);

        Vec3 prevTangent = safeDir(spine[1].subtract(spine[0]), new Vec3(0.0, -1.0, 0.0));
        Vec3[] initBasis = basisAround(prevTangent);
        Vec3 right = initBasis[0];
        Vec3 up = initBasis[1];

        for (int i = 0; i < n; i++) {
            float t = i / (float) (n - 1);
            Vec3 tangent;
            if (i == 0) {
                tangent = prevTangent;
            } else if (i == n - 1) {
                tangent = safeDir(spine[i].subtract(spine[i - 1]), prevTangent);
            } else {
                tangent = safeDir(spine[i + 1].subtract(spine[i - 1]), prevTangent);
            }

            if (i > 0) {
                Vec3 projected = right.subtract(tangent.scale(right.dot(tangent)));
                if (projected.lengthSqr() > 1.0e-6) {
                    right = projected.normalize();
                    up = tangent.cross(right).normalize();
                } else {
                    Vec3[] fallback = basisAround(tangent);
                    right = fallback[0];
                    up = fallback[1];
                }
            }
            prevTangent = tangent;

            float taper = (float) Math.pow(1.0F - t, 0.84F);
            float r = Mth.lerp(1.0F - taper, rootRadius, Math.max(0.18F, tipRadius));
            if (taperRoot) {
                float rootEnv = Mth.clamp(t / 0.16F, 0.0F, 1.0F);
                float smoothEnv = rootEnv * rootEnv * (3.0F - 2.0F * rootEnv);
                r = Mth.lerp(smoothEnv, Math.max(0.18F, tipRadius), r);
            }
            rings.add(new TubeRing(spine[i], right, up, r, t * 3.0F + uvScroll));
        }
        return rings;
    }

    private static Vec3 safeDir(Vec3 v, Vec3 fallback) {
        return v.lengthSqr() > 1.0e-8 ? v.normalize() : fallback;
    }

    /**
     * Generates a smooth 3D spherical-helical spline that wraps across the curved front hemisphere
     * of the Sun or Moon sphere so shader-pack depth buffers physically occlude sunlight and carve god-rays.
     */
    public static Vec3[] buildHelicalCelestialSpine(Vec3 cDir, float skyR, int strandIndex, int totalStrands,
                                                    float stage, float time, int segments) {
        int segs = Math.max(4, segments);
        Vec3[] basis = basisAround(cDir);
        Vec3 right = basis[0];
        Vec3 up = basis[1];

        float tilt = (strandIndex / (float) Math.max(1, totalStrands)) * Mth.PI + strandIndex * 0.27F
                + Mth.sin(time * 0.16F + strandIndex * 1.3F) * 0.06F;
        double ca = Math.cos(tilt);
        double sa = Math.sin(tilt);
        Vec3 poleAxis = right.scale(ca).add(up.scale(sa));
        Vec3 eqU = right.scale(-sa).add(up.scale(ca));
        Vec3 eqV = safeDir(cDir, new Vec3(0.0, 1.0, 0.0)).scale(-1.0);

        Vec3 sphereCenter = safeDir(cDir, new Vec3(0.0, 1.0, 0.0)).scale(skyR);
        float orbR = skyR * CELESTIAL_ORB_ANGULAR_RADIUS;
        float pitch = ((strandIndex & 1) == 0 ? 1.0F : -1.0F) * 0.36F;
        float latCenter = ((strandIndex % 3) - 1) * 0.30F;

        Vec3[] pts = new Vec3[segs];
        for (int s = 0; s < segs; s++) {
            float p = s / (float) (segs - 1);
            float u = p * 2.0F - 1.0F;
            double phi = u * (Mth.HALF_PI * 1.05F);
            double writhe = Math.sin(phi * 3.0 - time * 1.0 + strandIndex * 2.1) * 0.07;
            double lat = Mth.clamp(latCenter + pitch * u + writhe, -1.16, 1.16);
            double rShell = orbR * (1.02 + (strandIndex % 3) * 0.045);
            double pPole = rShell * Math.sin(lat);
            double rRing = rShell * Math.cos(lat);
            double pEqU = rRing * Math.sin(phi);
            double pEqV = rRing * Math.cos(phi);
            pts[s] = sphereCenter
                    .add(poleAxis.scale(pPole))
                    .add(eqU.scale(pEqU))
                    .add(eqV.scale(pEqV));
        }
        return pts;
    }

    private record KnotRibbon(double radiusScale, double archLift, double tiltRad, double[][] pins) {}

    // 12 asymmetric Catmull-Rom S-curves directly inspired by ConsumeResidueKnot.TRUNK, mapped onto the 3D sphere
    private static final KnotRibbon[] CONSUME_TRUNK = {
        new KnotRibbon(1.00, 0.045, 0.34, new double[][]{{-118,-.40},{-86,-.53},{-48,-.32},{-24,.10},{7,.29},{38,.23},{72,.51},{99,.72}}),
        new KnotRibbon(0.86, 0.032, 1.42, new double[][]{{21,-.50},{46,-.66},{82,-.48},{117,-.13},{150,-.09},{181,.20},{206,.55}}),
        new KnotRibbon(0.82, 0.048, 2.38, new double[][]{{134,.42},{161,.52},{189,.38},{219,.08},{246,.13},{273,.49},{288,.47}}),
        new KnotRibbon(0.72, 0.038, 0.88, new double[][]{{-37,.68},{-63,.70},{-91,.45},{-111,.19},{-132,.23},{-153,.12},{-175,-.24}}),
        new KnotRibbon(0.76, 0.040, 1.94, new double[][]{{103,.41},{76,.25},{54,-.10},{28,-.28},{2,-.27},{-20,-.44},{-32,-.70}}),
        new KnotRibbon(0.64, 0.032, 2.92, new double[][]{{-159,-.71},{-134,-.58},{-111,-.28},{-85,-.13},{-68,.06},{-60,.32}}),
        new KnotRibbon(0.64, 0.040, 0.56, new double[][]{{34,.56},{12,.64},{-9,.54},{-29,.33},{-46,.32},{-64,.48}}),
        new KnotRibbon(0.54, 0.026, 1.66, new double[][]{{93,-.68},{122,-.48},{146,-.44},{160,-.53},{185,-.53},{204,-.34},{215,-.04}}),
        new KnotRibbon(0.58, 0.034, 2.68, new double[][]{{-4,-.67},{-29,-.58},{-50,-.33},{-71,-.28},{-93,-.39}}),
        new KnotRibbon(0.48, 0.028, 1.15, new double[][]{{-175,.72},{-151,.59},{-131,.56},{-110,.71},{-93,.67}}),
        new KnotRibbon(0.52, 0.032, 2.15, new double[][]{{55,.72},{72,.62},{95,.63},{122,.78},{145,.67},{162,.49}}),
        new KnotRibbon(0.48, 0.026, 0.12, new double[][]{{221,-.69},{200,-.58},{185,-.27},{171,-.17},{158,-.20}})
    };

    private static double catmullRom(double a, double b, double c, double d, double t) {
        return 0.5 * (2.0 * b + (c - a) * t + (2.0 * a - 5.0 * b + 4.0 * c - d) * t * t
                + (3.0 * b - 3.0 * c + d - a) * t * t * t);
    }

    /**
     * Builds authentic player-style Consume/Absorption charcoal ribbons around the Sun/Moon:
     * Type A — 6 to 12 asymmetric Catmull-Rom S-curving ribbons (ConsumeResidueKnot style) hugging
     *          and arching off the 3D sphere, tucking behind its circular limbs;
     * Type B — sweeping outer-sky tension ribbons (ConsumeExteriorWrap style) with outward siphon waves;
     * Type C — sleek curved clasp sub-ribbons around limb entry points.
     */
    public static List<CoilStrand> buildCelestialWrapStrands(Vec3 cDir, float skyR, float stage,
                                                             float celestialVis, float time, float widthMul) {
        float s1 = Mth.clamp(stage / 1.15F, 0.0F, 1.0F) * Mth.clamp(celestialVis, 0.0F, 1.0F);
        if (s1 <= 0.04F) return List.of();

        Vec3 normDir = safeDir(cDir, new Vec3(0.0, 1.0, 0.0));
        Vec3[] basis = basisAround(normDir);
        Vec3 cRight = basis[0];
        Vec3 cUp = basis[1];
        Vec3 eqV = normDir.scale(-1.0);
        Vec3 sphereCenter = normDir.scale(skyR);

        float orbR = skyR * CELESTIAL_ORB_ANGULAR_RADIUS;
        float scale = skyR / 145.0F;
        float baseWidth = Mth.lerp(Mth.clamp(stage / 4.5F, 0.0F, 1.0F), 0.52F, 0.96F) * s1 * scale * widthMul;

        List<CoilStrand> strands = new ArrayList<>();

        // Type A: Hand-authored Catmull-Rom S-curving ConsumeResidueKnot ribbons across the 3D orb
        int activeKnots = stage >= 2.9F ? 12 : (stage >= 1.6F ? 9 : 6);
        int knotSegs = 22;
        for (int i = 0; i < activeKnots; i++) {
            KnotRibbon ribbon = CONSUME_TRUNK[i];
            double[][] pins = ribbon.pins();
            double startAng = pins[0][0];
            double endAng = pins[pins.length - 1][0];
            double angSpan = endAng - startAng;
            if (Math.abs(angSpan) < 1e-4) angSpan = 1.0;

            double tilt = ribbon.tiltRad() + Math.sin(time * 0.14 + i * 1.37) * 0.05;
            double ca = Math.cos(tilt);
            double sa = Math.sin(tilt);
            Vec3 poleAxis = cRight.scale(ca).add(cUp.scale(sa));
            Vec3 eqU = cRight.scale(-sa).add(cUp.scale(ca));

            Vec3[] pts = new Vec3[knotSegs];
            double[] widths = new double[knotSegs];

            for (int s = 0; s < knotSegs; s++) {
                double along = s / (double) (knotSegs - 1);
                double sample = along * (pins.length - 1);
                int seg = Math.min((int) sample, pins.length - 2);
                double u = sample - seg;

                double[] pA = pins[Math.max(0, seg - 1)];
                double[] pB = pins[seg];
                double[] pC = pins[seg + 1];
                double[] pD = pins[Math.min(seg + 2, pins.length - 1)];

                double phase = along * 10.0 - time * 3.8 + i * 2.39;
                double flex = Math.sin(Math.PI * along);
                double rawAng = catmullRom(pA[0], pB[0], pC[0], pD[0], u);
                double normPhi = ((rawAng - startAng) / angSpan) * 2.0 - 1.0; // -1..+1 limb-to-limb
                double phi = Mth.clamp(normPhi * (Mth.HALF_PI * 1.05) + Math.toRadians(2.4) * flex * Math.sin(phase),
                        -Mth.HALF_PI * 1.06, Mth.HALF_PI * 1.06);
                double h = catmullRom(pA[1], pB[1], pC[1], pD[1], u) + 0.042 * flex * Math.cos(phase);
                double lat = Mth.clamp(h * 1.02, -1.16, 1.16);

                // Proud arch lift in the middle, tucking neatly behind the limb at both ends
                double rShell = orbR * (1.008 + ribbon.archLift() * flex * (0.55 + 0.45 * Math.sin(phase * 0.7)));
                double pPole = rShell * Math.sin(lat);
                double rRing = rShell * Math.cos(lat);
                pts[s] = sphereCenter
                        .add(poleAxis.scale(pPole))
                        .add(eqU.scale(rRing * Math.sin(phi)))
                        .add(eqV.scale(rRing * Math.cos(phi)));

                double tipTaper = 0.04 + 0.96 * Math.pow(Math.max(0.0, flex), 0.48);
                double bodyArch = 0.66 + 0.34 * flex;
                double pulse = 0.92 + 0.14 * Math.sin(phase);
                widths[s] = Math.max(0.035 * scale * widthMul,
                        baseWidth * ribbon.radiusScale() * bodyArch * tipTaper * pulse);
            }
            strands.add(new CoilStrand(pts, widths, poleAxis, i < 6));
        }

        // Type B: Sleek curved outer-sky absorption tethers + slim clasp curves
        int rootCount = stage >= 3.2F ? 6 : (stage >= 1.7F ? 5 : 4);
        int rootSegs = 18;
        int approachEnd = 8;
        int twigSegs = 10;
        for (int r = 0; r < rootCount; r++) {
            double ang0 = (r / (double) rootCount) * Mth.TWO_PI + 0.42 + Math.sin(time * 0.16 + r * 2.1) * 0.08;
            double spin = (r & 1) == 0 ? 1.0 : -1.0;
            double outerR = orbR * (2.50 + 0.48 * Mth.clamp(stage / 4.0F, 0.0F, 1.0F) + 0.12 * (r % 2));

            Vec3 radialOut = cRight.scale(Math.cos(ang0)).add(cUp.scale(Math.sin(ang0)));
            Vec3 tangSweep = cRight.scale(-Math.sin(ang0) * spin).add(cUp.scale(Math.cos(ang0) * spin));

            Vec3[] pts = new Vec3[rootSegs];
            double[] widths = new double[rootSegs];

            for (int s = 0; s < rootSegs; s++) {
                double p = s / (double) (rootSegs - 1);
                double siphon = 0.88 + 0.22 * Math.pow(0.5 + 0.5 * Math.sin(p * 18.0 + time * 4.4 + r * 1.7), 2.0);
                if (s <= approachEnd) {
                    double q = s / (double) approachEnd;
                    double ang = ang0 - spin * 1.18 * Math.pow(1.0 - q, 1.15)
                            + 0.09 * Math.sin(q * Math.PI - time * 0.9 + r);
                    double radial = Mth.lerp(Math.pow(q, 0.84), outerR, orbR * 1.028);
                    double frontLift = orbR * (-0.06 + 0.14 * q * q);
                    Vec3 dir2D = cRight.scale(Math.cos(ang)).add(cUp.scale(Math.sin(ang)));
                    pts[s] = sphereCenter.add(dir2D.scale(radial)).add(eqV.scale(frontLift));

                    double wFactor = Mth.lerp(Math.pow(q, 0.72), 0.06, 0.96);
                    widths[s] = Math.max(0.035 * scale * widthMul, baseWidth * wFactor * siphon);
                } else {
                    double w = (s - approachEnd) / (double) (rootSegs - 1 - approachEnd);
                    double psi = w * (Math.PI * 0.96);
                    double latBend = Math.sin(psi) * (0.44 + 0.14 * Math.sin(r * 1.7 - time * 0.8));
                    Vec3 sphereDir = radialOut.scale(Math.cos(psi))
                            .add(tangSweep.scale(latBend))
                            .add(eqV.scale(0.08 + 0.94 * Math.sin(psi)))
                            .normalize();
                    pts[s] = sphereCenter.add(sphereDir.scale(orbR * 1.028));

                    double wFactor = Mth.lerp(Math.pow(w, 1.05), 0.96, 0.06);
                    widths[s] = Math.max(0.035 * scale * widthMul, baseWidth * wFactor * siphon);
                }
            }
            strands.add(new CoilStrand(pts, widths, tangSweep, true));

            // Slim curved clasp sub-ribbon near the limb entry
            Vec3 rootDir = safeDir(pts[approachEnd].subtract(sphereCenter), radialOut);
            for (int fork = 0; fork < 2; fork++) {
                double sideSign = (fork == 0) ? -1.0 : 1.0;
                Vec3 midDir = safeDir(
                        radialOut.scale(0.32)
                                .add(tangSweep.scale(sideSign * 0.78))
                                .add(eqV.scale(0.56 + 0.08 * Math.sin(time * 2.2 + r + fork))),
                        eqV);
                Vec3 tipDir = safeDir(
                        radialOut.scale(-0.42)
                                .add(tangSweep.scale(sideSign * 0.68))
                                .add(eqV.scale(0.58)),
                        eqV);

                Vec3[] twigPts = new Vec3[twigSegs];
                double[] twigWidths = new double[twigSegs];
                for (int k = 0; k < twigSegs; k++) {
                    double kt = k / (double) (twigSegs - 1);
                    double one = 1.0 - kt;
                    Vec3 arcDir = safeDir(
                            rootDir.scale(one * one)
                                    .add(midDir.scale(2.0 * one * kt))
                                    .add(tipDir.scale(kt * kt)),
                            midDir);
                    twigPts[k] = sphereCenter.add(arcDir.scale(orbR * 1.018));
                    twigWidths[k] = Math.max(0.025 * scale * widthMul,
                            baseWidth * (0.06 + 0.44 * Math.max(0.0, Math.sin(Math.PI * kt))));
                }
                strands.add(new CoilStrand(twigPts, twigWidths, midDir, false));
            }
        }

        return strands;
    }

    /** Builds the 16 zenith-anchored colossal skyline tentacles for Stage 4-5 shader-pack rendering. */
    public static List<CoilStrand> buildSkylineTentacleStrands(float skyR, float stage, float time, float widthMul) {
        float t = Mth.clamp((stage - 2.85F) / 1.35F, 0.0F, 1.0F);
        if (t <= 0.02F) return List.of();
        float overDrive = Mth.clamp(stage - 4.0F, 0.0F, 1.0F);
        float scale = skyR / 145.0F;
        int count = 16;
        int segs = 16;
        List<CoilStrand> list = new ArrayList<>(count);

        for (int i = 0; i < count; i++) {
            float seed = i * 2.3999632F;
            float az = (i / (float) count) * Mth.TWO_PI + Mth.sin(seed) * 0.12F;
            float rootEl = 0.72F + (i % 3) * 0.13F;
            float tipEl = Math.max(0.22F, rootEl - (0.36F + 0.18F * t + 0.08F * overDrive));

            Vec3[] spine = new Vec3[segs];
            double[] widths = new double[segs];
            double rootR = (2.1 + (i % 3) * 0.50) * t * scale * widthMul;
            double tipR = 0.12 * scale * widthMul;

            for (int s = 0; s < segs; s++) {
                float p = s / (float) (segs - 1);
                float el = Mth.lerp(p, rootEl, tipEl);
                float sway = Mth.sin(p * 4.4F - time * (1.1F + 0.3F * overDrive) + seed) * (0.045F + 0.14F * p);
                float rad = skyR * Mth.lerp(p, 0.99F, 0.93F);
                spine[s] = new Vec3(
                        Mth.cos(az + sway) * Mth.cos(el) * rad,
                        Mth.sin(el) * rad,
                        Mth.sin(az + sway) * Mth.cos(el) * rad);

                double rootEnv = Mth.clamp(p / 0.16F, 0.0F, 1.0F);
                double smoothRoot = rootEnv * rootEnv * (3.0 - 2.0 * rootEnv);
                double taper = Math.pow(1.0 - p, 0.84);
                double pulse = 0.90 + 0.14 * Math.pow(0.5 + 0.5 * Math.sin(p * 12.0 + time * 3.2 + i), 2.0);
                double w = Mth.lerp(1.0 - taper, rootR, tipR) * pulse;
                widths[s] = Mth.lerp(smoothRoot, tipR, w);
            }
            Vec3 side = new Vec3(-Math.sin(az), 0.0, Math.cos(az));
            list.add(new CoilStrand(spine, widths, side, true));
        }
        return list;
    }
}
