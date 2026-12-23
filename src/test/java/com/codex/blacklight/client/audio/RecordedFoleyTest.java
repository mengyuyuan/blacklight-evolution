package com.codex.blacklight.client.audio;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RecordedFoleyTest {
    private static JsonObject json(String file) throws Exception {
        try (var stream = RecordedFoleyTest.class.getResourceAsStream("/assets/blacklight/" + file)) {
            assertNotNull(stream, file);
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    @Test void recordedGroupsHaveDistinctSpatialTakesAndMatchingSubtitles() throws Exception {
        var loops = Set.of("vehicle.truck_engine", "vehicle.apc_engine", "vehicle.tank_engine",
                "vehicle.wheels", "vehicle.tracks", "vehicle.helicopter_rotor", "vehicle.helicopter_turbine",
                "vehicle.helicopter_jet", "vehicle.uav_rotor");
        var en = json("lang/en_us.json");
        var zh = json("lang/zh_cn.json");
        var digest = MessageDigest.getInstance("SHA-256");
        var paths = new HashSet<String>();
        var hashes = new HashSet<String>();
        int groups = 0;
        for (var pair : json("sounds.json").entrySet()) {
            var key = pair.getKey();
            var id = ResourceLocation.fromNamespaceAndPath("blacklight", key);
            boolean loop = loops.contains(key);
            if (loop) {
                assertFalse(CueShuffle.supports(id), key);
            } else {
                if (!CueShuffle.supports(id) || key.equals("consume.body_land")
                        || key.equals("infection.resonance") || key.equals("infection.resonance_charge")) continue;
                groups++;
            }
            var event = pair.getValue().getAsJsonObject();
            var takes = event.getAsJsonArray("sounds");
            if (loop) assertEquals(1, takes.size(), key);
            else assertTrue(takes.size() >= 3 && takes.size() <= 5, key);
            if (event.has("subtitle")) {
                var sub = event.get("subtitle").getAsString();
                assertTrue(en.has(sub) && zh.has(sub), sub);
            } else {
                assertTrue(loop || key.startsWith("feel."), key);
            }
            for (var file : takes) {
                var entry = file.getAsJsonObject();
                assertFalse(entry.has("type") || entry.has("weight"), key);
                assertFalse(entry.has("stream") && entry.get("stream").getAsBoolean(), key);
                var name = entry.get("name").getAsString();
                assertTrue(name.startsWith("blacklight:") && paths.add(name), name);
                var path = "/assets/blacklight/sounds/" + name.substring("blacklight:".length()) + ".ogg";
                try (var stream = getClass().getResourceAsStream(path)) {
                    assertNotNull(stream, path);
                    byte[] bytes = stream.readAllBytes();
                    assertTrue(hashes.add(HexFormat.of().formatHex(digest.digest(bytes))), name);
                    assertEquals("OggS", new String(bytes, 0, 4, StandardCharsets.US_ASCII));
                    int first = 27 + Byte.toUnsignedInt(bytes[26]);
                    assertEquals(1, bytes[first]);
                    assertEquals("vorbis", new String(bytes, first + 1, 6, StandardCharsets.US_ASCII));
                    assertEquals(1, bytes[first + 11], "OpenAL needs mono for positioning " + path);
                    int rate = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt(first + 12);
                    assertTrue(rate == 24000 || rate == 32000, path);
                }
            }
        }
        assertEquals(214, groups);
        assertEquals(855 + loops.size(), paths.size());
    }
}
