package com.codex.blacklight.client.camera;

import java.util.List;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Pure-math choreography and 3D voxel solar system layout for the Apex Gene opening sequence:
 * Solar System Overview -> Cut to boiling Sun & incoming coalescing Blacklight meteorite ->
 * Impact eruption & crater-origin solar eclipse -> Cut to Moon close-up & lunar shatter ->
 * Cut to 3D voxel Earth, aurora, vortex & plasma atmospheric dive -> Smooth swoop back to player view.
 */
public final class CosmicOpeningTimeline {
    private CosmicOpeningTimeline() {}

    public static final int OVERVIEW_END_TICKS = 24;
    public static final int METEOR_IMPACT_TICKS = 48;
    public static final int SUN_END_TICKS = 86;
    public static final int MOON_IMPACT_TICKS = 98;
    public static final int MOON_END_TICKS = 140;
    public static final int EARTH_END_TICKS = 204;
    public static final int DESCENT_END_TICKS = 248;

    // Unified 3D voxel solar system (Sun colossal at origin, Earth at r=78, Moon orbiting beside Earth)
    public static final Vec3 SUN_CENTER = new Vec3(0.0, 0.0, 0.0);
    public static final double SUN_HALF = 18.0;

    public static final Vec3 EARTH_CENTER = new Vec3(0.0, 0.0, 78.0);
    public static final double EARTH_HALF = 2.65;
    public static final double EARTH_TILT_RAD = Math.toRadians(17.5);

    public static final Vec3 MOON_CENTER = new Vec3(-5.8, 1.4, 84.5);
    public static final double MOON_HALF = 0.72;

    // Coalescing Blacklight meteorite curve curving outside the colossal Sun to its front sunspot
    public static final Vec3 METEOR_START = new Vec3(-22.0, 24.0, 8.0);
    public static final Vec3 METEOR_CTRL = new Vec3(-19.0, 15.0, 25.0);
    public static final Vec3 METEOR_IMPACT_LOCAL = new Vec3(-7.5, 3.5, SUN_HALF);

    public record CompanionPlanet(
            Vec3 center,
            double halfSize,
            float orbitRadius,
            float r,
            float g,
            float b,
            boolean hasRing) {}

    public static final List<CompanionPlanet> COMPANION_PLANETS = List.of(
            new CompanionPlanet(new Vec3(-24.0, -1.2, 18.0), 0.65, 30.0F, 0.58F, 0.54F, 0.50F, false),
            new CompanionPlanet(new Vec3(34.0, 1.0, 31.0), 1.45, 46.0F, 0.86F, 0.72F, 0.42F, false),
            new CompanionPlanet(new Vec3(-62.0, 2.2, 83.0), 1.35, 103.6F, 0.76F, 0.34F, 0.22F, false),
            new CompanionPlanet(new Vec3(92.0, 5.5, 102.0), 4.20, 137.4F, 0.84F, 0.74F, 0.52F, true)
    );

    public enum Stage {
        SOLAR_OVERVIEW,
        SUN_WRAP,
        MOON_WRAP,
        EARTH_WRAP,
        WORLD_DESCENT
    }

    public record Frame(
            Stage stage,
            float ticks,
            float timeSec,
            Vec3 camPos,
            Vec3 lookAt,
            Vec3 camUp,
            float fov,
            float orbitGuideAlpha,
            float cutFlash,
            float meteorProgress,
            float meteorCoalesce,
            boolean meteorVisible,
            Vec3 meteorPos,
            float sunImpactWave,
            float sunImpactFlash,
            float sunWrap,
            float sunEclipse,
            float sunToMoonBridge,
            float moonImpactWave,
            float moonWrap,
            float moonEclipse,
            float moonToEarthBridge,
            float earthWrap,
            float earthInfection,
            float diveProgress,
            float plasmaHeat,
            float cosmicAlpha,
            float cloudWipeAlpha,
            float reentryFlash,
            float worldDescentProgress,
            double altitudeKm,
            double earthRotY) {}

    public record TendrilRibbon(Vec3[] points, double[] widths, Vec3 initialSide, boolean primary) {}

