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

    @Test void legacyBladePassesStayUnmodifiedAndOnlyPlayOnSwing() throws Exception {
        var manifest = json("sounds.json");
        var takes = manifest.getAsJsonObject("weapon.blade.swing").getAsJsonArray("sounds");
        String[] original = {
                "0c245c463725b8795bbf491e94f0a9a53e49d662672048de98eb6a51997c8dbb",
                "db3bc553bd9e0092fc559be168bc433467e2618e5a826e753f7c1d15b29fa413",
                "dc8490469a8961d931a10e57beb4d3f294738c8a0b357726838a4ab9abc0a38b"
        };
        assertEquals(5, takes.size());
        var digest = MessageDigest.getInstance("SHA-256");
        for (int i=0; i<original.length; ++i) {
            String file = "weapons/blade_swing_" + (i + 1);
            assertEquals("blacklight:" + file, takes.get(i).getAsJsonObject().get("name").getAsString());
            try (var input = getClass().getResourceAsStream("/assets/blacklight/sounds/" + file + ".ogg")) {
                assertNotNull(input);
                assertEquals(original[i], HexFormat.of().formatHex(digest.digest(input.readAllBytes())));
            }
        }
        for (String form : Set.of("none", "blade", "claws", "whipfist", "hammerfists",
                "muscle_mass", "tendrils", "backspines")) {
            var unique = new HashSet<String>();
            for (String role : Set.of("swing", "hit", "heavy")) {
                String key = "weapon." + form + "." + role;
                var variations = manifest.getAsJsonObject(key).getAsJsonArray("sounds");
                assertEquals(5, variations.size(), key);
                for (var v : variations) {
                    String name = v.getAsJsonObject().get("name").getAsString();
                    assertTrue(unique.add(name), name);
                    assertTrue(name.contains(role), name);
                }
            }
        }
    }

    @Test void recordedGroupsHaveDistinctSpatialTakesAndMatchingSubtitles() throws Exception {
        var loops = Set.of("vehicle.truck_engine", "vehicle.apc_engine", "vehicle.tank_engine",
                "vehicle.wheels", "vehicle.tracks", "vehicle.helicopter_rotor", "vehicle.helicopter_turbine",
                "vehicle.helicopter_jet", "vehicle.uav_rotor", "vehicle.uav_seeing", "feel.wind",
                "greene.projectile_biomass_loop", "greene.projectile_fire_loop", "hydra.death_debris");
        var en = json("lang/en_us.json");
        var zh = json("lang/zh_cn.json");
        var digest = MessageDigest.getInstance("SHA-256");
        var paths = new HashSet<String>();
        var hashes = new HashSet<String>();
        int groups = 0, singles = 0, localized = 0, stereo = 0;
        for (var pair : json("sounds.json").entrySet()) {
            var key = pair.getKey();
            var id = ResourceLocation.fromNamespaceAndPath("blacklight", key);
            var event = pair.getValue().getAsJsonObject();
            var takes = event.getAsJsonArray("sounds");
            assertTrue(takes.size() >= 1 && takes.size() <= 5, key);
            if (loops.contains(key)) assertEquals(1, takes.size(), key);
            assertEquals(takes.size() > 1, CueShuffle.supports(id), key);
            if (takes.size() > 1) groups++;
            else singles++;
            if (event.has("subtitle")) {
                var sub = event.get("subtitle").getAsString();
                assertTrue(en.has(sub) && zh.has(sub), sub);
                assertFalse(en.get(sub).getAsString().isBlank(), sub);
                assertFalse(zh.get(sub).getAsString().isBlank(), sub);
                localized++;
            } else {
                assertTrue(loops.contains(key) || key.startsWith("feel."), key);
            }
            for (var file : takes) {
                var entry = file.isJsonPrimitive() ? new JsonObject() : file.getAsJsonObject();
                if (file.isJsonPrimitive()) entry.add("name", file);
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
                    boolean bed = key.startsWith("sky.") && !key.equals("sky.stage_4");
                    if (bed) stereo++;
                    assertEquals(bed ? 2 : 1, bytes[first + 11], "Spatial channel count " + path);
                    int rate = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt(first + 12);
                    assertEquals(44100, rate, path);
                    if (name.matches("blacklight:weapons/blade_swing_[123]")) {
                        assertTrue(entry.get("volume").getAsFloat() <= .6F, path);
                    }
                }
            }
        }
        assertEquals(345, groups);
        assertEquals(38, singles);
        assertEquals(372, localized);
        assertEquals(10, stereo);
        assertEquals(1292, paths.size());
    }
}
