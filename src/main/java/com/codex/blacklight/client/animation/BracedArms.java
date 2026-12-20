package com.codex.blacklight.client.animation;

import com.codex.blacklight.animation.BlacklightPose;
import com.codex.blacklight.animation.BlacklightSkeleton;
import com.codex.blacklight.power.PowerForm;
import net.minecraft.util.Mth;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Grip and strike paths for a target on the ground in front of the player.
 * The rider clip can accent a shoulder, but never places the hands behind
 * the target, lifts a foot, or moves the body root. */
final class BracedArms {
    private BracedArms() {}

    static void apply(BlacklightSkeleton rig, BlacklightPose pose, BlacklightPose clip, PowerForm form,
                      BracedEffort beat, float distance, float height, float high) {
        if (clip != null) {
            float accent = .18f * BracedEffort.ease(beat.t, 0, .13f) * beat.held;
            for (var name : ACCENTS) {
                var joint = clip.get(name);
                if (joint != null) pose.orElseEmpty(name).rotation().slerp(joint.rotation(), accent);
            }
        }
        if (form == PowerForm.MUSCLE_MASS || form == PowerForm.HAMMERFISTS || form == PowerForm.CLAWS
                || form == PowerForm.TENDRILS) {
            paired(rig, pose, form, beat, distance, height, -1);
            paired(rig, pose, form, beat, distance, height, 1);
            return;
        }

        float held = beat.held, drive = beat.drive, pull = beat.pull;
        // Keep the off hand on the wound while the striking shoulder coils.
        if (held > 0) {
            var at = new Vector3f(-.235F - .04F*beat.wrench,
                    height - .13F*drive + .15F*pull - .035F*beat.counter, -distance + .13F*pull);
            lockWrist(rig, pose, "L", at, held);
        }
        if (form == PowerForm.BLADE) {
            blade(rig, pose, beat, distance, height, high);
        } else if (form == PowerForm.WHIPFIST) {
            // Sweep in from outside, tension the tether, then draw it back
            // past the hip. The fist follows the near edge of the arc.
            var at = new Vector3f(.61F + .33F*beat.load - .52F*drive + .14F*pull + .20F*beat.wrench,
                    height - .28F + .76F*beat.load + .25F*drive + .38F*pull - .18F*beat.counter,
                    -distance + .34F + .21F*beat.load - .49F*drive + .28F*pull + .10F*beat.shock);
            lockPalm(rig, pose, form, "R", 1, at, held);
        } else {
            // Unarmed: elbow folds back by the ribs, then straightens into
            // a short punch and turns down for the extraction.
            if (held > 0) {
                var at = new Vector3f(.32F + .17F*beat.load - .19F*drive + .22F*pull,
                        height - .04F + .27F*beat.load - .11F*drive - .13F*beat.wrench + .33F*pull,
                        -distance + .23F + .46F*beat.load - .30F*drive + .26F*pull + .084F*beat.shock);
                lockWrist(rig, pose, "R", at, held);
            }
        }
    }

    private static final String[] ACCENTS = {"Shoulder_L", "Shoulder_R", "Tool_L", "Tool_R"};

    private static void blade(BlacklightSkeleton rig, BlacklightPose pose, BracedEffort beat,
                              float distance, float height, float high) {
        float held = beat.held, load = beat.load, drive = beat.drive, pull = beat.pull;
        // Keep the long blade out at the side through recovery. Letting
        // it interpolate through the relaxed bind arm drives its tip below
        // the ground before the ready stance takes over.
        float low = Mth.clamp((1.10F - height) / .52F, 0, 1);
        // Drive the blade through the near shell with the elbow in front of
        // the hip. Its reverse edge needs clearance behind the shoulder.
        pose.orElseEmpty("Arm_R").rotation().rotationXYZ(
                -.21F + 2.83F*load + (2.11F + .23F*high + .33F*low)*drive + .72F*drive*pull - .20F*pull + .16F*beat.shock - .18F*beat.wrench - .058F*beat.resist,
                -.43F + .56F*drive + .235F*beat.wrench - .118F*beat.counter, -.96F + .06F*held + .17F*load + .63F*drive + .08F*pull + .10F*beat.shock
                        - .18F*low + .18F*low*drive);
        pose.orElseEmpty("Hand_R").rotation().rotationXYZ(
                .53F + .22F*load - .77F*drive + .12F*pull - .185F*beat.shock + .19F*beat.wrench,
                .10F - .21F*beat.wrench, -.12F + .27F*drive + .11F*beat.counter);
        // On a step, angle the leading blade up into the shell. The elbow
        // and hand stay rigidly connected to the existing weapon grip.
        float lift = drive * Mth.clamp((height - 1.45F) * 2.5F, 0, 1);
        if (lift > 0) {
            var upper = rig.searchJointByName("Arm_R");
            var shoulder = pose.orElseEmpty("Arm_R").rotation();
            var elbow = pose.orElseEmpty("Hand_R").rotation();
            var a = new Quaternionf(shoulder);
            var b = new Quaternionf(elbow);
            var grip = WeaponModelAnchors.get(PowerForm.BLADE, "bladeGrip_R", new Vector3f(0, .73F, 0));
            BlacklightBoneIk.reachLimb(rig, pose, upper, rig.handR, rig.handR,
                    new Vector3f(.14F, height - .13F, -distance), grip);
            shoulder.slerp(a, 1 - lift);
            elbow.slerp(b, 1 - lift);
        }
    }

