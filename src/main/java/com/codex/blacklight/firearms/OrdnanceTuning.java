package com.codex.blacklight.firearms;

import net.minecraft.world.phys.Vec3;

/** Gameplay values are in blocks, ticks and unscaled HP. Both prediction and live shots use these rules. */
public final class OrdnanceTuning {
    private OrdnanceTuning() {}
    /**
     * AABB.clip excludes t=0 and t=1. A constant-speed round can end a tick exactly on
     * the inflated entry plane (e.g. 59 * 3.75 = 221.25) and then cross the whole mob
     * without ever hitting it. Count that joint only on the incoming segment's next
     * tick. Never extend the ray, enlarge the hitbox, or retry impacts from inside.
     */
    public static boolean entersAtStart(net.minecraft.world.phys.AABB box,Vec3 from,Vec3 to) {
        if (from.x!=box.minX&&from.x!=box.maxX&&from.y!=box.minY&&from.y!=box.maxY
                &&from.z!=box.minZ&&from.z!=box.maxZ) return false;
        if (from.x<box.minX||from.x>box.maxX||from.y<box.minY||from.y>box.maxY
                ||from.z<box.minZ||from.z>box.maxZ) return false;
        var next=from.lerp(to,1e-5);
        return next.x>box.minX&&next.x<box.maxX&&next.y>box.minY&&next.y<box.maxY
                &&next.z>box.minZ&&next.z<box.maxZ;
    }

    public static boolean curved(WeaponDefinition.Kind kind) {
        return kind == WeaponDefinition.Kind.GRENADE || kind == WeaponDefinition.Kind.INFECTION;
    }
    public static float speed(WeaponDefinition.Kind kind) {
        // Keep handheld launch velocities inside the native tracked-motion packet's per-axis limit.
        return switch (kind) {
            case GRENADE -> 2.70F;
            case INFECTION -> 2.40F;
            case THERMOBARIC -> 3.55F;
            case ROCKET -> 3.65F;
            case MISSILE -> 3.85F;
            case BULLET -> 0F;
        };
    }
    public static Vec3 leadVelocity(net.minecraft.world.entity.Entity target) {
        if (target == null) return Vec3.ZERO;
        Vec3 motion=target.getDeltaMovement();
        if (target.onGround()) motion=new Vec3(motion.x,0,motion.z);
        return Double.isFinite(motion.lengthSqr()) && motion.lengthSqr()<=16 ? motion : Vec3.ZERO;
    }
    public static Vec3 launch(Vec3 from, Vec3 at, Vec3 motion, WeaponDefinition.Kind kind) {
        Vec3 direct=at.subtract(from).normalize();
        boolean gravity=curved(kind);
        if (kind==WeaponDefinition.Kind.BULLET || (!gravity && motion.lengthSqr()<1e-9)) return direct;
        var shot=FirearmBallistics.solve(from,at,motion,speed(kind),gravity);
        if (shot==null && motion.lengthSqr()>1e-9) shot=FirearmBallistics.solve(from,at,Vec3.ZERO,speed(kind),gravity);
        return shot==null ? direct : shot.velocity().normalize();
    }
    public static float falloff(WeaponDefinition d,double distance) {
        double fraction=Math.max(0,Math.min(1,distance/Math.max(.01,d.radius())));
        // A strong center with an intentionally soft perimeter. The thermal front continues beyond the core.
        return (float)(1-(d.kind()==WeaponDefinition.Kind.THERMOBARIC?.55:.78)*fraction*fraction);
    }
    public static double impulse(WeaponDefinition d) {
        return switch (d.kind()) {
            case THERMOBARIC -> 1.55;
            case MISSILE -> 1.26;
            case ROCKET -> 1.05;
            case GRENADE -> .72;
            default -> 0;
        };
    }
    /** Do not depend on receiving another entity tick in the destination chunk. */
    public static boolean reachedLimit(Vec3 start,Vec3 point,double range) {
        double limit=range-1e-6;
        return start!=null&&point.distanceToSqr(start)>=limit*limit;
    }

    /** Fraction of a movement step within the sphere around the original muzzle. */
    public static double remaining(Vec3 offset, Vec3 step, double range) {
        double c=offset.lengthSqr()-range*range;
        if (!Double.isFinite(c) || c>=0 || !(range>0)) return 0;
        double a=step.lengthSqr(), b=offset.dot(step);
        if (!Double.isFinite(a+b) || a<1e-12) return 0;
        if (c+2*b+a<=0) return 1;
        return Math.max(0,Math.min(1,(-b+Math.sqrt(b*b-a*c))/a));
    }
}
