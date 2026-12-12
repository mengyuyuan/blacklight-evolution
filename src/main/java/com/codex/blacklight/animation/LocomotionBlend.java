package com.codex.blacklight.animation;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Client gait crossfades. Both strides keep moving on the same normalized foot cycle. */
final class LocomotionBlend {
    private static final float BLEND_TICKS = 2.4F;
    private static final ConcurrentHashMap<String, List<Correction>> SEAMS = new ConcurrentHashMap<>();
    private record Correction(String joint, Vector3f offset, Quaternionf rotation, Vector3f scale) {}

    private String key, guard, outgoing, outgoingGuard;
    private BlacklightPose from;
    private long changed;
    private boolean landing;

    // Only correct the discrepancy between the two endpoints. Fading every joint
    // toward frame zero would brake even a perfectly closed run on every foot cycle.
    static BlacklightPose loop(String key, float time, float duration) {
        var pose = MotionLibrary.pose(key, time, true);
        if (duration <= 0) return pose;
        float window = Math.min(.10F, duration * .2F);
        float remaining = duration - time % duration;
        if (remaining >= window) return pose;
        float weight = smooth(1 - remaining / window);
        for (var correction : SEAMS.computeIfAbsent(key, LocomotionBlend::measure)) {
            var bone = pose.get(correction.joint);
            if (bone == null) continue;
            bone.translation().fma(weight, correction.offset);
            bone.scale().fma(weight, correction.scale);
            bone.rotation().mul(new Quaternionf().slerp(correction.rotation, weight)).normalize();
        }
        return pose;
    }

    private static List<Correction> measure(String key) {
        var start = MotionLibrary.pose(key, 0, false);
        var end = MotionLibrary.pose(key, MotionLibrary.duration(key), false);
        var corrections = new ArrayList<Correction>();
        start.getJointTransformData().forEach((joint, first) -> {
            var last = end.get(joint);
            if (last == null) return;
            var offset = new Vector3f(first.translation()).sub(last.translation());
            var scale = new Vector3f(first.scale()).sub(last.scale());
            var delta = new Quaternionf(last.rotation()).conjugate().mul(first.rotation()).normalize();
            if (offset.lengthSquared() + scale.lengthSquared() + delta.x*delta.x + delta.y*delta.y + delta.z*delta.z > 1e-12F)
                corrections.add(new Correction(joint, offset, delta, scale));
        });
        return List.copyOf(corrections);
    }

    void commit(long tick, String next, String nextGuard, boolean groundContact, BlacklightPose last) {
        boolean guardChanged = !Objects.equals(guard, nextGuard) && RunningArmLayer.applies(next, true);
        if (!Objects.equals(key, next) || guardChanged) {
            // When another change interrupts a blend, its displayed endpoint is
            // the only valid source. Never restart from a partially hidden clip.
            boolean settled = from == null || tick - changed >= BLEND_TICKS;
            outgoing = settled && !groundContact && stride(key) && stride(next) ? key : null;
            outgoingGuard = guard;
            from = last;
            landing = groundContact;
            changed = tick;
        } else if (tick - changed >= BLEND_TICKS) {
            from = null;
        }
        key = next;
        guard = nextGuard;
    }

    BlacklightPose apply(BlacklightPose pose, String current, float time, float duration, long tick, float partial) {
        pose = RunningArmLayer.harmonizeWallRunArms(pose, current, time, duration);
        pose = RunningArmLayer.apply(pose, current, guard);
        if (from == null) return pose;
        float age = tick - changed + Math.max(0, Math.min(1, partial));
        if (age >= BLEND_TICKS) return pose;
        float weight = smooth(age / BLEND_TICKS);
        if (landing) return NativeLandingPose.blendUpper(pose, from, 1 - weight);
        var source = from;
        if (outgoing != null && age > 0 && duration > 0) {
            float period = MotionLibrary.duration(outgoing);
            source = RunningArmLayer.apply(loop(outgoing, time / duration * period, period), outgoing, outgoingGuard);
        }
        return BlacklightPose.interpolatePose(source, pose, weight);
    }

    private static boolean stride(String key) {
        return key != null && (key.equals("basic_walk") || key.equals("basic_run")
                || key.startsWith("basic_sprint") && !key.endsWith("brake"));
    }

    private static float smooth(float t) { return t * t * (3 - 2 * t); }
}
