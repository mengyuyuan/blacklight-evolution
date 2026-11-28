package com.codex.blacklight.client;

import com.codex.blacklight.city.CivicStadiumLayout;
import com.codex.blacklight.city.DistrictRoleBonuses;
import com.codex.blacklight.city.DualUseAirportLayout;
import com.codex.blacklight.city.FortressBastionLayout;
import com.codex.blacklight.city.FutianDistricts;
import com.codex.blacklight.city.FutianLayout;
import com.codex.blacklight.city.HarborLayout;
import com.codex.blacklight.city.StrategicHubSystem;
import com.codex.blacklight.network.CensusAtlas;
import com.codex.blacklight.network.TheaterSkylinePayload;
import com.codex.blacklight.network.TheaterView;
import com.google.gson.JsonParser;
import io.netty.buffer.Unpooled;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * R10 Stage C headless verification:
 * 1) Dual-Use Airport, Civic Stadium & South Fortress Bastion footprints are strictly disjoint from
 *    each other and HarborLayout, Fortress stays strictly west of x=220 (zero district border split),
 *    Civic Stadium North/South quarantine gate tunnels are unobstructed through the seating bowl, and
 *    WorldTerrain's default FutianLayout never overwrites MotherPlazaStructure Lot #3 on blacklight:world.
 * 2) All 12 Futian districts expose distinct functional role modifiers via DistrictRoleBonuses.
 * 3) StrategicHubSystem transitions, NBT save/load round-trip, airlift vs harbor fallback multiplier,
 *    and Stadium breach reserve cap (5,000..20,000).
 * 4) TheaterView hubStates wire round-trip, TheaterSkylinePayload CODEC round-trip, and non-spatial
 *    HOTSPOT_HUB_STATE isolation from frontHotspotsRevision.
 * 5) Rebaked futian_massing.bin.gz includes Airport ATC tower, Civic Stadium & Fortress Bastion while
 *    matching FutianDistricts.at(...) with 0 mismatches across all cells.
 * 6) Bilingual zh_cn / en_us i18n zero key drift for all Stage C keys.
 */
final class R10StageCTest {

