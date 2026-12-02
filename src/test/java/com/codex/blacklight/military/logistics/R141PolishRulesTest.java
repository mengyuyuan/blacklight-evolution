package com.codex.blacklight.military.logistics;

import static org.junit.jupiter.api.Assertions.*;

import com.codex.blacklight.city.CityPowerGridSystem;
import com.codex.blacklight.city.CivicStadiumLayout;
import com.codex.blacklight.city.UrbanOutbreakDeepeningSystem;
import com.codex.blacklight.military.MilitaryRtsServer;
import com.codex.blacklight.network.LogisticsMapOverlayPayload;
import com.codex.blacklight.network.LogisticsMapOverlayPayload.HordeFrontSnap;
import com.codex.blacklight.network.LogisticsMapOverlayPayload.NodeSnap;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

final class R141PolishRulesTest {

    @Test
    void multiLightCodePackingPreservesAllTenKindsAndSixDirections() {
        for (int kind = 0; kind < CityPowerGridSystem.LAMP_KIND_COUNT; kind++) {
            for (int meta = 0; meta < 6; meta++) {
                int code = CityPowerGridSystem.encodeLampCode(kind, meta);
                assertEquals(kind, CityPowerGridSystem.decodeLampKind(code), "kind roundtrip for " + kind);
                assertEquals(meta, CityPowerGridSystem.decodeLampMeta(code), "meta roundtrip for " + meta);
            }
        }
    }

    @Test
    void verticalStepComputationHonorsThresholdAndDirection() {
        assertEquals(70, UrbanOutbreakDeepeningSystem.computeNextVerticalStepY(70, 72));
        assertEquals(70, UrbanOutbreakDeepeningSystem.computeNextVerticalStepY(70, 68));
        assertEquals(75, UrbanOutbreakDeepeningSystem.computeNextVerticalStepY(70, 86));
        assertEquals(74, UrbanOutbreakDeepeningSystem.computeNextVerticalStepY(70, 74));
        assertEquals(65, UrbanOutbreakDeepeningSystem.computeNextVerticalStepY(70, 42));
    }

    @Test
    void logisticsOverlayPayloadComputesSummariesAndDefensivelyCopiesArrays() {
        int[] danger = {10, 65, 0, 30, 80, 20, 5};
        byte[] power = {0, 1, 2, 2, 0, 0, 2, 0, 1, 0};
        byte[] integ = {100, 60, 10, 5, 95, 90, 15, 100, 55, 100};
        var payload = new LogisticsMapOverlayPayload(
                ResourceLocation.fromNamespaceAndPath("blacklight", "city"),
                List.of(new NodeSnap("stadium_hq", new BlockPos(680, 64, 560), 0, true, false, 78, 1400, 100)),
                List.of(),
                danger, power, integ,
                List.of(new HordeFrontSnap(new BlockPos(800, 64, 600), 14, 6),
                        new HordeFrontSnap(new BlockPos(900, 64, 700), 10, 2)),
                12, 4, 1, 3, 2, 5, 1, 4);

        // Mutating caller arrays must not mutate payload snapshot
        danger[1] = 0;
        power[2] = 0;

        assertEquals(65, payload.corridorDangerAt(1));
        assertEquals(0, payload.corridorDangerAt(-1));
        assertEquals(0, payload.corridorDangerAt(99));
        assertEquals(2, payload.districtPowerState(3));
        assertEquals(10, payload.districtIntegrityPct(3));
        assertEquals(3, payload.blackoutDistrictCount());
        assertEquals(32, payload.totalMacroLiving());
        assertNotNull(payload.findNode("stadium_hq"));
        assertNull(payload.findNode("unknown"));
    }

    @Test
    void nodeDisplayNameTranslatesAllKnownHubsAndDynamicSitesWithoutLeakingRawIds() {
        for (String id : List.of(
                TheaterOrdnanceLedger.NODE_AIRPORT_MAIN,
                TheaterOrdnanceLedger.NODE_HARBOR_AIRFIELD,
                TheaterOrdnanceLedger.NODE_CVN78_CARRIER,
                TheaterOrdnanceLedger.NODE_DDG79_DESTROYER,
                TheaterOrdnanceLedger.NODE_STADIUM_HQ,
                TheaterOrdnanceLedger.NODE_FORTRESS_BASTION)) {
            var comp = TheaterOrdnanceLedger.nodeDisplayName(id);
            assertInstanceOf(TranslatableContents.class, comp.getContents(), "Hub " + id + " must localize");
            assertEquals("node.blacklight." + id, ((TranslatableContents) comp.getContents()).getKey());
        }
        var pad = TheaterOrdnanceLedger.nodeDisplayName("eng_helipad_1160_990");
        assertInstanceOf(TranslatableContents.class, pad.getContents());
        assertEquals("node.blacklight.forward_helipad", ((TranslatableContents) pad.getContents()).getKey());

        var dep = TheaterOrdnanceLedger.nodeDisplayName("eng_depot_680_540");
        assertInstanceOf(TranslatableContents.class, dep.getContents());
        assertEquals("node.blacklight.forward_depot", ((TranslatableContents) dep.getContents()).getKey());

        var blank = TheaterOrdnanceLedger.nodeDisplayName("");
        assertInstanceOf(TranslatableContents.class, blank.getContents());
        assertEquals("node.blacklight.unknown", ((TranslatableContents) blank.getContents()).getKey());
    }

