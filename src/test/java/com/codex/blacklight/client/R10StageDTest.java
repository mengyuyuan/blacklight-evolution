package com.codex.blacklight.client;

import com.codex.blacklight.city.FortressBastionLayout;
import com.codex.blacklight.config.BattlefieldVisualConfig;
import com.codex.blacklight.config.BattlefieldVisualConfig.QualityPreset;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * R10 Stage D headless verification:
 * 1) Mega-Siege quality presets scale monotonically from OFF=0 to CINEMATIC=20,000 silhouettes.
 * 2) MegaSiegeSimulation populates 20,000 flat-array silhouettes across a >240m-wide 3-sided front,
 *    builds climbing wall-foot body pyramids up to y > 71, carves cyclic artillery blast craters,
 *    enforces the <48m inner melee entity exclusion radius, and clears cleanly with zero state leak.
 * 3) MegaSiegeHordeRenderer starts released and cleanly frees GPU resources on OFF.
 * 4) Both Patchouli survival_manual and standalone field_manual Chapter 7 contain all 8 matched
 *    entries / 24 pages in zh_cn & en_us with ~ (`) keybinds intact and 0 i18n key drift.
 */
final class R10StageDTest {

    @Test
    void megaSiegePresetsAndSimulationScaleToTwentyThousandAndClearCleanly() {
        assertEquals(0, BattlefieldVisualConfig.megaSiegeCapFor(QualityPreset.OFF));
        assertEquals(0, BattlefieldVisualConfig.megaSiegeCapFor(QualityPreset.MINIMAL));
        assertEquals(3500, BattlefieldVisualConfig.megaSiegeCapFor(QualityPreset.BALANCED));
        assertEquals(10000, BattlefieldVisualConfig.megaSiegeCapFor(QualityPreset.HIGH));
        assertEquals(20000, BattlefieldVisualConfig.megaSiegeCapFor(QualityPreset.CINEMATIC));

        MegaSiegeSimulation.populate(20000, FortressBastionLayout.CX, FortressBastionLayout.WALL_Z, 96);
        assertEquals(20000, MegaSiegeSimulation.activeCount());
        MegaSiegeSimulation.step(120.0F);

        float minX = Float.POSITIVE_INFINITY, maxX = Float.NEGATIVE_INFINITY;
        float maxY = Float.NEGATIVE_INFINITY;
        float[] xs = MegaSiegeSimulation.posX();
        float[] ys = MegaSiegeSimulation.posY();
        float[] zs = MegaSiegeSimulation.posZ();
        for (int i = 0; i < MegaSiegeSimulation.activeCount(); i++) {
            assertTrue(Float.isFinite(xs[i]) && Float.isFinite(ys[i]) && Float.isFinite(zs[i]));
            minX = Math.min(minX, xs[i]);
            maxX = Math.max(maxX, xs[i]);
            maxY = Math.max(maxY, ys[i]);
        }
        assertTrue(maxX - minX >= 240.0F, "3-sided tsunami front width must exceed 240m: " + (maxX - minX));
        assertTrue(maxY >= 71.0F, "Wall-foot climbing body pyramids must rise near parapet height: " + maxY);
        assertTrue(MegaSiegeSimulation.bodyPyramidHeight(FortressBastionLayout.CX - 14, FortressBastionLayout.WALL_Z - 9.5,
                FortressBastionLayout.CX, FortressBastionLayout.WALL_Z) > 71.5F);
        assertEquals(64.0F, MegaSiegeSimulation.bodyPyramidHeight(FortressBastionLayout.CX - 14, FortressBastionLayout.WALL_Z - 4.5,
                FortressBastionLayout.CX, FortressBastionLayout.WALL_Z), 0.01F,
                "Body pyramid must pile against north exterior bastion face (z=1558.8) and never embed inside solid z=1559..1568 concrete");
        assertTrue(MegaSiegeSimulation.craterShockFactor(0, 1.0F) > 0.5F);

        // Strict < 48m inner melee entity exclusion
        assertTrue(MegaSiegeSimulation.isExcludedNearCamera(40.0 * 40.0));
        assertFalse(MegaSiegeSimulation.isExcludedNearCamera(52.0 * 52.0));

        // Zero-leak OFF clear & renderer state check
        MegaSiegeSimulation.clear();
        MegaSiegeHordeRenderer.releaseGpuResources();
        assertEquals(0, MegaSiegeSimulation.activeCount());
        assertFalse(MegaSiegeHordeRenderer.hasAllocatedBuffer());
    }

    @Test
    void patchouliAndStandaloneManualExpandChapterSevenToEightEntriesAndTwentyFourPages() throws Exception {
        String[] slugs = {
                "swarm_rts", "horde_muster", "joint_hq", "navy_airforce",
                "crisis_society", "theater_visuals", "strategic_hubs", "fortress_mega_siege"
        };
        for (String lang : new String[]{"zh_cn", "en_us"}) {
            int totalPatchouliPages = 0;
            for (String slug : slugs) {
                try (var in = getClass().getResourceAsStream(
                        "/assets/blacklight/patchouli_books/survival_manual/" + lang + "/entries/" + slug + ".json")) {
                    assertNotNull(in, "Missing Patchouli entry: " + lang + "/" + slug);
                    var obj = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
                    assertEquals("blacklight:command", obj.get("category").getAsString());
                    var pages = obj.getAsJsonArray("pages");
                    assertEquals(3, pages.size(), "Entry " + lang + "/" + slug + " must have 3 pages");
                    totalPatchouliPages += pages.size();
                    for (var p : pages) {
                        String body = p.getAsJsonObject().get("text").getAsString();
                        assertFalse(body.isBlank());
                        assertFalse(body.contains("  "), "No stripped double spaces in " + lang + "/" + slug);
                    }
                    if ("swarm_rts".equals(slug) || "joint_hq".equals(slug)) {
                        assertTrue(pages.get(0).getAsJsonObject().get("text").getAsString().contains("~ (`)"));
                    }
                    if ("strategic_hubs".equals(slug)) {
                        String page2 = pages.get(1).getAsJsonObject().get("text").getAsString();
                        assertTrue(page2.contains("zh_cn".equals(lang) ? "右上角" : "top-right bar"),
                                "strategic_hubs page 2 must accurately reference top-right Atlas layer bar");
                    }
                }
            }
            assertEquals(24, totalPatchouliPages);

            try (var in = getClass().getResourceAsStream("/assets/blacklight/field_manual/" + lang + ".json")) {
                assertNotNull(in);
                var chapters = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonArray();
                var ch7 = chapters.get(chapters.size() - 1).getAsJsonObject();
                assertTrue(ch7.getAsJsonArray("pages").size() >= 24,
                        "Standalone field_manual/" + lang + " Chapter 7 must preserve >= 24 pages");
            }
        }

        // Verify Stage D i18n zero key drift
        try (var zhIn = getClass().getResourceAsStream("/assets/blacklight/lang/zh_cn.json");
             var enIn = getClass().getResourceAsStream("/assets/blacklight/lang/en_us.json")) {
            var zh = JsonParser.parseReader(new InputStreamReader(zhIn, StandardCharsets.UTF_8)).getAsJsonObject();
            var en = JsonParser.parseReader(new InputStreamReader(enIn, StandardCharsets.UTF_8)).getAsJsonObject();
            assertEquals(zh.keySet(), en.keySet());
            assertTrue(zh.has("screen.blacklight.visuals.mega_siege"));
            assertTrue(zh.has("screen.blacklight.visuals.mega_siege_cap"));
        }
    }
}
