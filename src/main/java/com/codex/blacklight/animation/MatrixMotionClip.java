package com.codex.blacklight.animation;

import com.google.gson.JsonObject;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Engine-independent sampler for Blacklight's row-major MATRIX motion files. */
public final class MatrixMotionClip {
    private record Frame(Vector3f translation, Quaternionf rotation, Vector3f scale) {
        Matrix4f interpolate(Frame other, float alpha) {
            return new Matrix4f().translationRotateScale(
                    new Vector3f(translation).lerp(other.translation, alpha),
                    new Quaternionf(rotation).slerp(other.rotation, alpha).normalize(),
                    new Vector3f(scale).lerp(other.scale, alpha));
        }
    }

    private record Track(float[] times, Frame[] frames) {
        Matrix4f sample(float seconds) {
            int at = Arrays.binarySearch(times, seconds);
            if (at >= 0) return frames[at].interpolate(frames[at], 0);
            int right = -at - 1;
            if (right == 0) return frames[0].interpolate(frames[0], 0);
            if (right == times.length) return frames[right - 1].interpolate(frames[right - 1], 0);
            float alpha = (seconds - times[right - 1]) / (times[right] - times[right - 1]);
            return frames[right - 1].interpolate(frames[right], alpha);
        }
    }

    private final Map<String, Track> tracks;
    private final float duration;

    private MatrixMotionClip(Map<String, Track> tracks, float duration) {
        this.tracks = Map.copyOf(tracks);
        this.duration = duration;
    }

    public float duration() { return duration; }
    public Set<String> joints() { return tracks.keySet(); }

    public Matrix4f sample(String joint, float seconds, boolean loop) {
        if (!Float.isFinite(seconds)) throw new IllegalArgumentException("Non-finite sample time");
        var track = tracks.get(joint);
        if (track == null) throw new IllegalArgumentException("Missing joint: " + joint);
        // A negative playback offset starts at the first frame, never wraps backwards.
        float time = Math.max(0, seconds);
        if (loop && duration > 0) time %= duration;
        else time = Math.min(time, duration);
        return track.sample(time);
    }

    public Map<String, Matrix4f> sample(float seconds, boolean loop) {
        var pose = new LinkedHashMap<String, Matrix4f>();
        for (String joint : tracks.keySet()) pose.put(joint, sample(joint, seconds, loop));
        return pose;
    }

    public static MatrixMotionClip parse(JsonObject json) {
        if (json.has("format") && !"MATRIX".equalsIgnoreCase(json.get("format").getAsString()))
            throw new IllegalArgumentException("Expected MATRIX motion");
        var animation = json.getAsJsonArray("animation");
        if (animation == null || animation.isEmpty()) throw new IllegalArgumentException("Missing tracks");
        var tracks = new LinkedHashMap<String, Track>();
        float duration = 0;
        for (var element : animation) {
            var track = element.getAsJsonObject();
            String name = track.get("name").getAsString();
            if (name.isBlank() || tracks.containsKey(name)) throw new IllegalArgumentException("Duplicate or empty joint: " + name);
            var times = track.getAsJsonArray("time");
            var transforms = track.getAsJsonArray("transform");
            if (times == null || transforms == null || times.isEmpty() || times.size() != transforms.size())
                throw new IllegalArgumentException("Mismatched frames: " + name);
            float[] clock = new float[times.size()];
            Frame[] frames = new Frame[times.size()];
            for (int index = 0; index < times.size(); index++) {
                float time = times.get(index).getAsFloat();
                if (!Float.isFinite(time) || time < 0 || index == 0 && time != 0
                        || index > 0 && time <= clock[index - 1]) throw new IllegalArgumentException("Invalid clock: " + name);
                clock[index] = time;
                var values = transforms.get(index).getAsJsonArray();
                if (values.size() != 16) throw new IllegalArgumentException("Expected 4x4 matrix: " + name);
                float[] matrix = new float[16];
                for (int i = 0; i < matrix.length; i++) {
                    matrix[i] = values.get(i).getAsFloat();
                    if (!Float.isFinite(matrix[i])) throw new IllegalArgumentException("Non-finite matrix: " + name);
                }
                if (Math.abs(matrix[12]) > .0001F || Math.abs(matrix[13]) > .0001F
                        || Math.abs(matrix[14]) > .0001F || Math.abs(matrix[15] - 1) > .0001F)
                    throw new IllegalArgumentException("Non-affine matrix: " + name);
                // JOML reads column-major arrays; authored files store rows.
                var transform = new Matrix4f().set(matrix).transpose();
                var scale = transform.getScale(new Vector3f());
                if (scale.x < 1e-6F || scale.y < 1e-6F || scale.z < 1e-6F)
                    throw new IllegalArgumentException("Singular transform: " + name);
                // Preserve reflected transforms instead of turning them into rotations.
                if (transform.determinant3x3() < 0) scale.x = -scale.x;
                var rotationMatrix = new Matrix4f(transform).scale(1 / scale.x, 1 / scale.y, 1 / scale.z);
                var rotation = rotationMatrix.getNormalizedRotation(new Quaternionf()).normalize();
                var frame = new Frame(transform.getTranslation(new Vector3f()), rotation, scale);
                if (!transform.equals(frame.interpolate(frame, 0), .001F))
                    throw new IllegalArgumentException("Sheared transform cannot be interpolated as TRS: " + name);
                frames[index] = frame;
            }
            duration = Math.max(duration, clock[clock.length - 1]);
            tracks.put(name, new Track(clock, frames));
        }
        return new MatrixMotionClip(tracks, duration);
    }

