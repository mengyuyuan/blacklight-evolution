package com.codex.blacklight.client.animation;

import com.codex.blacklight.animation.BlacklightPose;
import com.codex.blacklight.animation.BoneTransform;
import com.codex.blacklight.client.CombatCinematics;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.util.Mth;
import org.joml.Quaternionf;
import java.util.Map;
import java.util.WeakHashMap;

/** Smooths first-person weapon recovery exits, subtle biological sway, and impact recoil. */
public final class FirstPersonArmMotion {
    private static final double EXIT_TICKS = 3.2;
    private static final class Side {
        boolean wasActive;
        double exitStart = -100, lastTime = -100;
        BlacklightPose exitFrom, lastPose;
    }
    private static final Map<AbstractClientPlayer, Side[]> STATES = new WeakHashMap<>();

    private FirstPersonArmMotion() {}

    public static BlacklightPose apply(AbstractClientPlayer player, BlacklightPose pose,
                                       boolean weaponActive, boolean previewActive, float partial, boolean left) {
        return apply(player, pose, weaponActive, previewActive, partial, left, false);
    }

    public static BlacklightPose apply(AbstractClientPlayer player, BlacklightPose pose,
                                       boolean weaponActive, boolean previewActive, float partial, boolean left, boolean probeOnly) {
        if (previewActive) return pose;
        double now = player.level().getGameTime() + (double)partial;
        var sides = STATES.computeIfAbsent(player, ignored -> new Side[]{new Side(), new Side()});
        var state = sides[left ? 1 : 0];
        if (!probeOnly) {
            if (now < state.lastTime - 1.0) {
                state.exitFrom = null;
                state.lastTime = now;
            }
            if (!weaponActive && state.wasActive && state.lastPose != null) {
                state.exitFrom = state.lastPose.copy();
                state.exitStart = now;
            }
            state.wasActive = weaponActive;
        }
        var result = pose;
        if (!weaponActive && state.exitFrom != null) {
            double age = now - state.exitStart;
            if (age < 0) {
                if (!probeOnly) state.exitFrom = null;
            } else if (age < EXIT_TICKS) {
                float t = (float)(age / EXIT_TICKS);
                t = t * t * (3 - 2 * t);
                result = BlacklightPose.interpolatePose(state.exitFrom, pose, t);
            } else if (!probeOnly) {
                state.exitFrom = null;
            }
        }
        result = result.copy();
        double deflect = CombatCinematics.deflectPulse();
        if (deflect > .01) addDeflectRecoil(result, (float)Math.min(1.25, deflect), left);
        if (!weaponActive) {
            addSway(player, result, now, left);
        } else if (deflect <= .01) {
            double impact = CombatCinematics.pulse();
            if (impact > .01) addImpactRecoil(result, (float)Math.min(1.2, impact), left);
        }
        if (!probeOnly && now >= state.lastTime) {
            state.lastPose = result.copy();
            state.lastTime = now;
        }
        return result;
    }

    private static void addSway(AbstractClientPlayer player, BlacklightPose pose, double now, boolean left) {
        String side = left ? "_L" : "_R";
        double speed = Math.min(1.0, player.getDeltaMovement().horizontalDistance() * 3.8);
        float breath = (float)Math.sin(now * .12 + (left ? .4 : 0));
        float stride = (float)Math.sin(now * .55 + (left ? Math.PI : 0));
        float pitch = breath * .014F + (float)(stride * .032 * speed);
        float roll = (left ? 1 : -1) * (breath * .008F + (float)(stride * .018 * speed));
        rotate(pose.orElseEmpty("Arm" + side), pitch, 0, roll);
        rotate(pose.orElseEmpty("Hand" + side), breath * .012F, 0, 0);
    }

    private static void addDeflectRecoil(BlacklightPose pose, float deflect, boolean left) {
        String side = left ? "_L" : "_R";
        float sign = left ? -1 : 1;
        var arm = pose.orElseEmpty("Arm" + side);
        rotate(arm, -.095F * deflect, sign * -.045F * deflect, sign * -.065F * deflect);
        arm.translation().z -= .032F * deflect;
        rotate(pose.orElseEmpty("Hand" + side), -.11F * deflect, 0, sign * -.055F * deflect);
    }

    private static void addImpactRecoil(BlacklightPose pose, float impact, boolean left) {
        String side = left ? "_L" : "_R";
        float sign = left ? -1 : 1;
        var arm = pose.orElseEmpty("Arm" + side);
        rotate(arm, .048F * impact, sign * .025F * impact, sign * .032F * impact);
        arm.translation().z += .016F * impact;
        rotate(pose.orElseEmpty("Hand" + side), .075F * impact, 0, sign * .045F * impact);
    }

    private static void rotate(BoneTransform bone, float x, float y, float z) {
        bone.rotation().mul(new Quaternionf().rotateXYZ(x, y, z)).normalize();
    }
}
