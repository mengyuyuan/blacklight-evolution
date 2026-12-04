package com.codex.blacklight.apex;

import com.codex.blacklight.client.camera.CosmicOpeningTimeline;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CosmicOpeningTimelineTest {
    @Test
    void solarSystemProportionsReflectPhysicalHierarchy() {
        assertTrue(CosmicOpeningTimeline.SUN_HALF >= CosmicOpeningTimeline.EARTH_HALF * 5.0,
                "Sun must dwarf Earth in the voxel solar system");
        assertTrue(CosmicOpeningTimeline.EARTH_HALF >= CosmicOpeningTimeline.MOON_HALF * 3.0,
                "Earth must be significantly larger than its Moon");

        double sunEarthDist = CosmicOpeningTimeline.EARTH_CENTER.distanceTo(CosmicOpeningTimeline.SUN_CENTER);
        double earthMoonDist = CosmicOpeningTimeline.MOON_CENTER.distanceTo(CosmicOpeningTimeline.EARTH_CENTER);
        assertTrue(earthMoonDist < sunEarthDist * 0.2,
                "Moon must orbit right beside Earth relative to Sun-Earth distance");
        assertTrue(CosmicOpeningTimeline.COMPANION_PLANETS.stream().anyMatch(CosmicOpeningTimeline.CompanionPlanet::hasRing),
                "Solar system should include ringed Saturn");
    }

    @Test
    void meteoriteApproachesOutsideSunAndTriggersImpactWrapAtTick48() {
        double sunRot = 0.08;
        for (int i = 0; i <= 20; i++) {
            float p = i / 20.0F;
            Vec3 pos = CosmicOpeningTimeline.meteorPosition(p, sunRot);
            assertFinite(pos);
            double maxAxis = Math.max(Math.abs(pos.x), Math.max(Math.abs(pos.y), Math.abs(pos.z)));
            assertTrue(maxAxis >= CosmicOpeningTimeline.SUN_HALF - 0.15,
                    "Meteorite clipped inside colossal Sun at p=" + p + ", maxAxis=" + maxAxis);
        }

        var approach = CosmicOpeningTimeline.evaluate(36.0F);
        assertTrue(approach.meteorVisible());
        assertTrue(approach.meteorProgress() > 0.2F && approach.meteorProgress() < 0.85F);
        assertTrue(approach.meteorCoalesce() > 0.35F);
        assertEquals(0.0F, approach.sunWrap(), 1e-4F, "Sun wrap tendrils must wait for meteorite impact");
        assertEquals(0.0F, approach.sunImpactWave(), 1e-4F);

        var impact = CosmicOpeningTimeline.evaluate((float) CosmicOpeningTimeline.METEOR_IMPACT_TICKS);
        assertTrue(impact.sunImpactFlash() > 0.45F, "Expected bright impact flash at tick 48");

        var afterImpact = CosmicOpeningTimeline.evaluate(64.0F);
        assertTrue(afterImpact.sunImpactWave() > 0.45F);
        assertTrue(afterImpact.sunWrap() > 0.35F);
        assertTrue(afterImpact.sunEclipse() > 0.25F);
    }

    @Test
    void overviewAndCutChoreographyProgressesSunThenMoonThenEarthThenDescent() {
        var overview = CosmicOpeningTimeline.evaluate(8.0F);
        assertEquals(CosmicOpeningTimeline.Stage.SOLAR_OVERVIEW, overview.stage());
        assertTrue(overview.orbitGuideAlpha() > 0.85F);
        assertEquals(1.0F, overview.cosmicAlpha(), 1e-4F);

        var cutToSun = CosmicOpeningTimeline.evaluate((float) CosmicOpeningTimeline.OVERVIEW_END_TICKS);
        assertEquals(CosmicOpeningTimeline.Stage.SUN_WRAP, cutToSun.stage());
        assertTrue(cutToSun.cutFlash() > 0.35F);

        var cutToMoon = CosmicOpeningTimeline.evaluate((float) CosmicOpeningTimeline.SUN_END_TICKS);
        assertEquals(CosmicOpeningTimeline.Stage.MOON_WRAP, cutToMoon.stage());
        assertTrue(cutToMoon.cutFlash() > 0.35F);

        var postMoonImpact = CosmicOpeningTimeline.evaluate(112.0F);
        assertEquals(CosmicOpeningTimeline.Stage.MOON_WRAP, postMoonImpact.stage());
        assertEquals(1.0F, postMoonImpact.sunWrap(), 1e-4F);
        assertEquals(1.0F, postMoonImpact.sunToMoonBridge(), 1e-4F);
        assertTrue(postMoonImpact.moonImpactWave() > 0.35F);
        assertTrue(postMoonImpact.moonWrap() > 0.30F);
        assertEquals(0.0F, postMoonImpact.earthWrap(), 1e-4F);

        var cutToEarth = CosmicOpeningTimeline.evaluate((float) CosmicOpeningTimeline.MOON_END_TICKS);
        assertEquals(CosmicOpeningTimeline.Stage.EARTH_WRAP, cutToEarth.stage());
        assertTrue(cutToEarth.cutFlash() > 0.35F);

        var midEarth = CosmicOpeningTimeline.evaluate(172.0F);
        assertEquals(CosmicOpeningTimeline.Stage.EARTH_WRAP, midEarth.stage());
        assertEquals(1.0F, midEarth.moonWrap(), 1e-4F);
        assertEquals(1.0F, midEarth.moonToEarthBridge(), 1e-4F);
        assertTrue(midEarth.earthWrap() > 0.55F);
        assertTrue(midEarth.earthInfection() > 0.35F);

        var plasmaDive = CosmicOpeningTimeline.evaluate(196.0F);
        assertTrue(plasmaDive.plasmaHeat() > 0.65F, "Expected atmospheric re-entry plasma heat during dive");

        var cloudHandoff = CosmicOpeningTimeline.evaluate(203.0F);
        assertTrue(cloudHandoff.cloudWipeAlpha() > 0.70F, "Expected cloud wipe peak at space-to-world handoff");
        assertTrue(cloudHandoff.diveProgress() > 0.90F);

        var midDescent = CosmicOpeningTimeline.evaluate(226.0F);
        assertEquals(CosmicOpeningTimeline.Stage.WORLD_DESCENT, midDescent.stage());
        assertEquals(0.0F, midDescent.cosmicAlpha(), 1e-4F);
        assertEquals(0.0F, midDescent.cloudWipeAlpha(), 1e-4F);
        assertTrue(midDescent.worldDescentProgress() > 0.2F && midDescent.worldDescentProgress() < 0.85F);

        var end = CosmicOpeningTimeline.evaluate((float) CosmicOpeningTimeline.DESCENT_END_TICKS);
        assertEquals(1.0F, end.worldDescentProgress(), 1e-4F);
        assertEquals(0.0, end.altitudeKm(), 1e-4);
    }

    @Test
    void cameraPoseRemainsFiniteAndOrthogonalAcrossAllShots() {
        float prevDescent = -1.0F;
        for (int i = 0; i <= CosmicOpeningTimeline.DESCENT_END_TICKS * 2; i++) {
            float t = i * 0.5F;
            var f = CosmicOpeningTimeline.evaluate(t);
            assertFinite(f.camPos());
            assertFinite(f.lookAt());
            assertFinite(f.camUp());

            Vec3 fwd = f.lookAt().subtract(f.camPos()).normalize();
            assertEquals(1.0, f.camUp().length(), 1e-4);
            assertTrue(Math.abs(fwd.dot(f.camUp())) < 1e-4, "camUp must be orthogonal to look direction at t=" + t);
            assertTrue(f.fov() >= 55.0F && f.fov() <= 102.0F, "FOV out of range at t=" + t + ": " + f.fov());
            assertTrue(f.worldDescentProgress() >= prevDescent - 1e-6F, "worldDescentProgress must be monotonic");
            prevDescent = f.worldDescentProgress();
        }
    }

    @Test
    void impactWrapCubeWrapAndBridgeTendrilsStayOutsideScaledCelestialBodies() {
        assertNull(CosmicOpeningTimeline.buildImpactWrapTendril(
                CosmicOpeningTimeline.SUN_CENTER, CosmicOpeningTimeline.SUN_HALF, 1.15,
                CosmicOpeningTimeline.METEOR_IMPACT_LOCAL.normalize(),
                0, 12, 0.0F, 0.0F, 0.0, 0.0, true));

        Vec3 impactDir = CosmicOpeningTimeline.METEOR_IMPACT_LOCAL.normalize();
        double sunRot = 0.14;
        Vec3 expectedCrater = CosmicOpeningTimeline.SUN_CENTER.add(
                CosmicOpeningTimeline.rotatePlanetLocal(
                        CosmicOpeningTimeline.projectToCubeSurface(impactDir, CosmicOpeningTimeline.SUN_HALF, 1.15),
                        sunRot, 0.0));

        for (int strand = 0; strand < 8; strand++) {
            var sunRibbon = CosmicOpeningTimeline.buildImpactWrapTendril(
                    CosmicOpeningTimeline.SUN_CENTER, CosmicOpeningTimeline.SUN_HALF, 1.15, impactDir,
                    strand, 12, 0.85F, 3.0F, sunRot, 0.0, true);
            assertNotNull(sunRibbon);
            assertRibbonOutsideRotatedCube(sunRibbon, CosmicOpeningTimeline.SUN_CENTER, CosmicOpeningTimeline.SUN_HALF, sunRot, 0.0);
            assertTrue(sunRibbon.points()[0].distanceTo(expectedCrater) < 3.5,
                    "Solar wrap tendril must originate near the meteorite impact crater");

            double moonRot = 0.25;
            var moonRibbon = CosmicOpeningTimeline.buildCubeWrapTendril(
                    CosmicOpeningTimeline.MOON_CENTER, CosmicOpeningTimeline.MOON_HALF, 0.065,
                    strand, 8, 0.78F, 5.1F, moonRot, 0.0, true);
            assertNotNull(moonRibbon);
            assertRibbonOutsideRotatedCube(moonRibbon, CosmicOpeningTimeline.MOON_CENTER, CosmicOpeningTimeline.MOON_HALF, moonRot, 0.0);

            double earthRot = 1.1;
            var earthRibbon = CosmicOpeningTimeline.buildCubeWrapTendril(
                    CosmicOpeningTimeline.EARTH_CENTER, CosmicOpeningTimeline.EARTH_HALF, 0.21,
                    strand, 10, 0.85F, 8.2F, earthRot, CosmicOpeningTimeline.EARTH_TILT_RAD, true);
            assertNotNull(earthRibbon);
            assertRibbonOutsideRotatedCube(earthRibbon, CosmicOpeningTimeline.EARTH_CENTER,
                    CosmicOpeningTimeline.EARTH_HALF, earthRot, CosmicOpeningTimeline.EARTH_TILT_RAD);
            assertTrue(earthRibbon.widths()[earthRibbon.widths().length - 1]
                    < earthRibbon.widths()[earthRibbon.widths().length / 2],
                    "Tendril front tip must taper smoothly");
        }

        var sunToMoon = CosmicOpeningTimeline.buildCosmicBridgeTendril(
                CosmicOpeningTimeline.SUN_CENTER, CosmicOpeningTimeline.MOON_CENTER,
                CosmicOpeningTimeline.SUN_HALF, CosmicOpeningTimeline.MOON_HALF,
                0, 4, 0.85F, 4.1F);
        assertNotNull(sunToMoon);
        assertTrue(sunToMoon.points().length >= 10);
        assertTrue(sunToMoon.widths()[sunToMoon.widths().length / 2] > 0.4,
                "Sun-to-Moon bridge should scale up cleanly across solar-system distance");

        var moonToEarth = CosmicOpeningTimeline.buildCosmicBridgeTendril(
                CosmicOpeningTimeline.MOON_CENTER, CosmicOpeningTimeline.EARTH_CENTER,
                CosmicOpeningTimeline.MOON_HALF, CosmicOpeningTimeline.EARTH_HALF,
                0, 6, 0.85F, 6.8F);
        assertNotNull(moonToEarth);
        assertTrue(moonToEarth.points().length >= 10);
    }

    private static void assertRibbonOutsideRotatedCube(CosmicOpeningTimeline.TendrilRibbon ribbon,
                                                       Vec3 center, double half, double rotY, double tiltZ) {
        double cz = Math.cos(-tiltZ);
        double sz = Math.sin(-tiltZ);
        double cy = Math.cos(-rotY);
        double sy = Math.sin(-rotY);
        for (int i = 0; i < ribbon.points().length; i++) {
            Vec3 d = ribbon.points()[i].subtract(center);
            assertFinite(d);
            double x1 = d.x * cz - d.y * sz;
            double y1 = d.x * sz + d.y * cz;
            double z1 = d.z;
            double lx = x1 * cy + z1 * sy;
            double ly = y1;
            double lz = -x1 * sy + z1 * cy;
            double maxAxis = Math.max(Math.abs(lx), Math.max(Math.abs(ly), Math.abs(lz)));
            assertTrue(maxAxis >= half, "Tendril penetrated rotated cube face: maxAxis=" + maxAxis);
            assertTrue(ribbon.widths()[i] > 0.0);
        }
    }

    private static void assertFinite(Vec3 v) {
        assertTrue(Double.isFinite(v.x) && Double.isFinite(v.y) && Double.isFinite(v.z), "Non-finite Vec3: " + v);
    }
}
