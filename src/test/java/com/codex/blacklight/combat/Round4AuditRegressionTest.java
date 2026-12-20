package com.codex.blacklight.combat;

import com.codex.blacklight.infection.BuildingInfectionSystem;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class Round4AuditRegressionTest {
    private static String readResourceOrFile(String resourcePath) throws Exception {
        Path direct = Path.of("src/main/resources", resourcePath);
        if (Files.isRegularFile(direct)) {
            return Files.readString(direct, StandardCharsets.UTF_8);
        }
        try (InputStream in = Round4AuditRegressionTest.class.getClassLoader().getResourceAsStream(resourcePath)) {
            assertNotNull(in, "Missing resource: " + resourcePath);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void manualTokensTitlesAndBuildingCoreAssetsValid() throws Exception {
        Pattern tokenPattern = Pattern.compile("\\{blacklight:([a-z0-9_]+)\\}");
        assertEquals(java.util.Set.of("SANCTUARY", "CITY_SPREAD_OFF", "NEAR_AUTHORED_HIVE", "NEAR_COLONY",
                        "NEAR_CLEARED", "COLONY_LIMIT", "CLEARED_LIMIT", "TERRAIN_INHIBITOR"),
                java.util.Arrays.stream(BuildingInfectionSystem.PlacementReject.values())
                        .map(Enum::name).collect(java.util.stream.Collectors.toSet()));
        for (String locale : List.of("zh_cn", "en_us")) {
            String raw = readResourceOrFile("assets/blacklight/field_manual/" + locale + ".json");
            JsonArray chapters = JsonParser.parseString(raw).getAsJsonArray();
            assertEquals(6, chapters.size(), locale + " field manual should have 6 chapters");
            JsonObject lang = JsonParser.parseString(
                    readResourceOrFile("assets/blacklight/lang/" + locale + ".json")).getAsJsonObject();
            assertTrue(lang.has("building.blacklight.tooltip.warning"), locale + " missing tooltip.warning");
            assertTrue(lang.has("survival.blacklight.locating"), locale + " missing survival.blacklight.locating");
            for (var reason : BuildingInfectionSystem.PlacementReject.values()) {
                String expectedKey = "building.blacklight.reject." + reason.name().toLowerCase(Locale.ROOT);
                assertEquals(expectedKey, reason.translationKey());
                assertTrue(lang.has(expectedKey), locale + " missing " + expectedKey);
            }
            for (JsonElement element : chapters) {
                String title = element.getAsJsonObject().get("title").getAsString();
                if ("en_us".equals(locale)) {
                    assertTrue(title.length() <= 30, "en_us manual chapter title overflows TOC: " + title);
                }
            }
            Matcher matcher = tokenPattern.matcher(raw);
            int checked = 0;
            while (matcher.find()) {
                String id = matcher.group(1);
                assertTrue(lang.has("item.blacklight." + id) || lang.has("block.blacklight." + id),
                        locale + " manual references unresolved token {blacklight:" + id + "}");
                checked++;
            }
            assertTrue(checked >= 15, locale + " expected manual item/block tokens");
        }

        Path texturePath = Path.of("src/main/resources/assets/blacklight/textures/item/building_infection_core.png");
        BufferedImage image;
        if (Files.isRegularFile(texturePath)) {
            image = ImageIO.read(texturePath.toFile());
        } else {
            try (InputStream in = Round4AuditRegressionTest.class.getClassLoader()
                    .getResourceAsStream("assets/blacklight/textures/item/building_infection_core.png")) {
                assertNotNull(in, "Missing building_infection_core.png texture");
                image = ImageIO.read(in);
            }
        }
        assertNotNull(image);
        assertEquals(32, image.getWidth());
        assertEquals(192, image.getHeight());
    }

    @Test
    void forgeInverseViewAndShaderCompatContractsPresent() throws Exception {
        Class<?> bone = Class.forName("com.codex.blacklight.client.renderer.BlacklightBoneRendering", false,
                Round4AuditRegressionTest.class.getClassLoader());
        assertTrue(Modifier.isPublic(bone.getDeclaredMethod("worldPoint",
                com.mojang.blaze3d.vertex.PoseStack.class, org.joml.Vector3f.class).getModifiers()));

        for (String renderer : List.of(
                "client/renderer/WallRunStreamlineRenderer.java",
                "client/renderer/EvolvedCombatFx.java",
                "client/renderer/EvolvedVariantFx.java")) {
            String src = Files.readString(Path.of("src/main/java/com/codex/blacklight", renderer), StandardCharsets.UTF_8);
            assertTrue(src.contains("BlacklightBoneRendering.worldPoint"),
                    renderer + " must invert Forge view rotation via BlacklightBoneRendering.worldPoint");
        }
        String blackwatch = Files.readString(Path.of("src/main/java/com/codex/blacklight/client/model/BlackwatchModel.java"), StandardCharsets.UTF_8);
        assertTrue(blackwatch.contains("getInverseViewRotationMatrix()"),
                "BlackwatchModel.renderToBuffer must invert Forge view rotation before reporting world muzzle");
        for (String rel : List.of(
                "client/renderer/InfectedLimbTrails.java",
                "client/renderer/ShieldShardEffects.java")) {
            String src = Files.readString(Path.of("src/main/java/com/codex/blacklight", rel), StandardCharsets.UTF_8);
            assertTrue(src.contains("BlacklightBoneRendering.entityWorldRelative"),
                    rel + " must convert view space via entityWorldRelative");
        }
        for (String silhouetteGuarded : List.of(
                "client/renderer/InfectedLimbTrails.java",
                "client/renderer/EvolvedCombatFx.java",
                "client/renderer/EvolvedVariantFx.java",
                "client/renderer/WeaponTrailRenderer.java")) {
            String src = Files.readString(Path.of("src/main/java/com/codex/blacklight", silhouetteGuarded), StandardCharsets.UTF_8);
            assertTrue(src.contains("VisionPowerRenderer.drawingSilhouettes()"),
                    silhouetteGuarded + " must skip capture during silhouette pass");
        }
    }

    @Test
    void round4ServerBossSecurityAndCleanupContractsPresent() throws Exception {
        Class<?> shotPath = Class.forName("com.codex.blacklight.military.aircraft.HelicopterShotPath", false,
                Round4AuditRegressionTest.class.getClassLoader());
        assertTrue(Modifier.isPublic(shotPath.getDeclaredMethod("loadedEnd",
                net.minecraft.server.level.ServerLevel.class, net.minecraft.world.phys.Vec3.class,
                net.minecraft.world.phys.Vec3.class).getModifiers()));

        String coreBlock = Files.readString(
                Path.of("src/main/java/com/codex/blacklight/world/BuildingInfectionCoreBlock.java"), StandardCharsets.UTF_8);
        assertTrue(coreBlock.contains("sendAllDataToRemote()"));

        String plaza = Files.readString(
                Path.of("src/main/java/com/codex/blacklight/city/MotherPlazaStructure.java"), StandardCharsets.UTF_8);
        assertTrue(plaza.contains("requestChart") && plaza.contains("tickCharts") && plaza.contains("unloadChart"));

        String hunter = Files.readString(
                Path.of("src/main/java/com/codex/blacklight/entity/BlacklightSupremeHunter.java"), StandardCharsets.UTF_8);
        assertTrue(hunter.contains("airTicks>Math.max(leapAir+40,120)"));

        String network = Files.readString(
                Path.of("src/main/java/com/codex/blacklight/network/ModNetwork.java"), StandardCharsets.UTF_8);
        assertTrue(network.contains("allowSettingsPacket"));

        String cleanup = Files.readString(
                Path.of("src/main/java/com/codex/blacklight/client/ClientSessionCleanup.java"), StandardCharsets.UTF_8);
        assertTrue(cleanup.contains("PrototypeChaseCamera.clearClientState()")
                && cleanup.contains("ShaderPackCompat.clearClientState()"));
        String logout = cleanup.substring(cleanup.indexOf("public static void logout("),
                cleanup.indexOf("public static void unload("));
        assertTrue(logout.contains("clearAll()") && logout.contains("AuthoredInfectionParts.endSession()"));
        String parts = Files.readString(
                Path.of("src/main/java/com/codex/blacklight/client/renderer/AuthoredInfectionParts.java"),
                StandardCharsets.UTF_8);
        String endSession = parts.substring(parts.indexOf("public static void endSession()"),
                parts.indexOf("public static void reload()"));
        assertTrue(endSession.contains("InfectedWoundTextures.reload()")
                && endSession.contains("AnatomicalTissue.reload()"));

        String debris = Files.readString(
                Path.of("src/main/java/com/codex/blacklight/client/renderer/ContactTerrainDebris.java"), StandardCharsets.UTF_8);
        assertTrue(debris.contains("mc.isPaused()") && debris.contains("bornTick"));
    }
}
