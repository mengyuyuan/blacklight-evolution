package com.codex.blacklight.client.animation;

import com.codex.blacklight.animation.BlacklightPose;
import com.codex.blacklight.animation.BlacklightSkeleton;
import com.codex.blacklight.animation.PlayerMotionController;
import com.codex.blacklight.combat.ConsumeVisual;
import com.codex.blacklight.combat.HeavyConsume;
import com.codex.blacklight.power.PowerForm;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.Map;
import java.util.WeakHashMap;

/** Two planted legs, one bracing hand and a free striking shoulder. */
final class BracedConsumePose {
    private static final PowerForm[] FORMS = PowerForm.values();
    private static final Map<LivingEntity, Entry> ENTRY = new WeakHashMap<>();
    private static final class Entry {
        final int target;
        final long start;
        long last;
        BlacklightPose grip;
        Entry(int target, long now) {
            this.target = target;
            this.start = this.last = now;
        }
    }
    private record Finish(long start, BlacklightPose pose) {}
    private static final Map<LivingEntity, Finish> FINISH = new WeakHashMap<>();

    private BracedConsumePose() {}

    static BlacklightPose lastGrip(LivingEntity actor, LivingEntity victim, ConsumeVisual scene, BlacklightPose fallback) {
        Entry entry = ENTRY.get(actor);
        return entry != null && entry.target == victim.getId() && Math.abs(scene.started() - entry.last) <= 5
                && entry.grip != null ? entry.grip : fallback;
    }

    static BlacklightPose recovery(LivingEntity actor, ConsumeVisual scene) {
        var finish = FINISH.get(actor);
        return finish != null && finish.start == scene.started() ? finish.pose.copy() : null;
    }

    static void apply(LivingEntity actor, LivingEntity victim, ConsumeVisual scene, BlacklightPose pose, float partial) {
        var action = sample(actor, victim, scene, partial);
        long now = actor.level().getGameTime();
        // MOUNT can become MOUNT_HOLD on the very first server tick. Both
        // phases share a single local arrival; restarting here pops the hips.
        Entry entry = ENTRY.get(actor);
        boolean queued = scene.consuming() && scene.elapsed(now, partial) < 2;
        if (!scene.consuming() || queued) {
            if (entry == null || entry.target != victim.getId() || now < entry.last || now - entry.last > 3) {
                entry = new Entry(victim.getId(), now);
                ENTRY.put(actor, entry);
            }
            entry.last = now;
        }
        if (entry != null && entry.target == victim.getId() && now >= entry.start
                && now - entry.last <= 3 && now - entry.start < 4) {
            float weight = BracedEffort.ease(now - entry.start + partial, 0, 4);
            action = BlacklightPose.interpolatePose(pose, action, weight);
        }
        if (scene.consuming() && scene.phaseProgress(now, partial) > .74F) {
            float ready = BracedEffort.ease(scene.motionProgress(now, partial), .814f, .877f);
            if (ready > 0) {
                var movement = PlayerMotionController.locomotionPose(actor, partial);
                action = BlacklightPose.interpolatePose(action, movement, ready);
            }
            FINISH.put(actor, new Finish(scene.started(), action.copy()));
        }
        if (!scene.consuming() && entry != null) entry.grip = action.copy();
        pose.getJointTransformData().clear();
        pose.getJointTransformData().putAll(action.getJointTransformData());
    }

    static BlacklightPose sample(LivingEntity actor, LivingEntity victim, ConsumeVisual scene, float partial) {
        var form = FORMS[Mth.clamp(scene.form(), 0, FORMS.length-1)];
        boolean striking = scene.consuming();
        float t = striking ? scene.motionProgress(actor.level().getGameTime(), partial) : 0;
        BlacklightPose clip = striking && form != PowerForm.BLADE && form != PowerForm.MUSCLE_MASS
                ? NativeConsumePose.sample(actor, scene, "actor", partial) : null;
        var target = HeavyConsume.impact(victim, scene.facing()).subtract(actor.getPosition(partial));
        var forward = Vec3.directionFromRotation(0, scene.facing());
        float scale = .9375F * actor.getScale();
        float distance = Mth.clamp((float)target.dot(forward) / scale, .34F, 1.05F);
        float height = Mth.clamp((float)target.y / scale, .50F, 1.92F);
        // The planted hand follows the shell. Small changes in effort move
        // the shoulders, not the victim or the player's world coordinates.
        float time = victim.tickCount + partial;
        float struggle = .68f*Mth.sin(time*.55f) + .32f*Mth.sin(time*.193f + .84f);
        return sample(clip, form, t, distance, height, struggle);
    }

    static BlacklightPose sample(BlacklightPose clip, PowerForm form, float t, float distance, float height) {
        return sample(clip, form, t, distance, height, 0);
    }