    public static Frame evaluate(float rawTicks) {
        float t = Mth.clamp(rawTicks, 0.0F, (float) DESCENT_END_TICKS);
        float timeSec = t / 20.0F;

        Stage stage;
        if (t < OVERVIEW_END_TICKS) {
            stage = Stage.SOLAR_OVERVIEW;
        } else if (t < SUN_END_TICKS) {
            stage = Stage.SUN_WRAP;
        } else if (t < MOON_END_TICKS) {
            stage = Stage.MOON_WRAP;
        } else if (t < EARTH_END_TICKS) {
            stage = Stage.EARTH_WRAP;
        } else {
            stage = Stage.WORLD_DESCENT;
        }

        float orbitGuideAlpha = 1.0F - smoothstep(18.0F, 25.0F, t);
        float cutFlash = Math.max(
                cutPulse(t, (float) OVERVIEW_END_TICKS),
                Math.max(cutPulse(t, (float) SUN_END_TICKS), cutPulse(t, (float) MOON_END_TICKS)));

        float meteorProgress = smoothstep((float) OVERVIEW_END_TICKS, (float) METEOR_IMPACT_TICKS, t);
        float meteorCoalesce = smoothstep((float) OVERVIEW_END_TICKS, 44.0F, t);
        boolean meteorVisible = t >= 23.0F && t <= 51.0F;
        double sunRotY = timeSec * 0.05;
        Vec3 meteorPos = meteorPosition(meteorProgress, sunRotY);

        float sunImpactWave = t < METEOR_IMPACT_TICKS ? 0.0F : smoothstep((float) METEOR_IMPACT_TICKS, 74.0F, t);
        float sunImpactFlash = impactFlashPulse(t, (float) METEOR_IMPACT_TICKS, 10.0F, 0.58F);

        float sunWrap = smoothstep((float) METEOR_IMPACT_TICKS, 82.0F, t);
        float sunEclipse = smoothstep(50.0F, 85.0F, t);
        float sunToMoonBridge = smoothstep(74.0F, 100.0F, t);

        float moonImpactWave = t < MOON_IMPACT_TICKS ? 0.0F : smoothstep((float) MOON_IMPACT_TICKS, 126.0F, t);
        float moonWrap = smoothstep(96.0F, 134.0F, t);
        float moonEclipse = smoothstep(100.0F, 138.0F, t);
        float moonToEarthBridge = smoothstep(132.0F, 152.0F, t);

        float earthWrap = smoothstep(148.0F, 186.0F, t);
        float earthInfection = smoothstep(154.0F, 192.0F, t);
        float diveProgress = smoothstep(178.0F, (float) EARTH_END_TICKS, t);

        float plasmaIn = smoothstep(176.0F, 198.0F, t);
        float plasmaOut = 1.0F - smoothstep(199.0F, 210.0F, t);
        float plasmaHeat = Mth.clamp(plasmaIn * plasmaOut, 0.0F, 1.0F);

        float cosmicAlpha = t <= EARTH_END_TICKS
                ? 1.0F
                : 1.0F - smoothstep((float) EARTH_END_TICKS, 214.0F, t);

        float cloudIn = smoothstep(186.0F, 202.0F, t);
        float cloudOut = 1.0F - smoothstep(204.0F, 218.0F, t);
        float cloudWipeAlpha = Mth.clamp(cloudIn * cloudOut * 0.94F, 0.0F, 0.94F);

        float flashIn = smoothstep(198.0F, 203.0F, t);
        float flashOut = 1.0F - smoothstep(203.0F, 214.0F, t);
        float reentryFlash = Mth.clamp(flashIn * flashOut * 0.62F, 0.0F, 0.62F);

        float worldDescentProgress = t <= EARTH_END_TICKS
                ? 0.0F
                : smoothstep((float) EARTH_END_TICKS, (float) DESCENT_END_TICKS, t);

        double earthRotY = t * 0.011;

        Vec3 camPos;
        Vec3 lookAt;
        float fov;
        float rollDeg;

        if (t < OVERVIEW_END_TICKS) {
            // Shot 1A: Wide establishing shot overlooking the entire voxel solar system
            float p = smoothstep(0.0F, (float) OVERVIEW_END_TICKS, t);
            camPos = new Vec3(-56.0, 44.0, 124.0).lerp(new Vec3(-42.0, 32.0, 104.0), p);
            lookAt = new Vec3(6.0, 0.0, 30.0).lerp(new Vec3(2.0, 0.0, 18.0), p);
            fov = Mth.lerp(p, 62.0F, 60.0F);
            rollDeg = Mth.lerp(p, -2.0F, -0.5F);
        } else if (t < METEOR_IMPACT_TICKS) {
            // Shot 1B-1: Boiling sunspots & magma, tracking incoming coalescing meteorite from upper-left deep space
            float p = smoothstep((float) OVERVIEW_END_TICKS, (float) METEOR_IMPACT_TICKS, t);
            camPos = new Vec3(-24.0, 9.0, 54.0).lerp(new Vec3(-21.0, 7.5, 46.0), p);
            lookAt = new Vec3(-5.0, 4.0, 12.0).lerp(new Vec3(-4.0, 2.5, 10.0), p);
            fov = Mth.lerp(p, 61.0F, 63.0F);
            rollDeg = Mth.lerp(p, -2.5F, -1.2F);
        } else if (t < SUN_END_TICKS) {
            // Shot 1B-2: Meteorite impact shockwave & crater-origin tendrils devouring the Sun
            float p = smoothstep((float) METEOR_IMPACT_TICKS, (float) SUN_END_TICKS, t);
            float shakeAmp = (1.0F - smoothstep((float) METEOR_IMPACT_TICKS, 60.0F, t)) * 0.55F;
            Vec3 shake = new Vec3(Math.sin(t * 3.1F) * shakeAmp, Math.cos(t * 3.7F) * shakeAmp * 0.8F, 0.0);
            camPos = new Vec3(-21.0, 7.5, 46.0).lerp(new Vec3(-14.0, 4.5, 36.0), p).add(shake);
            lookAt = new Vec3(-4.0, 2.5, 10.0).lerp(new Vec3(0.0, 0.0, 4.0), p);
            fov = Mth.lerp(p, 63.0F, 68.0F);
            rollDeg = Mth.lerp(p, -1.2F, 2.2F) + (float) Math.sin(t * 2.9F) * shakeAmp * 4.5F;
        } else if (t < MOON_END_TICKS) {
            // Shot 2: Cut to Moon foreground close-up with midground Earth & colossal Blood Sun far-left
            float p = smoothstep((float) SUN_END_TICKS, (float) MOON_END_TICKS, t);
            float moonShake = t < MOON_IMPACT_TICKS ? 0.0F
                    : (1.0F - smoothstep((float) MOON_IMPACT_TICKS, 110.0F, t)) * 0.14F;
            Vec3 shake = new Vec3(Math.sin(t * 3.5F) * moonShake, Math.cos(t * 4.1F) * moonShake, 0.0);
            camPos = new Vec3(-6.8, 2.1, 87.6).lerp(new Vec3(-6.0, 1.85, 86.9), p).add(shake);
            lookAt = new Vec3(-3.2, 0.9, 80.0).lerp(new Vec3(-3.6, 0.95, 80.6), p);
            fov = Mth.lerp(p, 62.0F, 60.0F);
            rollDeg = Mth.lerp(p, 2.5F, -1.5F) + (float) Math.sin(t * 3.0F) * moonShake * 9.0F;
        } else if (t < 178.0F) {
            // Shot 3A: Cut to Hero Voxel Earth close-up (Moon on left edge, colossal Blood Sun behind Earth)
            float p = smoothstep((float) MOON_END_TICKS, 178.0F, t);
            camPos = new Vec3(2.0, 2.2, 88.2).lerp(new Vec3(0.7, 1.15, 85.4), p)
                    .add(0.0, Math.sin(p * Math.PI) * 0.25, 0.0);
            lookAt = new Vec3(-1.0, 0.15, 78.2).lerp(EARTH_CENTER, p);
            fov = Mth.lerp(p, 63.0F, 62.0F);
            rollDeg = Mth.lerp(p, -2.5F, 0.8F);
        } else {
            // Shot 3B: Accelerating atmospheric dive straight into the Cubic Earth epicenter
            float rawP = Mth.clamp((t - 178.0F) / (float) (EARTH_END_TICKS - 178.0F), 0.0F, 1.0F);
            float diveEase = rawP * rawP * rawP;
            Vec3 diveStart = new Vec3(0.7, 1.15, 85.4);
            Vec3 diveEnd = EARTH_CENTER.add(0.0, 0.20, EARTH_HALF + 0.30);
            Vec3 shake = new Vec3(
                    Math.sin(t * 2.1F) * 0.045 * rawP,
                    Math.cos(t * 2.7F) * 0.038 * rawP,
                    0.0);
            camPos = diveStart.lerp(diveEnd, diveEase).add(shake);
            lookAt = EARTH_CENTER.lerp(EARTH_CENTER.add(0.0, 0.12, EARTH_HALF * 0.55), smoothstep(0.0F, 1.0F, rawP));
            fov = Mth.lerp(diveEase, 62.0F, 98.0F);
            rollDeg = Mth.lerp(diveEase, 0.8F, 6.5F) + Mth.sin(t * 1.9F) * 1.6F * rawP;
        }

        Vec3 forward = lookAt.subtract(camPos);
        if (forward.lengthSqr() < 1.0e-8) {
            forward = new Vec3(0.0, 0.0, -1.0);
        } else {
            forward = forward.normalize();
        }
        Vec3 camUp = computeRolledUp(forward, Math.toRadians(rollDeg));

        double altitudeKm;
        if (t < OVERVIEW_END_TICKS) {
            altitudeKm = Mth.lerp(t / OVERVIEW_END_TICKS, 5_900_000_000.0, 220_000_000.0);
        } else if (t < SUN_END_TICKS) {
            float p = (t - OVERVIEW_END_TICKS) / (float) (SUN_END_TICKS - OVERVIEW_END_TICKS);
            altitudeKm = Mth.lerp(p, 149_600_000.0, 696_000.0);
        } else if (t < MOON_END_TICKS) {
            float p = (t - SUN_END_TICKS) / (float) (MOON_END_TICKS - SUN_END_TICKS);
            altitudeKm = Mth.lerp(p, 384_400.0, 12_000.0);
        } else if (t < 178.0F) {
            float p = (t - MOON_END_TICKS) / (178.0F - MOON_END_TICKS);
            altitudeKm = Mth.lerp(p, 12_000.0, 420.0);
        } else if (t <= EARTH_END_TICKS) {
            float p = (t - 178.0F) / (float) (EARTH_END_TICKS - 178.0F);
            altitudeKm = Mth.lerp(p * p, 420.0, 4.0);
        } else {
            float p = (t - EARTH_END_TICKS) / (float) (DESCENT_END_TICKS - EARTH_END_TICKS);
            altitudeKm = Mth.lerp(p, 4.0, 0.0);
        }

        return new Frame(
                stage, t, timeSec, camPos, lookAt, camUp, fov,
                orbitGuideAlpha, cutFlash,
                meteorProgress, meteorCoalesce, meteorVisible, meteorPos,
                sunImpactWave, sunImpactFlash, sunWrap, sunEclipse, sunToMoonBridge,
                moonImpactWave, moonWrap, moonEclipse, moonToEarthBridge,
                earthWrap, earthInfection, diveProgress, plasmaHeat,
                cosmicAlpha, cloudWipeAlpha, reentryFlash, worldDescentProgress,
                altitudeKm, earthRotY);
    }