    @Test
    void futianStreetVehicleGuardRejectsStadiumRoofRimAndSkyscraperRoofs() {
        // Stadium pitch & wide N/S gate tunnels at Y=64 are safe; roof canopy (Y=86..108) & walled corner plazas are rejected
        assertTrue(MilitaryRtsServer.isInsideStadiumDriveableFloor(CivicStadiumLayout.CX, CivicStadiumLayout.CZ));
        assertTrue(MilitaryRtsServer.isInsideStadiumDriveableFloor(CivicStadiumLayout.NORTH_GATE.getX(), CivicStadiumLayout.NORTH_GATE.getZ()));
        assertFalse(MilitaryRtsServer.isInsideStadiumDriveableFloor(CivicStadiumLayout.CX + 12, CivicStadiumLayout.NORTH + 6),
                "Walled NE exterior stadium plaza corner must not be treated as driveable floor");
        assertTrue(MilitaryRtsServer.isSafeFutianStreetY(CivicStadiumLayout.CX, 64, CivicStadiumLayout.CZ));
        assertTrue(MilitaryRtsServer.isSafeFutianStreetY(CivicStadiumLayout.SOUTH_GATE.getX(), 64, CivicStadiumLayout.SOUTH_GATE.getZ()));
        assertFalse(MilitaryRtsServer.isSafeFutianStreetY(CivicStadiumLayout.CX + 60, 86, CivicStadiumLayout.CZ + 40));
        assertFalse(MilitaryRtsServer.isSafeFutianStreetY(CivicStadiumLayout.CX, 108, CivicStadiumLayout.SOUTH - 10));
        // City avenues (Y=63..67) are safe; Checkpoint gantry roof (Y=71), low-rise roofs (Y=70), skyscrapers (Y=88) & abyss (Y=40) are rejected
        assertTrue(MilitaryRtsServer.isSafeFutianStreetY(680, 64, 560));
        assertTrue(MilitaryRtsServer.isSafeFutianStreetY(680, 66, 560));
        assertFalse(MilitaryRtsServer.isSafeFutianStreetY(CivicStadiumLayout.CX, 71, CivicStadiumLayout.SOUTH + 2));
        assertFalse(MilitaryRtsServer.isSafeFutianStreetY(680, 70, 560));
        assertFalse(MilitaryRtsServer.isSafeFutianStreetY(680, 88, 560));
        assertFalse(MilitaryRtsServer.isSafeFutianStreetY(680, 40, 560));
    }

    @Test
    void compactMapLabelPlacerAvoidsHubPinsAndSiblingHordePills() {
        List<int[]> occupied = new ArrayList<>();
        // Hub pin + 20x4 ammo bar sits right at (120..144, 96..114), directly east of horde anchor (118, 102)
        int[] hubRect = {120, 96, 144, 114};
        occupied.add(hubRect);

        int[] first = LogisticsConvoyRules.placeCompactMapLabel(118, 102, 18, 10, 10, 20, 300, 240, occupied);
        assertEquals(0, overlapArea(first, hubRect), "Horde count pill must not overlap adjacent hub pin/bar");
        occupied.add(first);

        int[] second = LogisticsConvoyRules.placeCompactMapLabel(118, 102, 18, 10, 10, 20, 300, 240, occupied);
        assertEquals(0, overlapArea(second, hubRect), "Second pill must not overlap hub");
        assertEquals(0, overlapArea(second, first), "Second pill must not overlap first pill");
    }

    private static int overlapArea(int[] a, int[] b) {
        int ow = Math.min(a[2], b[2]) - Math.max(a[0], b[0]);
        int oh = Math.min(a[3], b[3]) - Math.max(a[1], b[1]);
        return (ow > 0 && oh > 0) ? ow * oh : 0;
    }
}
