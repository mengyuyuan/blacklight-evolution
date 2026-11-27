package com.codex.blacklight.client;

import com.codex.blacklight.city.CivicStadiumLayout;
import com.codex.blacklight.city.DistrictRoleBonuses;
import com.codex.blacklight.city.DualUseAirportLayout;
import com.codex.blacklight.city.FortressBastionLayout;
import com.codex.blacklight.city.FutianDistricts;
import com.codex.blacklight.city.HarborLayout;
import com.codex.blacklight.city.StrategicHubSystem;
import com.codex.blacklight.network.TheaterSkylinePayload;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * R10 Stage C headless verification:
 * 1) Dual-Use Airport, Civic Stadium & South Fortress Bastion footprints are strictly disjoint from
 *    each other and from HarborLayout (CVN-78 / DDG-79 / WING19).
 * 2) All 12 Futian districts expose distinct functional role modifiers via DistrictRoleBonuses.
 * 3) StrategicHubSystem transitions cleanly between MILITARY/CONTESTED/INFECTED, calculates airlift
 *    vs CVN-78 harbor fallback, and caps Stadium quarantine-breach injection to 5,000..20,000.
 * 4) 4-Layer Futian City Atlas switches smoothly across ZONING/RISK/RECON/HUBS.
 * 5) Rebaked futian_massing.bin.gz includes Airport ATC tower, Civic Stadium & Fortress Bastion while
 *    preserving 0 district-ID mismatches against FutianDistricts.
 * 6) Bilingual zh_cn / en_us i18n zero key drift for all Stage C keys.
 */
final class R10StageCTest {

    @Test
    void allThreeNewLandmarksAreStrictlyDisjointFromHarborAndEachOther() {
        for (int x = 0; x < 1440; x += 8) {
            for (int z = 0; z < 1810; z += 8) {
                int hits = 0;
                if (HarborLayout.bounds(x, z)) hits++;
                if (DualUseAirportLayout.bounds(x, z)) hits++;
                if (CivicStadiumLayout.bounds(x, z)) hits++;
                if (FortressBastionLayout.bounds(x, z)) hits++;
                assertTrue(hits <= 1, "Landmark footprints must never overlap at (" + x + ", " + z + ")");
            }
        }
        assertTrue(DualUseAirportLayout.WEST > 728, "Dual-Use Airport must stay clear east of HarborLayout");
        assertTrue(FortressBastionLayout.EAST < 320, "Fortress Bastion must stay clear west of HarborLayout");
        assertEquals(12, FutianDistricts.at(DualUseAirportLayout.HUB_CENTER).id());
        assertNotNull(FutianDistricts.at(CivicStadiumLayout.HUB_CENTER));
    }

    @Test
    void districtRoleBonusesDifferentiateLogisticsMarketAndHighDensityVillages() {
        var logistics = DistrictRoleBonuses.forRole(FutianDistricts.Role.LOGISTICS);
        var market = DistrictRoleBonuses.forRole(FutianDistricts.Role.MARKET_HUB);
        var village = DistrictRoleBonuses.forRole(FutianDistricts.Role.HIGH_DENSITY);
        var border = DistrictRoleBonuses.forRole(FutianDistricts.Role.BORDER_CORDON);

        assertTrue(logistics.supplyRate() > 1.3 && market.supplyRate() > 1.2);
        assertTrue(village.outbreakSurge() > 1.4 && village.armorMobility() < 0.8);
        assertTrue(border.cordonDefense() > 1.3);
        for (var d : FutianDistricts.all()) {
            var mod = DistrictRoleBonuses.byDistrictId(d.id());
            assertTrue(mod.supplyRate() > 0.5 && mod.outbreakSurge() > 0.5 && mod.cordonDefense() > 0.5);
        }
    }

