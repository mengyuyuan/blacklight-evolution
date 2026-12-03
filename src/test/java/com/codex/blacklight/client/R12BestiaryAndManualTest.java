package com.codex.blacklight.client;

import static org.junit.jupiter.api.Assertions.*;

import com.codex.blacklight.client.BestiaryCatalog.Faction;
import com.codex.blacklight.network.BestiarySyncPayload;
import com.google.gson.JsonParser;
import io.netty.buffer.Unpooled;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

final class R12BestiaryAndManualTest {

    @Test
    void catalogCoversAllThreeFactionsWithLiveStatsAndZeroMissingBilingualKeys() throws Exception {
        var all = BestiaryCatalog.all();
        assertTrue(all.size() >= 60, "Bestiary should have 60+ comprehensive entries (military + BW + swarm + civic/vehicles/fortifications): " + all.size());
        assertTrue(BestiaryCatalog.byFaction(Faction.REGULAR_MILITARY).size() >= 16);
        assertTrue(BestiaryCatalog.byFaction(Faction.BLACKWATCH).size() >= 10);
        assertTrue(BestiaryCatalog.byFaction(Faction.INFECTED_SWARM).size() >= 18);
        assertEquals(17, BestiaryCatalog.byFaction(Faction.CIVILIAN_AND_WORKS).size(),
                "Civic & Works should cover 4 civic forces + 6 civilian vehicles + 7 preset military engineer fortifications");

        var en = loadLang("/assets/blacklight/lang/en_us.json");
        var zh = loadLang("/assets/blacklight/lang/zh_cn.json");
        for (var f : Faction.values()) {
            String fk = "bestiary.blacklight.faction." + f.id;
            assertTrue(en.has(fk) && zh.has(fk), "Missing faction key: " + fk);
            var subFilters = BestiaryCatalog.subFiltersFor(f);
            int subSum = 0;
            for (var sf : subFilters) {
                assertTrue(en.has(sf.langKey()) && zh.has(sf.langKey()), "Missing subfilter key: " + sf.langKey());
                if (sf != BestiaryCatalog.SubFilter.ALL) {
                    subSum += BestiaryCatalog.filter(f, sf, "", BestiaryCatalog.Entry::id).size();
                }
            }
            assertEquals(BestiaryCatalog.byFaction(f).size(), subSum,
                    "SubFilters must cleanly partition 100% of entries for faction " + f);
        }
        // Verify all 7 EngineerBlueprintCatalog preset kinds are present in BestiaryCatalog
        for (var bp : com.codex.blacklight.city.EngineerBlueprintCatalog.BlueprintKind.values()) {
            assertTrue(all.stream().anyMatch(e -> BestiaryCatalog.blueprintKindFor(e.variantFlag()) == bp),
                    "Missing preset fortification blueprint in bestiary: " + bp);
        }
        // Verify all 6 CivilianVehicle variants are present in BestiaryCatalog
        for (var cv : com.codex.blacklight.entity.CivilianVehicle.Variant.values()) {
            assertTrue(all.stream().anyMatch(e -> BestiaryCatalog.civilianVehicleVariantFor(e.variantFlag()) == cv),
                    "Missing civilian vehicle variant in bestiary: " + cv);
        }
        // Verify soldier TemperRange matches SoldierTemper live bounds for Regular vs Blackwatch
        var marineEntry = all.stream().filter(e -> e.id().equals("usmc_marine")).findFirst().orElseThrow();
        var bwEntry = all.stream().filter(e -> e.id().equals("bw_trooper")).findFirst().orElseThrow();
        var tankEntry = all.stream().filter(e -> e.id().equals("army_tank")).findFirst().orElseThrow();
        var mRange = BestiaryCatalog.temperRangeFor(marineEntry);
        var bwRange = BestiaryCatalog.temperRangeFor(bwEntry);
        assertNotNull(mRange);
        assertNotNull(bwRange);
        assertNull(BestiaryCatalog.temperRangeFor(tankEntry));
        assertEquals(32, mRange.minTrain());
        assertEquals(85, mRange.maxTrain());
        assertEquals(25, mRange.minComp());
        assertEquals(83, mRange.maxComp());
        assertEquals(65, bwRange.minTrain());
        assertEquals(95, bwRange.maxTrain());
        assertEquals(57, bwRange.minComp());
        assertEquals(96, bwRange.maxComp());
        for (var e : all) {
            assertTrue(e.hp() > 0, "HP must be positive for " + e.id());
            assertTrue(e.previewScale() > 0, "3D scale must be positive for " + e.id());
            String nameKey = "bestiary.blacklight.entry." + e.id() + ".name";
            for (String key : new String[]{nameKey, e.branchKey(), e.armamentKey(), e.counterKey(), e.loreKey()}) {
                assertTrue(en.has(key) && !en.get(key).getAsString().isBlank(), "Missing en_us key: " + key);
                assertTrue(zh.has(key) && !zh.get(key).getAsString().isBlank(), "Missing zh_cn key: " + key);
            }
        }
    }

