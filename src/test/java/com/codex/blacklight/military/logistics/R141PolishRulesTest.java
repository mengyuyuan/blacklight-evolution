package com.codex.blacklight.military.logistics;

import static org.junit.jupiter.api.Assertions.*;

import com.codex.blacklight.city.CityPowerGridSystem;
import com.codex.blacklight.city.UrbanOutbreakDeepeningSystem;
import com.codex.blacklight.network.LogisticsMapOverlayPayload;
import com.codex.blacklight.network.LogisticsMapOverlayPayload.HordeFrontSnap;
import com.codex.blacklight.network.LogisticsMapOverlayPayload.NodeSnap;
import java.util.List;
import net.minecraft.core.BlockPos;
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
}
