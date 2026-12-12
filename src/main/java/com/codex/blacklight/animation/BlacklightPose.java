package com.codex.blacklight.animation;

import java.util.LinkedHashMap;
import java.util.Map;

/** Independently sampled local bone deltas; no game entity or rendering engine owns this data. */
public final class BlacklightPose {
    // Read-only source for absent joints. BoneTransform.blend always owns its output.
    private static final BoneTransform IDENTITY = new BoneTransform();
    private final Map<String, BoneTransform> transforms = new LinkedHashMap<>();
    public Map<String, BoneTransform> getJointTransformData() { return transforms; }
    public BoneTransform orElseEmpty(String bone) { return transforms.computeIfAbsent(bone, ignored -> new BoneTransform()); }
    public BoneTransform get(String bone) { return transforms.get(bone); }
    public boolean hasTransform(String bone) { return transforms.containsKey(bone); }
    public BlacklightPose copy() {
        var result = new BlacklightPose();
        transforms.forEach((name, value) -> result.transforms.put(name, value.copy()));
        return result;
    }
    public static BlacklightPose interpolatePose(BlacklightPose from, BlacklightPose to, float weight) {
        var result = new BlacklightPose();
        from.transforms.forEach((name, bone) -> result.transforms.put(name,
                BoneTransform.blend(bone, to.transforms.getOrDefault(name, IDENTITY), weight)));
        to.transforms.forEach((name, bone) -> {
            if (!from.transforms.containsKey(name))
                result.transforms.put(name, BoneTransform.blend(IDENTITY, bone, weight));
        });
        return result;
    }
}