    /** World position of the incoming Blacklight meteorite along its curved approach to the Sun's front sunspot. */
    public static Vec3 meteorPosition(float progress, double sunRotY) {
        float p = Mth.clamp(progress, 0.0F, 1.0F);
        Vec3 impactWorld = SUN_CENTER.add(rotatePlanetLocal(METEOR_IMPACT_LOCAL, sunRotY, 0.0));
        return quadBezier(METEOR_START, METEOR_CTRL, impactWorld, p);
    }

    /** Projects unit-ish direction onto the surface of an axis-aligned cube with slight corner beveling. */
    public static Vec3 projectToCubeSurface(Vec3 dir, double halfSize, double lift) {
        Vec3 n = (dir != null && dir.lengthSqr() > 1.0e-8) ? dir.normalize() : new Vec3(0.0, 0.0, 1.0);
        double maxAbs = Math.max(Math.abs(n.x), Math.max(Math.abs(n.y), Math.abs(n.z)));
        if (maxAbs < 1.0e-6) maxAbs = 1.0;
        Vec3 onCube = n.scale((halfSize + lift) / maxAbs);
        Vec3 onSphere = n.scale((halfSize + lift) * 1.12);
        return onCube.lerp(onSphere, 0.08);
    }

    public static Vec3 rotatePlanetLocal(Vec3 local, double rotY, double tiltZ) {
        double cy = Math.cos(rotY);
        double sy = Math.sin(rotY);
        double x1 = local.x * cy + local.z * sy;
        double y1 = local.y;
        double z1 = -local.x * sy + local.z * cy;

        double cz = Math.cos(tiltZ);
        double sz = Math.sin(tiltZ);
        double x2 = x1 * cz - y1 * sz;
        double y2 = x1 * sz + y1 * cz;
        return new Vec3(x2, y2, z1);
    }

