package com.codex.blacklight.client.animation;

import com.codex.blacklight.animation.BlacklightPose;
import com.codex.blacklight.animation.BlacklightSkeleton;
import com.codex.blacklight.combat.HeavyConsumeMove;
import com.codex.blacklight.combat.HunterConsume;
import com.codex.blacklight.power.PowerForm;
import net.minecraft.util.Mth;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import static com.codex.blacklight.client.animation.HeavyAction.ease;

/** One authored time coordinate shared by the two different source skeletons. */
final class ConsumePairTrack {
    private static final String[] BONES = {"Root", "Torso", "Chest", "Head",
            "Arm_R", "Hand_R", "Arm_L", "Hand_L", "Thigh_R", "Leg_R", "Thigh_L", "Leg_L"};
    private final HeavyConsumeMove move;
    private final Frame[] frames;
    private final float cut, split, release;

    ConsumePairTrack(HeavyConsumeMove move, SkeletalArchive.Motion actor, SkeletalArchive.Motion target) {
        this.move = move;
        // The leader recording contains two mutually exclusive outcomes and
        // a long idle section. Stop after the first vault and its landing.
        int last = move == HeavyConsumeMove.VAULT ? 102 : actor.end;
        cut = move.separationTick();
        split = move.separationFrame();
        release = Math.max(move.frame(50), split + .28F * (last - split));
        if (actor.end < last || target.end < split || split >= last)
            throw new IllegalArgumentException("Incompatible grapple duration");
        frames = new Frame[last + 1];
        var source = new Body(actor, move == HeavyConsumeMove.KNEE || move == HeavyConsumeMove.VAULT);
        var victim = new Body(target, move == HeavyConsumeMove.KNEE);
        var start = new ReceiverSample(victim);
        var skullBind = source.turn("Head").conjugate()
                .mul(basis(source.across("Shoulder"), source.axis("Neck", "Head")));
        // The press tosses its opponent past the performer. In a fixed-foot
        // scene turn the pair about the hips to face the actual ground pin.
        actor.at((int)move.frame(30));
        target.at((int)move.frame(30));
        Vector3f pin = victim.at("Head").sub(source.at("Pelvis"));
        float swing = move == HeavyConsumeMove.PRESS ? (float)Math.atan2(pin.x, -pin.z) : 0;
        for (int f = 0; f <= last; f++) {
            actor.at(f);
            target.at(f); // A short receiver track holds its own last frame.
            var targetPose = new ReceiverSample(victim);
            frames[f] = new Frame(source, targetPose.relativeTo(start), targetPose.arms(), skullBind,
                    f > 0 ? frames[f - 1] : null);
            if (swing != 0) {
                float yaw = .78F * swing * ease(f, 19, 52) * (1 - ease(f, 86, 111));
                frames[f].rotations[0].rotateLocalY(yaw);
            }
        }
    }

    float time(float tick) {
        if (tick <= 30) return move.frame(tick);
        if (tick < cut) return Mth.lerp((tick - 30) / (cut - 30), move.frame(30), split);
        if (tick < 50) return Mth.lerp((tick - cut) / (50 - cut), split, release);
        return Mth.lerp(Mth.clamp((tick - 50) / (HunterConsume.ACTOR_TICKS - 50), 0, 1), release, frames.length - 1F);
    }

    private static final class Body {
        final SkeletalArchive.Motion input;
        final int sign;
        final Vector3f origin;
        Body(SkeletalArchive.Motion input, boolean reverse) {
            this.input = input;
            sign = reverse ? -1 : 1;
            input.at(0);
            origin = at("Pelvis");
        }
        Vector3f at(String bone) { return input.point(bone).mul(sign, 1, -sign); }
        Quaternionf turn(String bone) {
            // Reflected coordinates need the determinant on the quaternion axis.
            var q = input.orientation(bone);
            return q.set(-sign*q.x, -q.y, sign*q.z, q.w);
        }
        Vector3f across(String joint) { return at(joint + "_R").sub(at(joint + "_L")); }
        Vector3f axis(String from, String to) { return at(to).sub(at(from)).normalize(); }
    }

    private static Quaternionf basis(Vector3f right, Vector3f up) {
        var back = right.cross(up, new Vector3f()).normalize();
        var side = up.cross(back, new Vector3f()).normalize();
        return new Quaternionf().setFromNormalized(new Matrix3f(side, up, back)).normalize();
    }

