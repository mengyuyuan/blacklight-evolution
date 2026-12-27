package com.codex.blacklight.client;

import org.junit.jupiter.api.Test;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class ShaderPackShadowPassTest {
    @Test void combatRimIsDirectionalBoundedAndRespectsZeroStrength(){
        assertEquals(0,CombatCinematics.rimAlpha(0,1,-1));
        assertEquals(68,CombatCinematics.rimAlpha(4,1,-1));
        assertEquals(CombatCinematics.rimAlpha(1,1,-1),CombatCinematics.rimAlpha(1,-1,1));
        assertTrue(CombatCinematics.rimAlpha(1,1,-1)>CombatCinematics.rimAlpha(1,1,1));
        assertEquals(CombatCinematics.rimAlpha(1,0,-1),CombatCinematics.rimAlpha(1,0,1));
    }


    @Test
    void collectorsShareOneCameraPassEvenIfThePackOmitsVanillaSky() {
        assertTrue(ShaderPackCompat.beginPosePass(true,false,false,false,false));
        assertFalse(ShaderPackCompat.beginPosePass(false,true,false,false,false));
        assertFalse(ShaderPackCompat.beginPosePass(true,false,true,true,false));
        assertFalse(ShaderPackCompat.beginPosePass(false,true,true,true,false));
        assertTrue(ShaderPackCompat.beginPosePass(false,true,true,false,false));
        assertFalse(ShaderPackCompat.beginPosePass(false,true,true,false,true));
        assertFalse(ShaderPackCompat.beginPosePass(false,false,true,false,false));
    }

    @Test
    void shadowPassReturnsFalseWhenApiAbsent() {
        assertFalse(ShaderPackCompat.shadowPass());
    }

    @Test
    void shadowPassTracksLiveToggleWithoutCaching() throws Exception {
        Field apiField = ShaderPackCompat.class.getDeclaredField("api");
        Field shadowField = ShaderPackCompat.class.getDeclaredField("shadowPassHandle");
        Field checkedField = ShaderPackCompat.class.getDeclaredField("checked");
        Field checkedAtField = ShaderPackCompat.class.getDeclaredField("checkedAt");
        Field cachedField = ShaderPackCompat.class.getDeclaredField("cached");
        for (Field f : List.of(apiField, shadowField, checkedField, checkedAtField, cachedField)) {
            f.setAccessible(true);
        }

        Object prevApi = apiField.get(null);
        Object prevShadow = shadowField.get(null);
        boolean prevChecked = checkedField.getBoolean(null);
        long prevCheckedAt = checkedAtField.getLong(null);
        boolean prevCached = cachedField.getBoolean(null);
        try {
            AtomicBoolean flag = new AtomicBoolean(false);
            MethodHandle handle = MethodHandles.publicLookup()
                    .findVirtual(AtomicBoolean.class, "get", MethodType.methodType(boolean.class))
                    .asType(MethodType.methodType(boolean.class, Object.class));

            apiField.set(null, flag);
            shadowField.set(null, handle);
            checkedField.setBoolean(null, true);
            checkedAtField.setLong(null, System.nanoTime());
            cachedField.setBoolean(null, true);

            assertFalse(ShaderPackCompat.shadowPass());
            flag.set(true);
            assertTrue(ShaderPackCompat.shadowPass());
            flag.set(false);
            assertFalse(ShaderPackCompat.shadowPass());
            flag.set(true);
            assertTrue(ShaderPackCompat.shadowPass());
        } finally {
            apiField.set(null, prevApi);
            shadowField.set(null, prevShadow);
            checkedField.setBoolean(null, prevChecked);
            checkedAtField.setLong(null, prevCheckedAt);
            cachedField.setBoolean(null, prevCached);
        }
    }

    @Test
    void allWorldCaptureSitesGuardAgainstShadowPass() throws Exception {
        List<String> files = List.of(
                "src/main/java/com/codex/blacklight/client/renderer/WeaponTrailRenderer.java",
                "src/main/java/com/codex/blacklight/client/renderer/WhipTetherRenderer.java",
                "src/main/java/com/codex/blacklight/client/renderer/DevastatorEffectRenderer.java",
                "src/main/java/com/codex/blacklight/client/renderer/InfectedLimbTrails.java",
                "src/main/java/com/codex/blacklight/client/renderer/EvolvedCombatFx.java",
                "src/main/java/com/codex/blacklight/client/renderer/EvolvedVariantFx.java",
                "src/main/java/com/codex/blacklight/client/renderer/ConsumeBladeContact.java",
                "src/main/java/com/codex/blacklight/client/renderer/ConsumeTrauma.java",
                "src/main/java/com/codex/blacklight/client/renderer/ChestConsumeTendrils.java",
                "src/main/java/com/codex/blacklight/client/renderer/ConsumeExteriorWrap.java",
                "src/main/java/com/codex/blacklight/client/renderer/QuillReception.java",
                "src/main/java/com/codex/blacklight/client/renderer/ShieldShardEffects.java",
                "src/main/java/com/codex/blacklight/client/model/BlockShieldModel.java",
                "src/main/java/com/codex/blacklight/client/renderer/WingFlightEffects.java",
                "src/main/java/com/codex/blacklight/client/model/BlackwatchModel.java",
                "src/main/java/com/codex/blacklight/client/renderer/ConsumeFracture.java",
                "src/main/java/com/codex/blacklight/client/renderer/GreeneMoltRenderer.java",
                "src/main/java/com/codex/blacklight/client/renderer/GreeneGoddessRenderer.java",
                "src/main/java/com/codex/blacklight/client/renderer/SpiderBoneMesh.java",
                "src/main/java/com/codex/blacklight/client/renderer/GreeneEncounterRenderer.java",
                "src/main/java/com/codex/blacklight/client/renderer/GoddessHandRenderer.java",
                "src/main/java/com/codex/blacklight/client/model/PrecisionWingModel.java",
                "src/main/java/com/codex/blacklight/client/model/SovereignWingModel.java",
                "src/main/java/com/codex/blacklight/client/model/MercerPlayerMesh.java",
                "src/main/java/com/codex/blacklight/client/renderer/layer/SovereignWingLayer.java",
                "src/main/java/com/codex/blacklight/client/renderer/InfectedHostRenderer.java",
                "src/main/java/com/codex/blacklight/client/renderer/SupremeHunterRenderer.java",
                "src/main/java/com/codex/blacklight/client/renderer/BlacklightCreatureRenderer.java",
                "src/main/java/com/codex/blacklight/client/renderer/AnatomicalGeoRenderer.java",
                "src/main/java/com/codex/blacklight/client/renderer/BlacklightHydraRenderer.java",
                "src/main/java/com/codex/blacklight/client/renderer/GreeneTendrilPodRenderer.java",
                "src/main/java/com/codex/blacklight/client/renderer/GoddessEmplacementRenderer.java",
                "src/main/java/com/codex/blacklight/client/renderer/NativeInfectionVisuals.java"
        );
        for (String rel : files) {
            String src = Files.readString(Path.of(rel));
            assertTrue(src.contains("ShaderPackCompat.shadowPass()"), "Missing shadowPass guard in " + rel);
        }
        assertTrue(Files.readString(Path.of("src/main/java/com/codex/blacklight/client/CombatCinematics.java"))
                .contains("!ShaderPackCompat.active()"));
        assertTrue(Files.readString(Path.of("src/main/java/com/codex/blacklight/client/camera/ClientDevastatorPostEffect.java"))
                .contains("!com.codex.blacklight.client.ShaderPackCompat.active()"));
    }

    @Test
    void precisionWingLodDecimatesBothMainTiersAndSpiderCurlsThinPlateEdges() {
        var wing = new com.codex.blacklight.client.model.PrecisionWingModel();
        int standardTris = wing.lodTriangles(false);
        int shaderTris = wing.lodTriangles(true);
        assertTrue(standardTris > 5000 && standardTris < 50000, "Unexpected standard LOD tris: " + standardTris);
        assertTrue(shaderTris > 3000 && shaderTris < 25000, "Unexpected shader LOD tris: " + shaderTris);
        assertTrue(shaderTris < standardTris);

        assertTrue(com.codex.blacklight.client.renderer.SpiderBoneMesh.isThinPlate(3.36, 0.90, 0.02));
        assertFalse(com.codex.blacklight.client.renderer.SpiderBoneMesh.isThinPlate(1.23, 0.02, 0.02));
        assertFalse(com.codex.blacklight.client.renderer.SpiderBoneMesh.isThinPlate(1.0, 1.0, 1.0));
        float broad = 3.36F * 0.90F;
        float sliver = 3.36F * 0.02F;
        assertTrue(com.codex.blacklight.client.renderer.SpiderBoneMesh.keepThinPlateQuad(broad * broad, broad * broad));
        assertFalse(com.codex.blacklight.client.renderer.SpiderBoneMesh.keepThinPlateQuad(sliver * sliver, broad * broad));

        int totalFaces = 120;
        float[] dense = new float[totalFaces * 24];
        for (int f = 0; f < totalFaces; f++) {
            int i = f * 24;
            float offset = (f % 3) * 0.01F;
            dense[i] = 0F; dense[i + 1] = 1F; dense[i + 2] = 0F; dense[i + 3] = 0F;
            dense[i + 4] = offset; dense[i + 5] = 0F; dense[i + 6] = offset; dense[i + 7] = 0.1F; dense[i + 8] = 0.2F;
            dense[i + 9] = offset + 0.04F; dense[i + 10] = 0F; dense[i + 11] = offset; dense[i + 12] = 0.2F; dense[i + 13] = 0.2F;
            dense[i + 14] = offset + 0.04F; dense[i + 15] = 0F; dense[i + 16] = offset + 0.04F; dense[i + 17] = 0.2F; dense[i + 18] = 0.3F;
            dense[i + 19] = offset; dense[i + 20] = 0F; dense[i + 21] = offset + 0.04F; dense[i + 22] = 0.1F; dense[i + 23] = 0.3F;
        }
        float[] lod = com.codex.blacklight.client.renderer.SpiderBoneMesh.buildShaderLod(dense);
        assertTrue(lod != null && lod.length > 0 && lod.length < dense.length,
                "Expected shader LOD to decimate overlapping dense micro-quads");
    }
}
