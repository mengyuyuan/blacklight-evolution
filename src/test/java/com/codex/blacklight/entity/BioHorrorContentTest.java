package com.codex.blacklight.entity;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class BioHorrorContentTest {
    private static final List<String> BIOHORROR_ASSETS = List.of(
            "blacklight_reaver",
            "blacklight_broodmother",
            "blacklight_amalgam",
            "blacklight_swarmer",
            "blacklight_cocoon"
    );

    private static JsonObject json(String path) throws Exception {
        try (var in = BioHorrorContentTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, "Missing resource: " + path);
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static BufferedImage png(String path) throws Exception {
        try (var in = BioHorrorContentTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, "Missing PNG resource: " + path);
            BufferedImage img = ImageIO.read(new ByteArrayInputStream(in.readAllBytes()));
            assertNotNull(img, "Invalid PNG: " + path);
            return img;
        }
    }

    @Test
    void bioHorrorRulesBehaveDeterministically() {
        assertTrue(BioHorrorRules.shouldBerserk(BioHorrorKind.REAVER, 36.0F, 72.0F));
        assertFalse(BioHorrorRules.shouldBerserk(BioHorrorKind.REAVER, 37.0F, 72.0F));
        assertFalse(BioHorrorRules.shouldBerserk(BioHorrorKind.BROODMOTHER, 10.0F, 140.0F));

        assertEquals(1.0F, BioHorrorRules.amalgamScale(0), 1e-4F);
        assertEquals(1.32F, BioHorrorRules.amalgamScale(10), 1e-4F);
        assertEquals(1.48F, BioHorrorRules.amalgamDamageMult(4), 1e-4F);

        assertTrue(BioHorrorRules.sacRuptured(12.0F));
        assertFalse(BioHorrorRules.sacRuptured(11.9F));

        assertFalse(BioHorrorRules.swarmerReadyToCocoon(5));
        assertTrue(BioHorrorRules.swarmerReadyToCocoon(6));

        assertEquals(0.0F, BioHorrorRules.cocoonProgress(0), 1e-4F);
        assertEquals(0.5F, BioHorrorRules.cocoonProgress(150), 1e-4F);
        assertEquals(1.0F, BioHorrorRules.cocoonProgress(400), 1e-4F);
        assertTrue(BioHorrorRules.cocoonScale(1.0F) > BioHorrorRules.cocoonScale(0.0F));

        assertEquals(BioHorrorKind.REAVER, BioHorrorRules.rollCocoonStrain(0));
        assertEquals(BioHorrorKind.BROODMOTHER, BioHorrorRules.rollCocoonStrain(60));
        assertEquals(BioHorrorKind.AMALGAM, BioHorrorRules.rollCocoonStrain(90));
    }

    @Test
    void modelsTexturesGlowmasksAndAnimationsAreValid() throws Exception {
        for (String id : BIOHORROR_ASSETS) {
            JsonObject geoRoot = json("assets/blacklight/geo/" + id + "_mc.geo.json");
            assertEquals("1.12.0", geoRoot.get("format_version").getAsString(), id);
            JsonObject geo = geoRoot.getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject();
            JsonObject desc = geo.getAsJsonObject("description");
            assertEquals(512, desc.get("texture_width").getAsInt(), id);
            assertEquals(512, desc.get("texture_height").getAsInt(), id);

            Set<String> boneNames = new HashSet<>();
            int totalCubes = 0;
            for (JsonElement el : geo.getAsJsonArray("bones")) {
                JsonObject bone = el.getAsJsonObject();
                String name = bone.get("name").getAsString();
                assertTrue(boneNames.add(name), id + " duplicate bone " + name);
                if (bone.has("parent")) {
                    assertTrue(boneNames.contains(bone.get("parent").getAsString()),
                            id + " parent missing/unordered for " + name);
                }
                for (JsonElement cubeEl : bone.getAsJsonArray("cubes")) {
                    totalCubes++;
                    JsonObject uv = cubeEl.getAsJsonObject().getAsJsonObject("uv");
                    for (Map.Entry<String, JsonElement> face : uv.entrySet()) {
                        JsonObject f = face.getValue().getAsJsonObject();
                        var uvArr = f.getAsJsonArray("uv");
                        var szArr = f.getAsJsonArray("uv_size");
                        int u = uvArr.get(0).getAsInt();
                        int v = uvArr.get(1).getAsInt();
                        int uw = szArr.get(0).getAsInt();
                        int vh = szArr.get(1).getAsInt();
                        assertTrue(u >= 0 && v >= 0 && u + uw <= 512 && v + vh <= 512,
                                id + " UV out of bounds on " + name + "." + face.getKey());
                    }
                }
            }
            assertTrue(totalCubes >= 30, id + " should have intricate multi-part geometry, got cubes=" + totalCubes);

            BufferedImage tex = png("assets/blacklight/textures/entity/" + id + "_mc.png");
            assertEquals(512, tex.getWidth(), id);
            assertEquals(512, tex.getHeight(), id);

            BufferedImage glow = png("assets/blacklight/textures/entity/" + id + "_mc_glowmask.png");
            assertEquals(512, glow.getWidth(), id);
            assertEquals(512, glow.getHeight(), id);
            int emissive = 0;
            int transparent = 0;
            for (int y = 0; y < 512; y++) {
                for (int x = 0; x < 512; x++) {
                    int a = (glow.getRGB(x, y) >>> 24) & 0xFF;
                    if (a == 0) transparent++;
                    else emissive++;
                }
            }
            assertTrue(emissive >= 200, id + " glowmask should have emissive pixels, got " + emissive);
            assertTrue(transparent >= 20000, id + " glowmask should stay selective (transparent non-glow), got " + transparent);

            JsonObject animRoot = json("assets/blacklight/animations/" + id + ".animation.json");
            assertEquals("1.8.0", animRoot.get("format_version").getAsString(), id);
            JsonObject anims = animRoot.getAsJsonObject("animations");
            assertTrue(anims.has("idle"), id + " missing idle anim");
            if (!"blacklight_cocoon".equals(id)) {
                assertTrue(anims.has("run"), id + " missing run anim");
                assertTrue(anims.has("attack_1"), id + " missing attack_1 anim");
                assertTrue(anims.has("attack_2"), id + " missing attack_2 anim");
            } else {
                assertTrue(anims.has("pulse"), id + " missing pulse anim");
            }
        }
    }

    @Test
    void translationsCoverAllBioHorrorsAndEggs() throws Exception {
        JsonObject en = json("assets/blacklight/lang/en_us.json");
        JsonObject zh = json("assets/blacklight/lang/zh_cn.json");
        for (String id : BIOHORROR_ASSETS) {
            String ek = "entity.blacklight." + id;
            String ik = "item.blacklight." + id + "_spawn_egg";
            assertTrue(en.has(ek) && !en.get(ek).getAsString().isBlank(), "Missing en " + ek);
            assertTrue(zh.has(ek) && !zh.get(ek).getAsString().isBlank(), "Missing zh " + ek);
            assertTrue(en.has(ik) && !en.get(ik).getAsString().isBlank(), "Missing en " + ik);
            assertTrue(zh.has(ik) && !zh.get(ik).getAsString().isBlank(), "Missing zh " + ik);
        }
        assertTrue(en.has("entity.blacklight.blacklight_spore_pod"));
        assertTrue(zh.has("entity.blacklight.blacklight_spore_pod"));
    }
}
