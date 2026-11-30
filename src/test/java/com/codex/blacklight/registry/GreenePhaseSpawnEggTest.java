package com.codex.blacklight.registry;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class GreenePhaseSpawnEggTest {
    private static JsonObject json(String resource) throws Exception {
        try (var stream = GreenePhaseSpawnEggTest.class.getClassLoader().getResourceAsStream(resource)) {
            assertNotNull(stream, "Missing resource: " + resource);
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    @Test
    void phaseSpawnEggsHaveModelsAndTranslations() throws Exception {
        for (String id : new String[]{"greene_spider_spawn_egg", "greene_goddess_spawn_egg"}) {
            var model = json("assets/blacklight/models/item/" + id + ".json");
            assertEquals("minecraft:item/template_spawn_egg", model.get("parent").getAsString(), id);
        }
        var en = json("assets/blacklight/lang/en_us.json");
        var zh = json("assets/blacklight/lang/zh_cn.json");
        for (String key : new String[]{
                "item.blacklight.greene_spider_spawn_egg",
                "item.blacklight.greene_goddess_spawn_egg"
        }) {
            assertTrue(en.has(key) && !en.get(key).getAsString().isBlank(), "Missing en_us key: " + key);
            assertTrue(zh.has(key) && !zh.get(key).getAsString().isBlank(), "Missing zh_cn key: " + key);
        }
    }
}