    private static Quaternionf local(Quaternionf parent, Quaternionf joint) {
        return new Quaternionf(parent).conjugate().mul(joint).normalize();
    }

    // Resolve twist by parallel transport. In particular a straight arm can cross
    // vertical without changing the pole by 180 degrees between successive keys.
    private static Quaternionf aim(Quaternionf previous, Vector3f direction) {
        var axis = previous.transformUnitPositiveY(new Vector3f());
        return new Quaternionf().rotationTo(axis, direction).mul(previous).normalize();
    }

    private static final class Frame {
        final Quaternionf[] rotations = new Quaternionf[BONES.length];
        final Vector3f offset;
        final HeavyReceiverMotion reaction;
        final Arms arms;
        final Quaternionf[] axes = new Quaternionf[8];

        Frame(Body body, HeavyReceiverMotion reaction, Arms arms, Quaternionf skullBind, Frame previous) {
            this.arms = arms;
            this.reaction = reaction;
            var hips = basis(body.across("Hip"), body.axis("Pelvis", "Spine_1"));
            var torso = basis(body.across("Hip").lerp(body.across("Shoulder"), .36F), body.axis("Spine_1", "Spine_3"));
            var chest = basis(body.across("Shoulder"), body.axis("Spine_2", "Neck"));
            var head = body.turn("Head").mul(skullBind);
            rotations[0] = hips;
            rotations[1] = local(hips, torso);
            rotations[2] = local(torso, chest);
            rotations[3] = local(chest, head);
            limb(body, 0, chest, previous, "Shoulder_R", "Elbow_R", "Wrist_R");
            limb(body, 2, chest, previous, "Shoulder_L", "Elbow_L", "Wrist_L");
            limb(body, 4, hips, previous, "Hip_R", "Knee_R", "Ankle_R");
            limb(body, 6, hips, previous, "Hip_L", "Knee_L", "Ankle_L");
            for (var q : rotations) if (!q.isFinite()) throw new IllegalArgumentException("Degenerate joint");
            var root = body.at("Pelvis").sub(body.origin);
            float flight = Math.max(0, Math.min(body.at("Ankle_R").y, body.at("Ankle_L").y) - .145F);
            // A grapple can cover many source metres. The server owns the
            // footing here. Compress travel only, never the joint directions.
            offset = new Vector3f(.32F * (float)Math.tanh(root.x / .61F), 1.75F * (float)Math.tanh(flight / 1.8F),
                    .26F * (float)Math.tanh(root.z / 1.5F));
        }

        private void limb(Body body, int i, Quaternionf parent, Frame previous, String a, String b, String c) {
            var bind = new Quaternionf(parent).rotateX((float)Math.PI);
            var upper = aim(previous == null ? bind : previous.axes[i], body.axis(a, b));
            var fore = aim(previous == null ? upper : previous.axes[i + 1], body.axis(b, c));
            axes[i] = upper;
            axes[i + 1] = fore;
            rotations[4 + i] = local(bind, upper);
            var elbow = new Quaternionf(upper);
            if (i < 4) elbow.rotateX(-.11F);
            rotations[5 + i] = local(elbow, fore);
        }
    }

    BlacklightPose actor(float tick, float distance, float height) {
        float f = time(tick);
        int i = Math.min(frames.length - 2, (int)f);
        Frame a = frames[i], b = frames[i + 1];
        float u = f - i;
        var pose = new BlacklightPose();
        float blend = 1 - ease(tick, 64, HunterConsume.ACTOR_TICKS);
        for (int n = 0; n < BONES.length; n++) {
            var q = pose.orElseEmpty(BONES[n]).rotation().set(a.rotations[n]).slerp(b.rotations[n], u);
            if (blend < 1) q.slerp(new Quaternionf(), 1 - blend);
        }
        var rig = BlacklightSkeleton.get();
        var root = pose.orElseEmpty("Root").translation();
        var offset = new Vector3f(a.offset).lerp(b.offset, u).mul(blend);
        // Feet are solved from the actual source knees and ankles. Shift the
        // pelvis once so a supporting foot reaches the floor at MC leg length.
        float ground = Math.min(sole(rig, pose, rig.legL), sole(rig, pose, rig.legR));
        root.set(offset.x, offset.y - ground, offset.z);
        float reach = (1 - ease(tick, 42, 49)) * ease(tick, 0, 5);
        root.z -= reach * Mth.clamp(distance - .72F, -.24F, .32F);
        float advance = switch (move) {
            case VAULT -> .17F;
            case KNEE -> .19F;
            case PRESS -> .12F;
            case RAKE -> .13F;
            default -> 0;
        };
        root.z -= reach * advance;
        if (move == HeavyConsumeMove.PRESS || move == HeavyConsumeMove.CRUSH) {
            // The original pin lands on a prone body. A standing, wide shell
            // cannot roll flat: preserve the bend and slide the planted base back.
            var head = rig.getBoundTransformFor(pose, rig.head);
            float skull = head.m32() + .22F * head.m12();
            float clearance = move == HeavyConsumeMove.PRESS ? .08F : .18F;
            root.z += reach * Mth.clamp(clearance - distance - skull, 0, .63F);
            float floor = head.m31() + Math.min(0, .50F * head.m11())
                    - .25F * (Math.abs(head.m01()) + Math.abs(head.m21()));
            if (floor < .025F) root.y += .025F - floor;
        }
        fit(rig, pose, tick, distance, height);
        if (move == HeavyConsumeMove.PRESS || move == HeavyConsumeMove.CRUSH || move == HeavyConsumeMove.FLURRY) {
            clearFloor(rig, pose, "L");
            clearFloor(rig, pose, "R");
        }
        return pose;
    }

