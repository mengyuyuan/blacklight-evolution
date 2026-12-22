package com.codex.blacklight.client.renderer;

import org.joml.Matrix4f;
import org.joml.Matrix4fc;

/** Snapshot before Forge 1.20 replaces the world pose stack at AFTER_LEVEL. */
final class SkyViewFrame {
    final Matrix4f view = new Matrix4f();
    final Matrix4f projection = new Matrix4f();
    private boolean ready;

    void capture(Matrix4fc world, Matrix4fc lens) {
        // Sky directions and the cloud-shadow vertices are already camera relative.
        view.set(world).setTranslation(0, 0, 0);
        projection.set(lens);
        ready = true;
    }

    boolean take() {
        boolean available = ready;
        ready = false;
        return available;
    }

    void reset() {
        ready = false;
    }
}
