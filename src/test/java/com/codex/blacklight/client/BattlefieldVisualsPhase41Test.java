package com.codex.blacklight.client;

import com.codex.blacklight.config.BattlefieldVisualConfig;
import com.codex.blacklight.config.BattlefieldVisualConfig.DhPolicy;
import com.codex.blacklight.config.BattlefieldVisualConfig.MassingMode;
import com.codex.blacklight.config.BattlefieldVisualConfig.QualityPreset;
import com.codex.blacklight.network.TheaterSkylinePayload;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BattlefieldVisualsPhase41Test {
    @Test
    void bakedFutianAndLosAngelesMassingLoadCleanlyWithLandmarks() {
        var futian = CityMassingData.load("/assets/blacklight/city_lod/futian_massing.bin.gz");
        assertNotNull(futian, "futian_massing.bin.gz must be bundled and decodable");
        assertEquals(8, futian.cellSize());
        assertEquals(180, futian.gridW());
        assertEquals(224, futian.gridD());
        int buildings = 0, beacons = 0, naval = 0;
        for (int i = 0; i < futian.count(); i++) {
            if (futian.heightOffset(i) > 2) buildings++;
            if (futian.hasBeacon(i)) beacons++;
            if (futian.isNaval(i)) naval++;
        }
        assertTrue(buildings > 5000, "Futian massing should capture urban skyline buildings: " + buildings);
        assertTrue(beacons > 20, "Futian massing should flag tall skyscrapers with aviation beacons: " + beacons);
        assertTrue(naval > 40, "Futian massing should include CVN-78 / DDG-79 / South Airfield harbor landmarks: " + naval);

        var la = CityMassingData.load("/assets/blacklight/city_lod/los_angeles_massing.bin.gz");
        assertNotNull(la, "los_angeles_massing.bin.gz must be bundled and decodable");
        assertEquals(13129400, la.originX());
        assertEquals(-1281009, la.originZ());
        assertEquals(8, la.cellSize());
        assertEquals(129, la.gridW());
        assertEquals(105, la.gridD());
        assertEquals(164, la.baseY());
        int laBuildings = 0;
        for (int i = 0; i < la.count(); i++) if (la.heightOffset(i) > 2) laBuildings++;
        assertTrue(laBuildings > 1000, "Los Angeles massing should capture downtown skyline: " + laBuildings);

        // Unloaded ModConfigSpec must never throw IllegalStateException when queried early on client startup.
        assertFalse(BattlefieldVisualConfig.anyBattlefieldVisualEnabled());
        assertFalse(BattlefieldVisualConfig.smokeSporeActive());
        assertFalse(BattlefieldVisualConfig.tracersAndLightsActive());
        assertFalse(BattlefieldVisualConfig.distantAudioActive());
        assertFalse(CityMassingRenderer.isActiveNow());
        assertFalse(CityMassingRenderer.isNightSkyDarken(1.0F));
        assertTrue(CityMassingRenderer.isNightSkyDarken(0.2F));
    }

    @Test
    void distantHorizonsSoftCompatPolicyMatrix() {
        assertFalse(DistantHorizonsCompat.shouldRenderCityMassing(MassingMode.OFF, DhPolicy.AUTO_COMPAT, false));
        assertFalse(DistantHorizonsCompat.shouldRenderCityMassing(MassingMode.OFF, DhPolicy.AUTO_COMPAT, true));
        assertTrue(DistantHorizonsCompat.shouldRenderCityMassing(MassingMode.FORCE_ON, DhPolicy.AUTO_COMPAT, true));
        assertTrue(DistantHorizonsCompat.shouldRenderCityMassing(MassingMode.AUTO, DhPolicy.AUTO_COMPAT, false));
        assertFalse(DistantHorizonsCompat.shouldRenderCityMassing(MassingMode.AUTO, DhPolicy.AUTO_COMPAT, true));
        assertFalse(DistantHorizonsCompat.shouldRenderCityMassing(MassingMode.AUTO, DhPolicy.DYNAMIC_WAR_ONLY, true));
        assertTrue(DistantHorizonsCompat.shouldRenderCityMassing(MassingMode.AUTO, DhPolicy.DISABLE_BRIDGE, true));
    }

    @Test
    void qualityPresetsGuaranteeTrueOffZeroCostAndMonotonicScaling() {
        var off = BattlefieldVisualConfig.valuesFor(QualityPreset.OFF);
        assertEquals(MassingMode.OFF, off.massingMode());
        assertFalse(off.livingLights());
        assertFalse(off.skylineWar());
        assertFalse(off.smokeSpore());
        assertFalse(off.tracersLights());
        assertFalse(off.distantAudio());
        assertFalse(off.crowdProxy());
        assertEquals(0, off.crowdCap());
        assertFalse(off.farBillboard());
        assertFalse(off.skyFog());
        assertFalse(off.postGrade());

        var bal = BattlefieldVisualConfig.valuesFor(QualityPreset.BALANCED);
        var high = BattlefieldVisualConfig.valuesFor(QualityPreset.HIGH);
        var cine = BattlefieldVisualConfig.valuesFor(QualityPreset.CINEMATIC);
        assertTrue(bal.crowdCap() < high.crowdCap() && high.crowdCap() < cine.crowdCap());
        assertTrue(bal.massingDistance() <= high.massingDistance() && high.massingDistance() <= cine.massingDistance());
    }

    @Test
    void crisisAtmosphereMoodScalesAcrossGreenYellowAndRedZones() {
        var green = CrisisAtmosphereSystem.computeMood(0, TheaterSkylinePayload.DISTRICT_GREEN, 0);
        var yellow = CrisisAtmosphereSystem.computeMood(2, TheaterSkylinePayload.DISTRICT_YELLOW, 1);
        var red = CrisisAtmosphereSystem.computeMood(4, TheaterSkylinePayload.DISTRICT_RED, 2);
        assertEquals(0.0F, green.fogMix(), 1e-4F);
        assertTrue(yellow.fogMix() > 0.1F && yellow.postWeight() > 0.2F);
        assertTrue(red.fogMix() > yellow.fogMix());
        assertTrue(red.tintR() > yellow.tintR());
        assertTrue(red.desat() > yellow.desat());
    }

    @Test
    void theaterSkylinePayloadDistrictLookupIsBoundsSafe() {
        int[] states = new int[12];
        states[10] = TheaterSkylinePayload.DISTRICT_BLACKOUT;
        var p = new TheaterSkylinePayload(ResourceLocation.fromNamespaceAndPath("blacklight", "city"), 4, states, List.of());
        assertEquals(TheaterSkylinePayload.DISTRICT_BLACKOUT, p.districtState(11));
        assertEquals(TheaterSkylinePayload.DISTRICT_GREEN, p.districtState(0));
        assertEquals(TheaterSkylinePayload.DISTRICT_GREEN, p.districtState(99));
    }

    @Test
    void p1_09_shadowPassProbeIsSafeAndRenderTargetStartsReleased() {
        assertFalse(ShaderPackCompat.isShadowPass());
        assertFalse(CityMassingRenderer.usesDirectShaderPackPath(false),
                "Vanilla/Sodium without active shaderpack must keep AFTER_SKY isolated TextureTarget path");
        assertTrue(CityMassingRenderer.usesDirectShaderPackPath(true),
                "Active Iris/Oculus shaderpack must route to direct AFTER_ENTITIES G-buffer path");
        CityMassingRenderer.releaseGpuResources();
        assertFalse(CityMassingRenderer.hasAllocatedBuffer());
        assertFalse(CityMassingRenderer.hasAllocatedRenderTarget());
        assertFalse(CityMassingRenderer.isMeshBuilt());
    }

    @Test
    void p1_10_unifiedDepthSpacePreservesWallOcclusionAtEightChunksAndVaryingFov() {
        float near = 0.05F;
        float far8Chunks = 512.0F; // Vanilla 8-chunk render distance -> getDepthFar() = 8 * 16 * 4 = 512
        for (float fovDeg : new float[]{40.0F, 70.0F, 110.0F}) {
            var proj = new org.joml.Matrix4f().setPerspective((float) Math.toRadians(fovDeg), 16.0F / 9.0F, near, far8Chunks);
            float extractedFar = BattlefieldSkylineRenderer.extractProjectionFar(proj, 256.0F);
            assertEquals(far8Chunks, extractedFar, 0.5F, "Exact far plane extraction at FOV " + fovDeg);

            // 100m foreground wall vs 110m behind-wall smoke (exact unmodified world depth)
            var wall = BattlefieldSkylineRenderer.projectIntoWorldDepth(0, 0, -100, 0, 0, 0, extractedFar);
            var smoke110 = BattlefieldSkylineRenderer.projectIntoWorldDepth(0, 0, -110, 0, 0, 0, extractedFar);
            assertEquals(1.0F, smoke110.scale(), 1e-6F);
            float zWall = BattlefieldSkylineRenderer.clampedNdcZ(proj, wall.rx(), wall.ry(), wall.rz());
            float zSmoke110 = BattlefieldSkylineRenderer.clampedNdcZ(proj, smoke110.rx(), smoke110.ry(), smoke110.rz());
            assertTrue(zSmoke110 > zWall && zSmoke110 < 1.0F, "110m smoke must have strictly greater NDC depth than 100m wall at FOV " + fovDeg);
            assertFalse(BattlefieldSkylineRenderer.passesDepthTest(zSmoke110, zWall), "110m smoke must fail depth test behind 100m wall");

            // 150m foreground wall vs 160m far-horde ribbon
            var wall150 = BattlefieldSkylineRenderer.projectIntoWorldDepth(0, 0, -150, 0, 0, 0, extractedFar);
            var horde160 = BattlefieldSkylineRenderer.projectIntoWorldDepth(0, 0, -160, 0, 0, 0, extractedFar);
            float zWall150 = BattlefieldSkylineRenderer.clampedNdcZ(proj, wall150.rx(), wall150.ry(), wall150.rz());
            float zHorde160 = BattlefieldSkylineRenderer.clampedNdcZ(proj, horde160.rx(), horde160.ry(), horde160.rz());
            assertTrue(zHorde160 > zWall150 && !BattlefieldSkylineRenderer.passesDepthTest(zHorde160, zWall150),
                    "160m distant horde ribbon must stay occluded behind 150m wall");

            // Near-far-plane boundary walls (480m, 508m = 0.992*far, 511.9m = 0.9998*far) vs beyond-far smoke (520m, 605m, 900m)
            float zWall480 = BattlefieldSkylineRenderer.clampedNdcZ(proj, 0, 0, -480);
            float zWall508 = BattlefieldSkylineRenderer.clampedNdcZ(proj, 0, 0, -508);
            float zWall511 = BattlefieldSkylineRenderer.clampedNdcZ(proj, 0, 0, -511.5F);
            var smoke520 = BattlefieldSkylineRenderer.projectIntoWorldDepth(0, 0, -520, 0, 0, 0, extractedFar);
            var smoke605 = BattlefieldSkylineRenderer.projectIntoWorldDepth(0, 0, -605, 0, 0, 0, extractedFar);
            var smoke900 = BattlefieldSkylineRenderer.projectIntoWorldDepth(120, 45, -900, 0, 0, 0, extractedFar);
            float zSmoke520 = BattlefieldSkylineRenderer.clampedNdcZ(proj, smoke520.rx(), smoke520.ry(), smoke520.rz());
            float zSmoke605 = BattlefieldSkylineRenderer.clampedNdcZ(proj, smoke605.rx(), smoke605.ry(), smoke605.rz());
            float zSmoke900 = BattlefieldSkylineRenderer.clampedNdcZ(proj, smoke900.rx(), smoke900.ry(), smoke900.rz());
            assertEquals(1.0F, zSmoke520, 1e-6F, "Beyond-far 520m smoke must clamp strictly to NDC z=1.0 under GL_DEPTH_CLAMP");
            assertEquals(1.0F, zSmoke605, 1e-6F, "Beyond-far 605m smoke must clamp strictly to NDC z=1.0");
            assertEquals(1.0F, zSmoke900, 1e-6F, "Beyond-far 900m off-axis smoke must clamp strictly to NDC z=1.0");
            assertTrue(zWall480 < 1.0F && zWall508 < 1.0F && zWall511 < 1.0F,
                    "Every real foreground wall inside (near, far) must have NDC z < 1.0");
            assertFalse(BattlefieldSkylineRenderer.passesDepthTest(zSmoke520, zWall508),
                    "520m smoke must NEVER bypass 508m (0.992*far) wall at FOV=" + fovDeg);
            assertFalse(BattlefieldSkylineRenderer.passesDepthTest(zSmoke520, zWall511),
                    "520m smoke must NEVER bypass 511.5m (0.999*far) wall at FOV=" + fovDeg);
            assertTrue(BattlefieldSkylineRenderer.passesDepthTest(zSmoke605, 1.0F),
                    "Beyond-far smoke clamped to 1.0 must STILL pass GL_LEQUAL against cleared sky (1.0)");

            // Wide-FOV off-axis screen-corner boundary: viewZ=400m wall (3D dist=640m > far=512!) vs viewZ=480m smoke (3D dist=768m)
            var cornerWall = BattlefieldSkylineRenderer.projectIntoWorldDepth(400, 300, -400, 0, 0, 0, extractedFar);
            var cornerSmoke = BattlefieldSkylineRenderer.projectIntoWorldDepth(480, 360, -480, 0, 0, 0, extractedFar);
            assertEquals(1.0F, cornerSmoke.scale(), 1e-6F, "Off-axis in-frustum smoke must keep exact scale=1 (no radial pull-in)");
            float zCornerWall = BattlefieldSkylineRenderer.clampedNdcZ(proj, cornerWall.rx(), cornerWall.ry(), cornerWall.rz());
            float zCornerSmoke = BattlefieldSkylineRenderer.clampedNdcZ(proj, cornerSmoke.rx(), cornerSmoke.ry(), cornerSmoke.rz());
            assertTrue(zCornerSmoke > zCornerWall && zCornerSmoke < 1.0F,
                    "Off-axis corner 480m smoke (3D dist 768m) must stay strictly behind 400m wall (3D dist 640m) at FOV=" + fovDeg);
            assertFalse(BattlefieldSkylineRenderer.passesDepthTest(zCornerSmoke, zCornerWall));

            // Screen XY projection of ultra-far off-axis 900m smoke is 100% exact
            var clipRaw = new org.joml.Vector4f(120, 45, -900, 1).mul(proj);
            var clipProj = new org.joml.Vector4f(smoke900.rx(), smoke900.ry(), smoke900.rz(), 1).mul(proj);
            assertEquals(clipRaw.x / clipRaw.w, clipProj.x / clipProj.w, 1e-6F, "Screen X must be exact");
            assertEquals(clipRaw.y / clipRaw.w, clipProj.y / clipProj.w, 1e-6F, "Screen Y must be exact");
        }
        // Steep-pitch near-plane guard under GL_DEPTH_CLAMP: center 10m straight up with halfH=15m crosses near plane -> MUST be rejected!
        assertFalse(BattlefieldSkylineRenderer.clearsNearPlane(0, 10, 0, 0, 1, 0, 15.0F),
                "Billboard whose vertical extent crosses behind near plane at steep pitch must be rejected");
        assertTrue(BattlefieldSkylineRenderer.clearsNearPlane(0, 30, 0, 0, 1, 0, 15.0F),
                "Billboard cleanly ahead of near plane even at steep pitch must pass");
    }

    private static float ndcZ(org.joml.Matrix4f proj, float x, float y, float z) {
        var v = new org.joml.Vector4f(x, y, z, 1.0F).mul(proj);
        return v.z / v.w;
    }

    @Test
    void p1_11_emptySkylineCachesBuiltStateAndInvalidatesOnMaskOrVisualChange() {
        // First build required when built == false
        assertTrue(CityMassingRenderer.needsMeshRebuild(false, "blacklight:city", "blacklight:city",
                10, 10, 10, 10, 8, 8, 960, 960, 1, 1, 5, 5, false, false, true, true));
        // Stationary with meshBuilt == true (even when 0 quads!) -> must NOT rebuild!
        assertFalse(CityMassingRenderer.needsMeshRebuild(true, "blacklight:city", "blacklight:city",
                10, 10, 10, 10, 8, 8, 960, 960, 1, 1, 5, 5, false, false, true, true));
        // Chunk load/unload mask change -> MUST invalidate!
        assertTrue(CityMassingRenderer.needsMeshRebuild(true, "blacklight:city", "blacklight:city",
                10, 10, 10, 10, 8, 8, 960, 960, 1, 1, 6, 5, false, false, true, true));
        // Effective visual state revision change -> MUST invalidate!
        assertTrue(CityMassingRenderer.needsMeshRebuild(true, "blacklight:city", "blacklight:city",
                10, 10, 10, 10, 8, 8, 960, 960, 2, 1, 5, 5, false, false, true, true));
    }

    @Test
    void p1_12_futianBakedMassingMatchesAuthoritativeFutianDistrictsWithZeroMismatches() {
        var futian = CityMassingData.load("/assets/blacklight/city_lod/futian_massing.bin.gz");
        assertNotNull(futian);
        int builtUrbanCells = 0;
        int urbanMismatches = 0;
        int totalMismatches = 0;
        for (int gz = 0; gz < futian.gridD(); gz++) {
            int wz = futian.worldZ(gz) + 4;
            for (int gx = 0; gx < futian.gridW(); gx++) {
                int wx = futian.worldX(gx) + 4;
                int idx = gz * futian.gridW() + gx;
                int bakedDid = futian.districtId(idx);
                var auth = com.codex.blacklight.city.FutianDistricts.at(wx, wz);
                assertNotNull(auth, "Expected authoritative district at (" + wx + "," + wz + ")");
                boolean urbanBuilt = wz < com.codex.blacklight.city.FutianMap.DEPTH && futian.heightOffset(idx) > 2;
                if (urbanBuilt) builtUrbanCells++;
                if (bakedDid != auth.id()) {
                    totalMismatches++;
                    if (urbanBuilt) urbanMismatches++;
                }
            }
        }
        // Explicitly verify the review counterexample (284, 340) => authoritative district 4
        int gxEx = 284 / futian.cellSize();
        int gzEx = 340 / futian.cellSize();
        assertEquals(4, com.codex.blacklight.city.FutianDistricts.at(284, 340).id());
        assertEquals(4, futian.districtId(gzEx * futian.gridW() + gxEx));
        assertTrue(builtUrbanCells > 10_000, "Expected ~11,907 built urban cells, got " + builtUrbanCells);
        assertEquals(0, urbanMismatches, "Built urban cells must have 0 mismatches against FutianDistricts (checked " + builtUrbanCells + ")");
        assertEquals(0, totalMismatches, "All 40,320 Futian cells must have 0 mismatches against FutianDistricts");
    }

    @Test
    void p2_08_cityGridAndAtmosphereMatchFullDimensionKeyAndGeographicBounds() {
        var city = ResourceLocation.fromNamespaceAndPath("blacklight", "city");
        var sandbox = ResourceLocation.fromNamespaceAndPath("blacklight", "crisis_sandbox");
        var story = ResourceLocation.fromNamespaceAndPath("blacklight", "crisis_story");
        var world = ResourceLocation.fromNamespaceAndPath("blacklight", "world");
        var foreignCity = ResourceLocation.fromNamespaceAndPath("other_mod", "city");

        var laGrid = CityMassingData.load("/assets/blacklight/city_lod/los_angeles_massing.bin.gz");
        assertNotNull(laGrid);
        int laX = laGrid.originX() + 200;
        int laZ = laGrid.originZ() + 200;
        assertTrue(CityMassingData.isFutianArea(city, 600, 600));
        assertTrue(CityMassingData.isFutianArea(sandbox, 600, 600));
        assertTrue(CityMassingData.isFutianArea(story, 600, 600), "crisis_story must match Futian");
        assertTrue(CityMassingData.isFutianArea(world, 600, 600), "blacklight:world inside Futian bounds must match Futian");
        assertFalse(CityMassingData.isFutianArea(world, laX, laZ), "blacklight:world at Los Angeles must NOT match Futian");
        assertTrue(CityMassingData.isLosAngelesArea(world, laX, laZ), "blacklight:world at Los Angeles must match LA");
        assertFalse(CityMassingData.isFutianDimension(foreignCity), "Foreign other_mod:city must NEVER match Futian");
        assertFalse(CityMassingData.isFutianArea(foreignCity, 600, 600), "Foreign other_mod:city must NEVER match Futian");
    }

    @Test
    void p2_09_distantBattleAudioStaysInsideAttenuationSphereWithDirectionVolumeAndDelay() {
        var eastCue = DistantBattleAudio.computeSpatialCue(100.0, 64.0, 100.0, 300.0, 100.0, 0.8F);
        var westCue = DistantBattleAudio.computeSpatialCue(100.0, 64.0, 100.0, -100.0, 100.0, 0.8F);
        var farEastCue = DistantBattleAudio.computeSpatialCue(100.0, 64.0, 100.0, 820.0, 100.0, 0.8F);

        assertTrue(eastCue.emitterDist() < 16.0, "Directional proxy emitter must stay inside 16m attenuation sphere");
        assertTrue(westCue.emitterDist() < 16.0);
        assertTrue(eastCue.x() > 100.0 && westCue.x() < 100.0, "Left/right directional signs must oppose");
        assertTrue(eastCue.volume() > farEastCue.volume(), "Closer battle must be louder than farther battle");
        assertTrue(farEastCue.delayTicks() > eastCue.delayTicks(), "Farther battle must have longer acoustic propagation delay");
    }

    @Test
    void p2_01_reservePanelDoctrineFollowsServerReceiptNotClientOptimism() {
        var wingA = java.util.UUID.randomUUID();
        var wingB = java.util.UUID.randomUUID();
        var fA = new com.codex.blacklight.network.CityFrontView.Force(wingA, net.minecraft.core.BlockPos.ZERO,
                net.minecraft.core.BlockPos.ZERO, net.minecraft.core.BlockPos.ZERO, 200, false, "starve");
        var fB = new com.codex.blacklight.network.CityFrontView.Force(wingB, net.minecraft.core.BlockPos.ZERO,
                net.minecraft.core.BlockPos.ZERO, net.minecraft.core.BlockPos.ZERO, 200, false, "consolidate");
        var view = new com.codex.blacklight.network.CityFrontView(
                List.of(), List.of(), List.of(fA, fB), List.of(), List.of(), List.of(),
                com.codex.blacklight.network.CityFrontView.Briefing.NONE, List.of(), com.codex.blacklight.network.TheaterView.EMPTY);
        var horde = new com.codex.blacklight.network.SwarmCampaignStatePayload.Horde(
                100, 400, 0, 0, 0L, null, wingA, net.minecraft.core.BlockPos.ZERO, 32, -1, 0, "overwhelm");
        var state = new com.codex.blacklight.network.SwarmCampaignStatePayload(
                1, true, true, 0, 0, 8, false, List.of(), null, null, null, null,
                com.codex.blacklight.network.SwarmCampaignRequestPayload.Action.CITY_MAP, 0, horde, view);

        assertEquals("starve", SwarmReservePanel.resolveDisplayedDoctrine(state, view, wingA));
        assertEquals("consolidate", SwarmReservePanel.resolveDisplayedDoctrine(state, view, wingB));
        assertEquals("overwhelm", SwarmReservePanel.resolveDisplayedDoctrine(state, view, null));
    }

    @Test
    void perf_01_04_identicalSkylineSnapshotsTriggerZeroRebuildsAndSubscriptionPayloadRoundTrips() {
        CityMassingData.clearRuntime();
        var dim = ResourceLocation.fromNamespaceAndPath("blacklight", "city");
        int[] statesA = new int[12];
        statesA[0] = TheaterSkylinePayload.DISTRICT_CONTESTED;
        var spotA = List.of(new TheaterSkylinePayload.Hotspot(670, 80, 560, TheaterSkylinePayload.HOTSPOT_BATTLE_SMOKE, 85, 450, 1520));
        var snap1 = new TheaterSkylinePayload(dim, 3, statesA, spotA);
        CityMassingData.applySkylineSnapshot(snap1, 100L);
        int colorRevAfter1 = CityMassingData.districtColorRevision();
        int frontRevAfter1 = CityMassingData.frontHotspotsRevision();

        // 10 consecutive identical snapshots MUST produce 0 color revision bumps and 0 front revision bumps!
        for (int i = 1; i <= 10; i++) {
            var copy = new TheaterSkylinePayload(dim, 3, statesA.clone(), List.copyOf(spotA));
            CityMassingData.applySkylineSnapshot(copy, 100L + i * 40L);
        }
        assertEquals(colorRevAfter1, CityMassingData.districtColorRevision(),
                "10 identical snapshots must trigger 0 district-color VBO rebuilds");
        assertEquals(frontRevAfter1, CityMassingData.frontHotspotsRevision(),
                "10 identical snapshots must trigger 0 crowd-population rebuilds");

        // Changing ONLY hotspots bumps frontHotspotsRevision without touching districtColorRevision!
        var spotB = List.of(new TheaterSkylinePayload.Hotspot(900, 80, 700, TheaterSkylinePayload.HOTSPOT_HELI_PATROL, 90, 450, 1520));
        CityMassingData.applySkylineSnapshot(new TheaterSkylinePayload(dim, 3, statesA.clone(), spotB), 600L);
        assertEquals(colorRevAfter1, CityMassingData.districtColorRevision(),
                "Hotspot-only change must NOT invalidate City Massing VBO");
        assertEquals(frontRevAfter1 + 1, CityMassingData.frontHotspotsRevision(),
                "Hotspot change must invalidate crowd fronts");

        // Changing ONLY district colors bumps districtColorRevision without touching frontHotspotsRevision!
        int[] statesB = statesA.clone();
        statesB[3] = TheaterSkylinePayload.DISTRICT_RED;
        CityMassingData.applySkylineSnapshot(new TheaterSkylinePayload(dim, 3, statesB, spotB), 640L);
        assertEquals(colorRevAfter1 + 1, CityMassingData.districtColorRevision());
        assertEquals(frontRevAfter1 + 1, CityMassingData.frontHotspotsRevision(),
                "District-color-only change must NOT rebuild crowd proxies");

        // Perf 04: BattlefieldVisualSubPayload round-trip + subscription state
        var buf = new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        try {
            com.codex.blacklight.network.BattlefieldVisualSubPayload.STREAM_CODEC.encode(buf,
                    new com.codex.blacklight.network.BattlefieldVisualSubPayload(false));
            var dec = com.codex.blacklight.network.BattlefieldVisualSubPayload.STREAM_CODEC.decode(buf);
            assertFalse(dec.subscribed());
        } finally {
            buf.release();
        }
        var pid = java.util.UUID.randomUUID();
        assertTrue(com.codex.blacklight.city.TheaterSkylineSync.isSubscribed(pid));
        assertTrue(com.codex.blacklight.city.TheaterSkylineSync.isEligibleSubscriber(pid, false, true));
        assertFalse(com.codex.blacklight.city.TheaterSkylineSync.isEligibleSubscriber(pid, true, true), "FakePlayer rejected independently");
        com.codex.blacklight.city.TheaterSkylineSync.setSubscribed(pid, false);
        assertFalse(com.codex.blacklight.city.TheaterSkylineSync.isSubscribed(pid));
        assertFalse(com.codex.blacklight.city.TheaterSkylineSync.isEligibleSubscriber(pid, false, true),
                "Real non-FakePlayer must be rejected when unsubscribed");
        com.codex.blacklight.city.TheaterSkylineSync.setSubscribed(pid, true);
        assertTrue(com.codex.blacklight.city.TheaterSkylineSync.isEligibleSubscriber(pid, false, true));
    }

    @Test
    void r6_gunshipSilhouetteAndCrispChassisBlueprintSheetAreValid() throws Exception {
        assertTrue(BattlefieldSkylineRenderer.gunshipQuadCount() >= 11,
                "Distant patrol gunship must render a detailed multi-quad silhouette, not a single flat rectangle");
        assertTrue(BattlefieldSkylineRenderer.strikeJetQuadCount() >= 7,
                "High-altitude strike jet must render a swept-wing multi-quad silhouette");
        try (var in = BattlefieldVisualsPhase41Test.class.getResourceAsStream("/assets/blacklight/textures/gui/chassis_profiles.png")) {
            assertNotNull(in, "chassis_profiles.png must exist in resources");
            var img = javax.imageio.ImageIO.read(in);
            assertNotNull(img, "chassis_profiles.png must decode cleanly");
            assertEquals(256, img.getWidth(), "Crisp R6 chassis blueprint sheet must be 256px wide");
            assertEquals(640, img.getHeight(), "Crisp R6 chassis blueprint sheet must be 640px tall (5 x 256x128)");
            for (int row = 0; row < 5; row++) {
                int opaque = 0;
                for (int y = row * 128; y < (row + 1) * 128; y++) {
                    for (int x = 0; x < 256; x++) {
                        if (((img.getRGB(x, y) >>> 24) & 0xFF) > 200) opaque++;
                    }
                }
                assertTrue(opaque > 2500, "Vehicle blueprint row " + row + " must contain crisp solid silhouette pixels: " + opaque);
            }
        }
    }
}