    private static void clearFloor(BlacklightSkeleton rig, BlacklightPose pose, String side) {
        var wrist = rig.getBoundTransformFor(pose, rig.searchJointByName("Tool_" + side)).getTranslation(new Vector3f());
        if (wrist.y >= .09F) return;
        // Ground contact keeps the recorded elbow side and the horizontal slide.
        wrist.y = .09F;
        BlacklightBoneIk.reachTwoBone(rig, pose, side, wrist, new Vector3f());
    }

    private static float sole(BlacklightSkeleton rig, BlacklightPose pose, BlacklightSkeleton.Bone shin) {
        var m = rig.getBoundTransformFor(pose, shin);
        return m.m31() + .375F * m.m11();
    }

    private void fit(BlacklightSkeleton rig, BlacklightPose pose, float t, float distance, float height) {
        float one = ease(t, 9, 12.8F) * (1 - ease(t, 13.5F, 16.7F));
        float two = ease(t, 26.6F, 29.8F) * (1 - ease(t, 30.5F, 33.7F));
        if (one + two <= 0 || move == HeavyConsumeMove.LASH || move == HeavyConsumeMove.BIND
                || move == HeavyConsumeMove.FLURRY) return;
        // At impact only, solve the active hand against a different creature's
        // shoulder height. Keep the other arm and the rest of the take untouched.
        boolean paired = (move == HeavyConsumeMove.CRUSH || move == HeavyConsumeMove.PRESS) && two > 0
                || move == HeavyConsumeMove.VAULT;
        for (int sign = -1; sign <= 1; sign += 2) {
            if (!paired && sign != (one > 0 ? 1 : -1)) continue;
            String side = sign > 0 ? "R" : "L";
            float y = height + (move == HeavyConsumeMove.RAKE && one > 0 ? .19F : 0);
            if (move == HeavyConsumeMove.KNEE && two > 0) y -= .12F * (1 - ease(height, 1.16F, 1.43F));
            var point = new Vector3f(.16F * sign, y, -distance - .07F);
            float amount = one + two;
            var arm = pose.orElseEmpty("Arm_" + side).rotation();
            var hand = pose.orElseEmpty("Hand_" + side).rotation();
            var freeArm = new Quaternionf(arm);
            var freeHand = new Quaternionf(hand);
            if (move.weapon() == PowerForm.NONE) BracedArms.lockWrist(rig, pose, side, point, 1);
            else BracedArms.lockPalm(rig, pose, move.weapon(), side, sign, point, 1);
            arm.slerp(freeArm, 1 - amount);
            hand.slerp(freeHand, 1 - amount);
        }
    }

    /** Retarget receiver joints in the plane of attack. Motion relative to the
     * first key removes the source creature's permanent crouch. Normalizing by
     * its spine and limb lengths keeps a six-legged body on its own stance. */
    private static final class ReceiverSample {
        final Vector3f hip, head, up, across, gaze, left, right;
        final float armSpan, lift, unit, jaw;
        ReceiverSample(Body b) {
            hip = b.at("Pelvis");
            head = b.at("Head");
            up = b.axis("Pelvis", "Neck");
            across = b.across("Shoulder").normalize();
            gaze = b.axis("Neck", "Head");
            left = b.axis("Shoulder_L", "Wrist_L");
            right = b.axis("Shoulder_R", "Wrist_R");
            armSpan = b.across("Wrist").length();
            lift = b.at("Ankle_L").y - b.at("Ankle_R").y;
            unit = Math.max(.35F, hip.distance(b.at("Neck")));
            jaw = head.distance(b.at("Jaw"));
        }

