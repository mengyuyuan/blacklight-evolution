package com.codex.blacklight.combat;

import com.codex.blacklight.entity.*;
import com.codex.blacklight.power.PowerForm;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.FlyingMob;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** A ground-level execution for a heavy target whose flank is within arm's reach.
 * The server, owner prediction and both renderers share the original approach. */
public final class HeavyConsume {
    private HeavyConsume() {}

    public static boolean brood(LivingEntity victim) {
        return victim instanceof BlacklightBioHorror horror && horror.kind() == BioHorrorKind.BROODMOTHER;
    }

    /** Used only for a large grab. Keep bespoke boss sockets and high mounts intact. */
    public static boolean braced(LivingEntity victim) {
        return victim.getBbHeight() <= 3.5F && victim.getBbWidth() <= 4.0F
                && !(victim instanceof FlyingMob || victim instanceof EnderDragon || victim instanceof WitherBoss
                || victim instanceof BlacklightHunter || victim instanceof BlacklightSupremeHunter
                || victim instanceof BlacklightHydra || ConsumeSequence.bruteMount(victim)
                || victim instanceof EncounterMob m && (m.kind().boss || m.kind() == EncounterKind.FLYER)
                || victim instanceof BlacklightInfectedHost h && h.hasMultipartBody());
    }

    public static boolean grounded(LivingEntity victim) {
        return victim instanceof BlacklightHunter || braced(victim);
    }

    public static float approach(Vec3 actor, Vec3 victim, float fallback) {
        Vec3 delta = victim.subtract(actor);
        return delta.horizontalDistanceSqr() < 1.0e-6 ? fallback
                : (float)Math.toDegrees(Math.atan2(-delta.x, delta.z));
    }

    /** The broodmother's leg span is much wider than its shell. Aim between
     * the side legs, or at the mandibles/vent when approaching end-on. */
    static double reach(float width, boolean brood, float relativeYaw) {
        if (!brood) return width * .5;
        double axis = Math.cos(Math.toRadians(relativeYaw));
        return width * (.34 + axis * axis * (axis < 0 ? .34 : .25));
    }

    private static double radius(LivingEntity victim, float yaw) {
        if (victim instanceof BlacklightHunter) return victim.getBbWidth() * .72;
        float relative = victim.yBodyRot - yaw;
        if (victim instanceof net.minecraft.world.entity.monster.Ravager) {
            double axis = Math.cos(Math.toRadians(relative));
            return victim.getBbWidth() * (.38 + axis * axis * (axis < 0 ? .76 : .34));
        }
        if (victim instanceof net.minecraft.world.entity.animal.IronGolem) {
            return victim.getBbWidth() * (.49 - .19 * Math.abs(Math.cos(Math.toRadians(relative))));
        }
        return reach(victim.getBbWidth(), brood(victim), relative);
    }

    private static float height(LivingEntity victim) {
        return Mth.clamp(victim.getBbHeight() * (brood(victim) ? .47F : .57F), .58F, 1.36F);
    }

    public static Vec3 stance(LivingEntity victim, float yaw) {
        // Hips, shoulders and helmet need clearance as well as the wrist.
        // Keep this separate from radius(): the impact socket stays on the skin.
        float relative = victim.yBodyRot - yaw;
        double shoulder = 0;
        if (victim instanceof net.minecraft.world.entity.monster.Ravager) {
            double axis = Math.cos(Math.toRadians(relative));
            // Make space for rear legs. Close the gap at the projecting horns.
            shoulder = victim.getBbWidth() * (.13 - axis * axis * (axis < 0 ? .21 : .02));
        } else if (victim instanceof net.minecraft.world.entity.animal.IronGolem) {
            double axis = Math.cos(Math.toRadians(relative));
            shoulder = victim.getBbWidth() * (.34 - axis * axis * (axis < 0 ? .18 : .27));
        } else if (brood(victim)) {
            double axis = Math.cos(Math.toRadians(relative));
            shoulder = .12 + victim.getBbWidth() * (.05 + axis * axis * (axis < 0 ? .22 : .10));
        }
        return stance(victim.position(), yaw, radius(victim, yaw) + shoulder);
    }

    static Vec3 stance(Vec3 center, float yaw, double radius) {
        return center.subtract(Vec3.directionFromRotation(0, yaw).scale(radius + .50));
    }

    public static Vec3 impact(LivingEntity victim, float yaw) {
        return victim.position().subtract(Vec3.directionFromRotation(0, yaw).scale(radius(victim, yaw) * .96))
                .add(0, height(victim), 0);
    }

    /** Fit each receiver's footprint once. A paired execution keeps the
     * relative wrist slot until the original motion separates the bodies. */
    public static Vec3 goal(LivingEntity actor, LivingEntity victim, ConsumeVisual visual, long now) {
        if (grounded(victim)) {
            // Resolve the support plane before withdrawing. A block behind
            // the player must stop the step, not lift them onto a wall.
            Vec3 base = floor(actor, stance(victim, visual.facing()));
            if (visual.stage() == ConsumeVisual.HUNTER_CONSUME) {
                base = HunterConsume.withdraw(base, visual.facing(), HunterConsume.seconds(visual, now, 0));
            }
            return base;
        }
        Vec3 goal = ConsumeSequence.mount(victim);
        if (!visual.consuming()) return goal;
        return ConsumePlacementTrack.actorAnchor(goal, visual.facing(), PowerForm.values()[visual.form()],
                visual.motionProgress(now, 0), true);
    }

    /** Sweep the player's footprint, so slabs and steps under the victim
     * do not lift the actor. Limit the search to one step in either direction
     * and leave water and deep drops to the original movement rules. */
    private static Vec3 floor(LivingEntity actor, Vec3 at) {
        if (actor.isInWater()) return at;
        double half = actor.getBbWidth() * .5;
        double top = at.y + 1.01;
        var sole = new AABB(at.x - half, top, at.z - half, at.x + half, top + .01, at.z + half);
        var down = new Vec3(0, -2.02, 0);
        double dy = Entity.collideBoundingBox(actor, down, sole, actor.level(), java.util.List.of()).y;
        if (dy <= down.y || dy >= 0) return at;
        return new Vec3(at.x, top + dy, at.z);
    }

    public record Stroke(float brace, float wind, float drive, float pull, float release) {}

    /** Timed to the same three contacts as damage, audio and recoil. */
    public static Stroke stroke(PowerForm form, float t) {
        float[] beats = ConsumeSequence.mountedBeatFractions(form);
        float grip = beats[0], hit = beats[1], tear = beats[2];
        float brace = smooth(t, grip - .095F, grip) * (1 - smooth(t, grip, grip + .075F));
        float wind = smooth(t, .045F, hit - .105F) * (1 - smooth(t, hit - .095F, hit));
        float drive = smooth(t, hit - .095F, hit) * (1 - smooth(t, tear - .125F, tear));
        float pull = smooth(t, tear - .125F, tear) * (1 - smooth(t, tear + .035F, .88F));
        return new Stroke(brace, wind, drive, pull, smooth(t, tear + .02F, .88F));
    }

    private static float smooth(float t, float a, float b) {
        float f = Mth.clamp((t - a) / (b - a), 0, 1);
        return f * f * (3 - 2 * f);
    }
}
