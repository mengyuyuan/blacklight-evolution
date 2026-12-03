package com.codex.blacklight.combat;

import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/** Permanent Round-5 architecture-gate checks including Java 17 & Forge inverse-view invariants. */
class ArchitectureGateAuditTest {
    private static final Path MAIN_JAVA = Path.of("src/main/java/com/codex/blacklight");
    private static final Path MIXINS_JSON = Path.of("src/main/resources/blacklight.mixins.json");
    private static final Pattern GET_UUID_KEY = Pattern.compile("\\b\\w+\\.getUUID\\(\"([^\"\\)]+)\"\\)");

    private static List<Path> allJavaFiles() throws Exception {
        try (var stream = Files.walk(MAIN_JAVA)) {
            return stream.filter(p -> p.toString().endsWith(".java")).sorted().toList();
        }
    }

    @Test
    void gate1AllEntityJoinLevelHandlersCheckSameThread() throws Exception {
        List<String> violations = new ArrayList<>();
        for (Path file : allJavaFiles()) {
            List<String> lines = Files.readAllLines(file);
            for (int i = 0; i < lines.size(); i++) {
                String line = lines.get(i);
                if (!line.contains("EntityJoinLevelEvent") || line.contains("import ")) continue;
                StringBuilder window = new StringBuilder();
                int end = Math.min(lines.size(), i + 12);
                for (int j = i; j < end; j++) window.append(lines.get(j)).append('\n');
                if (!window.toString().contains("isSameThread(")) {
                    violations.add(MAIN_JAVA.relativize(file) + ":" + (i + 1) + " -> " + line.trim());
                }
            }
        }
        assertTrue(violations.isEmpty(), "EntityJoinLevelEvent handlers missing isSameThread(): " + violations);
    }

    @Test
    void gate2AllStringKeyGetUuidCallsHaveHasUuidGuard() throws Exception {
        List<String> violations = new ArrayList<>();
        for (Path file : allJavaFiles()) {
            List<String> lines = Files.readAllLines(file);
            for (int i = 0; i < lines.size(); i++) {
                Matcher matcher = GET_UUID_KEY.matcher(lines.get(i));
                while (matcher.find()) {
                    StringBuilder before = new StringBuilder();
                    int start = Math.max(0, i - 25);
                    for (int j = start; j <= i; j++) before.append(lines.get(j)).append('\n');
                    if (!before.toString().contains("hasUUID(")) {
                        violations.add(MAIN_JAVA.relativize(file) + ":" + (i + 1) + " -> " + matcher.group(0));
                    }
                }
            }
        }
        assertTrue(violations.isEmpty(), "NBT getUUID(\"key\") calls missing hasUUID() guard: " + violations);
    }

    @Test
    void gate3ClientSessionCleanupResetsAllClientStateHolders() throws Exception {
        String cleanup = Files.readString(MAIN_JAVA.resolve("client/ClientSessionCleanup.java"));
        for (String holder : List.of(
                "ClientDevastatorCamera.clearClientState()",
                "SourceCameraViewport.clearClientState()",
                "BlockThrowCamera.clearClientState()",
                "PrototypeHealthHud.clearClientState()",
                "ClientBlockThrowInput.clearClientState()",
                "ClientWeaponCombat.clearClientState()",
                "GazeInput.clearClientState()",
                "ClientCarryPlacement.clearClientState()",
                "SpiderPainEffect.reset()",
                "DevastatorEffectRenderer.clearClientState()"
        )) {
            assertTrue(cleanup.contains(holder), "ClientSessionCleanup missing: " + holder);
        }
    }

    @Test
    void gate4Round5RegressionContractsAndCoalescePerformance() throws Exception {
        String dossier = Files.readString(MAIN_JAVA.resolve("item/EncounterDossierItem.java"));
        assertTrue(dossier.contains("InteractionResultHolder.consume(player.getItemInHand(hand))"));

        String plaza = Files.readString(MAIN_JAVA.resolve("city/MotherPlazaStructure.java"));
        assertTrue(plaza.contains("getChunkNow("));
        assertTrue(plaza.contains("motherPlazaLegacy"));

        String mixins = Files.readString(MIXINS_JSON);
        assertTrue(mixins.contains("SpawnEggItemAccessor"));
        String greeneEgg = Files.readString(MAIN_JAVA.resolve("item/GreenePhaseSpawnEggItem.java"));
        assertTrue(greeneEgg.contains("blacklight$byId().remove(null)"));

        String syringe = Files.readString(MAIN_JAVA.resolve("item/ParasiteSyringeItem.java"));
        assertTrue(syringe.contains("var item=stack.getItem();"));

        String vehicleHijack = Files.readString(MAIN_JAVA.resolve("military/vehicle/VehicleHijackSystem.java"));
        String heliHijack = Files.readString(MAIN_JAVA.resolve("military/aircraft/HelicopterHijack.java"));
        assertFalse(vehicleHijack.contains("EntityInteract"));
        assertFalse(heliHijack.contains("EntityInteract"));

        String postEffect = Files.readString(MAIN_JAVA.resolve("client/camera/ClientDevastatorPostEffect.java"));
        assertTrue(postEffect.contains("ShaderPackCompat.afterLevel"));
        assertTrue(postEffect.contains("GreeneMoltRenderer.finishFrame"));
        assertTrue(postEffect.contains("SpiderPainEffect.finishFrame"));

        List<AABB> boxes = new ArrayList<>();
        for (int x = 0; x < 20; x++) {
            for (int z = 0; z < 20; z++) {
                boxes.add(new AABB(x, 0, z, x + 1, 1, z + 1));
            }
        }
        boxes.add(new AABB(100, 0, 100, 101, 1, 101));
        long startNs = System.nanoTime();
        List<AABB> merged = FlyerPhysics.coalesce(boxes);
        long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;
        assertEquals(2, merged.size(), "20x20 grid + 1 isolated box should coalesce to 2 boxes");
        assertTrue(elapsedMs < 200L, "coalesce took too long: " + elapsedMs + "ms");
    }

    @Test
    void gate5ForgeJava17CompatibilityAndInverseViewGuards() throws Exception {
        List<String> java21Hits = new ArrayList<>();
        Pattern mathClamp = Pattern.compile("(?<![A-Za-z0-9_$.])Math\\.clamp\\(");
        Pattern fromNamespace = Pattern.compile("ResourceLocation\\.fromNamespaceAndPath\\(");
        for (Path file : allJavaFiles()) {
            String src = Files.readString(file);
            if (mathClamp.matcher(src).find()) {
                java21Hits.add(MAIN_JAVA.relativize(file) + " uses Math.clamp(");
            }
            if (fromNamespace.matcher(src).find()) {
                java21Hits.add(MAIN_JAVA.relativize(file) + " uses ResourceLocation.fromNamespaceAndPath(");
            }
        }
        assertTrue(java21Hits.isEmpty(), "Java 21 APIs found in Forge 1.20.1 Java 17 codebase: " + java21Hits);

        String wingEffects = Files.readString(MAIN_JAVA.resolve("client/renderer/WingFlightEffects.java"));
        assertTrue(wingEffects.contains("worldPoint("));

        String consumeFracture = Files.readString(MAIN_JAVA.resolve("client/renderer/ConsumeFracture.java"));
        assertTrue(consumeFracture.contains("recoil.cameraPoint("));

        String poseMatrices = Files.readString(MAIN_JAVA.resolve("client/ClientPoseMatrices.java"));
        assertTrue(poseMatrices.contains("determinant("));
    }
}
