package com.codex.blacklight.client.renderer;

import com.codex.blacklight.combat.ConsumeVisual;
import com.codex.blacklight.combat.HeavyConsume;
import com.codex.blacklight.combat.HeavyConsumeMove;
import com.codex.blacklight.combat.HunterConsume;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/** Short-lived connections from the two real hands to the exposed shell.
 * The existing displaced body mesh takes over during the final return. */
final class HeavyConsumeLinks {
    private HeavyConsumeLinks() {}

    static boolean active(HeavyConsumeMove move) {
        return move == HeavyConsumeMove.LASH || move == HeavyConsumeMove.BIND || move == HeavyConsumeMove.FLURRY;
    }

    static void draw(PoseStack stack, VertexConsumer out, int light, Vec3 camera, LivingEntity victim,
                     LivingEntity owner, ConsumeVisual scene, float partial) {
        float tick = HunterConsume.seconds(scene, victim.level().getGameTime(), partial) * 20;
        if (tick <= 5 || tick >= 43 || owner.distanceToSqr(victim) > 36) return;
        var move = scene.heavyMove();
        boolean whip = move == HeavyConsumeMove.LASH;
        boolean fan = move == HeavyConsumeMove.FLURRY;
        var hands = ConsumeTrauma.heavySockets(owner, victim, scene, partial);
        Vec3 front = Vec3.directionFromRotation(0, scene.facing());
        Vec3 side = new Vec3(-front.z, 0, front.x);
        Vec3 shell = shell(victim, scene, tick);
        boolean near = camera.distanceToSqr(shell) < 20 * 20;
        float strength = strength(tick);
        double cast = ease(tick, 5, 10) * (1 - ease(tick, 10, 15));
        double sweep = ease(tick, 13, 21) * (1 - ease(tick, 21, 30));
        double snap = ease(tick, 25, 30) * (1 - ease(tick, 30, 37));
        int count = whip ? 1 : fan && near ? 4 : 2;
        for (int i = 0; i < count; i++) {
            int sign = whip || i % 2 == 1 ? 1 : -1;
            boolean fork = i >= 2;
            float age = tick - (fork ? 3 : 0);
            var pinned = MountedConsumeWound.endpoint(victim, scene, sign > 0);
            // The main line thins under load. Retracting its tip while the
            // body is still moving leaves a gap between the hand and the skin.
            double amount = ease(age, 5, 13);
            if (fork || pinned == null) amount *= 1 - ease(tick, fork ? 34 : 37, fork ? 40 : 43);
            if (amount <= .001) continue;
            Vec3 root = sign > 0 ? hands.right() : hands.left();
            var tip = tip(victim, shell, front, side, whip, fork, sign);
            // Keep the cast probes independent of their own deformation.
            // Only the visible tip follows the mobile, torn skin.
            if (pinned != null) {
                if (fork) pinned = pinned.add(0,-.08,0).add(side.scale(sign*.06));
                tip = tip.lerp(pinned,ease(tick,13,16));
            }
            double tension = Math.min(1, root.distanceTo(tip) / .93);
            double arc = whip ? .52 : fork ? .47 : .36;
            double swing = arc * (1.1 - .8*tension) + .23*(1-amount);
            int steps = near ? (whip ? 12 : 8) : 4;
            Vec3[] path = new Vec3[steps + 1];
            double[] widths = new double[steps + 1];
            for (int j = 0; j <= steps; j++) {
                double u = j / (double)steps, t = u*amount;
                double bend = 4*t*(1-t);
                double wave = Math.sin(tick*.56 + i*1.8 - t*5.4) * (.065 - .042*tension);
                // Throw a loop above the arm, let the crest travel to the
                // far end, then take the slack out as the shoulder turns.
                double lateral = swing + wave, vertical = (fork ? -.76 : .82)*swing + wave;
                double forward = 0;
                if (whip) {
                    lateral += .40*cast + .56*sweep - .47*snap;
                    vertical += .51*cast + (.48 + .54*t)*sweep - .44*snap;
                    forward = (.54*cast + .82*sweep)*(2*t-1);
                } else if (fan) {
                    double coil = Math.sin(tick*1.08 + 3.6*t + i*Math.PI);
                    lateral += .16 + .11*coil;
                    vertical += (fork ? -1 : 1) * (.19 + .11*coil);
                    forward = .19*(2*t-1);
                }
                Vec3 p = root.lerp(tip, t).add(side.scale(sign*bend*lateral))
                        .add(0, bend*vertical, 0).add(front.scale(bend*forward));
                path[j] = p.subtract(camera);
                widths[j] = (whip ? .074 : fork ? .035 : .053) * strength * (1.22 - .53*u)
                        * ConsumePresentation.lens(path[j].length());
            }
            ConsumeTendrilSegmentMesh.draw(stack, out, light, path, widths, side, 0xffffffff, near);
        }
    }

    // During full extension the end of the actual rendered strand touches
    // the hide even when the airborne attacker's palm is metres away.
    static void contacts(java.util.List<Vec3> sites, LivingEntity victim, ConsumeVisual scene, float tick) {
        if (!active(scene.heavyMove()) || tick < 13 || tick > 37) return;
        Vec3 front = Vec3.directionFromRotation(0, scene.facing());
        Vec3 side = new Vec3(-front.z, 0, front.x);
        Vec3 shell = shell(victim, scene, tick);
        boolean whip = scene.heavyMove() == HeavyConsumeMove.LASH;
        sites.add(tip(victim, shell, front, side, whip, false, 1));
        if (!whip) sites.add(tip(victim, shell, front, side, false, false, -1));
    }

    private static Vec3 tip(LivingEntity victim, Vec3 shell, Vec3 front, Vec3 side,
                            boolean whip, boolean fork, int sign) {
        double spread = Math.min(.30, victim.getBbWidth() * .14);
        double crest = whip ? Math.min(.10, Math.max(0, victim.getBbHeight() - 2.30) * .24) : fork ? -.16 : .09;
        return shell.add(side.scale(whip ? 0 : sign * spread * (fork ? .48 : .92)))
                .add(0, crest, 0).add(front.scale(.13));
    }

    static float strength(float tick) {
        return ease(tick, 5, 13) * (1 - ease(tick, 36, 43));
    }

    static Vec3 shell(LivingEntity victim, ConsumeVisual scene, float tick) {
        Vec3 shell = HeavyConsume.impact(victim, scene.facing());
        Vec3 mark = MountedConsumeWound.linkPoint(victim, scene, tick);
        return mark == null ? shell : shell.lerp(mark, ease(tick, 13, 16));
    }

    private static float ease(float tick, float a, float b) {
        float t = Mth.clamp((tick - a)/(b - a), 0, 1);
        return t*t*(3 - 2*t);
    }
}
