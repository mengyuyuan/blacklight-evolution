package com.codex.blacklight.client.renderer;

import com.codex.blacklight.network.RagdollImpactPayload;
import com.codex.blacklight.network.RagdollImpactPayload.CutPlane;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** Local repair for a fatal rake whose world-space path missed the captured animation pose. */
final class ClawSection {
    private ClawSection() {}

    static boolean blade(String edge) {
        return com.codex.blacklight.combat.WeaponCutContact.clawBlade(edge);
    }

    static boolean confirmed(RagdollImpactPayload hit, CutPlane plane) {
        if (!hit.fatal() || !hit.sharp() || (hit.severMask() & 63) == 0 || !blade(plane.edge())
                || (plane.region() != 0 && (plane.region() & hit.severMask()) == 0)) return false;
        var path = plane.path();
        if (path.size() < 2) return false;
        var first = path.get(0);
        for (int i = 1; i < path.size(); i++) {
            var next = path.get(i);
            for (int j = 0; j < first.points().size(); j++) {
                if (next.worldPoint(next.points().get(j)).distanceToSqr(first.worldPoint(first.points().get(j))) > 1e-8)
                    return true;
            }
        }
        return false;
    }

    /** A few model pixels at most. Never project across a gap in a multipart model. */
    static double reach(double width, double height) {
        return Mth.clamp(Math.max(.32 * width, .115 * height), .10, .32);
    }

    /** Bounds only cull work. The witness must be on a rendered triangle. */
    static Vec3 nearest(Vec3 contact, List<Vec3> skin, double reach) {
        Vec3 witness = null;
        double best = reach * reach;
        for (int f = 0; f + 3 < skin.size(); f += 4) {
            var a = skin.get(f);
            for (int j = 1; j <= 2; j++) {
                var b = skin.get(f+j);
                var c = skin.get(f+j+1);
                if (b.subtract(a).cross(c.subtract(a)).lengthSqr() < 1e-16) continue;
                var point = SweptBladeSurface.closest(contact, a, b, c);
                double d = point.distanceToSqr(contact);
                if (d < best) { witness = point; best = d; }
            }
        }
        return witness;
    }

    /** Keep the joint on just one side of a local planar split. The normal stays tied to the stroke. */
    static ContactSection.Plane fit(Vec3 wound, Vec3 normal, Vec3 pivot, List<Vec3> skin) {
        var plane = ContactSection.fit(wound, normal, skin);
        if (plane == null) return null;
        var n = plane.normal();
        double gap = pivot.subtract(plane.point()).dot(n);
        if (Math.abs(gap) <= .001) {
            var shift = n.scale(gap < 0 ? .003 : -.003);
            plane = new ContactSection.Plane(plane.point().add(shift), n);
        }
        return plane;
    }
}
