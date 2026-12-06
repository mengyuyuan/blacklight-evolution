package com.codex.blacklight.client.renderer;

import com.codex.blacklight.infection.TissueCore;
import com.codex.blacklight.infection.TissueGrowth;
import com.codex.blacklight.infection.TissueMorphogenesis;
import com.codex.blacklight.infection.TissueMorphogenesis.Bone;
import com.codex.blacklight.infection.TissueMorphogenesis.Box;
import com.codex.blacklight.infection.TissueMorphogenesis.V;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import software.bernie.geckolib.cache.object.*;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ModdedAnatomyAdaptationTest {
    @Test void moddedBoneNamesMapToExpectedMorphogenesisRolesWithoutSubstringLeaks() {
        assertEquals(1, TissueMorphogenesis.semanticRole("head1"));
        assertEquals(1, TissueMorphogenesis.semanticRole("cranium"));
        assertEquals(0, TissueMorphogenesis.semanticRole("body1"));
        assertEquals(0, TissueMorphogenesis.semanticRole("thorax"));
        assertEquals(0, TissueMorphogenesis.semanticRole("abdomen"));
        assertEquals(0, TissueMorphogenesis.semanticRole("waist"));
        assertEquals(0, TissueMorphogenesis.semanticRole("trunk"));
        assertEquals(6, TissueMorphogenesis.semanticRole("tail1"));
        assertEquals(6, TissueMorphogenesis.semanticRole("caudal"));
        assertEquals(2, TissueMorphogenesis.semanticRole("arm_r1"));
        assertEquals(2, TissueMorphogenesis.semanticRole("rightArm2"));
        assertEquals(3, TissueMorphogenesis.semanticRole("claw_l"));
        assertEquals(2, TissueMorphogenesis.semanticRole("pincer_r"));
        assertEquals(2, TissueMorphogenesis.semanticRole("wingRight1"));
        assertEquals(5, TissueMorphogenesis.semanticRole("femur_l"));
        assertEquals(4, TissueMorphogenesis.semanticRole("leg_br"));
        assertEquals(3, TissueMorphogenesis.semanticRole("fl_leg"));

        assertEquals(-1, TissueMorphogenesis.semanticRole("heart"));
        assertEquals(-1, TissueMorphogenesis.semanticRole("reinforcedCore"));
        assertEquals(-1, TissueMorphogenesis.semanticRole("gearbox"));
    }

    @Test void moddedBoneNamesMapConsistentlyInConsumeAnatomy() {
        assertEquals(ConsumeAnatomy.HEAD, ConsumeAnatomy.named("head1", -1));
        assertEquals(ConsumeAnatomy.HEAD, ConsumeAnatomy.named("cranium", -1));
        assertEquals(ConsumeAnatomy.BODY, ConsumeAnatomy.named("body1", -1));
        assertEquals(ConsumeAnatomy.BODY, ConsumeAnatomy.named("thorax", -1));
        assertEquals(ConsumeAnatomy.BODY, ConsumeAnatomy.named("abdomen", -1));
        assertEquals(ConsumeAnatomy.BODY, ConsumeAnatomy.named("waist", -1));
        assertEquals(ConsumeAnatomy.BODY, ConsumeAnatomy.named("trunk", -1));
        assertEquals(ConsumeAnatomy.TAIL, ConsumeAnatomy.named("tail1", -1));
        assertEquals(ConsumeAnatomy.TAIL, ConsumeAnatomy.named("caudal", -1));
        assertEquals(ConsumeAnatomy.RIGHT_ARM, ConsumeAnatomy.named("arm_r1", -1));
        assertEquals(ConsumeAnatomy.RIGHT_ARM, ConsumeAnatomy.named("rightArm2", -1));
        assertEquals(ConsumeAnatomy.LEFT_ARM, ConsumeAnatomy.named("claw_l", -1));
        assertEquals(ConsumeAnatomy.RIGHT_ARM, ConsumeAnatomy.named("pincer_r", -1));
        assertEquals(ConsumeAnatomy.RIGHT_ARM, ConsumeAnatomy.named("wingRight1", -1));
        assertEquals(ConsumeAnatomy.LEFT_LEG, ConsumeAnatomy.named("femur_l", -1));
        assertEquals(ConsumeAnatomy.RIGHT_LEG, ConsumeAnatomy.named("leg_br", -1));
        assertEquals(ConsumeAnatomy.LEFT_ARM, ConsumeAnatomy.named("fl_leg", -1));
    }

    @Test void envelopeBoundsAndSpinesScaleCleanlyFromTinyToBoss() {
        assertEquals(0.35F, NativeEnvelopeVisuals.clampWidth(0.1F), 1e-5F);
        assertEquals(2.5F, NativeEnvelopeVisuals.clampWidth(2.5F), 1e-5F);
        assertEquals(6.0F, NativeEnvelopeVisuals.clampWidth(20.0F), 1e-5F);

        assertEquals(0.35F, NativeEnvelopeVisuals.clampHeight(0.15F), 1e-5F);
        assertEquals(3.2F, NativeEnvelopeVisuals.clampHeight(3.2F), 1e-5F);
        assertEquals(8.0F, NativeEnvelopeVisuals.clampHeight(30.0F), 1e-5F);

        assertEquals(0, NativeEnvelopeVisuals.spineCount(200L, 0L));
        assertEquals(3, NativeEnvelopeVisuals.spineCount(1200L, 0L));
        assertEquals(4, NativeEnvelopeVisuals.spineCount(TissueGrowth.ANCIENT_TICKS, 0L));
        assertEquals(4, NativeEnvelopeVisuals.spineCount(1200L, 1L));
        assertEquals(5, NativeEnvelopeVisuals.spineCount(TissueGrowth.ANCIENT_TICKS, 2L));
        assertEquals(5, NativeEnvelopeVisuals.spineCount(1200L, 3L));
    }

    @Test void geoNativeGeometryIgnoresZeroThicknessDecorativePlanes() {
        var bone = new GeoBone(null, "tendril_1", false, 0D, false, false);
        var points = new GeoVertex[]{
                new GeoVertex(0, 0, 0), new GeoVertex(10 / 16D, 0, 0),
                new GeoVertex(10 / 16D, 0, 10 / 16D), new GeoVertex(0, 0, 10 / 16D)
        };
        var topPoints = new GeoVertex[]{
                new GeoVertex(0, 8 / 16D, 0), new GeoVertex(10 / 16D, 8 / 16D, 0),
                new GeoVertex(10 / 16D, 8 / 16D, 10 / 16D), new GeoVertex(0, 8 / 16D, 10 / 16D)
        };
        var quad = new GeoQuad(points, new Vector3f(0, 1, 0), Direction.UP);
        var topQuad = new GeoQuad(topPoints, new Vector3f(0, 1, 0), Direction.UP);
        bone.getCubes().add(new GeoCube(new GeoQuad[]{quad}, Vec3.ZERO, new Vec3(0.4, 0, 0.5), new Vec3(10, 0, 10), 0, false));
        bone.getCubes().add(new GeoCube(new GeoQuad[]{quad, topQuad}, Vec3.ZERO, Vec3.ZERO, new Vec3(4, 8, 4), 0, false));
        var geom = new GeoNativeGeometry(new BakedGeoModel(List.of(bone), null));
        assertEquals(1, geom.cubeCount());
    }

    @Test void multiSegmentLimbGrowsExtremityOnlyOnDistalBone() {
        var torso = new Bone("root/body", 0, new Box(new V(-4, 0, -2), new V(4, 12, 2)), new V(0, -1, 0), new V(0, 0, -1), new V(1, 0, 0), new V(0, 6, 0));
        var thigh = new Bone("root/RightLeg", 4, new Box(new V(-2, 0, -2), new V(2, 8, 2)), new V(0, -1, 0), new V(0, 0, -1), new V(1, 0, 0), new V(-2, 16, 0));
        var shin = new Bone("root/RightLeg/rightForLeg", 4, new Box(new V(-2, 0, -2), new V(2, 8, 2)), new V(0, -1, 0), new V(0, 0, -1), new V(1, 0, 0), new V(-2, 24, 0));
        var plan = TissueMorphogenesis.generate(1L, List.of(torso, thigh, shin), true);
        var thighRegion = plan.regions().stream().filter(r -> r.part().equals("root/RightLeg")).findFirst().orElseThrow();
        var shinRegion = plan.regions().stream().filter(r -> r.part().equals("root/RightLeg/rightForLeg")).findFirst().orElseThrow();
        assertTrue(thighRegion.meshes().stream().noneMatch(m -> m.name().startsWith("claw_") || m.name().startsWith("blade_") || m.name().equals("ulnar_blade")));
        assertTrue(shinRegion.meshes().stream().anyMatch(m -> m.name().startsWith("claw_") || m.name().startsWith("blade_")));
    }

    @Test void hornOrganStaysSingleNarrowObsidianCrestClearingEyes() {
        var head = new Bone("root/head", 1, new Box(new V(-5, -5, -5), new V(5, 5, 5)), new V(0, -1, 0), new V(0, 0, -1), new V(1, 0, 0), new V(0, 12, 0));
        var meshes = TissueMorphogenesis.functional(TissueCore.HORN, head, 1, 42L);
        assertEquals(1, meshes.size());
        var crown = meshes.get(0);
        assertEquals("ramming_horn_crown", crown.name());
        float[] mature = crown.stages()[2];
        float maxAbsX = 0F, maxUp = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < mature.length; i += 3) {
            maxAbsX = Math.max(maxAbsX, Math.abs(mature[i]));
            maxUp = Math.max(maxUp, -mature[i + 1]);
        }
        assertTrue(maxAbsX < 2.0F, "central crest must clear lateral predator eyes at +/-2.25F, got " + maxAbsX);
        assertTrue(maxUp < 5.0F, "horn crest must stay below head upper projection bound: " + maxUp);
        for (var face : crown.faces()) {
            int mat = (int) face[4];
            assertTrue(mat != 4 && mat != 7, "ramming_horn_crown must use obsidian/crimson palette, got " + mat);
        }
    }

    @Test void largeModdedCostalArchStaysDarkAndBounded() {
        var largeTorso = new Bone("root/body", 0, new Box(new V(-8, -8, -12), new V(8, 8, 12)), new V(0, 1, 0), new V(0, 0, -1), new V(1, 0, 0), new V(0, 16, 0));
        var plan = TissueMorphogenesis.generate(TissueGrowth.mix(77L), List.of(largeTorso), true);
        var bodyRegion = plan.regions().get(0);
        var ribs = bodyRegion.meshes().stream().filter(m -> m.name().startsWith("costal_arch_")).toList();
        assertFalse(ribs.isEmpty());
        for (var rib : ribs) {
            for (var face : rib.faces()) {
                int mat = (int) face[4];
                assertTrue(mat == 1 || mat == 3 || mat == 6, "costal_arch must use obsidian/crimson palette, got " + mat);
            }
            float maxAbsY = 0F;
            float[] mature = rib.stages()[2];
            for (int i = 1; i < mature.length; i += 3) maxAbsY = Math.max(maxAbsY, Math.abs(mature[i]));
            assertTrue(maxAbsY <= 10.5F, "costal_arch must not flare excessively beyond large beast height: " + maxAbsY);
        }
    }

    @Test void largeModdedGlandAndCarapaceStayCompact() {
        var largeTorso = new Bone("root/body", 0, new Box(new V(-8, -8, -12), new V(8, 8, 12)), new V(0, 1, 0), new V(0, 0, -1), new V(1, 0, 0), new V(0, 16, 0));
        var plan = TissueMorphogenesis.generate(TissueGrowth.mix(77L), List.of(largeTorso), true);
        var bodyRegion = plan.regions().get(0);
        var gland = bodyRegion.meshes().stream().filter(m -> m.name().equals("tendril_gland")).findFirst().orElseThrow();
        float maxAbsX = 0F;
        for (int i = 0; i < gland.stages()[2].length; i += 3) maxAbsX = Math.max(maxAbsX, Math.abs(gland.stages()[2][i]));
        assertTrue(maxAbsX <= 10.5F, "tendril_gland must sit flush on large torso flank: " + maxAbsX);
        for (var m : bodyRegion.meshes()) {
            if (!m.name().startsWith("scapular_plate_") && !m.name().startsWith("shoulder_crest_")) continue;
            float maxAbsY = 0F;
            for (int i = 1; i < m.stages()[2].length; i += 3) maxAbsY = Math.max(maxAbsY, Math.abs(m.stages()[2][i]));
            assertTrue(maxAbsY <= 12.5F, m.name() + " must stay compact on large torso: " + maxAbsY);
        }
    }
}
