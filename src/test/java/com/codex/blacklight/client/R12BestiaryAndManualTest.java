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
        assertTrue(all.size() >= 40, "Bestiary should have 40+ comprehensive entries: " + all.size());
        assertTrue(BestiaryCatalog.byFaction(Faction.REGULAR_MILITARY).size() >= 14);
        assertTrue(BestiaryCatalog.byFaction(Faction.BLACKWATCH).size() >= 10);
        assertTrue(BestiaryCatalog.byFaction(Faction.INFECTED_SWARM).size() >= 18);

        var en = loadLang("/assets/blacklight/lang/en_us.json");
        var zh = loadLang("/assets/blacklight/lang/zh_cn.json");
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
