package com.codex.blacklight.combat;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;

/** World-space momentum, in blocks per tick. One transfer for the connected skeleton,
 * then local impulses for the struck joints. Neither changes damage or cut authorization. */
public final class ImpactTransfer {
    public static final int EDGE = 22, SPIKE = 23, BLAST = 24;
    private ImpactTransfer() {}

    static boolean freeCorpse(LivingEntity v) {
        return v.isDeadOrDying() && !v.isRemoved() && !v.isPassenger() && !v.isInvisible()
                && RagdollImpact.supportedBody(v) && !CombatTargeting.anchoredBody(v)
                && !(v instanceof com.codex.blacklight.entity.BlacklightHive)
                && !(v instanceof com.codex.blacklight.entity.BlacklightInfectedHost host && host.giantBoss())
                && !NativeBossBodyControl.ownsPose(v);
    }

    static double mobility(LivingEntity target) {
        double width = target.getBbWidth();
        return mobility(width * width * target.getBbHeight(), target.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE));
    }

    static double mobility(double volume, double resistance) {
        if (!Double.isFinite(volume + resistance) || volume <= 0) return 0;
        return Math.min(1, Math.sqrt(.86 / volume)) * Math.max(0, 1 - Math.max(0, resistance));
    }

    static Vec3 flat(Vec3 direction, Vec3 fallback) {
        var axis = new Vec3(direction.x, 0, direction.z);
        if (!Double.isFinite(axis.lengthSqr()) || axis.lengthSqr() < .0025)
            axis = new Vec3(fallback.x, 0, fallback.z);
        return !Double.isFinite(axis.lengthSqr()) ? Vec3.ZERO : axis.normalize();
    }

    private static double charge(float held) {
        return Float.isFinite(held) ? Math.max(0, Math.min(1, held)) : 0;
    }

    static Vec3 spike(Vec3 axis, double weight, float held, boolean lethal) {
        double power = charge(held);
        double out = lethal ? .34 + .19 * power : .19 + .09 * power;
        double lift = lethal ? 1.02 + .22 * power : .43 + .13 * power;
        return axis.scale(out * weight).add(0, lift * weight, 0);
    }

    static Vec3 blast(Vec3 axis, double weight) {
        return axis.scale(.89 * weight).add(0, .43 * weight, 0);
    }

    /** Preserve a stronger existing launch. A slash carries the body along the arc, while
     * a downward plunge keeps its negative Y and a small amount of forward travel. */
    static Vec3 edge(Vec3 incoming, Vec3 forward, Vec3 swing, double weight, float held,
                     boolean heavy, boolean descending) {
        if (weight <= 0 || !Double.isFinite(incoming.lengthSqr())) return Vec3.ZERO;
        var sweep = flat(swing, forward);
        var axis = flat(forward.add(sweep.scale(descending ? .12 : .64)), forward);
        double power = charge(held);
        double speed = ((heavy ? .79 : .48) + .24 * power) * weight;
        double lift = ((heavy ? .38 : .23) + .13 * power) * weight;
        double along = incoming.dot(axis);
        var carry = incoming.subtract(axis.scale(along)).multiply(.25, 0, .25);
        var y = descending ? Math.min(incoming.y, -.50 * weight) : Math.max(incoming.y, lift);
        return axis.scale(Math.max(along, speed)).add(carry).add(0, y, 0);
    }

    /** Death motion IDs are distinct from live pose IDs and never accompany a second hit. */
    public static double transfer(int motion) {
        if (motion == SPIKE) return .94;
        if (motion == EDGE) return .82;
        if (motion == BLAST) return .84;
        var style = FatalWeaponImpact.fromMotion(motion);
        return style == null ? 0 : style.bodyTransfer;
    }

    public static double turn(int motion) {
        if (motion == SPIKE) return .31;
        if (motion == EDGE) return .44;
        if (motion == BLAST) return .38;
        var style = FatalWeaponImpact.fromMotion(motion);
        return style == null ? 0 : style.turn;
    }
}
