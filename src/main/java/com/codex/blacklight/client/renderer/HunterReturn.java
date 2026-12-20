package com.codex.blacklight.client.renderer;

import net.minecraft.util.Mth;
import org.joml.Vector3f;

/** Connected skin bends through the grip and narrows into the chest.
 * A shared position always follows one path, even across armour seams. */
final class HunterReturn {
    private final Vector3f grip;
    private final Vector3f sink;
    private final float inverseSpan;
    private final float flow;

    HunterReturn(Vector3f grip, Vector3f sink, float span, float flow) {
        this.grip = grip;
        this.sink = sink;
        this.inverseSpan = 1F / Math.max(.25F, span);
        this.flow = flow;
    }

    private static float smooth(float x) {
        x = Mth.clamp(x, 0, 1);
        return x * x * (3 - 2 * x);
    }

    float distance(Vector3f p) {
        return Math.min(1F, grip.distance(p) * inverseSpan);
    }

    Vector3f pull(Vector3f p, Vector3f out) {
        if (flow <= 0) return out.set(p);
        if (flow >= 1) return out.set(sink);
        float d = distance(p);
        float gather = smooth((flow - .37F*d) / .62F);
        float draw = smooth((flow - .32F - .24F*d) / .44F);
        return out.set(p).lerp(grip, gather).lerp(sink, draw);
    }
}
