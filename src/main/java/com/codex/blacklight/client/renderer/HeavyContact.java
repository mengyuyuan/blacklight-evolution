package com.codex.blacklight.client.renderer;

import com.codex.blacklight.combat.HeavyConsumeMove;
import org.joml.Vector3f;

import java.util.IdentityHashMap;
import java.util.List;

import static com.codex.blacklight.client.renderer.ConsumeFracture.V;

/** Per grapple, owned by the weak victim session. Never retain a player,
 * a level, a pose stack or a live buffer. All coordinates are model local. */
final class HeavyContact {
    static final class Strike {
        final float time, force;
        final boolean right;
        final int region;
        final Vector3f point, inward, tangent, velocity, hand;

        Strike(float time, Vector3f point, Vector3f inward, Vector3f tangent,
               Vector3f velocity, Vector3f hand, boolean right, int region) {
            this.region = region;
            this.time = time;
            this.point = new Vector3f(point);
            this.inward = unit(inward, new Vector3f(0, 0, 1));
            this.velocity = new Vector3f(velocity);
            float speed = velocity.length();
            this.force = Math.min(1.36F, .86F + .78F * speed);
            this.right = right;
            this.hand = new Vector3f(hand);
            // Prefer travel projected onto the struck triangle. The vector
            // between two probes in the same sample may span different hands.
            var travel = new Vector3f(velocity).fma(-velocity.dot(this.inward), this.inward);
            var edge = new Vector3f(tangent).fma(-tangent.dot(this.inward), this.inward);
            this.tangent = travel.lengthSquared() > .0025F ? travel.normalize() : unit(edge, perpendicular(this.inward));
        }
    }

    private final Strike[] hits = new Strike[2];
    private final Vector3f[] last = {new Vector3f(), new Vector3f()};
    private final Vector3f[] speed = {new Vector3f(), new Vector3f()};
    private float sample = Float.NaN;
    final Vector3f spanAtStrike = new Vector3f();

    static Vector3f unit(Vector3f vector, Vector3f fallback) {
        float n = vector.lengthSquared();
        return n > 1e-8F && Float.isFinite(n) ? new Vector3f(vector).normalize() : new Vector3f(fallback);
    }

    static Vector3f perpendicular(Vector3f n) {
        return new Vector3f(Math.abs(n.y) > .9F ? 1 : 0, Math.abs(n.y) > .9F ? 0 : 1, 0).cross(n).normalize();
    }

    void hands(float tick, Vector3f left, Vector3f right) {
        // Integrate in game ticks, not frames. Repeated passes at the same
        // instant and the shadow camera must never inject a second impulse.
        if (!Float.isFinite(tick) || !left.isFinite() || !right.isFinite()) return;
        float dt = tick - sample;
        if (dt <= .0001F) return;
        for (int i = 0; i < 2; i++) {
            Vector3f now = i == 0 ? left : right;
            if (dt > 0 && dt <= 2.5F) {
                var delta = new Vector3f(now).sub(last[i]).div(dt);
                if (delta.lengthSquared() > 2.25F) delta.normalize(1.5F);
                speed[i].lerp(delta, 1 - (float)Math.exp(-dt * 2.3));
            } else speed[i].zero();
            last[i].set(now);
        }
        sample = tick;
    }

    void attach(HeavyConsumeMove move, int index, float tick, Vector3f point, Vector3f normal,
                Vector3f stroke, Vector3f left, Vector3f right, int region) {
        if (index < 0 || index > 1 || !Float.isFinite(tick) || !point.isFinite() || !normal.isFinite()
                || normal.lengthSquared() < 1e-8F || !left.isFinite() || !right.isFinite()) return;
        var old = hits[index];
        if (old != null) {
            // The same barycentric site follows the joint, but the direction
            // and amount of the original blow are immutable.
            old.point.set(point);
            return;
        }
        if (index == 1) spanAtStrike.set(right).sub(left);
        boolean useRight = move == HeavyConsumeMove.LASH || move == HeavyConsumeMove.ORIGINAL
                || point.distanceSquared(right) - .10F * speed[1].lengthSquared()
                 < point.distanceSquared(left) - .10F * speed[0].lengthSquared();
        int i = useRight ? 1 : 0;
        hits[index] = new Strike(tick, point, normal, stroke, speed[i], useRight ? right : left, useRight, region);
    }

    Strike hit(int i) { return hits[i]; }

    // Preserve the posed surface at detachment, not the entire mob renderer.
    // Store rest positions relative to the support point and the original
    // normals in local coordinates. A changing camera must not rotate the scar.
    private record Skin(float[] vertices, int stride) {}
    private final IdentityHashMap<Object, Skin> locked = new IdentityHashMap<>();
    private int stored;
    static final int MAX_VERTICES = 49152;

    void lock(Object layer, List<V> vertices, int stride, Vector3f origin, org.joml.Quaternionf rotation,
              boolean readOnly) {
        var saved = locked.get(layer);
        int count = vertices.size();
        if (stride != 3 && stride != 4) return;
        if (saved == null) {
            if (readOnly || count == 0 || count > MAX_VERTICES - stored || count % stride != 0) return;
            float[] pos = new float[count * 6];
            var inverse = new org.joml.Quaternionf(rotation).conjugate();
            var n = new Vector3f();
            int j = 0;
            for (var v : vertices) {
                n.set(v.nx,v.ny,v.nz).rotate(inverse);
                pos[j++] = v.p.x - origin.x;
                pos[j++] = v.p.y - origin.y;
                pos[j++] = v.p.z - origin.z;
                pos[j++] = n.x;
                pos[j++] = n.y;
                pos[j++] = n.z;
            }
            locked.put(layer, new Skin(pos, stride));
            stored += count;
            return;
        }
        if (count != saved.vertices.length / 6 || stride != saved.stride) return;
        var n = new Vector3f();
        var pos = saved.vertices;
        int j = 0;
        for (var v : vertices) {
            v.p.set(pos[j++], pos[j++], pos[j++]).add(origin);
            n.set(pos[j++], pos[j++], pos[j++]).rotate(rotation);
            v.nx = n.x; v.ny = n.y; v.nz = n.z;
        }
    }
}
