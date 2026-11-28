package com.codex.blacklight.client;

import com.codex.blacklight.city.FutianDistricts;
import com.codex.blacklight.network.CensusAtlas;
import com.codex.blacklight.network.CityFrontView;
import com.codex.blacklight.network.SwarmStatePayload;
import com.codex.blacklight.network.TheaterView;
import java.util.List;
import net.minecraft.core.BlockPos;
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

    @Test
    void contentFittedHudShrinksCompactStripWithoutViolatingSafetyZones() {
        var box = TacticalCombatHud.layout(480, 270, false, false, true, 92);
        assertTrue(box.topAnchor());
        assertEquals(92, box.w());
        assertEquals(16, box.h());
        assertFalse(box.overlaps(480 / 2 - 91, 0, 480 / 2 + 91, 26), "must clear boss bar");
        assertFalse(box.overlaps(480 - 142, 270 - 83, 480, 270), "must clear firearm HUD");

        var desktop = TacticalCombatHud.layout(640, 360, false, true, false, 108);
        assertFalse(desktop.topAnchor());
        assertEquals(108, desktop.w());
        assertFalse(desktop.overlaps(640 / 2 - 120, 360 - 24, 640 / 2 + 91, 360), "must clear offhand and hotbar");

        // Wide desktop (2560x1600@3x = 853x533, leftDockRoom=296): content-fitted width must not be prematurely capped to 194px.
        var wideSwarm = TacticalCombatHud.layout(853, 533, true, false, false, 224, false);
        assertFalse(wideSwarm.topAnchor());
        assertEquals(224, wideSwarm.w());
        assertFalse(wideSwarm.overlaps(853 / 2 - 120, 533 - 24, 853 / 2 + 91, 533));

        // Combined swarm + officer overflow into two rows must stay strictly inside leftDockRoom / topRoom and clear all HUDs.
        var twoRowDesktop = TacticalCombatHud.layout(853, 533, true, true, true, 260, true);
        assertEquals(28, twoRowDesktop.h());
        assertTrue(twoRowDesktop.w() <= 853 / 2 - 130);
        var twoRowCompact = TacticalCombatHud.layout(480, 270, true, true, true, 260, true);
        assertTrue(twoRowCompact.topAnchor());
        assertEquals(26, twoRowCompact.h());
        assertFalse(twoRowCompact.overlaps(480 / 2 - 91, 0, 480 / 2 + 91, 26), "compact two-row must clear boss bar");
    }

    @Test
    void chipPackingWrapsSwarmOnlyOverflowOnStandardDesktopSoNoChipDrops() {
        // 1280x720@2x and 2560x1600@4x give availWidth=190 (innerMax=180 without alert, 176 with alert).
        // English swarm-only chips: [G]Focus (48), [R]Recall (51), [Tab]Squad (56), [;]Hive (42), badge "S1·4" (36).
        int[] swarmOnlyEn = {48, 51, 56, 42};
        var desktop1280 = TacticalCombatHud.packChips(swarmOnlyEn, 36, 180, 0);
        assertTrue(desktop1280.twoRow(), "1280x720@2x EN swarm-only strip must wrap onto two rows instead of dropping [;]Hive");
        assertEquals(2, desktop1280.row1Count());
        assertTrue(desktop1280.row1Width() <= 180, "row 1 must fit inside 180px interior");
        assertTrue(desktop1280.row2Width() <= 180, "row 2 must fit inside 180px interior");

        // Wide 2560x1600@3x (innerMax=286): swarm-only stays single row, while swarm+officer prefers semantic split.
        var wideSwarmOnly = TacticalCombatHud.packChips(swarmOnlyEn, 36, 286, 0);
        assertFalse(wideSwarmOnly.twoRow());
        assertEquals(4, wideSwarmOnly.row1Count());

        int[] swarmPlusOfficer = {48, 51, 56, 42, 48, 48};
        var wideCombined = TacticalCombatHud.packChips(swarmPlusOfficer, 36, 286, 4);
        assertTrue(wideCombined.twoRow());
        assertEquals(4, wideCombined.row1Count(), "wide combined HUD should keep semantic swarm/officer split");
        assertTrue(wideCombined.row1Width() <= 286 && wideCombined.row2Width() <= 286);

        // Extreme 7-chip EN concurrency at 1280x720@2x (innerMax=176): compactChipText shrinks all 7 chips to fit both rows with zero drops.
        String[][] sevenEn = {{"G", "Focus", "0"}, {"R", "Recall", "0"}, {"Tab", "Squad", "0"},
                {";", "Hive", "0"}, {"[", "HQ", "0"}, {"]", "Atlas", "0"}, {"⇧]", "Alert", "1"}};
        int[] compactWidths = new int[sevenEn.length];
        for (int i = 0; i < sevenEn.length; i++) {
            String compact = TacticalCombatHud.compactChipText(sevenEn[i][0], sevenEn[i][1], "1".equals(sevenEn[i][2]));
            assertFalse(compact.isEmpty());
            compactWidths[i] = compact.length() * 6 + 3; // conservative upper bound for default MC font (~5-6px/glyph)
        }
        var sevenPacked = TacticalCombatHud.packChips(compactWidths, 36, 176, 4);
        assertTrue(sevenPacked.twoRow());
        assertTrue(sevenPacked.row1Width() <= 176, "compact row 1 must fit inside 176px interior: " + sevenPacked.row1Width());
        assertTrue(sevenPacked.row2Width() <= 176, "compact row 2 must fit inside 176px interior: " + sevenPacked.row2Width());
        assertEquals("⇧!", TacticalCombatHud.compactChipText("⇧]", "Alert", true));
    }

    @Test
    void swarmOverlayScalesClusterRadiusAndDistanceFadeCleanly() {
        assertEquals(12, SwarmFieldOverlay.clusterRadiusPx(8));
        assertEquals(18, SwarmFieldOverlay.clusterRadiusPx(16));
        assertEquals(24, SwarmFieldOverlay.clusterRadiusPx(32));
        assertEquals(1.0F, SwarmFieldOverlay.distanceFade(20.0, false));
        assertEquals(1.0F, SwarmFieldOverlay.distanceFade(95.0, true));
        assertTrue(SwarmFieldOverlay.distanceFade(62.0, false) > 0.2F && SwarmFieldOverlay.distanceFade(62.0, false) < 0.8F);
        assertEquals(0.0F, SwarmFieldOverlay.distanceFade(95.0, false));
        assertEquals(0x80AABBCC, SwarmFieldOverlay.applyAlpha(0xFFAABBCC, 0.5F));
    }

    @Test
    void wideOverviewFloatingCardClearsFutianMapAndSwitchesToCompactWhenZoomed() {
        var overview = CityAtlasCanvas.floatingCardLayout(17, 70, 446, 149, 174, true);
        assertNotNull(overview);
        assertFalse(overview.compact(), "wide 960x540 overview should tuck full 2x2 card into empty left margin");
        assertTrue(overview.x() + overview.w() < 174, "floating card must stay strictly left of Futian map edge");
        assertTrue(overview.y() >= 70 && overview.y() + overview.h() <= 70 + 149, "floating card must stay inside map plot");

        var zoomed = CityAtlasCanvas.floatingCardLayout(17, 70, 446, 149, 50, true);
        assertNotNull(zoomed);
        assertTrue(zoomed.compact(), "zoomed view should switch to compact 1x4 strip");
        assertEquals(43, zoomed.h(), "compact card includes dedicated 9px district role-bonus sub-line");
        assertTrue(zoomed.y() >= 70 && zoomed.y() + zoomed.h() <= 70 + 149);
    }

    @Test
    void delegatedCommanderOverlayDistinguishesDelegationFromManualAura() {
        var anchor = new BlockPos(670, 64, 820);
        var delegated = new SwarmStatePayload.Member(1, 1, "hold", anchor, -1, "delegate", false, anchor, 6);
        var paused = new SwarmStatePayload.Member(2, 1, "hold", anchor, -1, "delegate", true, anchor, 4);
        var manual = new SwarmStatePayload.Member(3, 1, "hold", anchor, -1, "off", false, null, 4);

        assertTrue(SwarmFieldOverlay.isDelegatedVisual(delegated));
        assertTrue(SwarmFieldOverlay.isDelegatedVisual(paused));
        assertFalse(SwarmFieldOverlay.isDelegatedVisual(manual));
        assertNotEquals(SwarmFieldOverlay.delegationRingColor(true, false), SwarmFieldOverlay.delegationRingColor(false, false));
        assertNotEquals(SwarmFieldOverlay.delegationRingColor(false, true), SwarmFieldOverlay.delegationRingColor(false, false));
    }

    @Test
    void r5_operationsMapBottomBarAndNavTitleNeverOverlapAcrossScales() {
        // 1280x720 @ guiScale=4 -> 320x180 -> width=312, inner=292, sidebar=116, split=168
        var compactMuster = SwarmReservePanel.cityBottomBarLayout(168, true, true);
        assertEquals(23, compactMuster.titleInset(), "Nav arrows (< / >) require 23px side inset so title clears 20px buttons");
        assertTrue(compactMuster.fitW() >= 66 && compactMuster.musterX() >= compactMuster.fitW() + 3);
        assertTrue(compactMuster.musterX() + compactMuster.musterW() <= 168, "Pick composition stays inside map split");
        assertTrue(compactMuster.statusX() >= compactMuster.musterX() + compactMuster.musterW() + 6,
                "Bottom status text must start strictly right of Pick composition");
        assertTrue(compactMuster.statusRoom() < 28, "Compact 320x180 suppresses overlapping footer text instead of colliding");

        // Compact 320x180 without muster_custom (e.g. Army Desk SERVICES/WINGS): footer text fits cleanly right of Fit all
        var compactNoMuster = SwarmReservePanel.cityBottomBarLayout(168, false, true);
        assertTrue(compactNoMuster.statusX() >= compactNoMuster.fitW() + 6);
        assertTrue(compactNoMuster.statusRoom() >= 90, "Footer text has clean room when Pick composition is absent");

        // Standard 1280x720 @ guiScale=2 -> 640x360 -> width=632, inner=612, sidebar=206, split=398
        var desktop = SwarmReservePanel.cityBottomBarLayout(398, true, true);
        assertTrue(desktop.statusX() >= desktop.musterX() + desktop.musterW() + 6,
                "Desktop footer text starts cleanly right of Pick composition");
        assertTrue(desktop.statusRoom() >= 150, "Desktop keeps ample footer status room: " + desktop.statusRoom());

        // Atlas page (no nav arrows) keeps compact 8px title inset
        var atlas = SwarmReservePanel.cityBottomBarLayout(398, false, false);
        assertEquals(8, atlas.titleInset());
    }

    @Test
    void r6_collapsibleMilitaryOobTreeExpandsFoldsAndUsesCrispStatusBadges() {
        var post = new TheaterView.Post(
                java.util.UUID.randomUUID(), true, 0, 12, 12, 102400, 0, 4,
                6, "hold", List.of(), 6, 400, 102400, 1, 0, 0, 0,
                0, 0, 0, false, null, 0, true, "DEFEND_BASE", "HEALTHY", 102400, 4);

        var collapsedRows = FormationCanvas.buildTreeRows(post, java.util.Set.of());
        assertEquals(1, collapsedRows.size(), "Collapsed OOB tree should show only the root corps row");
        assertTrue(collapsedRows.get(0).expandable());
        assertFalse(collapsedRows.get(0).expanded());

        var expandedRoot = FormationCanvas.buildTreeRows(post, java.util.Set.of(FormationCanvas.nodeKey(6, 0)));
        assertTrue(expandedRoot.size() > 1, "Expanding root corps must reveal indented child echelons");
        assertEquals(0, expandedRoot.get(0).depth());
        assertTrue(expandedRoot.get(0).expanded());
        assertEquals(1, expandedRoot.get(1).depth());

        var canvas = new FormationCanvas();
        canvas.bind(post);
        assertTrue(canvas.isExpanded(6, 0), "Binding a Tier 3 post should auto-expand path to home battalion");
        canvas.toggleExpand(6, 0);
        assertFalse(canvas.isExpanded(6, 0), "Toggling an expanded node must fold its subtree");
        canvas.collapseAll();
        assertTrue(canvas.isExpanded(6, 0), "collapseAll keeps root open while folding sub-branches");
        assertFalse(canvas.isExpanded(4, 0));

        var standby = FormationCanvas.vehicleStatusBadge(new com.codex.blacklight.network.FormationBook.Hull(
                1, com.codex.blacklight.network.FormationBook.Type.TANK,
                com.codex.blacklight.network.FormationBook.Station.PAPER, -1, -1, -1, -1, null));
        var live = FormationCanvas.vehicleStatusBadge(new com.codex.blacklight.network.FormationBook.Hull(
                2, com.codex.blacklight.network.FormationBook.Type.TANK,
                com.codex.blacklight.network.FormationBook.Station.FIELD, 100, 100, 40, 4, java.util.UUID.randomUUID()));
        var dmg = FormationCanvas.vehicleStatusBadge(new com.codex.blacklight.network.FormationBook.Hull(
                3, com.codex.blacklight.network.FormationBook.Type.APC,
                com.codex.blacklight.network.FormationBook.Station.FIELD, 60, 100, 20, 3, java.util.UUID.randomUUID()));
        var lost = FormationCanvas.vehicleStatusBadge(new com.codex.blacklight.network.FormationBook.Hull(
                4, com.codex.blacklight.network.FormationBook.Type.AA,
                com.codex.blacklight.network.FormationBook.Station.LOST, -1, -1, -1, -1, null));
        var lostZeroHp = FormationCanvas.vehicleStatusBadge(new com.codex.blacklight.network.FormationBook.Hull(
                5, com.codex.blacklight.network.FormationBook.Type.SPG,
                com.codex.blacklight.network.FormationBook.Station.LOST, 0, 100, 0, 0, null));

        assertEquals("hull_tag_standby", standby.langKey());
        assertEquals("hull_tag_live", live.langKey());
        assertEquals("hull_tag_dmg_medium", dmg.langKey());
        assertEquals("hull_tag_lost", lost.langKey(), "Server-truth destroyed hull (Station.LOST, hp=-1) must show LOST badge, never STBY");
        assertEquals("hull_tag_lost", lostZeroHp.langKey());
        assertEquals("hull_tag_standby", FormationCanvas.vehicleStatusBadge(null).langKey());
    }
}
