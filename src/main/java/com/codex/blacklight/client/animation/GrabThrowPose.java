package com.codex.blacklight.client.animation;

import com.codex.blacklight.animation.BlacklightPose;
import com.codex.blacklight.animation.CarryPoseLayer;
import com.codex.blacklight.animation.MotionLibrary;
import com.codex.blacklight.animation.PlayerMotionController;
import com.codex.blacklight.combat.GrabThrowMotion;
import com.codex.blacklight.movement.LocomotionVisualState;
import com.codex.blacklight.registry.ModAttachments;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.world.entity.player.Player;

/** Client sampler for Prototype 1 human throw charge and release animations. */
public final class GrabThrowPose {
    private static final Map<Player, Blend> BLENDS = new WeakHashMap<>();

    private static final class Blend {
        String key = "";
        long began;
        BlacklightPose from;
        BlacklightPose last;
    }

    private GrabThrowPose() {}

    public static BlacklightPose sample(Player player, float partial) {
        boolean isCharging = GrabThrowMotion.charging(player);
        boolean isReleasing = !isCharging && GrabThrowMotion.releasing(player, partial);
        if (!isCharging && !isReleasing) {
            BLENDS.remove(player);
            return null;
        }
        String clipId;
        float seconds;
        var action = ModAttachments.getData(player, ModAttachments.PLAYER_ACTION);
        if (isCharging) {
            clipId = GrabThrowMotion.CHARGE_KEY;
            seconds = GrabThrowMotion.chargeSeconds(
                    ModAttachments.getData(player, ModAttachments.GRAB_THROW_CHARGE),
                    player.level().getGameTime(),
                    partial);
        } else {
            clipId = GrabThrowMotion.RELEASE_KEY;
            seconds = action.seconds(PlayerMotionController.actionTime(player, partial));
        }

        BlacklightPose pose = MotionLibrary.pose(clipId, seconds, false);
        var blend = BLENDS.computeIfAbsent(player, ignored -> new Blend());
        if (!blend.key.equals(clipId)) {
            blend.from = blend.last;
            blend.began = player.level().getGameTime();
            blend.key = clipId;
        }
        if (blend.from != null) {
            float blendTicks = isReleasing ? 2.0F : 3.0F;
            float w = Math.min(1.0F, Math.max(0.0F, (player.level().getGameTime() - blend.began + partial) / blendTicks));
            if (w < 1.0F) {
                pose = BlacklightPose.interpolatePose(blend.from, pose, w);
            }
        }
        blend.last = pose.copy();

        var stride = PlayerMotionController.locomotionPose(player, partial);
        double speed = Math.max(player.getDeltaMovement().horizontalDistance(),
                LocomotionVisualState.get(player.getId()).speed());
        float strideWeight = !player.onGround() ? 1.0F : (float) Math.min(1.0, speed / 0.08);
        pose = CarryPoseLayer.apply(pose, stride, strideWeight);

        if (isReleasing) {
            float end = net.minecraft.util.Mth.clamp((action.duration() - seconds) / 0.22F, 0.0F, 1.0F);
            if (end < 1.0F) {
                pose = BlacklightPose.interpolatePose(stride, pose, end);
            }
        }
        return pose;
    }
}
