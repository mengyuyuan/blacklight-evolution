package com.codex.blacklight.animation;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.joml.Quaternionf;

/** Tick-owned pose handoff. Render passes only sample; they never restart a blend. */
final class CombatPoseTransition {
    private Object identity;
    private long tick = Long.MIN_VALUE, changed;
    private double duration;
    private BlacklightPose from, previous, endpoint;
    private record Turn(String joint, Quaternionf delta) {}
    private List<Turn> turns = List.of();

    boolean needsInitial(Object next) { return endpoint == null && next != null; }

    // Keep a little angular velocity when a combo or recovery interrupts an
    // arm swing. Estimate it once from committed ticks, never from render passes.
    // Ignore discontinuities, and leave root, legs, head and tool sockets alone.
    private static List<Turn> momentum(BlacklightPose before, BlacklightPose after) {
        if (before == null || after == null) return List.of();
        var result = new ArrayList<Turn>();
        after.getJointTransformData().forEach((name, bone) -> {
            float cap = switch (name) {
                case "Chest", "Torso" -> 6;
                case "Shoulder_L", "Shoulder_R" -> 10;
                case "Arm_L", "Arm_R", "Elbow_L", "Elbow_R" -> 18;
                default -> 0;
            };
            var old = before.get(name);
            if (cap == 0 || old == null) return;
            var delta = new Quaternionf(old.rotation()).conjugate().mul(bone.rotation()).normalize();
            double degrees = Math.toDegrees(2 * Math.acos(Math.min(1, Math.abs(delta.w))));
            if (!(degrees > .05 && degrees < 70)) return;
            if (degrees > cap) delta = new Quaternionf().slerp(delta, (float)(cap / degrees)).normalize();
            result.add(new Turn(name, delta));
        });
        return result;
    }

    void commit(Object next, long at, BlacklightPose initial, BlacklightPose targetEnd, double blendTicks) {
        if (at <= tick) return;
        if (!Objects.equals(identity, next)) {
            // The previous interval's blended endpoint also handles interrupted transitions.
            from = endpoint == null ? initial.copy() : endpoint;
            turns = at == tick + 1 ? momentum(previous, endpoint) : List.of();
            changed = at;
            duration = Math.max(.001, blendTicks);
        }
        identity = next;
        previous = at == tick + 1 ? endpoint : null;
        tick = at;
        endpoint = sample(targetEnd, 1).copy();
        if (at - changed >= duration) {
            from = null;
            turns = List.of();
        }
    }

    BlacklightPose sample(BlacklightPose target, float partial) {
        if (from == null) return target;
        float age = tick - changed + Math.max(0, Math.min(1, partial));
        float t = (float)Math.min(1, age / duration);
        // Ease both ends without changing the authored attack clock or hit windows.
        t = t * t * (3 - 2 * t);
        var blended = BlacklightPose.interpolatePose(from, target, t);
        // Hermite velocity basis with zero value and slope at the end. The
        // carry lasts at most 100 ms and peaks below 5.34 degrees per arm joint.
        float window = (float)Math.min(2, duration);
        if (age > 0 && age < window && !turns.isEmpty()) {
            float fade = 1 - age / window;
            float weight = age * fade * fade;
            for (var turn : turns)
                blended.get(turn.joint).rotation().mul(new Quaternionf().slerp(turn.delta, weight)).normalize();
        }
        return blended;
    }
}
