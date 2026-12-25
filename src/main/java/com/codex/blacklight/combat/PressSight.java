package com.codex.blacklight.combat;

import net.minecraft.world.phys.Vec3;
import java.util.HashMap;
import java.util.function.BiPredicate;

/** A single synchronous lock query. An interpolated camera hit never proves eye visibility. */
final class PressSight {
    private final Vec3 camera, eye;
    private final BiPredicate<Vec3, Vec3> cast;
    private final HashMap<Vec3, Boolean> fromCamera = new HashMap<>();
    private final HashMap<Vec3, Boolean> fromEye;
    PressSight(Vec3 camera, Vec3 eye, BiPredicate<Vec3, Vec3> cast) {
        this.camera = camera;
        this.eye = eye;
        this.cast = cast;
        fromEye = eye.equals(camera) ? fromCamera : new HashMap<>();
    }
    boolean camera(Vec3 point) { return clear(fromCamera, camera, point); }
    boolean eye(Vec3 point) { return clear(fromEye, eye, point); }
    int rays() { return fromCamera.size() + (fromCamera == fromEye ? 0 : fromEye.size()); }
    private boolean clear(HashMap<Vec3, Boolean> answers, Vec3 origin, Vec3 point) {
        var old = answers.get(point);
        if (old != null) return old;
        boolean visible = cast.test(origin, point);
        answers.put(point, visible);
        return visible;
    }
}