    /**
     * Builds a giant Blacklight tendril erupting directly from {@code impactLocalDir} on a cube
     * and fanning out across all 6 faces to envelop the whole celestial body.
     */
    public static TendrilRibbon buildImpactWrapTendril(
            Vec3 center, double halfSize, double lift, Vec3 impactLocalDir,
            int strandIndex, int strandCount, float growth, float timeSec,
            double rotY, double tiltZ, boolean primary) {
        if (growth <= 0.02F) return null;

        Vec3 pole = (impactLocalDir != null && impactLocalDir.lengthSqr() > 1.0e-8)
                ? impactLocalDir.normalize()
                : new Vec3(0.0, 0.0, 1.0);
        Vec3 ref = Math.abs(pole.y) < 0.9 ? new Vec3(0.0, 1.0, 0.0) : new Vec3(1.0, 0.0, 0.0);
        Vec3 tRight = ref.cross(pole).normalize();
        Vec3 tUp = pole.cross(tRight).normalize();

        int maxPoints = primary ? 24 : 18;
        int activePoints = Math.max(3, Math.min(maxPoints, Math.round(3 + (maxPoints - 3) * Mth.clamp(growth, 0.0F, 1.0F))));

        double baseAzimuth = (strandIndex / (double) Math.max(1, strandCount)) * Mth.TWO_PI
                + (primary ? 0.0 : 0.31);
        double swirlSign = (strandIndex % 2 == 0) ? 1.0 : -1.0;
        double swirlTurns = primary ? 0.95 : 0.72;
        double maxPhi = Math.PI * (primary ? 0.96 : 0.84);

        Vec3[] pts = new Vec3[activePoints];
        double[] widths = new double[activePoints];
        double maxWidth = halfSize * (primary ? 0.078 : 0.044);

        for (int i = 0; i < activePoints; i++) {
            float u = (i / (float) (maxPoints - 1)) * Mth.clamp(growth, 0.0F, 1.0F);
            double phi = Mth.lerp(u, 0.04, maxPhi);
            double theta = baseAzimuth + swirlSign * u * Mth.TWO_PI * swirlTurns
                    + Math.sin(u * 5.5 + timeSec * 1.8 + strandIndex) * 0.22;

            double sinPhi = Math.sin(phi);
            double cosPhi = Math.cos(phi);
            Vec3 dir = pole.scale(cosPhi)
                    .add(tRight.scale(sinPhi * Math.cos(theta)))
                    .add(tUp.scale(sinPhi * Math.sin(theta)));

            double localLift = lift * (0.90 + 0.35 * Math.sin(u * Math.PI * 3.0 + timeSec * 2.4 + strandIndex));
            Vec3 cubeOffset = projectToCubeSurface(dir, halfSize, localLift);
            Vec3 rotated = rotatePlanetLocal(cubeOffset, rotY, tiltZ);
            pts[i] = center.add(rotated);

            float localFrac = i / (float) Math.max(1, activePoints - 1);
            double rootTaper = Mth.clamp(localFrac / 0.10F, 0.32, 1.0);
            double tipTaper = Mth.clamp((1.0F - localFrac) / 0.22F, 0.04, 1.0);
            double pulse = 0.88 + 0.16 * Math.sin(u * 10.0 - timeSec * 4.5 + strandIndex);
            widths[i] = maxWidth * rootTaper * tipTaper * pulse;
        }

        Vec3 initialSide = pts[0].subtract(center).normalize();
        return new TendrilRibbon(pts, widths, initialSide, primary);
    }

