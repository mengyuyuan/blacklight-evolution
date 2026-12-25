package com.codex.blacklight.client.model;

import com.codex.blacklight.client.model.BlacklightPlayerModel.BakedVertex;
import java.util.HashMap;
import java.util.List;

/**
 * A skin seam can share a position but not its UVs or face normal. A hinge can
 * share rest coordinates but not its animation weights. Index the two independent
 * transforms at bake time and keep all authored corners in submission order.
 * Each model owns its working arrays. No player poses survive into the next draw.
 */
final class SkinPatch {
    private record Sample(float x, float y, float z, int first, int second, float blend,
                          int leg, int knee, float foot) {
        Sample(BakedVertex v, boolean normal) {
            this(normal?v.nx:v.px,normal?v.ny:v.py,normal?v.nz:v.pz,
                    v.first,v.second,v.secondWeight,v.legJoint,v.kneeJoint,v.footFactor);
        }
    }

    final BakedVertex[] positions, normals;
    final int[] corners, packed;
    final com.codex.blacklight.client.renderer.QuadUv[] uv;
    final float[] xyz, normalData;
    int[] normalSlots;
    // Model-space positions only. The draw matrix, material, visibility and normals stay pass-local.
    float[] local;
    long generation;
    float spread, flap;

    /** Patches sharing a skeleton and a pose can also share their transformed
     * directions. UV seams and colours stay local to each patch. The caller
     * resets the packed (24 bit) values before each draw, including shadows. */
    static int[] shareDirections(List<SkinPatch> patches) {
        var slots = new HashMap<Sample,Integer>();
        for (var patch : patches) {
            patch.normalSlots = new int[patch.normals.length];
            for (int i=0; i<patch.normals.length; i++) {
                var key = new Sample(patch.normals[i], true);
                patch.normalSlots[i] = slots.computeIfAbsent(key, ignored -> slots.size());
            }
        }
        return new int[slots.size()];
    }

    SkinPatch(List<BakedVertex> vertices) {
        var pos = new HashMap<Sample,Integer>();
        var dir = new HashMap<Sample,Integer>();
        corners = new int[vertices.size()*4];
        int at = 0;
        for (var v : vertices) {
            corners[at++] = pos.computeIfAbsent(new Sample(v,false), ignored -> pos.size()) * 3;
            corners[at++] = dir.computeIfAbsent(new Sample(v,true), ignored -> dir.size());
            corners[at++] = Float.floatToRawIntBits(v.u);
            corners[at++] = Float.floatToRawIntBits(v.v);
        }
        uv = com.codex.blacklight.client.renderer.QuadUv.skin(corners);
        positions = new BakedVertex[pos.size()];
        normals = new BakedVertex[dir.size()];
        for (int i=0; i<vertices.size(); i++) {
            positions[corners[i*4]/3] = vertices.get(i);
            normals[corners[i*4+1]] = vertices.get(i);
        }
        xyz = new float[positions.length*3];
        normalData = new float[normals.length*3];
        packed = new int[normals.length];
    }
}
