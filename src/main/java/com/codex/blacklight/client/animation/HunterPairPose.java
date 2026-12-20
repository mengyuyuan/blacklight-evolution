package com.codex.blacklight.client.animation;

import com.codex.blacklight.combat.HeavyConsumeMove;

import com.codex.blacklight.animation.BlacklightPose;
import com.codex.blacklight.animation.MotionLibrary;
import com.codex.blacklight.combat.ConsumeReaction;
import com.codex.blacklight.combat.ConsumeVisual;
import com.codex.blacklight.combat.HunterConsume;
import com.codex.blacklight.combat.ReceiverMotions;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Retarget the bundled Brawler pair. Sample both roles in seconds because
 * the actor export has padding and the receiver stops at source frame 94. */
public final class HunterPairPose {
    private HunterPairPose() {}

    static float ease(float value, float low, float high) {
        float t = Mth.clamp((value - low) / (high - low), 0F, 1F);
        return t * t * (3 - 2 * t);
    }

    static BlacklightPose actor(LivingEntity actor, LivingEntity victim, ConsumeVisual visual, float partial) {
        float seconds = HunterConsume.seconds(visual, actor.level().getGameTime(), partial);
        BlacklightPose pose;
        if (visual.heavyMove() == HeavyConsumeMove.ORIGINAL) {
            pose = actor(seconds);
            if (pose != null) fit(pose, HunterConsume.fit(actor, victim, seconds, partial));
        } else pose = HeavyPairPose.sample(actor, victim, visual, partial);
        if (pose != null && victim != null && seconds < HunterConsume.COMPLETE_TICKS / 20F
                && !(victim instanceof net.minecraft.world.entity.player.Player)
                && com.codex.blacklight.combat.HeavyConsume.braced(victim)) {
            var load = com.codex.blacklight.client.renderer.MountedConsumeWound.load(victim,visual);
            float span = Math.max(victim.getBbHeight(),victim.getBbWidth()*1.35F);
            HeavyBrace.balance(pose,visual.heavyMove(),seconds*20,span,load);
        }
        return pose;
    }

    static BlacklightPose actor(float seconds) {
        if (MotionLibrary.find("consume_large_actor").isEmpty()) return null;
        return MotionLibrary.pose("consume_large_actor", Math.max(0, seconds), false);
    }

    static void fit(BlacklightPose pose, HunterConsume.Fit offset) {
        pose.orElseEmpty("Root").translation().add(offset.right(), offset.up(), -offset.forward());
    }

    /** Relative world-joint angles remove the hunched bind of the source
     * creature. The six-legged rig owns its stance and solves its own feet. */
    public record Receiver(float lift, float thrust, float pitch, float roll, float head,
                           float turn, float gape, float reach, float brace, float release) {
        ConsumeReaction.Pose reaction() {
            return new ConsumeReaction.Pose(.70F * head + pitch, turn + roll, release,
                    .72F + reach, -.70F * lift, -head, 0);
        }
    }

    private static Vector3f delta(float[] first, float[] row, int joint) {
        int k = 3 + 4 * joint;
        var base = new Quaternionf(first[k], first[k+1], first[k+2], first[k+3]);
        return new Quaternionf(row[k], row[k+1], row[k+2], row[k+3])
                .mul(base.conjugate()).getEulerAnglesXYZ(new Vector3f());
    }

    public static Receiver receiver(ConsumeVisual scene, float seconds) {
        var move = scene.heavyMove();
        return move == HeavyConsumeMove.ORIGINAL ? receiver(seconds) : HeavyPairPose.reaction(move, 20 * seconds);
    }

    public static Receiver receiver(float seconds) {
        var clip = ReceiverMotions.clip("hunter_consume");
        if (clip == null) return null;
        var first = clip.frames().get(0);
        var row = ReceiverMotions.sample("hunter_consume", seconds / clip.seconds());
        var torso = delta(first, row, 2);
        var head = delta(first, row, 3);
        var jaw = delta(first, row, 4);
        float reach = (delta(first, row, 5).x + delta(first, row, 6).x) * .5F;
        float gape = (HunterConsume.jawScale(seconds)[1] - 1) / 2.66F;
        float brace = ease(seconds, .16F, HunterConsume.EFFECT_BEGIN_SECONDS);
        float release = ease(seconds, HunterConsume.EFFECT_REVERSE_SECONDS, HunterConsume.COMPLETE_SECONDS);
        return new Receiver(row[1] - first[1], row[2] - first[2], torso.x, torso.z,
                head.x, head.z, .54F * (head.x - jaw.x) + .46F * gape, reach, brace, release);
    }
}