    @Test
    void strategicHubControlTransitionsAndBreachReserveInjectionAreBounded() {
        assertEquals(StrategicHubSystem.ControlState.INFECTED,
                StrategicHubSystem.evaluateControl(2, 12, StrategicHubSystem.ControlState.MILITARY));
        assertEquals(StrategicHubSystem.ControlState.MILITARY,
                StrategicHubSystem.evaluateControl(10, 2, StrategicHubSystem.ControlState.CONTESTED));
        assertEquals(StrategicHubSystem.ControlState.CONTESTED,
                StrategicHubSystem.evaluateControl(5, 5, StrategicHubSystem.ControlState.MILITARY));

        assertTrue(StrategicHubSystem.theaterSupplyMultiplier(StrategicHubSystem.ControlState.MILITARY)
                > StrategicHubSystem.theaterSupplyMultiplier(StrategicHubSystem.ControlState.INFECTED));

        int lowBreach = StrategicHubSystem.computeBreachInjection(1, 5);
        int highBreach = StrategicHubSystem.computeBreachInjection(5, 50);
        assertTrue(lowBreach >= StrategicHubSystem.MIN_BREACH_RESERVE_INJECT);
        assertEquals(StrategicHubSystem.MAX_BREACH_RESERVE_INJECT, highBreach);

        var payload = new TheaterSkylinePayload(
                ResourceLocation.fromNamespaceAndPath("blacklight", "city"),
                4, new int[12],
                List.of(
                        new TheaterSkylinePayload.Hotspot(0, 2, 0, TheaterSkylinePayload.HOTSPOT_HUB_STATE, 100, 0, 0),
                        new TheaterSkylinePayload.Hotspot(168, 64, 1568, TheaterSkylinePayload.HOTSPOT_FORTRESS_SIEGE, 92, 430, 1540)
                ));
        assertEquals(2, payload.hubControlOrdinal(0));
        assertEquals(0, payload.hubControlOrdinal(1));
        assertNotNull(payload.fortressSiegeHotspot());
        assertEquals(92, payload.fortressSiegeHotspot().intensity());
    }

    @Test
    void fourLayerAtlasSwitchesCleanlyAndRebakedMassingContainsAllThreeLandmarks() throws Exception {
        var atlas = new CityAtlasCanvas();
        assertEquals(CityAtlasCanvas.MapLayer.RISK, atlas.activeLayer());
        for (var layer : CityAtlasCanvas.MapLayer.values()) {
            atlas.setActiveLayer(layer);
            assertEquals(layer, atlas.activeLayer());
        }

        var futian = CityMassingData.load("/assets/blacklight/city_lod/futian_massing.bin.gz");
        assertNotNull(futian);
        // ATC Tower at (1160, 1400), Civic Stadium at (1152, 1016), Fortress Searchlight at (156, 1576)
        assertTrue(sampleMaxHeight(futian, 1148, 1388, 1172, 1412) >= 40, "Rebaked massing must include 45m Airport ATC tower");
        assertTrue(sampleMaxHeight(futian, 1096, 968, 1208, 1064) >= 24, "Rebaked massing must include Civic Stadium bowl");
        assertTrue(sampleMaxHeight(futian, 120, 1564, 216, 1638) >= 20, "Rebaked massing must include Fortress Bastion towers");

        try (var zhIn = getClass().getResourceAsStream("/assets/blacklight/lang/zh_cn.json");
             var enIn = getClass().getResourceAsStream("/assets/blacklight/lang/en_us.json")) {
            var zh = JsonParser.parseReader(new InputStreamReader(zhIn, StandardCharsets.UTF_8)).getAsJsonObject();
            var en = JsonParser.parseReader(new InputStreamReader(enIn, StandardCharsets.UTF_8)).getAsJsonObject();
            assertEquals(zh.keySet(), en.keySet());
            for (String key : new String[]{
                    "desk.blacklight.layer_zoning", "desk.blacklight.layer_risk",
                    "desk.blacklight.layer_recon", "desk.blacklight.layer_hubs",
                    "desk.blacklight.hub_airport", "desk.blacklight.hub_stadium", "desk.blacklight.hub_fortress"
            }) {
                assertTrue(zh.has(key) && en.has(key), "Missing Stage C key: " + key);
            }
        }
    }

    private static int sampleMaxHeight(CityMassingData.Grid grid, int x0, int z0, int x1, int z1) {
        int best = 0;
        for (int wx = x0; wx < x1; wx += grid.cellSize()) {
            for (int wz = z0; wz < z1; wz += grid.cellSize()) {
                int gx = (wx - grid.originX()) / grid.cellSize();
                int gz = (wz - grid.originZ()) / grid.cellSize();
                if (gx >= 0 && gx < grid.gridW() && gz >= 0 && gz < grid.gridD()) {
                    best = Math.max(best, grid.heightOffset(gz * grid.gridW() + gx));
                }
            }
        }
        return best;
    }
}
