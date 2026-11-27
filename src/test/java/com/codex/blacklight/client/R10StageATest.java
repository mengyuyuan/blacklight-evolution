package com.codex.blacklight.client;

import com.codex.blacklight.network.FormationBook;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class R10StageATest {
    @Test
    void fiveTierDamageBadgesMatchExactThresholdsAndUnifiedSemantics() {
        assertEquals("hull_tag_live", FormationCanvas.damageStatusBadge(100, 100, false).langKey());
        assertEquals("hull_tag_dmg_light", FormationCanvas.damageStatusBadge(85, 100, false).langKey());
        assertEquals("hull_tag_dmg_light", FormationCanvas.damageStatusBadge(65, 100, false).langKey());
        assertEquals("hull_tag_dmg_medium", FormationCanvas.damageStatusBadge(64, 100, false).langKey());
        assertEquals("hull_tag_dmg_medium", FormationCanvas.damageStatusBadge(30, 100, false).langKey());
        assertEquals("hull_tag_dmg_heavy", FormationCanvas.damageStatusBadge(29, 100, false).langKey());
        assertEquals("hull_tag_dmg_heavy", FormationCanvas.damageStatusBadge(1, 100, false).langKey());
        assertEquals("hull_tag_lost", FormationCanvas.damageStatusBadge(0, 100, true).langKey());
        assertEquals("hull_tag_standby", FormationCanvas.damageStatusBadge(-1, 100, false).langKey());
        assertEquals("hull_tag_standby", FormationCanvas.vehicleStatusBadge(null).langKey());

        var heavy = new FormationBook.Hull(4, FormationBook.Type.SPG, FormationBook.Station.FIELD, 18, 100, 10, 3, null);
        assertEquals("hull_tag_dmg_heavy", FormationCanvas.vehicleStatusBadge(heavy).langKey());
    }

    @Test
    void fastVistaGroundOverlapAppliesOnlyToVanillaAfterSkyAndFogQuantizesCleanly() {
        // Under Vanilla AFTER_SKY (shaderPack=false), Pass A extends 1.5 chunks inward (r=7 at renderDist=8 is uncovered)
        assertFalse(CityMassingRenderer.isGroundCoveredByRealChunks(true, 17, 10, 10, 10, 8, false));
        assertTrue(CityMassingRenderer.isGroundCoveredByRealChunks(true, 15, 10, 10, 10, 8, false));
        // Under active Iris shaders (shaderPack=true), Pass A stays strictly outside renderDist+0.4
        assertTrue(CityMassingRenderer.isGroundCoveredByRealChunks(true, 17, 10, 10, 10, 8, true));
        assertFalse(CityMassingRenderer.isGroundCoveredByRealChunks(true, 17, 17, 10, 10, 8, true));

        // 4-bit fog quantization absorbs tiny float noise while reacting to real lighting/crisis shifts
        int dayA = CityMassingRenderer.quantizeFogColor(0.66F, 0.77F, 0.92F);
        int dayJitter = CityMassingRenderer.quantizeFogColor(0.665F, 0.774F, 0.918F);
        int night = CityMassingRenderer.quantizeFogColor(0.06F, 0.09F, 0.14F);
        assertEquals(dayA, dayJitter);
        assertNotEquals(dayA, night);
    }

    @Test
    void swarmTierRibbonGeometryAndStatesAreCleanAndI18nZeroDrift() throws Exception {
        var slotsT0 = SwarmTierRibbon.computeSlots(10, 50, 300, 17, 0, true);
        assertEquals(3, slotsT0.size());
        assertEquals(SwarmTierRibbon.State.ACTIVE, slotsT0.get(0).state());
        assertEquals(SwarmTierRibbon.State.LOCKED, slotsT0.get(1).state());
        assertEquals(SwarmTierRibbon.State.LOCKED, slotsT0.get(2).state());

        var slotsT2 = SwarmTierRibbon.computeSlots(10, 50, 300, 17, 2, true);
        assertEquals(SwarmTierRibbon.State.UNLOCKED, slotsT2.get(0).state());
        assertEquals(SwarmTierRibbon.State.UNLOCKED, slotsT2.get(1).state());
        assertEquals(SwarmTierRibbon.State.ACTIVE, slotsT2.get(2).state());
        assertEquals(10, slotsT2.get(0).x());
        assertEquals(310, slotsT2.get(2).x() + slotsT2.get(2).w());
        assertTrue(slotsT2.get(0).x() + slotsT2.get(0).w() < slotsT2.get(1).x());
        assertTrue(slotsT2.get(1).x() + slotsT2.get(1).w() < slotsT2.get(2).x());

        var zh = loadJson("/assets/blacklight/lang/zh_cn.json");
        var en = loadJson("/assets/blacklight/lang/en_us.json");
        assertEquals(zh.keySet(), en.keySet(), "zh_cn and en_us must remain 0 drift");
        for (int t = 0; t < 3; t++) {
            assertTrue(zh.has(SwarmTierRibbon.shortKey(t)));
            assertTrue(zh.has(SwarmTierRibbon.tipKey(t)));
        }
        assertEquals("无损", zh.get("desk.blacklight.hull_tag_live").getAsString());
        assertEquals("轻损", zh.get("desk.blacklight.hull_tag_dmg_light").getAsString());
        assertEquals("中损", zh.get("desk.blacklight.hull_tag_dmg_medium").getAsString());
        assertEquals("重损", zh.get("desk.blacklight.hull_tag_dmg_heavy").getAsString());
        assertEquals("击毁", zh.get("desk.blacklight.hull_tag_lost").getAsString());
    }

    private static com.google.gson.JsonObject loadJson(String res) throws Exception {
        try (var in = R10StageATest.class.getResourceAsStream(res)) {
            assertNotNull(in);
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}