    static BlacklightPose sample(BlacklightPose clip, PowerForm form, float t, float distance, float height, float effort) {
        var rig = BlacklightSkeleton.get();
        var pose = new BlacklightPose();
        var beat = new BracedEffort(form, t, effort);
        float brace = beat.brace, load = beat.load, drive = beat.drive, pull = beat.pull;
        float held = beat.held;
        float low = Mth.clamp((1.08F - height) * 1.5F, 0, 1);
        float high = Mth.clamp((height - 1.19F) * 2.5F, 0, 1);
        float weight = form == PowerForm.HAMMERFISTS ? 1.18F : form == PowerForm.WHIPFIST ? .80F : 1;
        float sink = .129F + .055F*low + .05F*brace - .035F*load + .088F*drive*weight + .042F*pull;
        float lean = (.24F + .22F*low + .10F*brace - .28F*load + .34F*drive*weight - .45F*pull - .18F*high) * held;
        float twist = (.12F - .52F*load + .28F*drive - .5F*pull) * held;
        float recoil = beat.shock, torque = beat.wrench, dig = beat.counter;
        float resist = beat.resist;
        sink += .019F*resist - .030F*recoil + .041F*dig - .047F*torque + .031F*beat.settle;
        lean += .073F*resist - .125F*recoil + .153F*dig - .113F*torque + .105F*beat.settle;
        twist += .076F*resist - .095F*recoil + .31F*torque - .20F*dig - .075F*beat.settle;
        // Both long forearms must clear the chest. A blade-style cross-body
        // swing places the near shoulder inside the palm's minimum reach.
        boolean paired = form == PowerForm.MUSCLE_MASS;
        if (paired) {
            twist *= .18F;
            lean *= .58F;
        }
        if (form == PowerForm.HAMMERFISTS) {
            twist *= .52F;
            lean *= .81F;
        } else if (form == PowerForm.WHIPFIST) {
            twist *= 1.19F;
        }
        // When the shell comes up to face height, transfer weight back to
        // the trailing hip. Preserve a clear path for the striking forearm.
        float close = 1 - BracedEffort.ease(distance, .53F, .91F);
        float tall = BracedEffort.ease(height, .96F, 1.40F);
        float crowded = close*(form == PowerForm.CLAWS || form == PowerForm.TENDRILS
                ? .50F + .50F*tall : tall);
        float give = crowded*(.23F*drive + .10F*torque + .11F*pull);
        lean -= give;
        float hips = twist*.23F + .055F*brace - .072F*torque;
        var root = pose.orElseEmpty("Root");
        root.translation().set(
                (.025F*load - .045F*drive + .06F*pull - .014F*resist + .046F*torque)*held - .041F*beat.transfer,
                -sink*held - .035F*beat.settle,
                (.065F*load - (paired ? 0 : .085F)*drive + .10F*pull + .027F*recoil
                        - .034F*dig + .017F*resist + .36F*give)*held);
        root.rotation().rotationY(hips);
        pose.orElseEmpty("Torso").rotation().rotationXYZ(-lean*.51F, twist*.31F, -.065F*drive + .04F*torque);
        pose.orElseEmpty("Chest").rotation().rotationXYZ(-lean*.49F, twist*.69F - hips,
                .10F*load - .10F*drive + .15F*pull + .058F*recoil - .078F*torque + .025F*resist);
        pose.orElseEmpty("Head").rotation().rotationXYZ(lean*.66F - (.25F + low*.24F)*held
                + .05F*recoil - .062F*dig, -twist*.65F, -.041F*load + .039F*torque);

        plant(rig, pose, "L", -1, beat.leftStep);
        plant(rig, pose, "R", 1, beat.rightStep);
        BracedArms.apply(rig, pose, clip, form, beat, distance, height, high);
        return pose;
    }

    private static void plant(BlacklightSkeleton rig, BlacklightPose pose, String side, int sign, float step) {
        var thigh = rig.searchJointByName("Thigh_" + side);
        var shin = rig.searchJointByName("Leg_" + side);
        // The knee marker is a sibling of the shin. Its local origin is the knee,
        // so the foot contact is the actual lower leg tip in shin space.
        pose.orElseEmpty(thigh.getName()).rotation().rotationXYZ(.61F, 0, -.10F * sign);
        pose.orElseEmpty(shin.getName()).rotation().rotationX(-1.15F);
        float planted = 1 - step;
        float lift = (sign > 0 ? .076F : .092F) * 4 * step * planted;
        var sole = new Vector3f(sign * (.125F + .102F*planted), lift, sign * .212F*planted);
        BlacklightBoneIk.reachLimb(rig, pose, thigh, shin, shin, sole, new Vector3f(0, .375F, 0));
    }
}
