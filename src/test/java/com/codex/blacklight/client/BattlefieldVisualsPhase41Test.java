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
}
