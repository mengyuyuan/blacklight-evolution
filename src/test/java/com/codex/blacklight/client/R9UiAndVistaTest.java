package com.codex.blacklight.client;

import com.codex.blacklight.city.FutianDistricts;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class R9UiAndVistaTest {
    @Test
    void futianDistrictsCoverSouthHarborAndAirfieldWithoutGridFallback() {
        var harbor = FutianDistricts.at(440, 1515);
        assertNotNull(harbor, "South Harbor CVN-78 coordinates must resolve to a named Futian district");
        assertEquals(11, harbor.id());

        var airfield = FutianDistricts.at(1040, 1520);
        assertNotNull(airfield, "South Airfield coordinates must resolve to a named Futian district");
        assertEquals(12, airfield.id());

        assertNull(FutianDistricts.at(-500, -500), "Coordinates well outside Futian must still return null");
    }

    @Test
    void distantMassingCoversUnloadedAndCornerChunksWithoutOverlapInsideRenderRing() {
        // Interior & exact-perimeter loaded chunk inside renderDist=8 -> covered by real terrain
        assertTrue(CityMassingRenderer.isCellCoveredByRealChunks(true, 12, 12, 10, 10, 8));
        assertTrue(CityMassingRenderer.isCellCoveredByRealChunks(true, 18, 10, 10, 10, 8),
                "Loaded cardinal perimeter chunk at exact distance renderDist must be masked out");
        // Diagonal boundary inside maxDist==renderDist*16 (dcx=12, dcz=11 -> hypot=16.28 <= 16.4) -> covered so empty skyline caches cleanly at 0 quads
        assertTrue(CityMassingRenderer.isCellCoveredByRealChunks(true, 22, 21, 10, 10, 16));
        // Unloaded chunk -> NOT covered (massing fills void immediately!)
        assertFalse(CityMassingRenderer.isCellCoveredByRealChunks(false, 12, 12, 10, 10, 8));
        // Square cache diagonal corner (dx=7, dz=7 -> dist=9.9 > renderDist=8.4) -> NOT covered (eliminates corner void!)
        assertFalse(CityMassingRenderer.isCellCoveredByRealChunks(true, 17, 17, 10, 10, 8));
        // Distant band guard: maxDist <= renderDist*16 has no beyond-render-distance skyline band (0 quads, clean cache)
        assertFalse(CityMassingRenderer.hasBeyondRenderDistanceBand(16, 256));
        assertTrue(CityMassingRenderer.hasBeyondRenderDistanceBand(8, 256));
        assertTrue(CityMassingRenderer.hasBeyondRenderDistanceBand(16, 960));
    }

    @Test
    void musterSlidersRespectBudgetCapAndPresetConservation() {
        // Budget cap prevents exceeding ready reserve
        assertEquals(600, MusterScreen.clampSliderValue(1500, 1400, 2000));
        assertEquals(0, MusterScreen.clampSliderValue(300, 2000, 2000));
        assertEquals(0, MusterScreen.clampSliderValue(-50, 100, 2000));

        // Reserve budget resolver: 0 ready -> 0, large reserve > 2000 -> uncapped up to 1M
        var emptyHorde = new com.codex.blacklight.network.SwarmCampaignStatePayload.Horde(
                0, 0, 0, 0, 0L, null, null, net.minecraft.core.BlockPos.ZERO, 32, -1, 0, "overwhelm");
        var largeHorde = new com.codex.blacklight.network.SwarmCampaignStatePayload.Horde(
                12000, 0, 0, 0, 0L, null, null, net.minecraft.core.BlockPos.ZERO, 32, -1, 0, "overwhelm");
        assertEquals(0, MusterScreen.computeMaxBudget(emptyHorde));
        assertEquals(12000, MusterScreen.computeMaxBudget(largeHorde));
        assertEquals(200, MusterScreen.computeMaxBudget(null));

        // Unified [0..budget] ratio mapping: cursor at 50% of track sets 50% of budget (1000) when maxSlot=1200, clamped cleanly at maxSlot
        assertEquals(0, MusterScreen.sliderCountFromRatio(0.0, 1200, 2000));
        assertEquals(1000, MusterScreen.sliderCountFromRatio(0.5, 1200, 2000));
        assertEquals(1200, MusterScreen.sliderCountFromRatio(0.8, 1200, 2000));
        assertEquals(1200, MusterScreen.sliderCountFromRatio(1.0, 1200, 2000));

        // Responsive layout keeps Back/Send buttons cleanly on-screen even at 320x180
        var compact = MusterScreen.computeLayout(320, 180);
        assertTrue(compact.footerY() + 16 <= 180, "320x180 footer buttons must stay on-screen: footerY=" + compact.footerY());
        assertTrue(compact.rowsTop() + 5 * compact.rowStep() <= compact.footerY() - 2, "5 slider rows must clear footer bar");

        for (var preset : MusterScreen.Preset.values()) {
            int[] counts = MusterScreen.computePresetCounts(preset, 2000);
            int sum = 0;
            for (int c : counts) {
                assertTrue(c >= 0);
                sum += c;
            }
            assertEquals(2000, sum, "Preset " + preset + " must conserve total budget exactly");
        }
    }

    @Test
    void wheelLabelsAndPlainDescriptionsExistInBothLanguagesAndNeverOverlap() throws Exception {
        var zh = loadLang("/assets/blacklight/lang/zh_cn.json");
        var en = loadLang("/assets/blacklight/lang/en_us.json");
        assertEquals(zh.keySet(), en.keySet(), "zh_cn.json and en_us.json must have 0 key drift");

        for (var list : java.util.List.of(SwarmWheelScreen.SWARM_SLOTS, SwarmWheelScreen.OFFICER_SLOTS)) {
            for (var slot : list) {
                assertTrue(zh.has(slot.langKey()) && !zh.get(slot.langKey()).getAsString().isBlank(), "Missing zh label: " + slot.langKey());
                assertTrue(en.has(slot.langKey()) && !en.get(slot.langKey()).getAsString().isBlank(), "Missing en label: " + slot.langKey());
                assertTrue(zh.has(slot.descKey()) && !zh.get(slot.descKey()).getAsString().isBlank(), "Missing zh desc: " + slot.descKey());
                assertTrue(en.has(slot.descKey()) && !en.get(slot.descKey()).getAsString().isBlank(), "Missing en desc: " + slot.descKey());
            }
        }
        // Required R9 Air Force & Muster slider keys
        for (String key : new String[]{
                "desk.blacklight.preset.clear", "desk.blacklight.draft_slider_hint",
                "desk.blacklight.air_fighter", "desk.blacklight.air_attacker",
                "desk.blacklight.airfield_schematic", "desk.blacklight.airfield_runway",
                "desk.blacklight.airfield_pads", "desk.blacklight.airfield_ready",
                "desk.blacklight.airfield_sortie", "desk.blacklight.airfield_open",
                "desk.blacklight.airfield_count"
        }) {
            assertTrue(zh.has(key), "Missing zh key: " + key);
            assertTrue(en.has(key), "Missing en key: " + key);
        }

        // Description banner stays anchored right below wheel rim (zero hover jump, clears hotbar on desktop!)
        int[][] viewports = {{320, 180}, {480, 270}, {640, 360}, {853, 533}};
        for (int[] vp : viewports) {
            int w = vp[0], h = vp[1];
            int cy = h / 2;
            float outer = Math.min(126, Math.min(w * 0.34F, h * 0.32F));
            int belowRim = cy + (int) Math.ceil(outer) + 6;
            int descY = SwarmWheelScreen.descriptionBannerY(cy, outer, h);
            assertTrue(descY >= cy + (int) Math.ceil(outer) + 2, "Banner must clear wheel rim at " + w + "x" + h);
            assertTrue(descY <= belowRim, "Banner must stay anchored directly below wheel rim without jumping down over hotbar at " + w + "x" + h);
            assertTrue(descY + 16 <= h - 2, "Banner must stay inside bottom viewport edge at " + w + "x" + h);
            if (h >= 360) {
                assertTrue(descY + 16 <= h - 22, "Desktop description banner must completely clear vanilla hotbar at " + w + "x" + h);
            }
        }
    }

    @Test
    void r9NavalAndAirfieldBlueprintTexturesAreValid() throws Exception {
        assertTextureValid("/assets/blacklight/textures/gui/fleet_elevations.png", 320, 128, 2, 1500);
        assertTextureValid("/assets/blacklight/textures/gui/hull_survey_plans.png", 512, 256, 2, 4000);
        assertTextureValid("/assets/blacklight/textures/gui/airfield_elevations.png", 320, 128, 2, 1500);

        // Classic RTS continuous green -> yellow -> orange -> red damage ramp + charred dark LOST hull distinction
        int c100 = FormationCanvas.rtsHealthColor(1.0F);
        int c70 = FormationCanvas.rtsHealthColor(0.70F);
        int c45 = FormationCanvas.rtsHealthColor(0.45F);
        int c15 = FormationCanvas.rtsHealthColor(0.15F);
        assertNotEquals(c100, c70, "70% damaged hull must visibly shift yellow-green from 100% full HP");
        assertTrue(((c70 >> 16) & 255) > ((c100 >> 16) & 255), "Red channel rises smoothly toward yellow as HP drops");
        assertTrue(((c15 >> 16) & 255) > ((c15 >> 8) & 255) + 100, "15% critical HP must read vivid danger red");
        assertTrue(((c45 >> 16) & 255) > 220 && ((c45 >> 8) & 255) > 160, "45% HP must read amber-yellow");
        var lostHull = new com.codex.blacklight.network.FormationBook.Hull(
                5, com.codex.blacklight.network.FormationBook.Type.TANK,
                com.codex.blacklight.network.FormationBook.Station.LOST, 0, 100, 0, 0, null);
        int lostCol = FormationCanvas.hullColor(lostHull);
        assertTrue(((lostCol >> 16) & 255) < ((c15 >> 16) & 255) - 60,
                "Destroyed LOST wreck must be darker charred crimson than a live 15% critical hull");
    }

    @Test
    void patchouliAndStandaloneFieldManualContainMatchedR9CommandGuides() throws Exception {
        String[] slugs = {"swarm_rts", "horde_muster", "joint_hq", "navy_airforce", "crisis_society", "theater_visuals"};
        for (String lang : new String[]{"zh_cn", "en_us"}) {
            var cat = loadLang("/assets/blacklight/patchouli_books/survival_manual/" + lang + "/categories/command.json");
            assertEquals(6, cat.get("sortnum").getAsInt());
            assertFalse(cat.get("name").getAsString().isBlank());
            for (String slug : slugs) {
                var entry = loadLang("/assets/blacklight/patchouli_books/survival_manual/" + lang + "/entries/" + slug + ".json");
                assertEquals("blacklight:command", entry.get("category").getAsString());
                var pages = entry.getAsJsonArray("pages");
                assertTrue(pages.size() >= 3, "Entry " + lang + "/" + slug + " needs full multi-page guide");
                for (var pg : pages) {
                    String body = pg.getAsJsonObject().get("text").getAsString();
                    assertFalse(body.contains("  "), "Manual page must not have stripped keybind double-spaces: " + lang + "/" + slug);
                }
                if ("swarm_rts".equals(slug) || "joint_hq".equals(slug)) {
                    String p0 = pages.get(0).getAsJsonObject().get("text").getAsString();
                    assertTrue(p0.contains("~ (`)"), "Command wheel keybind ~ (`) must be preserved in " + lang + "/" + slug);
                }
            }
            try (var in = R9UiAndVistaTest.class.getResourceAsStream("/assets/blacklight/field_manual/" + lang + ".json")) {
                assertNotNull(in, "Missing field_manual/" + lang + ".json");
                var arr = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonArray();
                assertTrue(arr.size() >= 7, "Standalone field_manual/" + lang + " must include the 7th command chapter");
                var last = arr.get(arr.size() - 1).getAsJsonObject();
                assertEquals(cat.get("name").getAsString(), last.get("title").getAsString());
                assertTrue(last.getAsJsonArray("pages").size() >= 18);
            }
        }
    }

    private static com.google.gson.JsonObject loadLang(String resource) throws Exception {
        try (var in = R9UiAndVistaTest.class.getResourceAsStream(resource)) {
            assertNotNull(in, "Missing lang file: " + resource);
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static void assertTextureValid(String path, int w, int h, int rows, int minOpaquePerRow) throws Exception {
        try (var in = R9UiAndVistaTest.class.getResourceAsStream(path)) {
            assertNotNull(in, "Missing texture: " + path);
            var img = ImageIO.read(in);
            assertNotNull(img, "Unreadable texture: " + path);
            assertEquals(w, img.getWidth(), path + " width");
            assertEquals(h, img.getHeight(), path + " height");
            int rh = h / rows;
            for (int r = 0; r < rows; r++) {
                int opaque = 0;
                for (int y = r * rh; y < (r + 1) * rh; y++) {
                    for (int x = 0; x < w; x++) {
                        if (((img.getRGB(x, y) >>> 24) & 0xFF) > 180) opaque++;
                    }
                }
                assertTrue(opaque >= minOpaquePerRow, path + " row " + r + " opaque pixels=" + opaque);
            }
        }
    }
}