    /**
     * Builds one writhing Blacklight tendril wrapping across multiple faces of a cubic celestial body.
     * Returns null when growth is too small to display.
     */
    public static TendrilRibbon buildCubeWrapTendril(
            Vec3 center, double halfSize, double lift,
            int strandIndex, int strandCount, float growth, float timeSec,
            double rotY, double tiltZ, boolean primary) {
        if (growth <= 0.02F) return null;

        int maxPoints = primary ? 22 : 16;
        int activePoints = Math.max(3, Math.min(maxPoints, Math.round(3 + (maxPoints - 3) * Mth.clamp(growth, 0.0F, 1.0F))));

        double baseAzimuth = (strandIndex / (double) Math.max(1, strandCount)) * Mth.TWO_PI
                + (primary ? 0.0 : 0.34);
        double tiltPhi = ((strandIndex % 3) - 1) * 0.42 + (primary ? 0.12 : -0.22);
        double latStart = -0.82 + (strandIndex % 4) * 0.14;
        double latEnd = 0.86 - ((strandIndex + 1) % 3) * 0.12;
        double turns = primary ? 1.55 : 1.15;
        double dirSign = (strandIndex % 2 == 0) ? 1.0 : -1.0;

        Vec3[] pts = new Vec3[activePoints];
        double[] widths = new double[activePoints];
        double maxWidth = halfSize * (primary ? 0.072 : 0.042);

        for (int i = 0; i < activePoints; i++) {
            float u = (i / (float) (maxPoints - 1)) * Mth.clamp(growth, 0.0F, 1.0F);
            double theta = baseAzimuth + dirSign * u * Mth.TWO_PI * turns
                    + Math.sin(u * 6.0 + timeSec * 1.6 + strandIndex) * 0.14;
            double lat = Mth.lerp(u, latStart, latEnd)
                    + Math.cos(u * 5.0 - timeSec * 1.4 + strandIndex * 1.3) * 0.16;

            double cosLat = Math.cos(lat);
            Vec3 rawDir = new Vec3(
                    cosLat * Math.cos(theta),
                    Math.sin(lat) + Math.sin(theta + tiltPhi) * 0.25,
                    cosLat * Math.sin(theta));
            Vec3 planeDir = rotatePlanetLocal(rawDir, 0.0, tiltPhi);
            double localLift = lift * (0.85 + 0.35 * Math.sin(u * Math.PI * 3.0 + timeSec * 2.2 + strandIndex));
            Vec3 cubeOffset = projectToCubeSurface(planeDir, halfSize, localLift);
            Vec3 rotated = rotatePlanetLocal(cubeOffset, rotY, tiltZ);
            pts[i] = center.add(rotated);

            float localFrac = i / (float) Math.max(1, activePoints - 1);
            double rootTaper = Mth.clamp(localFrac / 0.16F, 0.18, 1.0);
            double tipTaper = Mth.clamp((1.0F - localFrac) / 0.22F, 0.04, 1.0);
            double pulse = 0.88 + 0.16 * Math.sin(u * 10.0 - timeSec * 4.5 + strandIndex);
            widths[i] = maxWidth * rootTaper * tipTaper * pulse;
        }

        Vec3 initialSide = pts[0].subtract(center).normalize();
        return new TendrilRibbon(pts, widths, initialSide, primary);
    }

