package com.codex.blacklight.client.animation;

import com.codex.blacklight.animation.BlacklightSkeleton;
import com.codex.blacklight.client.ClientCarryPlacement;
import com.codex.blacklight.combat.ConsumeVisual;
import com.codex.blacklight.combat.HunterConsume;
import com.codex.blacklight.registry.ModAttachments;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Vector3f;

/** Project the same two wrist trajectories into Minecraft's native hand pass.
 * Preserve the player's sleeves and keep the centre of the view clear. */
public final class FirstPersonHunterGrip {
    private FirstPersonHunterGrip() {}

    public record Arm(float x, float y, float z, float roll, float pitch) {
        public void apply(PoseStack stack) {
            stack.translate(x, y, z);
            stack.mulPose(Axis.ZP.rotationDegrees(roll));
            stack.mulPose(Axis.XP.rotationDegrees(pitch));
        }
    }
    public record Frame(Arm right, Arm left, ConsumeVisual scene) {}

    public static Frame active(LivingEntity actor, float partial) {
        for (LivingEntity receiver : ClientCarryPlacement.activeConsumes()) {
            var visual = ModAttachments.peekData(receiver, ModAttachments.CONSUME_VISUAL, ConsumeVisual.EMPTY);
            if (visual.stage() == ConsumeVisual.HUNTER_CONSUME && visual.drivesActor(actor.getId())) {
                float seconds = HunterConsume.seconds(visual, actor.level().getGameTime(), partial);
                if (visual.heavyMove() != com.codex.blacklight.combat.HeavyConsumeMove.ORIGINAL)
                    return sample(HunterPairPose.actor(actor, receiver, visual, partial), seconds, visual);
                return sample(seconds);
            }
        }
        return null;
    }

    static Frame sample(float seconds) {
        return sample(HunterPairPose.actor(seconds), seconds, ConsumeVisual.EMPTY);
    }

    private static Frame sample(com.codex.blacklight.animation.BlacklightPose pose, float seconds, ConsumeVisual scene) {
        if (pose == null) return null;
        var rig = BlacklightSkeleton.get();
        var m = rig.getPoseMatrices(pose);
        var chest = m[rig.searchJointByName("Chest").getId()].getTranslation(new Vector3f());
        var right = m[rig.searchJointByName("Tool_R").getId()].getTranslation(new Vector3f()).sub(chest);
        var left = m[rig.searchJointByName("Tool_L").getId()].getTranslation(new Vector3f()).sub(chest);
        float f = seconds * 30;
        float weight = HunterPairPose.ease(f, 0, 9) * (1 - HunterPairPose.ease(f, 67, 75));
        boolean wide = scene.heavyMove().weapon() != com.codex.blacklight.power.PowerForm.NONE;
        return new Frame(project(right, 1, weight, wide), project(left, -1, weight, wide), scene);
    }

    private static Arm project(Vector3f hand, int sign, float weight, boolean wide) {
        Arm base = project(hand, sign, weight);
        if (!wide) return base;
        // The weapon mesh already carries the arm's swing. A second complete
        // cross-body translation fills the reticle with the back of the fist.
        return new Arm(.48F*base.x + sign*.05F*weight, base.y - .045F*weight,
                base.z - .045F*weight, .62F*base.roll, .70F*base.pitch);
    }

    private static Arm project(Vector3f hand, int sign, float weight) {
        if (weight <= 0) return new Arm(0, sign < 0 ? -.62F : 0, 0, 0, 0);
        // The source crosses the body's centre. Shorten that excursion for
        // the hand camera without changing its phase or mirroring the grip.
        float across = Mth.clamp(.56F - sign * hand.x, 0F, .82F);
        float lift = Mth.clamp(hand.y - .28F, -.4F, .44F);
        float reach = Mth.clamp(-hand.z, -.12F, .94F);
        return new Arm(-sign * (.06F + .35F * across) * weight,
                (.065F + .31F * lift) * weight - (sign < 0 ? .62F * (1 - weight) : 0),
                -(.024F + .22F * reach) * weight, sign * 9F * across * weight, lift * 9F * weight);
    }
}