    @Test
    void searchFilterMedalsAndSyncPayloadWorkCleanly() {
        var filtered = BestiaryCatalog.filter(Faction.REGULAR_MILITARY, "howitzer", e -> e.id());
        assertEquals(1, filtered.size());
        assertEquals("army_howitzer", filtered.getFirst().id());

        assertEquals(0, BestiaryCatalog.medalTier(0));
        assertEquals(1, BestiaryCatalog.medalTier(1));
        assertEquals(2, BestiaryCatalog.medalTier(5));
        assertEquals(3, BestiaryCatalog.medalTier(25));

        var payload = new BestiarySyncPayload(Map.of("blacklight:common_infected", 42, "blacklight:military_tank", 3));
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        BestiarySyncPayload.STREAM_CODEC.encode(buf, payload);
        assertEquals(payload, BestiarySyncPayload.STREAM_CODEC.decode(buf));

        // Verify BestiarySyncPayload enforces MAX_ENTRIES cap against oversized maps
        var huge = new java.util.LinkedHashMap<String, Integer>();
        for (int i = 0; i < 140; i++) huge.put("blacklight:unit_" + i, i);
        var capped = new BestiarySyncPayload(huge);
        assertEquals(BestiarySyncPayload.MAX_ENTRIES, capped.kills().size());
        var bufCap = new FriendlyByteBuf(Unpooled.buffer());
        BestiarySyncPayload.STREAM_CODEC.encode(bufCap, capped);
        assertEquals(BestiarySyncPayload.MAX_ENTRIES, BestiarySyncPayload.STREAM_CODEC.decode(bufCap).kills().size());
    }

    @Test
    void bilingualFieldManualsRemainValidJsonWithR12Chapters() throws Exception {
        for (String locale : new String[]{"en_us", "zh_cn"}) {
            try (var in = getClass().getResourceAsStream("/assets/blacklight/field_manual/" + locale + ".json");
                 var pIn = getClass().getResourceAsStream("/assets/blacklight/patchouli_books/survival_manual/" + locale + "/entries/rts_and_bestiary.json")) {
                assertNotNull(in, "Missing field_manual/" + locale + ".json");
                assertNotNull(pIn, "Missing Patchouli rts_and_bestiary.json for " + locale);
                var pJson = JsonParser.parseReader(new InputStreamReader(pIn, StandardCharsets.UTF_8)).getAsJsonObject();
                assertEquals(3, pJson.getAsJsonArray("pages").size());
                var root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonArray();
                assertTrue(root.size() >= 7);
                assertEquals(29, root.get(root.size() - 1).getAsJsonObject().getAsJsonArray("pages").size());
                String dump = root.toString();
                assertTrue(dump.contains("3D") && dump.contains("145"), "R12 manual content missing in " + locale);
            }
        }
    }

    @Test
    void launchEditionUnlocksOption2StoryAndSandboxEntries() throws Exception {
        assertFalse(CrisisLaunchScreen.LAUNCH_EDITION_LOCKED,
                "Option 2 (aligned with 末者): Crisis Story & 6-Stage Sandbox must open cleanly as separate selectable modes");
        var en = loadLang("/assets/blacklight/lang/en_us.json");
        var zh = loadLang("/assets/blacklight/lang/zh_cn.json");
        for (String key : java.util.List.of(
                "crisisui.blacklight.story",
                "crisisui.blacklight.sandbox_start",
                "message.blacklight.crisis_stage_op_only")) {
            assertTrue(en.has(key), "Missing en_us key: " + key);
            assertTrue(zh.has(key), "Missing zh_cn key: " + key);
        }
    }

    private static com.google.gson.JsonObject loadLang(String path) throws Exception {
        try (var in = R12BestiaryAndManualTest.class.getResourceAsStream(path)) {
            assertNotNull(in, "Missing lang resource: " + path);
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}