    /**
     * Builds one interplanetary Blacklight bridge tendril arcing from one cube body to the next.
     */
    public static TendrilRibbon buildCosmicBridgeTendril(
            Vec3 from, Vec3 to, double fromHalf, double toHalf,
            int strandIndex, int strandCount, float growth, float timeSec) {
        if (growth <= 0.02F) return null;

        Vec3 span = to.subtract(from);
        double dist = span.length();
        if (dist < 1.0e-4) return null;
        Vec3 fwd = span.scale(1.0 / dist);

        Vec3 ref = Math.abs(fwd.y) < 0.9 ? new Vec3(0.0, 1.0, 0.0) : new Vec3(1.0, 0.0, 0.0);
        Vec3 right = ref.cross(fwd).normalize();
        Vec3 up = fwd.cross(right).normalize();

        Vec3 start = from.add(fwd.scale(fromHalf * 1.02));
        Vec3 end = to.subtract(fwd.scale(toHalf * 0.98));

        int maxPoints = 22;
        int activePoints = Math.max(3, Math.min(maxPoints, Math.round(3 + (maxPoints - 3) * Mth.clamp(growth, 0.0F, 1.0F))));

        double angleOffset = (strandIndex / (double) Math.max(1, strandCount)) * Mth.TWO_PI;
        double arcAmp = Mth.clamp(dist * 0.10, 0.9, 9.5) * (0.7 + 0.3 * (strandIndex % 2));
        double maxWidth = Mth.clamp(dist * 0.0085, 0.13, 0.78) + (strandIndex == 0 ? 0.05 : 0.0);

        Vec3[] pts = new Vec3[activePoints];
        double[] widths = new double[activePoints];

        for (int i = 0; i < activePoints; i++) {
            float u = (i / (float) (maxPoints - 1)) * Mth.clamp(growth, 0.0F, 1.0F);
            Vec3 base = start.lerp(end, u);
            double envelope = Math.sin(u * Math.PI);
            double twist = angleOffset + u * Math.PI * 2.4 - timeSec * 2.6;
            double r = arcAmp * envelope * (0.75 + 0.25 * Math.sin(u * 7.0 + timeSec * 3.0));
            Vec3 offset = right.scale(Math.cos(twist) * r).add(up.scale(Math.sin(twist) * r));
            pts[i] = base.add(offset);

            float localFrac = i / (float) Math.max(1, activePoints - 1);
            double rootTaper = Mth.clamp(localFrac / 0.15F, 0.25, 1.0);
            double tipTaper = Mth.clamp((1.0F - localFrac) / 0.20F, 0.05, 1.0);
            widths[i] = maxWidth * rootTaper * tipTaper;
        }

        return new TendrilRibbon(pts, widths, up, true);
    }

