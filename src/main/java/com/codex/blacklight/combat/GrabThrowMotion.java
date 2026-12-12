package com.codex.blacklight.combat;

import com.codex.blacklight.animation.BlacklightPose;
import com.codex.blacklight.animation.BlacklightSkeleton;
import com.codex.blacklight.animation.MotionLibrary;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Shared Prototype 1 human throw charge and release clocks and palm-grip geometry. */
public final class GrabThrowMotion {
    public static final String CHARGE_KEY = "grab_throw_charge";
    public static final String RELEASE_KEY = "grab_throw_release";
    public static final float WINDUP_SECONDS = 5.0F / 30.0F;
    public static final float CHARGE_MAX_SECONDS = 35.0F / 30.0F;
    public static final int RELEASE_TICK = 5;
    public static final int RELEASE_DURATION_TICKS = 15;
    private static final float TOTAL_CHARGE_SECONDS = ConsumeSystem.THROW_CHARGE_TICKS / 20.0F;

    private GrabThrowMotion() {}

    /** Map game-tick charge lease onto P1 windup (frames 0-5) then coil-hold (frames 5-35). */
    public static float chargeSeconds(long chargeStart, long now, float partial) {
        if (chargeStart < 0L) return 0.0F;
        float elapsed = Math.max(0.0F, (now - chargeStart + partial) / 20.0F);
        if (elapsed <= WINDUP_SECONDS) {
            return elapsed;
        }
        float holdSpan = Math.max(0.05F, TOTAL_CHARGE_SECONDS - WINDUP_SECONDS);
        if (elapsed <= TOTAL_CHARGE_SECONDS) {
            float t = (elapsed - WINDUP_SECONDS) / holdSpan;
            return WINDUP_SECONDS + (CHARGE_MAX_SECONDS - WINDUP_SECONDS) * Math.min(1.0F, Math.max(0.0F, t));
        }
        float wave = (float) Math.sin((elapsed - TOTAL_CHARGE_SECONDS) * 8.0F);
        return CHARGE_MAX_SECONDS - 0.03F + 0.03F * wave;
    }

    public static boolean charging(Player player) {
        if (player == null || BlockThrowSystem.held(player) != null) return false;
        if (ModAttachments.getData(player, ModAttachments.GRAB_STAGE) != ConsumeVisual.HOLD) return false;
        if (ModAttachments.getData(player, ModAttachments.GRAB_THROW_CHARGE) < 0L) return false;
        return ModAttachments.getData(player, ModAttachments.PLAYER_STATE).getActivePower() != PowerForm.BLADE;
    }

    public static boolean releasing(Player player, float partial) {
        if (player == null || BlockThrowSystem.held(player) != null) return false;
        int stage = ModAttachments.getData(player, ModAttachments.GRAB_STAGE);
        if (stage == ConsumeVisual.CONSUME || ConsumeSequence.mountedStage(stage)) return false;
        if (ModAttachments.getData(player, ModAttachments.WEAPON_VISUAL).spec() != null) return false;
        var action = ModAttachments.getData(player, ModAttachments.PLAYER_ACTION);
        return RELEASE_KEY.equals(action.clipId())
                && action.active(player.level().getGameTime() + (double) partial);
    }

    public static boolean active(Player player, float partial) {
        return charging(player) || releasing(player, partial);
    }

    public static float yaw(Player player, float partial) {
        if (releasing(player, partial)) {
            return ModAttachments.getData(player, ModAttachments.PLAYER_ACTION).yaw();
        }
        return Mth.rotLerp(partial, player.yRotO, player.getYRot());
    }

    public static Vector3f palmLocal(BlacklightPose pose) {
        var sk = BlacklightSkeleton.get();
        return sk.getBoundTransformFor(pose, sk.searchJointByName("Tool_R"))
                .transformPosition(new Vector3f(0.0F, 0.06F, 0.0F));
    }

    public static Vec3 palmWorld(Vec3 feet, float yaw, String clipId, float seconds) {
        BlacklightPose pose = MotionLibrary.pose(clipId, seconds, false);
        Vector3f local = palmLocal(pose);
        new Matrix4f()
                .rotationY((float) Math.toRadians(180.0F - yaw))
                .scale(0.9375F)
                .transformPosition(local);
        return feet.add(local.x, local.y, local.z);
    }

    /** Anchor the carried body's neck/shoulder in Alex's right palm with floor and torso clearance. */
    public static Vec3 palmAnchor(Vec3 feet, float yaw, LivingEntity victim, String clipId, float seconds) {
        Vec3 palm = palmWorld(feet, yaw, clipId, seconds);
        double dx = palm.x - feet.x;
        double dz = palm.z - feet.z;
        double horiz = Math.hypot(dx, dz);
        double minDist = 0.38 + victim.getBbWidth() * 0.35;
        if (horiz > 1e-4 && horiz < minDist) {
            double scale = minDist / horiz;
            dx *= scale;
            dz *= scale;
        } else if (horiz <= 1e-4) {
            Vec3 fwd = Vec3.directionFromRotation(0.0F, yaw);
            dx = fwd.x * minDist;
            dz = fwd.z * minDist;
        }
        double y = Math.max(feet.y + 0.05, palm.y - victim.getBbHeight() * 0.78);
        return new Vec3(feet.x + dx, y, feet.z + dz);
    }
}
