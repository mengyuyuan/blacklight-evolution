package com.codex.blacklight.client.animation;

import com.codex.blacklight.animation.BlacklightPose;
import com.codex.blacklight.animation.BlacklightSkeleton;
import com.codex.blacklight.combat.ConsumeVisual;
import com.codex.blacklight.combat.HeavyConsume;
import com.codex.blacklight.combat.HeavyConsumeMove;
import com.codex.blacklight.combat.HunterConsume;
import com.codex.blacklight.power.PowerForm;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import static com.codex.blacklight.client.animation.HeavyAction.ease;

/** Retarget both halves of one large consume against the actual footprint. */
final class HeavyPairPose {
    private HeavyPairPose() {}

    static BlacklightPose sample(LivingEntity actor, LivingEntity victim, ConsumeVisual scene, float partial) {
        float tick = 20 * HunterConsume.seconds(scene, actor.level().getGameTime(), partial);
        float height = 1.12F, distance = .72F;
        if (victim != null && tick < HunterConsume.COMPLETE_TICKS) {
            var target = HeavyConsume.impact(victim, scene.facing()).subtract(actor.getPosition(partial));
            var forward = Vec3.directionFromRotation(0, scene.facing());
            float scale = Math.max(.1F, .9375F * actor.getScale());
            distance = Mth.clamp((float)target.dot(forward) / scale, .34F, 1.15F);
            height = Mth.clamp((float)target.y / scale, .50F, 1.92F);
        }
        return sample(scene.heavyMove(), tick, distance, height);
    }

    static BlacklightPose sample(HeavyConsumeMove move, float tick, float distance, float height) {
        var track = LocalConsumeTracks.get(move);
        if (track != null) return track.actor(tick, distance, height);
        var rig = BlacklightSkeleton.get();
        var pose = new BlacklightPose();
        var a = new HeavyAction(move, tick);
        // Release the receiver before despawn. Recovery has no victim reference
        // and must land on the same pose even if its attachment arrives late.
        float free = ease(tick, 42, 49);
        distance = Mth.lerp(free, distance, .72F);
        height = Mth.lerp(free, height, 1.12F);
        float rest = ease(tick, 51, 70), held = 1 - rest;
        float low = 1 - ease(height, .63F, 1.16F);
        float high = ease(height, 1.18F, 1.66F);
        float crowd = (1 - ease(distance, .51F, .86F)) * high;
        float lean = (a.lean + .24F*low - .14F*high - .10F*crowd) * held;
        float twist = a.twist * held, bank = a.bank * held;
        var root = pose.orElseEmpty("Root");
        root.translation().set(a.shift*held, (a.rise - .091F*low)*held,
                (a.back + .08F*crowd - .09F*ease(distance, .77F, 1.14F))*held);
        root.rotation().rotationXYZ(0, .28F*twist, .24F*bank);
        pose.orElseEmpty("Torso").rotation().rotationXYZ(-.48F*lean, .31F*twist, .33F*bank);
        pose.orElseEmpty("Chest").rotation().rotationXYZ(-.52F*lean, .41F*twist, .43F*bank);
        pose.orElseEmpty("Head").rotation().rotationXYZ(.68F*lean - (.21F + .17F*low)*held, -.69F*twist, -.58F*bank);

        a.footL.lerp(new Vector3f(-.125F, 0, 0), rest);
        a.footR.lerp(new Vector3f(.125F, 0, 0), rest);
        float drop = Math.max(excess(rig, pose, "L", a.footL), excess(rig, pose, "R", a.footR));
        root.translation().y -= drop;
        leg(rig, pose, "L", -1, a.footL);
        leg(rig, pose, "R", 1, a.footR);
        arm(rig, pose, move.weapon(), "L", -1, a.left, distance, height, held);
        arm(rig, pose, move.weapon(), "R", 1, a.right, distance, height, held);
        return pose;
    }

    // At full extension an IK clamp alone leaves the support sole floating.
    // Lower both hips together, allowing bent, airborne legs to retain their arc.
    private static float excess(BlacklightSkeleton rig, BlacklightPose pose, String side, Vector3f foot) {
        var hip = rig.getBoundTransformFor(pose, rig.searchJointByName("Thigh_" + side)).getTranslation(new Vector3f());
        float dx = hip.x - foot.x, dz = hip.z - foot.z;
        float maxY = Mth.sqrt(Math.max(0, .748F*.748F - dx*dx - dz*dz));
        float limit = hip.y - foot.y - maxY;
        // Round off the switch between a free knee and a fully extended one.
        if (limit <= -.018F) return 0;
        if (limit >= .018F) return limit;
        return (limit + .018F)*(limit + .018F)/.072F;
    }

    private static void leg(BlacklightSkeleton rig, BlacklightPose pose, String side, int sign,
                            Vector3f foot) {
        var thigh = rig.searchJointByName("Thigh_" + side);
        var shin = rig.searchJointByName("Leg_" + side);
        pose.orElseEmpty(thigh.getName()).rotation().rotationXYZ(.61F, 0, -.10F*sign);
        pose.orElseEmpty(shin.getName()).rotation().rotationX(-1.15F);
        BlacklightBoneIk.reachLimb(rig, pose, thigh, shin, shin, foot, new Vector3f(0, .375F, 0));
    }

    private static void arm(BlacklightSkeleton rig, BlacklightPose pose, PowerForm form, String side,
                            int sign, Vector3f at, float distance, float height, float held) {
        at.add(0, height, -distance);
        if (form == PowerForm.NONE || form == PowerForm.WHIPFIST && sign < 0)
            BracedArms.lockWrist(rig, pose, side, at, held);
        else
            BracedArms.lockPalm(rig, pose, form, side, sign, at, held);
    }

    // Legacy consumers use the same force track in Y-down receiver space.
    static HunterPairPose.Receiver reaction(HeavyConsumeMove move, float tick) {
        var r = HeavyReceiverMotion.sample(move, tick);
        return new HunterPairPose.Receiver(-r.rise(), r.drive(), r.fold(), r.bank(), -r.look(),
                r.turn(), r.gasp(), r.reach(), ease(tick, 0, 7), r.gather());
    }
}
