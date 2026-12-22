package com.codex.blacklight.apex;

import com.codex.blacklight.client.renderer.ApexSkyGeometry;
import com.codex.blacklight.client.renderer.ApexSkyRenderer;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ApexSkyPaletteTest {
    private static final List<String> REQUIRED_FLESH_TEXTURES = List.of(
            "assets/blacklight/textures/block/hive_flesh.png",
            "assets/blacklight/textures/block/weave_sinew.png",
            "assets/blacklight/textures/block/hive_membrane.png",
            "assets/blacklight/textures/block/hive_vein.png",
            "assets/blacklight/textures/block/city_vein.png",
            "assets/blacklight/textures/block/hive_carapace.png",
            "assets/blacklight/textures/block/hive_sac.png",
            "assets/blacklight/textures/block/hive_bone.png",
            "assets/blacklight/textures/block/weave_core.png",
            "assets/blacklight/textures/entity/tissue_fibres.png",
            "assets/blacklight/textures/entity/claw_biomass.png",
            "assets/blacklight/textures/entity/consume_charcoal_fiber.png",
            "assets/blacklight/textures/entity/consume_charcoal_skin.png"
    );

    @Test
    void sunAndMoonTrackingMatchesMinecraftOrbitalAnglesAndHorizonFade() {
        Vec3 noon = ApexSkyGeometry.sunDirection(0.0F);
        assertTrue(Math.abs(noon.length() - 1.0) < 1e-5);
        assertEquals(0.0, noon.x, 1e-5);
        assertEquals(1.0, noon.y, 1e-5);
        assertEquals(1.0F, ApexSkyGeometry.celestialVisibility(0.0F), 1e-4F);

        Vec3 sunrise = ApexSkyGeometry.sunDirection(0.75F);
        assertEquals(1.0, sunrise.x, 1e-4);
        assertEquals(0.0, sunrise.y, 1e-4);

        Vec3 sunset = ApexSkyGeometry.sunDirection(0.25F);
        assertEquals(-1.0, sunset.x, 1e-4);
        assertEquals(0.0, sunset.y, 1e-4);
        assertEquals(0.0F, ApexSkyGeometry.celestialVisibility(0.25F), 1e-4F);

        Vec3 midnightMoon = ApexSkyGeometry.moonDirection(0.50F);
        assertEquals(1.0, midnightMoon.y, 1e-4);
        assertEquals(midnightMoon, ApexSkyGeometry.dominantCelestial(0.50F));
        assertEquals(1.0F, ApexSkyGeometry.celestialVisibility(0.50F), 1e-4F);

        Vec3[] noonBasis = ApexSkyGeometry.basisAround(noon);
        assertTrue(Math.abs(noonBasis[0].length() - 1.0) < 1e-5);
        assertTrue(Math.abs(noonBasis[1].length() - 1.0) < 1e-5);
        assertTrue(Math.abs(noonBasis[0].dot(noon)) < 1e-5);
        assertTrue(Math.abs(noonBasis[1].dot(noon)) < 1e-5);
        assertTrue(Math.abs(noonBasis[0].dot(noonBasis[1])) < 1e-5);
    }

    @Test
    void skyRadiusStaysInsideShaderFogBoundsAcrossRenderDistances() {
        for (int rd = 2; rd <= 32; rd++) {
            float r = ApexSkyGeometry.computeSkyRadius(rd);
            assertTrue(r >= 132.0F && r <= 224.0F, "Out of range skyRadius=" + r + " for rd=" + rd);
        }
    }

    @Test
    void tentacleParallelTransportRingsAreOrthogonalAndTaperSmoothlyWithTaperRoot() {
        Vec3[] spine = new Vec3[] {
                new Vec3(10.0, 90.0, -40.0),
                new Vec3(14.0, 74.0, -34.0),
                new Vec3(22.0, 56.0, -24.0),
                new Vec3(18.0, 38.0, -18.0),
                new Vec3(26.0, 18.0, -12.0)
        };
        var rings = ApexSkyGeometry.buildTentacleRings(spine, 6.0F, 0.5F, 0.25F);
        assertEquals(spine.length, rings.size());

        float prevRadius = Float.MAX_VALUE;
        for (var ring : rings) {
            assertTrue(Math.abs(ring.right().length() - 1.0) < 1e-4);
            assertTrue(Math.abs(ring.up().length() - 1.0) < 1e-4);
            assertTrue(Math.abs(ring.right().dot(ring.up())) < 1e-4);
            assertTrue(ring.radius() <= prevRadius + 1e-4F);
            prevRadius = ring.radius();
        }

        var softRoot = ApexSkyGeometry.buildTentacleRings(spine, 6.0F, 0.5F, 0.0F, true);
        assertTrue(softRoot.get(0).radius() < softRoot.get(1).radius(), "taperRoot must melt start radius smoothly");

        Vec3[] crossing = ApexSkyGeometry.buildHelicalCelestialSpine(new Vec3(0.0, 1.0, 0.0), 150.0F, 0, 8, 1.5F, 0.0F, 14);
        assertEquals(14, crossing.length);
        assertTrue(crossing[7].normalize().dot(new Vec3(0.0, 1.0, 0.0)) > 0.96, "Central coil must cross directly over celestial face");
    }

    @Test
    void celestialWrapStrandsFormTrue3DSphericalHelicesWithTaperedEnds() {
        Vec3 noon = ApexSkyGeometry.sunDirection(0.0F);
        float skyR = 150.0F;
        float orbR = skyR * ApexSkyGeometry.CELESTIAL_ORB_ANGULAR_RADIUS;

        List<ApexSkyGeometry.CoilStrand> strands = ApexSkyGeometry.buildCelestialWrapStrands(noon, skyR, 1.5F, 1.0F, 0.0F, 1.0F);
        long primaryCount = strands.stream().filter(ApexSkyGeometry.CoilStrand::primary).count();
        long secondaryCount = strands.stream().filter(s -> !s.primary()).count();
        assertTrue(primaryCount >= 5, "Expected primary helical coils and outer absorption tethers, got " + primaryCount);
        assertTrue(secondaryCount >= 6, "Expected secondary grip-twigs and surface-weave filaments, got " + secondaryCount);

        for (ApexSkyGeometry.CoilStrand s : strands) {
            assertEquals(s.points().length, s.widths().length);
            assertTrue(s.points().length >= 10);
            double maxMid = 0.0;
            for (int i = 0; i < s.points().length; i++) {
                Vec3 p = s.points()[i];
                double w = s.widths()[i];
                assertTrue(Double.isFinite(p.x) && Double.isFinite(p.y) && Double.isFinite(p.z));
                assertTrue(Double.isFinite(w) && w > 0.0);
                if (i >= 2 && i <= s.points().length - 3) {
                    maxMid = Math.max(maxMid, w);
                }
            }
            assertTrue(s.widths()[0] < maxMid, "Root width must taper smoothly to zero/needle");
            assertTrue(s.widths()[s.widths().length - 1] < maxMid, "Tip width must taper smoothly");
        }

        ApexSkyGeometry.CoilStrand primaryHelix = strands.stream()
                .filter(ApexSkyGeometry.CoilStrand::primary)
                .findFirst()
                .orElseThrow();
        Vec3 end0 = primaryHelix.points()[0];
        Vec3 mid = primaryHelix.points()[primaryHelix.points().length / 2];
        assertTrue(mid.dot(noon) < end0.dot(noon) - orbR * 0.35,
                "Helical coil midpoint must bulge toward camera across the 3D sphere rather than forming a flat chord");

        List<ApexSkyGeometry.CoilStrand> horizon = ApexSkyGeometry.buildCelestialWrapStrands(
                ApexSkyGeometry.dominantCelestial(0.25F), skyR, 4.0F, ApexSkyGeometry.celestialVisibility(0.25F), 0.0F, 1.0F);
        assertTrue(horizon.isEmpty(), "Horizon-faded celestial wraps must vanish cleanly");

        List<ApexSkyGeometry.CoilStrand> skyline = ApexSkyGeometry.buildSkylineTentacleStrands(skyR, 4.0F, 0.0F, 1.0F);
        assertEquals(16, skyline.size());
    }

    @Test
    void skyAndCloudTintPreserveEarlyDaylightThenWarmAsTheCanopyForms() {
        Vec3 vanilla = new Vec3(0.45, 0.65, 0.95);
        assertEquals(vanilla, ApexSkyRenderer.tintColor(vanilla, 0.0F, false));

        for (int stage = 1; stage <= 5; stage++) {
            Vec3 sky = ApexSkyRenderer.tintColor(vanilla, (float) stage, false);
            Vec3 cloud = ApexSkyRenderer.tintColor(vanilla, (float) stage, true);
            assertTrue(Double.isFinite(sky.x) && Double.isFinite(sky.y) && Double.isFinite(sky.z));
            assertTrue(sky.x >= 0.0 && sky.x <= 1.0 && sky.y >= 0.0 && sky.y <= 1.0 && sky.z >= 0.0 && sky.z <= 1.0);
            if (stage == 1) {
                assertEquals(vanilla, sky, "The first bite is confined to the sun or moon");
                assertEquals(vanilla, cloud);
            }
            if (stage == 2) {
                assertTrue(sky.z > sky.x && sky.z > sky.y, "Blue sky must show between the early branches");
                assertTrue(cloud.z > cloud.x && cloud.z > cloud.y);
                assertTrue(sky.z > 0.8);
            }
            if (stage >= 3) {
                assertTrue(sky.x > sky.y && sky.x > sky.z, "Expected red-dominant sky at stage " + stage);
                assertTrue(cloud.x > cloud.y && cloud.x > cloud.z, "Expected red-dominant cloud at stage " + stage);
            }
        }
    }

    @Test
    void allFleshTexturesAndCoreShadersWithSamplersExistOnClasspath() throws Exception {
        for (String tex : REQUIRED_FLESH_TEXTURES) {
            try (InputStream in = ApexSkyPaletteTest.class.getClassLoader().getResourceAsStream(tex)) {
                assertNotNull(in, "Missing flesh sky texture: " + tex);
            }
        }
        String json = readResource("assets/blacklight/shaders/core/apex_sky.json");
        String vsh = readResource("assets/blacklight/shaders/core/apex_sky.vsh");
        String fsh = readResource("assets/blacklight/shaders/core/apex_sky.fsh");

        assertTrue(json.contains("Sampler0"));
        assertTrue(json.contains("Sampler1"));
        assertTrue(json.contains("Sampler2"));
        assertTrue(json.contains("ApexParams"));
        assertTrue(json.contains("ApexSkyTint"));
        assertTrue(json.contains("EclipseDir"));
        assertTrue(vsh.contains("gl_Position"));
        assertTrue(fsh.contains("uniform sampler2D Sampler0"));
        assertTrue(fsh.contains("uniform sampler2D Sampler1"));
        assertTrue(fsh.contains("uniform sampler2D Sampler2"));
        assertTrue(fsh.contains("evalCelestialBlacklightCoil"));
        assertTrue(fsh.contains("evalRadialOcclusionRays"));
        assertTrue(fsh.contains("voronoiFlesh"));
        assertTrue(fsh.contains("fract("));
        assertTrue(fsh.contains("uniform vec4 ApexParams"));
        assertTrue(fsh.contains("uniform vec4 ApexSkyTint"));
        assertTrue(fsh.contains("uniform vec3 EclipseDir"));
    }

    private static String readResource(String path) throws Exception {
        try (InputStream in = ApexSkyPaletteTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, "Missing shader resource: " + path);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
