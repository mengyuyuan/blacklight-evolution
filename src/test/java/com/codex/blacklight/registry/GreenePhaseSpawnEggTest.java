package com.codex.blacklight.registry;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class GreenePhaseSpawnEggTest {
    private static final List<String> ALL_SPAWN_EGGS = List.of(
            "alex_mercer_spawn_egg",
            "archer_spawn_egg",
            "blacklight_amalgam_spawn_egg",
            "blacklight_broodmother_spawn_egg",
            "blacklight_brute_spawn_egg",
            "blacklight_cocoon_spawn_egg",
            "blacklight_hive_spawn_egg",
            "blacklight_hunter_spawn_egg",
            "blacklight_hydra_spawn_egg",
            "blacklight_reaver_spawn_egg",
            "blacklight_spitter_spawn_egg",
            "blacklight_stalker_spawn_egg",
            "blacklight_swarmer_spawn_egg",
            "blackwatch_commander_spawn_egg",
            "blackwatch_heavy_spawn_egg",
            "blackwatch_officer_spawn_egg",
            "blackwatch_soldier_spawn_egg",
            "blackwatch_team_leader_spawn_egg",
            "brawler_spawn_egg",
            "captain_cross_spawn_egg",
            "common_infected_spawn_egg",
            "elizabeth_greene_spawn_egg",
            "flyer_spawn_egg",
            "galloway_spawn_egg",
            "goliath_spawn_egg",
            "greene_goddess_spawn_egg",
            "greene_spider_spawn_egg",
            "infected_host_spawn_egg",
            "juggernaut_spawn_egg",
            "koenig_spawn_egg",
            "leader_hunter_spawn_egg",
            "military_commander_spawn_egg",
            "military_heavy_spawn_egg",
            "military_officer_spawn_egg",
            "military_soldier_spawn_egg",
            "military_team_leader_spawn_egg",
            "recon_uav_spawn_egg",
            "roland_spawn_egg",
            "super_soldier_spawn_egg",
            "supreme_hunter_spawn_egg"
    );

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
            assertEquals("minecraft:item/generated", model.get("parent").getAsString(), id);
            assertEquals("blacklight:item/" + id, model.getAsJsonObject("textures").get("layer0").getAsString(), id);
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

    @Test
    void allSpawnEggsHaveDistinctCustomTextures() throws Exception {
        Set<String> digests = new HashSet<>();
        MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
        for (String id : ALL_SPAWN_EGGS) {
            var model = json("assets/blacklight/models/item/" + id + ".json");
            assertEquals("minecraft:item/generated", model.get("parent").getAsString(), id);
            assertEquals("blacklight:item/" + id, model.getAsJsonObject("textures").get("layer0").getAsString(), id);

            String texPath = "assets/blacklight/textures/item/" + id + ".png";
            byte[] bytes;
            try (var stream = GreenePhaseSpawnEggTest.class.getClassLoader().getResourceAsStream(texPath)) {
                assertNotNull(stream, "Missing spawn egg texture: " + texPath);
                bytes = stream.readAllBytes();
            }
            String hex = HexFormat.of().formatHex(sha256.digest(bytes));
            assertTrue(digests.add(hex), "Duplicate spawn egg texture digest for " + id);

            BufferedImage img = ImageIO.read(new java.io.ByteArrayInputStream(bytes));
            assertNotNull(img, "Invalid PNG: " + texPath);
            assertEquals(32, img.getWidth(), id + " width");
            assertEquals(32, img.getHeight(), id + " height");
            int opaque = 0;
            for (int y = 0; y < 32; y++) {
                for (int x = 0; x < 32; x++) {
                    int alpha = (img.getRGB(x, y) >>> 24) & 0xFF;
                    assertTrue(alpha == 0 || alpha == 255, id + " must have crisp binary alpha at (" + x + "," + y + ")");
                    if (alpha == 255) opaque++;
                }
            }
            assertTrue(opaque >= 160, id + " texture should have substantial visible pixels, got " + opaque);
        }
    }

    @Test
    void greenePhaseSpawnEggOverridesGetDefaultType() throws Exception {
        var method = com.codex.blacklight.item.GreenePhaseSpawnEggItem.class.getDeclaredMethod("getDefaultType");
        assertEquals(net.minecraft.world.entity.EntityType.class, method.getReturnType(),
                "GreenePhaseSpawnEggItem must override getDefaultType() so SpawnEggItem.requiredFeatures() is non-null");
    }
}
