package com.codex.blacklight.client;

import com.codex.blacklight.city.FutianDistricts;
import com.codex.blacklight.network.CensusAtlas;
import com.codex.blacklight.network.CityFrontView;
import com.codex.blacklight.network.TheaterView;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class TacticalHudLayoutTest {
    @Test
    void combatStripClearsHotbarAndCoreHudsAcrossThreeResolutions() {
        int[][] viewports = {
                {480, 270}, // 960x540 @ scale 2
                {320, 180}, // 960x540 @ scale 3
                {640, 360}, // 1280x720 @ scale 2
                {426, 240}, // 1280x720 @ scale 3
                {853, 533}, // 2560x1600 @ scale 3
                {640, 400}  // 2560x1600 @ scale 4
        };
        for (int[] vp : viewports) {
            int w = vp[0], h = vp[1];
            int hotbarL = w / 2 - 91, hotbarR = w / 2 + 91, hotbarT = h - 22;
            int offhandL = w / 2 - 120, offhandR = w / 2 - 98, offhandT = h - 24;
            int bossL = w / 2 - 91, bossR = w / 2 + 91, bossB = 26;
            int firearmL = w - 142, firearmT = h - 83;
            int lockT = h - 112, lockB = h - 96;
            for (boolean swarm : new boolean[]{false, true}) {
                for (boolean officer : new boolean[]{false, true}) {
                    if (!swarm && !officer) continue;
                    var box = TacticalCombatHud.layout(w, h, swarm, officer, true);
                    assertTrue(box.x() >= 0 && box.y() >= 0, "on-screen origin for " + w + "x" + h);
                    assertTrue(box.x() + box.w() <= w && box.y() + box.h() <= h, "fits inside " + w + "x" + h);
                    assertFalse(box.overlaps(hotbarL, hotbarT, hotbarR, h), "must not overlap hotbar at " + w + "x" + h);
                    assertFalse(box.overlaps(offhandL, offhandT, offhandR, h), "must not overlap offhand slot at " + w + "x" + h);
                    assertFalse(box.overlaps(bossL, 0, bossR, bossB), "must not overlap boss bar at " + w + "x" + h);
                    assertFalse(box.overlaps(firearmL, firearmT, w, h), "must not overlap firearm/zone HUD at " + w + "x" + h);
                    assertFalse(box.overlaps(4, lockT, 194, lockB), "must not overlap target lock plate at " + w + "x" + h);
                }
            }
        }
    }

    @Test
    void armyDeskMapViewportExceedsSeventyPercentOnDesktop() {
        assertTrue(SwarmReservePanel.armyViewportShare(640) >= 0.70, "1280x720@2x viewport >= 70%");
        assertTrue(SwarmReservePanel.armyViewportShare(853) >= 0.70, "2560x1600@3x viewport >= 70%");
        assertTrue(SwarmReservePanel.armySidebarWidth(460) >= 115, "compact sidebar stays readable");
    }

    @Test
    void futianDistrictSummaryAggregatesCellsIntoFourTileCard() {
        var civic = FutianDistricts.byId(1);
        assertNotNull(civic);
        int cx = Math.floorDiv(civic.hubX(), 256);
        int cz = Math.floorDiv(civic.hubZ(), 256);
        var cell = new CensusAtlas.Cell(cx, cz, 800L, 12, 16, 42, 7, 12, 2, 1, 2, 4, 2, 3, false, 2, 750L, 6, 3, 30,
                new CensusAtlas.Daily(6000, List.of(10, 10, 5, 5, 4, 4, 2, 2)), new CensusAtlas.Contact(800L, 12));
        var atlas = new CensusAtlas(1000L, true, false, List.of(cell), List.of(), CensusAtlas.Lens.ARMY);
        var view = new CityFrontView(List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                CityFrontView.Briefing.NONE, List.of(),
                new TheaterView(List.of(), atlas, List.of(), List.of(), TheaterView.Relief.NONE));
        var summary = CityAtlasCanvas.summarizeDistrict(view, civic.id());
        assertTrue(summary.observed());
        assertEquals(42, summary.residents());
        assertEquals(6, summary.hungry());
        assertEquals(30, summary.rations());
        assertEquals(7, summary.infected());
        assertEquals(2, summary.maxZone());
        assertEquals(10L, summary.freshestAgeSec());
    }
}