    @Test
    void allThreeNewLandmarksAreDisjointPassableAndMotherPlazaSafe() {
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
        assertTrue(FortressBastionLayout.EAST < 220, "Fortress Bastion must stay strictly west of x=220 district border");
        assertEquals(12, FutianDistricts.at(DualUseAirportLayout.HUB_CENTER).id());
        assertEquals(12, FutianDistricts.at(FortressBastionLayout.WEST, FortressBastionLayout.WALL_Z).id());
        assertEquals(12, FutianDistricts.at(FortressBastionLayout.EAST - 1, FortressBastionLayout.WALL_Z).id());
        assertNotNull(FutianDistricts.at(CivicStadiumLayout.HUB_CENTER));

        // Verify CivicStadiumLayout north & south quarantine gate tunnels pass unobstructed all the way onto the pitch!
        for (int z = CivicStadiumLayout.NORTH + 1; z <= CivicStadiumLayout.NORTH + 29; z++) {
            assertTrue(CivicStadiumLayout.isGateTunnelClear(CivicStadiumLayout.CX, 65, z),
                    "North stadium gate tunnel must be unobstructed at z=" + z);
        }
        for (int z = CivicStadiumLayout.SOUTH - 29; z <= CivicStadiumLayout.SOUTH - 1; z++) {
            assertTrue(CivicStadiumLayout.isGateTunnelClear(CivicStadiumLayout.CX, 65, z),
                    "South stadium gate tunnel must be unobstructed at z=" + z);
        }
        // Verify inner pitch threshold is reached cleanly by the enlarged vehicle tunnels!
        assertTrue(CivicStadiumLayout.NORTH + CivicStadiumLayout.TUNNEL_REACH > CivicStadiumLayout.INNER_NORTH_Z
                && CivicStadiumLayout.SOUTH - CivicStadiumLayout.TUNNEL_REACH < CivicStadiumLayout.INNER_SOUTH_Z);

        // Verify blacklight:world default FutianLayout (cityHubs=false) NEVER touches MotherPlazaStructure Lot #3 ([1088..1121) x [960..1037))!
        assertFalse(FutianLayout.columnUsesStadium(false, 1100, 1000),
                "WorldTerrain / blacklight:world must stay clear of MotherPlazaStructure Lot #3");
        assertTrue(FutianLayout.columnUsesStadium(true, 1100, 1000),
                "blacklight:city must generate CivicStadiumLayout");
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
    void strategicHubTransitionsNbtRoundTripAndWireCodecsWorkEndToEnd() {
        assertEquals(StrategicHubSystem.ControlState.INFECTED,
                StrategicHubSystem.evaluateControl(2, 12, StrategicHubSystem.ControlState.MILITARY));
        assertEquals(StrategicHubSystem.ControlState.MILITARY,
                StrategicHubSystem.evaluateControl(10, 2, StrategicHubSystem.ControlState.CONTESTED));
        assertEquals(StrategicHubSystem.ControlState.CONTESTED,
                StrategicHubSystem.evaluateControl(5, 5, StrategicHubSystem.ControlState.MILITARY));

        assertTrue(StrategicHubSystem.theaterSupplyMultiplier(StrategicHubSystem.ControlState.MILITARY)
                > StrategicHubSystem.theaterSupplyMultiplier(StrategicHubSystem.ControlState.INFECTED));
        int fastInterval = StrategicHubSystem.scaledReinforcementInterval(400, StrategicHubSystem.ControlState.MILITARY);
        int baseInterval = StrategicHubSystem.scaledReinforcementInterval(400, StrategicHubSystem.ControlState.CONTESTED);
        int slowInterval = StrategicHubSystem.scaledReinforcementInterval(400, StrategicHubSystem.ControlState.INFECTED);
        assertEquals(0, fastInterval % 20);
        assertEquals(0, baseInterval % 20);
        assertEquals(0, slowInterval % 20);
        assertTrue(fastInterval < baseInterval && baseInterval < slowInterval);

        int lowBreach = StrategicHubSystem.computeBreachInjection(1, 5);
        int highBreach = StrategicHubSystem.computeBreachInjection(5, 50);
        assertTrue(lowBreach >= StrategicHubSystem.MIN_BREACH_RESERVE_INJECT);
        assertEquals(StrategicHubSystem.MAX_BREACH_RESERVE_INJECT, highBreach);

        // NBT save/load round-trip
        var hubs = new StrategicHubSystem();
        hubs.setControl(StrategicHubSystem.Hub.AIRPORT, StrategicHubSystem.ControlState.INFECTED);
        hubs.setControl(StrategicHubSystem.Hub.STADIUM, StrategicHubSystem.ControlState.CONTESTED);
        hubs.setForcedFortressSiege(true, 94);
        CompoundTag saved = hubs.save(new CompoundTag(), null);
        var loaded = StrategicHubSystem.load(saved, null);
        assertEquals(StrategicHubSystem.ControlState.INFECTED, loaded.state(StrategicHubSystem.Hub.AIRPORT));
        assertEquals(StrategicHubSystem.ControlState.CONTESTED, loaded.state(StrategicHubSystem.Hub.STADIUM));
        assertTrue(loaded.isHarborFallbackRequired());
        assertFalse(loaded.isAirportAirliftActive());
        assertTrue(loaded.isFortressUnderMegaSiege());
        assertEquals(94, loaded.fortressSiegeIntensity());

        // TheaterView wire round-trip preserves hubStates cleanly even when visual FX are OFF
        var view = new TheaterView(List.of(), CensusAtlas.EMPTY, List.of(), List.of(), TheaterView.Relief.NONE,
                List.of(), List.of(), List.of(), List.of(2, 1, 2));
        FriendlyByteBuf tvBuf = new FriendlyByteBuf(Unpooled.buffer());
        view.write(tvBuf);
        var decodedView = TheaterView.read(tvBuf);
        assertEquals(2, decodedView.hubControl(0));
        assertEquals(1, decodedView.hubControl(1));
        assertEquals(2, decodedView.hubControl(2));

        // TheaterSkylinePayload wire CODEC round-trip + non-spatial HOTSPOT_HUB_STATE revision isolation
        var dim = ResourceLocation.fromNamespaceAndPath("blacklight", "city");
        var payload = new TheaterSkylinePayload(dim, 4, new int[12],
                List.of(
                        new TheaterSkylinePayload.Hotspot(FortressBastionLayout.CX, 64, FortressBastionLayout.WALL_Z,
                                TheaterSkylinePayload.HOTSPOT_FORTRESS_SIEGE, 92, 430, 1540),
                        new TheaterSkylinePayload.Hotspot(0, 2, 120, TheaterSkylinePayload.HOTSPOT_HUB_STATE, 100, 0, 0)
                ));
        RegistryFriendlyByteBuf skyBuf = new RegistryFriendlyByteBuf(Unpooled.buffer(), null);
        TheaterSkylinePayload.CODEC.encode(skyBuf, payload);
        var decodedSky = TheaterSkylinePayload.CODEC.decode(skyBuf);
        assertEquals(2, decodedSky.hubControlOrdinal(0));
        assertNotNull(decodedSky.fortressSiegeHotspot());
        assertEquals(92, decodedSky.fortressSiegeHotspot().intensity());

        CityMassingData.clearRuntime();
        CityMassingData.applySkylineSnapshot(payload, 100L);
        int revBefore = CityMassingData.frontHotspotsRevision();
        var updatedHubMetaOnly = new TheaterSkylinePayload(dim, 4, new int[12],
                List.of(
                        new TheaterSkylinePayload.Hotspot(FortressBastionLayout.CX, 64, FortressBastionLayout.WALL_Z,
                                TheaterSkylinePayload.HOTSPOT_FORTRESS_SIEGE, 92, 430, 1540),
                        new TheaterSkylinePayload.Hotspot(0, 2, 360, TheaterSkylinePayload.HOTSPOT_HUB_STATE, 100, 0, 0)
                ));
        CityMassingData.applySkylineSnapshot(updatedHubMetaOnly, 140L);
        assertEquals(revBefore, CityMassingData.frontHotspotsRevision(),
                "Changing only non-spatial HOTSPOT_HUB_STATE must never bump frontHotspotsRevision");
        CityMassingData.clearRuntime();
    }

    @Test
    void rebakedMassingContainsAllThreeLandmarksAndMatchesFutianDistrictsWithZeroMismatches() throws Exception {
        var futian = CityMassingData.load("/assets/blacklight/city_lod/futian_massing.bin.gz");
        assertNotNull(futian);
        assertTrue(sampleMaxHeight(futian, 1148, 1388, 1172, 1412) >= 40, "Rebaked massing must include 45m Airport ATC tower");
        assertTrue(sampleMaxHeight(futian, 1096, 968, 1208, 1064) >= 24, "Rebaked massing must include Civic Stadium bowl");
        assertTrue(sampleMaxHeight(futian, FortressBastionLayout.WEST, FortressBastionLayout.NORTH,
                FortressBastionLayout.EAST, FortressBastionLayout.SOUTH) >= 20, "Rebaked massing must include Fortress Bastion towers");

        int mismatches = 0;
        for (int gz = 0; gz < futian.gridD(); gz++) {
            int wz = futian.originZ() + gz * futian.cellSize() + 4;
            for (int gx = 0; gx < futian.gridW(); gx++) {
                int wx = futian.originX() + gx * futian.cellSize() + 4;
                var expected = FutianDistricts.at(wx, wz);
                int bakedId = futian.districtId(gz * futian.gridW() + gx);
                if (expected != null && bakedId != expected.id()) mismatches++;
            }
        }
        assertEquals(0, mismatches, "Rebaked futian_massing.bin.gz must match FutianDistricts.at(...) with 0 mismatches");

        try (var zhIn = getClass().getResourceAsStream("/assets/blacklight/lang/zh_cn.json");
             var enIn = getClass().getResourceAsStream("/assets/blacklight/lang/en_us.json")) {
            var zh = JsonParser.parseReader(new InputStreamReader(zhIn, StandardCharsets.UTF_8)).getAsJsonObject();
            var en = JsonParser.parseReader(new InputStreamReader(enIn, StandardCharsets.UTF_8)).getAsJsonObject();
            assertEquals(zh.keySet(), en.keySet());
            for (String key : new String[]{
                    "desk.blacklight.layer_zoning", "desk.blacklight.layer_risk",
                    "desk.blacklight.layer_recon", "desk.blacklight.layer_hubs",
                    "desk.blacklight.hub_airport", "desk.blacklight.hub_stadium", "desk.blacklight.hub_fortress",
                    "desk.blacklight.recon_radar_summary", "desk.blacklight.hub_summary"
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