    MatrixMotionClip stabilizeLegPoles(BlacklightSkeleton skeleton) {
        if (skeleton == null) return this;
        String[][] pairs = {{"Thigh_L", "Leg_L"}, {"Thigh_R", "Leg_R"}};
        Map<String, Track> updatedTracks = null;
        for (String[] pair : pairs) {
            Track thighTrack = tracks.get(pair[0]);
            Track legTrack = tracks.get(pair[1]);
            BlacklightSkeleton.Bone thighBone = skeleton.searchJointByName(pair[0]);
            BlacklightSkeleton.Bone legBone = skeleton.searchJointByName(pair[1]);
            if (thighTrack == null || legTrack == null || thighBone == null || legBone == null
                    || thighTrack.frames.length < 2) {
                continue;
            }
            Track fixed = stabilizeLegTrack(thighTrack, legTrack, thighBone, legBone);
            if (fixed != null) {
                if (updatedTracks == null) updatedTracks = new LinkedHashMap<>(tracks);
                updatedTracks.put(pair[0], fixed);
            }
        }
        return updatedTracks == null ? this : new MatrixMotionClip(updatedTracks, duration);
    }

    private static Track stabilizeLegTrack(Track thighTrack, Track legTrack,
            BlacklightSkeleton.Bone thighBone, BlacklightSkeleton.Bone legBone) {
        int n = thighTrack.frames.length;
        Matrix4f thighLocal = thighBone.getLocalTransform();
        Matrix4f inverseThighLocal = new Matrix4f(thighLocal).invert();
        Matrix4f inverseLegLocal = legBone.getLocalTransform().invert();
        BoneTransform[] deltas = new BoneTransform[n];
        boolean[] validTwist = new boolean[n];
        float[] rawTwist = new float[n];
        float[] kneeDeg = new float[n];
        boolean anyFlip = false;
        for (int i = 0; i < n; i++) {
            Matrix4f mThigh = thighTrack.frames[i].interpolate(thighTrack.frames[i], 0);
            deltas[i] = BoneTransform.fromMatrix(new Matrix4f(inverseThighLocal).mul(mThigh));
            Quaternionf qT = deltas[i].rotation();
            validTwist[i] = qT.y * qT.y + qT.w * qT.w >= 1e-10F;
            rawTwist[i] = validTwist[i]
                    ? wrapDegrees180((float) Math.toDegrees(2.0 * Math.atan2(qT.y, qT.w)))
                    : 0.0F;
            Matrix4f mLeg = legTrack.sample(thighTrack.times[i]);
            Quaternionf qL = BoneTransform.fromMatrix(new Matrix4f(inverseLegLocal).mul(mLeg)).rotation();
            kneeDeg[i] = (float) Math.toDegrees(2.0 * Math.acos(Math.min(1.0F, Math.abs(qL.w))));
            if (validTwist[i] && Math.abs(rawTwist[i]) > 90.0F && kneeDeg[i] < 20.0F) {
                anyFlip = true;
            }
        }
        if (!anyFlip) return null;

        float[] fixedTwist = rawTwist.clone();
        for (int i = 0; i < n; i++) {
            if (validTwist[i] && Math.abs(fixedTwist[i]) > 110.0F && kneeDeg[i] < 20.0F) {
                fixedTwist[i] = wrapDegrees180(fixedTwist[i] + 180.0F);
            }
        }
        boolean[] bad = new boolean[n];
        for (int i = 0; i < n; i++) {
            bad[i] = validTwist[i] && Math.abs(fixedTwist[i]) > 50.0F && kneeDeg[i] < 40.0F;
        }
        for (int i = 1; i < n - 1; i++) {
            if (!bad[i] && validTwist[i] && validTwist[i - 1] && validTwist[i + 1] && kneeDeg[i] < 20.0F
                    && Math.abs(wrapDegrees180(rawTwist[i] - rawTwist[i - 1])) > 20.0F
                    && Math.abs(wrapDegrees180(rawTwist[i + 1] - rawTwist[i])) > 20.0F) {
                bad[i] = true;
            }
        }
        int i = 0;
        while (i < n) {
            if (!bad[i]) {
                i++;
                continue;
            }
            int start = i;
            while (i < n && bad[i]) i++;
            int end = i - 1;
            int left = start - 1;
            int right = end + 1;
            if (left >= 0 && right < n) {
                float t0 = thighTrack.times[left];
                float t1 = thighTrack.times[right];
                float v0 = fixedTwist[left];
                float delta = wrapDegrees180(fixedTwist[right] - v0);
                for (int k = start; k <= end; k++) {
                    float u = t1 > t0 ? (thighTrack.times[k] - t0) / (t1 - t0) : 0.5F;
                    fixedTwist[k] = wrapDegrees180(v0 + delta * u);
                }
            } else if (left >= 0) {
                for (int k = start; k <= end; k++) fixedTwist[k] = fixedTwist[left];
            } else if (right < n) {
                for (int k = start; k <= end; k++) fixedTwist[k] = fixedTwist[right];
            } else {
                for (int k = start; k <= end; k++) {
                    fixedTwist[k] = Math.max(-45.0F, Math.min(45.0F, fixedTwist[k]));
                }
            }
        }

        Frame[] newFrames = new Frame[n];
        for (int f = 0; f < n; f++) {
            float deltaDeg = wrapDegrees180(fixedTwist[f] - rawTwist[f]);
            if (!validTwist[f] || Math.abs(deltaDeg) < 1e-4F) {
                newFrames[f] = thighTrack.frames[f];
                continue;
            }
            Quaternionf qFixed = new Quaternionf(deltas[f].rotation())
                    .mul(new Quaternionf().rotationY((float) Math.toRadians(deltaDeg)))
                    .normalize();
            Matrix4f authoredFixed = new Matrix4f(thighLocal)
                    .mul(new Matrix4f().translationRotateScale(deltas[f].translation(), qFixed, deltas[f].scale()));
            BoneTransform trs = BoneTransform.fromMatrix(authoredFixed);
            newFrames[f] = new Frame(trs.translation(), trs.rotation(), trs.scale());
        }
        return new Track(thighTrack.times, newFrames);
    }

    private static float wrapDegrees180(float degrees) {
        while (degrees > 180.0F) degrees -= 360.0F;
        while (degrees <= -180.0F) degrees += 360.0F;
        return degrees;
    }
}