        Arms arms() {
            var inverse = basis(new Vector3f(across), new Vector3f(up)).conjugate();
            var l = inverse.transform(new Vector3f(left));
            var r = inverse.transform(new Vector3f(right));
            return new Arms(raise(l), raise(r), sweep(l, -1), sweep(r, 1));
        }
        private static float raise(Vector3f arm) {
            return (float)Math.atan2(-arm.z, Math.max(.18F, -arm.y)) + Math.max(0, arm.y)*.65F;
        }
        private static float sweep(Vector3f arm, int side) {
            return (float)Math.asin(Mth.clamp(arm.x * side, -.36F, .99F));
        }
        private static float limit(float value) { return (float)Math.tanh(value); }

        HeavyReceiverMotion relativeTo(ReceiverSample start) {
            float dy = (hip.y - start.hip.y) / start.unit;
            float headY = (head.y - start.head.y) / start.unit;
            float dz = (hip.z - start.hip.z) / start.unit;
            float fall = ease(-.36F*dy - .64F*headY, .44F, 1.56F);
            float rise = 1.27F * limit(1.35F * dy + .61F * headY);
            float drive = limit(-.73F*dz - .32F*(head.z - start.head.z) / start.unit);
            float fold = limit(1.75F*(up.z - start.up.z) - .46F*(headY - dy));
            float turn = limit(1.48F * (across.z - start.across.z));
            float bank = limit(1.73F * (up.x - start.up.x) - .68F*(across.y - start.across.y));
            float reach = .52F + .61F * limit(.94F * (left.y + right.y) + .58F);
            float spread = .24F + .72F * limit((armSpan - start.armSpan) / start.unit);
            float step = limit(1.95F * (lift - start.lift) / start.unit);
            float look = limit(1.65F * (start.gaze.y - gaze.y) + .70F*(gaze.z - start.gaze.z));
            float trail = limit(.76F * (left.y - right.y) + 1.15F * (gaze.x - start.gaze.x));
            float gasp = limit(Math.abs(jaw - start.jaw) * 12 + Math.abs(look) * .74F);
            return new HeavyReceiverMotion(rise, drive, fold, turn, bank, reach, spread, step, look, trail,
                    gasp, fall, 0);
        }
    }

    record Arms(float left, float right, float spreadLeft, float spreadRight) {}
    Arms arms(float tick) {
        float f = time(tick);
        int i = Math.min(frames.length - 2, (int)f);
        float u = f - i;
        var a = frames[i].arms;
        var b = frames[i + 1].arms;
        return new Arms(Mth.lerp(u, a.left, b.left), Mth.lerp(u, a.right, b.right),
                Mth.lerp(u, a.spreadLeft, b.spreadLeft), Mth.lerp(u, a.spreadRight, b.spreadRight));
    }

    HeavyReceiverMotion receiver(float tick) {
        float f = time(tick);
        int i = Math.min(frames.length - 2, (int)f);
        var a = frames[i].reaction;
        var b = frames[i + 1].reaction;
        float u = f - i;
        float take = ease(tick, 0, 4);
        float returnToActor = ease(tick, cut, 48);
        float collapse = Math.max(Mth.lerp(u, a.collapse(), b.collapse()), returnToActor);
        return new HeavyReceiverMotion(
                Mth.lerp(u, a.rise(), b.rise()) * take,
                Mth.lerp(u, a.drive(), b.drive()) * take,
                Mth.lerp(u, a.fold(), b.fold()) * take,
                Mth.lerp(u, a.turn(), b.turn()) * take,
                Mth.lerp(u, a.bank(), b.bank()) * take,
                Mth.lerp(u, a.reach(), b.reach()) * take,
                Mth.lerp(u, a.spread(), b.spread()) * take,
                Mth.lerp(u, a.step(), b.step()) * take,
                Mth.lerp(u, a.look(), b.look()) * take,
                Mth.lerp(u, a.trail(), b.trail()) * take,
                Mth.lerp(u, a.gasp(), b.gasp()) * take, collapse, returnToActor);
    }
}
