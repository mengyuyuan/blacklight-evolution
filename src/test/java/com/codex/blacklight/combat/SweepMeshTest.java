package com.codex.blacklight.combat;

import com.codex.blacklight.power.PowerForm;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

class SweepMeshTest {
    private static Vec3 reference(Vec3 p, WeaponCutContact.Face f, PowerForm form,
                                  Matrix4f matrix, WeaponAttackScales.Shape shape, Vec3 origin) {
        var v = shape == null ? p : WeaponCutContact.surface(p, form, f.bone(), shape);
        return new Vec3(matrix.transformPosition(v.toVector3f())).add(origin);
    }

    @Test void sharedMeshKeepsProfilesOrderedAndReadOnlyAcrossViews() {
        for (var form : List.of(PowerForm.CLAWS, PowerForm.BLADE, PowerForm.WHIPFIST)) {
            var mesh = WeaponCutContact.sweepMesh(form);
            var edges = WeaponCutContact.geometry(form);
            for (String joint : List.of("Hand_R", "Hand_L")) {
                var expected = new LinkedHashMap<String, List<Vec3>>();
                for (var face : edges) if (joint.equals(face.bone())) expected.putIfAbsent(face.edge(), face.profile());
                var actual = WeaponCutContact.sharpProfiles(form, joint);
                assertEquals(new ArrayList<>(expected.entrySet()), new ArrayList<>(actual.entrySet()));
                if (!actual.isEmpty()) {
                    assertSame(actual, WeaponCutContact.sharpProfiles(form, joint));
                    assertThrows(UnsupportedOperationException.class, actual::clear);
                    assertThrows(UnsupportedOperationException.class, actual.values().iterator().next()::clear);
                }
            }
            WeaponCutContact.prepare();
            assertSame(edges, WeaponCutContact.geometry(form));
            assertSame(mesh, WeaponCutContact.sweepMesh(form));
        }
        assertTrue(WeaponCutContact.sharpProfiles(PowerForm.HAMMERFISTS, "Hand_R").isEmpty());
        assertTrue(WeaponCutContact.bluntGeometry(PowerForm.WHIPFIST).isEmpty());
    }

    @Test void matchesTheFullPerTrianglePoseAtEveryVertex() {
        for (PowerForm form : List.of(PowerForm.BLADE, PowerForm.CLAWS, PowerForm.WHIPFIST)) {
            var source = new ArrayList<>(WeaponCutContact.geometry(form));
            source.addAll(WeaponCutContact.bluntGeometry(form));
            var mesh = WeaponCutContact.sweepMesh(form);
            assertFalse(mesh.isEmpty());
            for (int index = 0; index < 4; index++) {
                boolean hook = form == PowerForm.WHIPFIST && index % 2 == 1;
                var calls = new HashSet<String>();
                var right = new Matrix4f().translate(-.14F, .085F, -.77F).rotateXYZ(.4F, .15F * index, .85F).scale(.9375F);
                var left = new Matrix4f().translate(.24F, -.14F, .53F).rotateZYX(.26F, .13F, .61F * index).scale(1.08F);
                Function<String, Matrix4f> mat = bone -> bone.endsWith("_L") ? left : right;
                var bent = new WeaponAttackScales.Shape(1.3F, .94F, .75F, .82F, 1.21F, 1.1F);
                Function<String, WeaponAttackScales.Shape> deform = form == PowerForm.WHIPFIST ? null :
                        bone -> bone.endsWith("_L") ? WeaponAttackScales.Shape.IDENTITY : bent;
                Vec3 at = new Vec3(-22.4, 61.01, index % 2 == 1 ? 24_000_000.125 : 1.9);
                var live = mesh.pose(at, bone -> {
                    assertTrue(calls.add(bone), "each matrix should be resolved only once");
                    return mat.apply(bone);
                }, deform, hook);
                assertEquals(source.size(), live.size());
                for (int i = 0; i < source.size(); ++i) {
                    var f = source.get(i);
                    var actual = live.get(i);
                    var shape = deform == null ? null : deform.apply(f.bone());
                    var matrix = mat.apply(f.bone());
                    assertEquals(hook ? WeaponCutContact.WHIP_HOOK + "/" + f.edge() : f.edge(), actual.edge());
                    assertEquals(f.sharp(), actual.sharp());
                    assertEquals(reference(f.a(), f, form, matrix, shape, at), actual.a());
                    assertEquals(reference(f.b(), f, form, matrix, shape, at), actual.b());
                    assertEquals(reference(f.c(), f, form, matrix, shape, at), actual.c());
                    assertEquals(reference(f.root(), f, form, matrix, shape, at), actual.root());
                    assertEquals(reference(f.tip(), f, form, matrix, shape, at), actual.tip());
                    assertEquals(f.profile().size(), actual.profile().size());
                    for (int j = 0; j < f.profile().size(); j++) {
                        assertEquals(reference(f.profile().get(j), f, form, matrix, shape, at), actual.profile().get(j));
                    }
                }
            }
        }
    }
}