    public static float smoothstep(float edge0, float edge1, float x) {
        if (edge1 <= edge0) return x >= edge1 ? 1.0F : 0.0F;
        float t = Mth.clamp((x - edge0) / (edge1 - edge0), 0.0F, 1.0F);
        return t * t * (3.0F - 2.0F * t);
    }

    private static float cutPulse(float t, float cutTick) {
        float d = Math.abs(t - cutTick);
        if (d >= 2.5F) return 0.0F;
        float k = 1.0F - d / 2.5F;
        return k * k * 0.42F;
    }

    private static float impactFlashPulse(float t, float peakTick, float tailTicks, float maxAlpha) {
        if (t < peakTick - 1.5F || t > peakTick + tailTicks) return 0.0F;
        if (t <= peakTick) {
            return smoothstep(peakTick - 1.5F, peakTick, t) * maxAlpha;
        }
        return (1.0F - smoothstep(peakTick, peakTick + tailTicks, t)) * maxAlpha;
    }

    private static Vec3 quadBezier(Vec3 p0, Vec3 p1, Vec3 p2, float t) {
        float u = 1.0F - t;
        return p0.scale(u * u).add(p1.scale(2.0F * u * t)).add(p2.scale(t * t));
    }

    private static Vec3 computeRolledUp(Vec3 forward, double rollRad) {
        Vec3 worldUp = Math.abs(forward.y) < 0.96 ? new Vec3(0.0, 1.0, 0.0) : new Vec3(1.0, 0.0, 0.0);
        Vec3 right = forward.cross(worldUp).normalize();
        Vec3 baseUp = right.cross(forward).normalize();
        double c = Math.cos(rollRad);
        double s = Math.sin(rollRad);
        return baseUp.scale(c).add(right.scale(s)).normalize();
    }
}