    private static void paired(BlacklightSkeleton rig, BlacklightPose pose, PowerForm form,
                               BracedEffort beat, float distance, float height, int sign) {
        String side = sign < 0 ? "L" : "R";
        float load = beat.load, drive = beat.drive, pull = beat.pull;
        float x, y, z;
        if (form == PowerForm.HAMMERFISTS) {
            // Raise both heavy fists clear of the head. The nearer one
            // bears down first, the other closes the gap on contact.
            x = .51F + .09F*load - .20F*drive + .18F*pull;
            y = height - .16F + (1.08F + sign*.12F)*load + .09F*drive + .13F*beat.shock
                    - .14F*beat.counter + .31F*pull;
            z = -distance + .26F + .19F*load - .34F*drive + .17F*pull;
        } else if (form == PowerForm.CLAWS) {
            x = .365F + (.32F + .13F*sign)*load - .195F*drive + .16F*beat.wrench + .39F*pull;
            y = height + .11F*sign + (.30F + .35F*sign)*load - .07F*drive - .18F*sign*beat.wrench + .12F*pull;
            z = -distance + .125F + (.24F + .14F*sign)*load - .12F*drive + .30F*pull;
        } else if (form == PowerForm.TENDRILS) {
            // One arm fixes the upper edge and the other cinches underneath.
            // Reel the two anchors inward before drawing them to the chest.
            x = .41F + .17F*load - .13F*drive - .13F*beat.wrench - .22F*pull;
            y = height + sign*(.15F + .08F*load - .11F*beat.wrench - .08F*pull)
                    - .075F*drive + .13F*pull;
            z = -distance + .08F + .09F*load - .16F*drive + .33F*pull;
        } else {
            // Muscle mass grips symmetrically, twists and peels apart.
            x = .30F + .12F*load - .09F*drive + .28F*pull + .064F*beat.wrench;
            y = height + .14F*load - .12F*drive + .22F*pull + .14F*sign*beat.wrench;
            z = -distance + .12F*load + .29F*pull;
        }
        var at = new Vector3f(sign*x, y + .025F*beat.resist, z + .045F*beat.shock - .045F*beat.counter);
        lockPalm(rig, pose, form, side, sign, at, beat.held);
    }

    static void lockPalm(BlacklightSkeleton rig, BlacklightPose pose, PowerForm form,
                                 String side, int sign, Vector3f at, float held) {
        if (held <= 0) return;
        var palm = WeaponModelAnchors.get(form, "palm_" + side, new Vector3f(0, .66F, 0));
        solveArm(rig, pose, sign, at, palm, held, form == PowerForm.HAMMERFISTS ? 1.09f : .91f);
    }

    static void lockWrist(BlacklightSkeleton rig, BlacklightPose pose, String side, Vector3f at, float held) {
        int sign = side.equals("R") ? 1 : -1;
        var contact = rig.searchJointByName("Tool_" + side).getLocalTransform().getTranslation(new Vector3f());
        solveArm(rig, pose, sign, at, contact, held, .68f);
    }

    /**
     * On this bind rig upper arm and wrist extend along +Y, +Z faces the
     * wound. Transport the elbow plane from +Z to the reach ray. This avoids
     * the singularity when a raised arm becomes parallel to its initial bend.
     * Release the swing, pole angle and elbow hinge independently so a folded
     * wrist never switches quaternion hemispheres on its way back to rest.
     */
    private static void solveArm(BlacklightSkeleton rig, BlacklightPose pose, int sign, Vector3f at,
                                 Vector3f contact, float held, float pole) {
        var upper = sign > 0 ? rig.armR : rig.armL;
        var lower = sign > 0 ? rig.handR : rig.handL;
        var bind = lower.getLocalTransform();
        float a = bind.getTranslation(new Vector3f()).length(), b = contact.length();
        var arm = pose.orElseEmpty(upper.getName()).rotation().identity();
        var hand = pose.orElseEmpty(lower.getName()).rotation().identity();
        var basis = rig.getBoundTransformFor(pose, upper);
        at.z = Math.min(at.z, basis.m32() - .10f);
        Vector3f dir = basis.invert().transformPosition(at);
        float length = dir.length();
        if (length < .0001f || b < .0001f) return;
        dir.div(length);
        float min = (float)Math.sqrt(a*a + b*b - 1.74f*a*b);
        float max = a+b;
        // Ease into the reach limits. An abrupt hard clamp makes a straight
        // elbow hinge rotate disproportionately fast near full extension.
        float d = softLimit(length, min, max);
        float beta = (float)Math.asin(Mth.clamp((a*a - b*b + d*d)/(2*a*d), -1, 1));
        float elbow = (float)Math.acos(Mth.clamp((d*d - a*a - b*b)/(2*a*b), -1, 1));
        var aim = new Quaternionf().rotationTo(0, 0, 1, dir.x, dir.y, dir.z);
        arm.slerp(aim, held).rotateZ(-sign*pole*held).rotateX(beta*held);
        var bend = bind.getUnnormalizedRotation(new Quaternionf()).normalize().conjugate()
                .rotateX(elbow).mul(new Quaternionf().rotationTo(contact.x, contact.y, contact.z, 0, 1, 0));
        hand.slerp(bend, held);
    }

    private static float softLimit(float d, float min, float max) {
        float edge = .042f;
        if (d < min + edge) {
            float u = Mth.clamp((d - min + edge)/(2*edge), 0, 1);
            return min + edge*u*u;
        }
        if (d > max - edge) {
            float u = Mth.clamp((max + edge - d)/(2*edge), 0, 1);
            return max - edge*u*u;
        }
        return d;
    }
}
