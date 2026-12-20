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
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class Round3AuditRegressionTest {
    private static String readResourceOrFile(String resourcePath) throws Exception {
        Path direct = Path.of("src/main/resources", resourcePath);
        if (Files.isRegularFile(direct)) {
            return Files.readString(direct, StandardCharsets.UTF_8);
        }
        try (InputStream in = Round3AuditRegressionTest.class.getClassLoader().getResourceAsStream(resourcePath)) {
            assertNotNull(in, "Missing resource: " + resourcePath);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void buildingCoreModelAndAnimatedDangerTextureAreValid() throws Exception {
        JsonObject model = JsonParser.parseString(
                readResourceOrFile("assets/blacklight/models/item/building_infection_core.json")).getAsJsonObject();
        assertEquals("minecraft:item/generated", model.get("parent").getAsString());
        assertEquals("blacklight:item/building_infection_core",
                model.getAsJsonObject("textures").get("layer0").getAsString());

        JsonObject mcmeta = JsonParser.parseString(
                readResourceOrFile("assets/blacklight/textures/item/building_infection_core.png.mcmeta")).getAsJsonObject();
        JsonObject animation = mcmeta.getAsJsonObject("animation");
        assertNotNull(animation, "building_infection_core.png.mcmeta must configure animation");
        assertTrue(animation.get("frametime").getAsInt() > 0);
        assertTrue(animation.get("interpolate").getAsBoolean());

        Path texturePath = Path.of("src/main/resources/assets/blacklight/textures/item/building_infection_core.png");
        BufferedImage image;
        if (Files.isRegularFile(texturePath)) {
            image = ImageIO.read(texturePath.toFile());
        } else {
            try (InputStream in = Round3AuditRegressionTest.class.getClassLoader()
                    .getResourceAsStream("assets/blacklight/textures/item/building_infection_core.png")) {
                assertNotNull(in, "Missing building_infection_core.png texture");
                image = ImageIO.read(in);
            }
        }
        assertNotNull(image, "building_infection_core.png must decode cleanly");
        assertEquals(32, image.getWidth(), "Icon strip width must be 32px");
        assertEquals(192, image.getHeight(), "Animated icon strip must have 6 frames (32x192)");
    }

    @Test
    void buildingCoreLangAndLocatingKeysExistInBothLocales() throws Exception {
        assertEquals(java.util.Set.of("SANCTUARY", "CITY_SPREAD_OFF", "NEAR_AUTHORED_HIVE", "NEAR_COLONY",
                        "NEAR_CLEARED", "COLONY_LIMIT", "CLEARED_LIMIT", "TERRAIN_INHIBITOR"),
                java.util.Arrays.stream(BuildingInfectionSystem.PlacementReject.values())
                        .map(Enum::name).collect(java.util.stream.Collectors.toSet()));
        for (String locale : List.of("zh_cn", "en_us")) {
            JsonObject lang = JsonParser.parseString(
                    readResourceOrFile("assets/blacklight/lang/" + locale + ".json")).getAsJsonObject();
            assertTrue(lang.has("building.blacklight.tooltip.warning"), locale + " missing tooltip.warning");
            assertTrue(lang.has("building.blacklight.tooltip.effect"), locale + " missing tooltip.effect");
            assertTrue(lang.has("building.blacklight.tooltip.usage"), locale + " missing tooltip.usage");
            assertTrue(lang.has("survival.blacklight.locating"), locale + " missing survival.blacklight.locating");
            assertFalse(lang.get("building.blacklight.tooltip.warning").getAsString().isBlank());
            for (var reason : BuildingInfectionSystem.PlacementReject.values()) {
                String expectedKey = "building.blacklight.reject." + reason.name().toLowerCase(Locale.ROOT);
                assertEquals(expectedKey, reason.translationKey());
                assertTrue(lang.has(expectedKey), locale + " missing " + expectedKey);
                assertFalse(lang.get(expectedKey).getAsString().isBlank());
            }
        }
    }

    @Test
    void fieldManualRewrittenWithSixChaptersDangerWarningsAndGuideLinks() throws Exception {
        for (String locale : List.of("zh_cn", "en_us")) {
            String raw = readResourceOrFile("assets/blacklight/field_manual/" + locale + ".json");
            JsonArray chapters = JsonParser.parseString(raw).getAsJsonArray();
            assertEquals(6, chapters.size(), locale + " field manual should have 6 chapters");
            StringBuilder flatText = new StringBuilder();
            for (JsonElement element : chapters) {
                JsonObject chapter = element.getAsJsonObject();
                assertFalse(chapter.get("title").getAsString().isBlank());
                JsonArray pages = chapter.getAsJsonArray("pages");
                assertTrue(pages.size() > 0, locale + " chapter must have pages");
                for (JsonElement pageEl : pages) {
                    JsonArray page = pageEl.getAsJsonArray();
                    assertEquals(2, page.size(), locale + " page must be [heading, body]");
                    assertFalse(page.get(1).getAsString().isBlank());
                    flatText.append(page.get(0).getAsString()).append('\n').append(page.get(1).getAsString()).append('\n');
                }
            }
            String all = flatText.toString();
            assertTrue(all.contains("⚠"), locale + " manual must include danger warning markers");
            assertTrue(all.contains("/blacklightguide"), locale + " manual must keep /blacklightguide");
            assertTrue(all.contains("/wiki"), locale + " manual must keep /wiki");
        }
    }

    @Test
    void round3CleanupAndRegressionEntryPointsExist() throws Exception {
        ClassLoader cl = Round3AuditRegressionTest.class.getClassLoader();
        Class<?> cleanup = Class.forName("com.codex.blacklight.client.ClientSessionCleanup", false, cl);
        Method clearAll = cleanup.getDeclaredMethod("clearAll");
        assertEquals(void.class, clearAll.getReturnType());

        Class<?> census = Class.forName("com.codex.blacklight.world.LevelEntityCensus", false, cl);
        assertNotNull(census.getDeclaredMethod("unload", net.neoforged.neoforge.event.level.LevelEvent.Unload.class));
        assertNotNull(census.getDeclaredMethod("stop", net.neoforged.neoforge.event.server.ServerStoppingEvent.class));

        Class<?> ripple = Class.forName("com.codex.blacklight.client.renderer.TerrainRipple", false, cl);
        assertNotNull(ripple.getDeclaredMethod("clearClientState"));

        String militaryCampaign = Files.readString(
                Path.of("src/main/java/com/codex/blacklight/city/MilitaryCampaignSystem.java"), StandardCharsets.UTF_8);
        assertTrue(militaryCampaign.contains("hasPermission(2)"),
                "MilitaryCampaignSystem /military command must require OP level 2");

        String bodyYawMixin = Files.readString(
                Path.of("src/main/java/com/codex/blacklight/mixin/client/PrototypeBodyYawMixin.java"), StandardCharsets.UTF_8);
        assertTrue(bodyYawMixin.contains("ClientMovementEvents"),
                "PrototypeBodyYawMixin must target ClientMovementEvents directly for GeckoLib/Iris compat");
    }

    @Test
    void round4ManualTokensTitlesAndPlacementContracts() throws Exception {
        Pattern tokenPattern = Pattern.compile("\\{blacklight:([a-z0-9_]+)\\}");
        for (String locale : List.of("zh_cn", "en_us")) {
            String raw = readResourceOrFile("assets/blacklight/field_manual/" + locale + ".json");
            JsonArray chapters = JsonParser.parseString(raw).getAsJsonArray();
            JsonObject lang = JsonParser.parseString(
                    readResourceOrFile("assets/blacklight/lang/" + locale + ".json")).getAsJsonObject();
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

        String coreBlock = Files.readString(
                Path.of("src/main/java/com/codex/blacklight/world/BuildingInfectionCoreBlock.java"), StandardCharsets.UTF_8);
        assertTrue(coreBlock.contains("sendAllDataToRemote()"),
                "BuildingInfectionCoreBlock must resync client container slot on rejected placement");

        String infectionSystem = Files.readString(
                Path.of("src/main/java/com/codex/blacklight/infection/BuildingInfectionSystem.java"), StandardCharsets.UTF_8);
        assertTrue(infectionSystem.contains("compactCleared()"),
                "BuildingInfectionSystem diagnosePlacement must compact cleared colonies first");

        String manualReader = Files.readString(
                Path.of("src/main/java/com/codex/blacklight/client/ManualReader.java"), StandardCharsets.UTF_8);
        assertTrue(manualReader.contains("withBold(false)"),
                "ManualReader TOC links must clear inherited bold formatting");
    }

    @Test
    void round4ServerBossSecurityChunkAndClientLeakContracts() throws Exception {
        Class<?> shotPath = Class.forName("com.codex.blacklight.military.aircraft.HelicopterShotPath", false,
                Round3AuditRegressionTest.class.getClassLoader());
        assertTrue(java.lang.reflect.Modifier.isPublic(shotPath.getDeclaredMethod("loadedEnd",
                net.minecraft.server.level.ServerLevel.class, net.minecraft.world.phys.Vec3.class,
                net.minecraft.world.phys.Vec3.class).getModifiers()));

        String plaza = Files.readString(
                Path.of("src/main/java/com/codex/blacklight/city/MotherPlazaStructure.java"), StandardCharsets.UTF_8);
        assertTrue(plaza.contains("requestChart") && plaza.contains("tickCharts") && plaza.contains("unloadChart"));

        String dossier = Files.readString(
                Path.of("src/main/java/com/codex/blacklight/item/EncounterDossierItem.java"), StandardCharsets.UTF_8);
        assertTrue(dossier.contains("requestChart") && dossier.contains("consumeDossier"));

        String hunter = Files.readString(
                Path.of("src/main/java/com/codex/blacklight/entity/BlacklightSupremeHunter.java"), StandardCharsets.UTF_8);
        assertTrue(hunter.contains("airTicks>Math.max(leapAir+40,120)"));

        String goddess = Files.readString(
                Path.of("src/main/java/com/codex/blacklight/combat/GoddessEncounter.java"), StandardCharsets.UTF_8);
        assertTrue(goddess.contains("~GoddessVitals.HEAD"));

        String targeting = Files.readString(
                Path.of("src/main/java/com/codex/blacklight/combat/CombatTargeting.java"), StandardCharsets.UTF_8);
        assertTrue(targeting.contains("LevelEvent.Unload") && targeting.contains("PlayerLoggedOutEvent"));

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

        String dof = Files.readString(
                Path.of("src/main/java/com/codex/blacklight/client/camera/SourceCameraDepthOfField.java"), StandardCharsets.UTF_8);
        assertTrue(dof.contains("ShaderPackCompat.active()"));

        String vision = Files.readString(
                Path.of("src/main/java/com/codex/blacklight/client/renderer/VisionPowerRenderer.java"), StandardCharsets.UTF_8);
        assertTrue(vision.contains("GL_DEPTH_BUFFER_BIT"));

        String debris = Files.readString(
                Path.of("src/main/java/com/codex/blacklight/client/renderer/ContactTerrainDebris.java"), StandardCharsets.UTF_8);
        assertTrue(debris.contains("mc.isPaused()") && debris.contains("bornTick"));
    }
}
