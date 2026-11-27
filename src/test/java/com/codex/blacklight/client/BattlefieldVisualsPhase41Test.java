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

            // 100m foreground wall vs 110m behind-wall smoke (both inside safeFar = 460.8m -> exact scale=1 world depth)
            var wall = BattlefieldSkylineRenderer.projectIntoWorldDepth(0, 0, -100, 0, 0, 0, extractedFar);
            var smoke110 = BattlefieldSkylineRenderer.projectIntoWorldDepth(0, 0, -110, 0, 0, 0, extractedFar);
            assertEquals(1.0F, smoke110.scale(), 1e-6F);
            float zWall = ndcZ(proj, wall.rx(), wall.ry(), wall.rz());
            float zSmoke110 = ndcZ(proj, smoke110.rx(), smoke110.ry(), smoke110.rz());
            assertTrue(zSmoke110 > zWall, "110m smoke must have strictly greater NDC depth than 100m wall at FOV " + fovDeg);
            assertTrue(zSmoke110 < 1.0F, "110m smoke must remain inside clip volume");

            // 150m foreground wall vs 160m far-horde ribbon
            var wall150 = BattlefieldSkylineRenderer.projectIntoWorldDepth(0, 0, -150, 0, 0, 0, extractedFar);
            var horde160 = BattlefieldSkylineRenderer.projectIntoWorldDepth(0, 0, -160, 0, 0, 0, extractedFar);
            assertTrue(ndcZ(proj, horde160.rx(), horde160.ry(), horde160.rz())
                    > ndcZ(proj, wall150.rx(), wall150.ry(), wall150.rz()),
                    "160m distant horde ribbon must stay occluded behind 150m wall");

            // 480m near-far foreground wall vs 605m & 900m on-axis smoke (Codex R2 counterexample at far=512: 480 < 605 < 900 < far!)
            var wall480 = BattlefieldSkylineRenderer.projectIntoWorldDepth(0, 0, -480, 0, 0, 0, extractedFar);
            var smoke605 = BattlefieldSkylineRenderer.projectIntoWorldDepth(0, 0, -605, 0, 0, 0, extractedFar);
            var smoke900Axis = BattlefieldSkylineRenderer.projectIntoWorldDepth(0, 0, -900, 0, 0, 0, extractedFar);
            assertEquals(1.0F, wall480.scale(), 1e-6F, "480m wall must keep exact world depth");
            float zWall480 = ndcZ(proj, wall480.rx(), wall480.ry(), wall480.rz());
            float zSmoke605 = ndcZ(proj, smoke605.rx(), smoke605.ry(), smoke605.rz());
            float zSmoke900Axis = ndcZ(proj, smoke900Axis.rx(), smoke900Axis.ry(), smoke900Axis.rz());
            assertTrue(zSmoke605 > zWall480 && zSmoke605 < 1.0F,
                    "605m smoke must stay strictly behind 480m wall and inside clip volume at far=512, FOV=" + fovDeg);
            assertTrue(zSmoke900Axis > zSmoke605 && zSmoke900Axis < 1.0F,
                    "900m on-axis smoke must sort monotonically behind 605m smoke while remaining unclipped");

            // 900m off-axis ultra-far smoke beyond 512m far plane -> exact screen XY invariant, unclipped, strictly behind 480m wall on same ray
            var wall480Off = BattlefieldSkylineRenderer.projectIntoWorldDepth(120 * 480.0 / 900.0, 45 * 480.0 / 900.0, -480, 0, 0, 0, extractedFar);
            var smoke900 = BattlefieldSkylineRenderer.projectIntoWorldDepth(120, 45, -900, 0, 0, 0, extractedFar);
            assertTrue(smoke900.scale() < 1.0F && smoke900.scale() > 0.5F);
            var clipRaw = new org.joml.Vector4f(120, 45, -900, 1).mul(proj);
            var clipProj = new org.joml.Vector4f(smoke900.rx(), smoke900.ry(), smoke900.rz(), 1).mul(proj);
            assertEquals(clipRaw.x / clipRaw.w, clipProj.x / clipProj.w, 1e-4F, "Screen X invariant after radial depth projection");
            assertEquals(clipRaw.y / clipRaw.w, clipProj.y / clipProj.w, 1e-4F, "Screen Y invariant after radial depth projection");
            float zWall480Off = ndcZ(proj, wall480Off.rx(), wall480Off.ry(), wall480Off.rz());
            float zSmoke900 = clipProj.z / clipProj.w;
            assertTrue(zSmoke900 > zWall480Off && zSmoke900 > zWall && zSmoke900 < 1.0F,
                    "900m off-axis smoke must stay unclipped yet strictly behind same-ray 480m wall and 100m wall");
        }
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
}
