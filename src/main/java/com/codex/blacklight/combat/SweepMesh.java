package com.codex.blacklight.combat;

import com.codex.blacklight.combat.WeaponCutContact.Face;
import com.codex.blacklight.combat.WeaponCutContact.Triangle;
import com.codex.blacklight.power.PowerForm;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.*;
import java.util.function.Function;

/** Immutable indices for the authoritative sweep. A shared corner is identical
 * only within one bone. Preserve the original triangle order, sharp edges,
 * root/tip positions and authored profile samples for networked cuts. */
final class SweepMesh {
    private record Corner(String bone, Vec3 point) {}
    private record Surface(String edge, int a, int b, int c, int root, int tip, int profile, boolean sharp) {}
    private record Joint(String name, int[] indices) {}

    private final Vec3[] points;
    private final Joint[] joints;
    private final Surface[] faces;
    private final int[][] profiles;

    static SweepMesh load(PowerForm form) {
        var source = new ArrayList<>(WeaponCutContact.geometry(form));
        source.addAll(WeaponCutContact.bluntGeometry(form));
        return new SweepMesh(source);
    }

    SweepMesh(List<Face> source) {
        Map<Corner, Integer> vertices = new LinkedHashMap<>();
        Map<List<Integer>, Integer> curves = new LinkedHashMap<>();
        faces = new Surface[source.size()];
        for (int i = 0; i < source.size(); ++i) {
            Face f = source.get(i);
            var key = new ArrayList<Integer>(f.profile().size());
            for (var v : f.profile()) key.add(index(vertices, f, v));
            int profile = curves.computeIfAbsent(key, unused -> curves.size());
            faces[i] = new Surface(f.edge(), index(vertices, f, f.a()), index(vertices, f, f.b()),
                    index(vertices, f, f.c()), index(vertices, f, f.root()), index(vertices, f, f.tip()),
                    profile, f.sharp());
        }
        points = new Vec3[vertices.size()];
        Map<String, List<Integer>> bindings = new LinkedHashMap<>();
        vertices.forEach((corner, id) -> {
            points[id] = corner.point();
            bindings.computeIfAbsent(corner.bone(), unused -> new ArrayList<>()).add(id);
        });
        joints = bindings.entrySet().stream()
                .map(entry -> new Joint(entry.getKey(), indices(entry.getValue()))).toArray(Joint[]::new);
        profiles = curves.keySet().stream().map(SweepMesh::indices).toArray(int[][]::new);
    }

    private static int index(Map<Corner, Integer> ids, Face face, Vec3 point) {
        return ids.computeIfAbsent(new Corner(face.bone(), point), unused -> ids.size());
    }

    private static int[] indices(List<Integer> source) {
        return source.stream().mapToInt(Integer::intValue).toArray();
    }

    boolean isEmpty() { return faces.length == 0; }

    /** A whip tip is already in its pose, with no animated hand deformation. */
    List<Triangle> pose(Vec3 offset, Function<String, Matrix4f> transform,
                        Function<String, WeaponAttackScales.Shape> scale, boolean hook) {
        var posed = new Vec3[points.length];
        var temp = new Vector3f();
        for (Joint joint : joints) {
            Matrix4f matrix = transform.apply(joint.name());
            var shape = scale != null && joint.name().startsWith("Hand_") ? scale.apply(joint.name()) : null;
            for (int id : joint.indices()) {
                Vec3 p = points[id];
                temp.set((float)p.x, (float)p.y, (float)p.z);
                if (shape != null) shape.point(temp);
                matrix.transformPosition(temp);
                posed[id] = new Vec3(temp.x + offset.x, temp.y + offset.y, temp.z + offset.z);
            }
        }
        var curves = new ArrayList<List<Vec3>>(profiles.length);
        for (int[] profile : profiles) {
            if (profile.length == 2) {
                curves.add(List.of(posed[profile[0]], posed[profile[1]]));
            } else {
                var line = new Vec3[profile.length];
                for (int i = 0; i < line.length; i++) line[i] = posed[profile[i]];
                curves.add(List.of(line));
            }
        }
        var result = new Triangle[faces.length];
        for (int i = 0; i < faces.length; i++) {
            Surface f = faces[i];
            String edge = hook ? WeaponCutContact.WHIP_HOOK + "/" + f.edge() : f.edge();
            result[i] = new Triangle(edge, posed[f.a()], posed[f.b()], posed[f.c()], posed[f.root()],
                    posed[f.tip()], curves.get(f.profile()), f.sharp());
        }
        return List.of(result);
    }
}
